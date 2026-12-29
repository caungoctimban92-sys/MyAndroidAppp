package com.vietkey.keyboard.ime

import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.InputConnection
import android.view.inputmethod.SurroundingText
import com.vietkey.keyboard.prefs.KeyboardPrefs
import java.io.File
import java.lang.reflect.Proxy

/** Từ điển thật trong src/main/assets (chỉ đọc). Gradle chạy unit test với thư mục làm việc là app/. */
object TestAssets {
    private val dir = listOf("src/main/assets", "app/src/main/assets").map(::File).first { it.isDirectory }
    fun reader(name: String) = File(dir, name).reader(Charsets.UTF_8)
    fun lines(name: String): List<String> = File(dir, name).readLines(Charsets.UTF_8)

    fun ensureLoaded() {
        if (!Lexicon.loaded) Lexicon.load(reader("vi_syllables.txt"), reader("en_words.txt"))
        if (!WordPairs.loaded) WordPairs.load(reader("vi_pairs.txt"))
    }
}

/**
 * Ô nhập giả lập, theo cách cư xử của BaseInputConnection.
 * [reportsRegion] = false: app không báo vùng soạn cho bàn phím (kiểu Messenger, xem VietKeyIME.onUpdateSelection).
 */
class FakeEditor(
    val reportsRegion: Boolean = true,
    inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
    imeOptions: Int = 0,
    /** false: app không trả lời khi bàn phím hỏi vị trí con trỏ. */
    val tellsPosition: Boolean = true,
    /** khác null: app luôn trả lời một vị trí SAI cố định. */
    val wrongPosition: Int? = null,
    /** true: ô nằm trong chính ứng dụng bàn phím → báo vị trí con trỏ ngay trong từng lệnh chèn / xoá, không đợi bàn phím làm xong. */
    val sameApp: Boolean = false,
) {
    /** Nơi nhận báo cáo tức thì khi [sameApp]. */
    var reportNow: () -> Unit = {}
    private var batch = 0
    val info = EditorInfo().also { it.inputType = inputType; it.imeOptions = imeOptions }
    private val sb = StringBuilder()
    /** App trả lời vị trí chậm mất bấy nhiêu ký tự so với con trỏ thật. */
    var positionLag = 0
    /** App tự chốt chữ đang soạn mà không nói gì với bàn phím. */
    fun endComposingSilently() = clearRegion()
    /** App có trả lời lần hỏi vị trí thứ n (từ 0) không. */
    var answersPosition: (Int) -> Boolean = { true }
    /** Số lần bàn phím hỏi vị trí con trỏ (cả hai lệnh). */
    var positionAsked = 0
    /** Trong đó: số lần hỏi bằng getSurroundingText (Android 12+) và getExtractedText. */
    var surroundingAsked = 0
    var extractedAsked = 0
    /** false: getSurroundingText có trả lời nhưng không cho biết vị trí (offset = -1), như bản mặc định của InputConnection. */
    var surroundingHasOffset = true
    /** App vừa im lặng với getSurroundingText → getExtractedText gọi nối theo thuộc CÙNG một lần hỏi, cũng im lặng. */
    private var silentNow = false
    private fun answers(): Boolean = tellsPosition && answersPosition(positionAsked++)
    var cursor = 0
    var regionStart = -1
        private set
    var regionEnd = -1
        private set
    val text: String get() = sb.toString()

    private fun put(s: String) {
        val a = if (regionStart >= 0) regionStart else cursor
        val b = if (regionStart >= 0) regionEnd else cursor
        sb.replace(a, b, s)
        cursor = a + s.length
    }

    private fun clearRegion() { regionStart = -1; regionEnd = -1 }

    val connection: InputConnection = Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(InputConnection::class.java),
    ) { _, m, args ->
        val before = Triple(cursor, regionStart, regionEnd)
        val result = call(m, args)
        if (m.name == "beginBatchEdit") batch++
        if (m.name == "endBatchEdit") batch--
        val changed = before != Triple(cursor, regionStart, regionEnd)
        if (changed) pendingReport = true
        if (sameApp && batch == 0 && pendingReport) { pendingReport = false; reportNow() }
        result
    } as InputConnection
    private var pendingReport = false

    private fun call(m: java.lang.reflect.Method, args: Array<Any?>?): Any? {
        @Suppress("NAME_SHADOWING") val args = args ?: arrayOf()
        return when (m.name) {
            "setComposingText" -> {
                val s = args[0].toString()
                val start = if (regionStart >= 0) regionStart else cursor
                put(s)
                if (s.isEmpty()) clearRegion() else { regionStart = start; regionEnd = start + s.length }
                true
            }
            // như BaseInputConnection: newCursorPosition > 0 tính từ cuối, <= 0 tính từ đầu đoạn vừa chèn
            "commitText" -> {
                val s = args[0].toString(); put(s); clearRegion()
                val pos = args[1] as Int
                cursor = (if (pos > 0) cursor + pos - 1 else cursor - s.length + pos).coerceIn(0, sb.length)
                true
            }
            "finishComposingText" -> { clearRegion(); true }
            // như BaseInputConnection.getSurroundingText: chữ quanh con trỏ + vị trí bắt đầu của đoạn chữ đó trong ô
            "getSurroundingText" -> {
                surroundingAsked++
                if (!surroundingHasOffset) {
                    val n = minOf(cursor, args[0] as Int)
                    SurroundingText(sb.substring(cursor - n, minOf(sb.length, cursor + (args[1] as Int))), n, n, -1)
                } else if (!answers()) { silentNow = true; null } else {
                    val c = wrongPosition ?: maxOf(0, cursor - positionLag)
                    val from = maxOf(0, c - (args[0] as Int))
                    SurroundingText(sb.substring(minOf(from, sb.length), minOf(sb.length, c + (args[1] as Int))), c - from, c - from, from)
                }
            }
            "getExtractedText" -> if (silentNow.also { silentNow = false; extractedAsked++ } || !answers()) null else ExtractedText().also {
                it.text = sb.toString(); it.startOffset = 0; it.selectionStart = wrongPosition ?: maxOf(0, cursor - positionLag); it.selectionEnd = it.selectionStart
            }
            "getTextBeforeCursor" -> sb.substring(maxOf(0, cursor - (args[0] as Int)), cursor)
            "getTextAfterCursor" -> sb.substring(cursor, minOf(sb.length, cursor + (args[0] as Int)))
            "deleteSurroundingText", "deleteSurroundingTextInCodePoints" -> {
                // như Android: không đụng vào chữ đang nằm trong vùng soạn
                val end = if (regionStart >= 0 && cursor == regionEnd) regionStart else cursor
                val n = minOf(args[0] as Int, end)
                val after = minOf(args[1] as Int, sb.length - cursor)
                if (after > 0) sb.delete(cursor, cursor + after)
                sb.delete(end - n, end)
                cursor -= n
                if (regionStart >= 0) { regionStart -= n; regionEnd -= n }
                true
            }
            "setSelection" -> { cursor = args[0] as Int; true }
            "getCursorCapsMode" -> {
                val b = sb.substring(0, cursor)
                val sentenceStart = b.isEmpty() || b.endsWith("\n") || Regex("[.?!]\\s+$").containsMatchIn(b)
                if (sentenceStart) InputType.TYPE_TEXT_FLAG_CAP_SENTENCES else 0
            }
            else -> if (m.returnType == java.lang.Boolean.TYPE) true else null
        }
    }
}

/** SharedPreferences trong RAM. */
private fun memoryPrefs(): SharedPreferences {
    val map = HashMap<String, Any?>()
    val cl = Typist::class.java.classLoader
    lateinit var editor: SharedPreferences.Editor
    editor = Proxy.newProxyInstance(cl, arrayOf(SharedPreferences.Editor::class.java)) { _, m, a ->
        when {
            m.name.startsWith("put") -> { map[a[0] as String] = a[1]; editor }
            m.name == "remove" -> { map.remove(a[0]); editor }
            m.name == "clear" -> { map.clear(); editor }
            m.name == "commit" -> true
            else -> null
        }
    } as SharedPreferences.Editor
    return Proxy.newProxyInstance(cl, arrayOf(SharedPreferences::class.java)) { _, m, a ->
        when {
            m.name == "edit" -> editor
            m.name == "contains" -> map.containsKey(a[0])
            m.name == "getAll" -> map
            m.name.startsWith("get") -> map[a[0]] ?: a[1]
            else -> null
        }
    } as SharedPreferences
}

/**
 * Người gõ giả lập trên VietKeyIME THẬT: mọi phím đi qua onKey / onSuggestionClicked / onUpdateSelection như trên máy.
 * Mỗi phiên bắt đầu với từ điển cá nhân trống và cài đặt mặc định của app.
 */
class Typist(val editor: FakeEditor = FakeEditor(), telexOn: Boolean = true, keepUserDict: Boolean = false, vni: Boolean = false) {
    private val ime = VietKeyIME()

    init {
        TestAssets.ensureLoaded()
        VietnameseTelexEngine.modernToneStyle = true
        if (!keepUserDict) UserDict.clear()
        val service: InputMethodService = ime
        service.testPrefsFactory = java.util.function.Function { memoryPrefs() }
        service.testFilesDir = File(System.getProperty("java.io.tmpdir"), "vie-keyboard-test").apply { mkdirs() }
        service.testConnection = editor.connection
        service.testEditorInfo = editor.info
        set("settings", KeyboardPrefs(ime).load())
        set("telex", telexOn)
        set("vni", vni)
        ime.onStartInputView(editor.info, false)
        editor.reportNow = { appReportsSelection(0) }
    }

    private fun field(name: String) = VietKeyIME::class.java.getDeclaredField(name).apply { isAccessible = true }
    private fun set(name: String, v: Any?) = field(name).set(ime, v)

    val text: String get() = editor.text

    /** App báo lại vị trí con trỏ sau mỗi thao tác. */
    private fun appReportsSelection(advanceMs: Long) {
        val s = if (editor.reportsRegion) editor.regionStart else -1
        val e = if (editor.reportsRegion) editor.regionEnd else -1
        ime.onUpdateSelection(0, 0, editor.cursor, editor.cursor, s, e)
        SystemClock.now += advanceMs
    }

    /**
     * Gõ chuỗi phím Telex. Chữ HOA = có bấm Shift. '<' = Xoá, ' ' = Space, '\n' = Enter.
     * [autoShift] = true: chữ thường theo trạng thái Shift do bàn phím tự bật (đầu câu); false: đúng như viết.
     */
    fun type(keys: String, autoShift: Boolean = true, advanceMs: Long = 1000): Typist {
        for (c in keys) {
            when {
                c == ' ' -> ime.onKey(Key(KeyCodes.SPACE, "", KeyType.SPACE))
                c == '<' -> ime.onKey(Key(KeyCodes.DELETE, "", KeyType.DELETE))
                c == '\n' -> ime.onKey(Key(KeyCodes.ENTER, "", KeyType.ENTER))
                else -> {
                    if (c.isUpperCase()) set("shiftState", ShiftState.SHIFT)
                    else if (c.isLetter() && !autoShift) set("shiftState", ShiftState.OFF)
                    ime.onKey(Key.char(c.lowercase()))
                }
            }
            appReportsSelection(advanceMs)
        }
        return this
    }

    fun exact(keys: String) = type(keys, autoShift = false)
    fun tapSuggestion(word: String): Typist { ime.onSuggestionClicked(word); appReportsSelection(1000); return this }
    /** 3 ô gợi ý cho từ đang gõ, "*" trước ô giữa nếu in đậm (tính bằng đúng hàm của bàn phím; không vẽ giao diện). */
    @Suppress("UNCHECKED_CAST")
    fun bar(): String {
        val job = VietKeyIME::class.java.getDeclaredMethod("suggestionJob").apply { isAccessible = true }.invoke(ime)
        val (list, bold) = (job as (() -> Boolean) -> Pair<List<String>, Boolean>?)({ false })!!
        return "${list[0]} | ${if (bold) "*" else ""}${list[1]} | ${list[2]}"
    }
    fun moveCursorTo(pos: Int): Typist { editor.cursor = pos; appReportsSelection(1000); return this }
    /**
     * Xoay màn / gập / mở máy: Android ẩn bàn phím rồi mở lại trên cùng ô nhập, con trỏ giữ nguyên chỗ.
     * Chỉ mô phỏng phần xử lý chữ, không vẽ lại giao diện.
     */
    fun rotate(whileHidden: () -> Unit = {}): Typist {
        ime.onFinishInputView(true)
        whileHidden()
        editor.info.initialSelStart = editor.cursor
        editor.info.initialSelEnd = editor.cursor
        ime.onStartInput(editor.info, false)
        ime.onStartInputView(editor.info, false)
        appReportsSelection(1000)
        return this
    }
    fun hideKeyboard(): Typist { ime.onFinishInputView(false); appReportsSelection(1000); return this }
}
