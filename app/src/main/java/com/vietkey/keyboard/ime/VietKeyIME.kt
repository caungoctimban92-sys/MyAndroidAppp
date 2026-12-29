package com.vietkey.keyboard.ime

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.util.Log
import android.widget.Toast
import com.vietkey.keyboard.R
import com.vietkey.keyboard.MainActivity
import com.vietkey.keyboard.prefs.KeyboardPrefs
import com.vietkey.keyboard.prefs.KeyboardSettings
import com.vietkey.keyboard.prefs.LayoutMode
import com.vietkey.keyboard.theme.ThemePresets
import com.vietkey.keyboard.prefs.TextShortcuts
import com.vietkey.keyboard.ui.GlassStyle
import java.net.URLEncoder

/**
 * Dịch vụ bàn phím chính.
 *
 * Luồng gõ Telex: các chữ cái được giữ trong [composing] (hiển thị gạch chân trong ô nhập),
 * mỗi phím mới đi qua [VietnameseTelexEngine]. Khi gõ ký tự không phải chữ / Space / Enter / chọn gợi ý
 * thì từ đang soạn được "chốt" (finishComposingText).
 */
class VietKeyIME : InputMethodService(),
    KeyboardView.Listener,
    KeyboardRootView.ToolbarListener,
    SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var prefs: KeyboardPrefs
    private lateinit var settings: KeyboardSettings
    private lateinit var feedback: KeyFeedback

    private var root: KeyboardRootView? = null
    private var settingsDirty = false

    private var mode = KeyboardMode.ALPHA
    private var emojiPage = 0
    private var shiftState = ShiftState.OFF
    private var lastShiftTapTime = 0L

    private val composing = StringBuilder()
    /** Chuỗi phím gốc người dùng đã gõ cho từ hiện tại (để khôi phục từ tiếng Anh). */
    private val rawKeys = StringBuilder()
    /**
     * Phím dấu thanh (s f r x j) gần nhất trong từ đang gõ: (chữ TRƯỚC khi bấm, chữ SAU khi bấm), vd ("khô", "khồ").
     * null = dấu có sẵn (chữ kéo về từ ô nhập) hoặc đã gõ tiếp làm chữ thay đổi → Xoá như thường. Chỉ dùng cho phím Xoá.
     */
    private var toneStep: Pair<String, String>? = null
    /**
     * Tên bị Telex ghép mũ từ xa đang được HIỆN đúng phím đã gõ: (chữ đang hiện "Oppo", chữ Telex "Ôpp").
     * Gõ tiếp thì Telex tính trên chữ thứ hai, nên "betes" vẫn ra "bết". Chỉ có hiệu lực khi [composing] còn đúng chữ đang hiện.
     */
    private var literal: Pair<String, String>? = null
    /**
     * Các bước đã gõ của từ hiện tại: (chữ đang hiện, phím gốc tới lúc đó). Xoá một chữ mà về đúng một bước cũ thì lấy lại được phím gốc:
     * "Messo", Xoá → "Mes" với phím gốc "Mess", gõ "i" ra "Messi".
     */
    private val steps = ArrayList<Pair<String, String>>()
    /**
     * Từ đang gõ dở lúc bàn phím bị ẩn (xoay màn, gập / mở máy, sang ứng dụng khác rồi quay lại). Ô nhập chỉ giữ chữ đang hiện ("ươ"),
     * không giữ phím đã bấm ("wo") → nhớ ở đây để gõ tiếp vẫn ra "work", không phải "ươi". Chỉ nằm trong RAM, dùng một lần.
     */
    private class Paused(
        val steps: List<Pair<String, String>>, val literal: Pair<String, String>?, val toneStep: Pair<String, String>?,
        val ctxPrev: String?, val prevWord: String?, val app: String?,
    ) {
        /** Chữ đã học lúc ẩn bàn phím dù chưa gõ xong → gõ tiếp thì gỡ, không thì đếm hai lần. */
        var learned: String? = null
        var prevForm: String? = null
    }
    private var paused: Paused? = null
    /** Phần còn lại của từ nằm SAU con trỏ khi sửa ở giữa từ ("toa|n" → "n"); rỗng khi gõ bình thường. */
    private var tail = ""
    /** Từ đang gõ bắt đầu ngay TRƯỚC chữ có sẵn, sau dấu cách hoặc đầu ô ("này |nhé"): thường là chèn một từ mới, không phải sửa giữa từ. */
    private var ownStart = false
    private var telex = true
    private var vni = false

    /** Một phím trên [word] theo kiểu gõ đang chọn. */
    private fun compose(word: String, key: Char): String =
        if (vni) VietnameseVniEngine.process(word, key) else VietnameseTelexEngine.process(word, key)

    /**
     * Lần tự sửa gần nhất – bấm Xóa ngay sau đó để hoàn tác.
     * [learned]: chữ đã sửa đã được học (tính là đã gõ, kèm cặp [prevWordBefore] → chữ đã sửa) → hoàn tác phải gỡ.
     * [prevForm]: kiểu viết hoa đã ghi cho chữ đã sửa ngay trước lần học đó → hoàn tác trả lại đúng kiểu này.
     * [undoTo]: chữ trả lại khi hoàn tác; là phím đã gõ ("oppo") nếu Telex tự ghép mũ từ xa ("ôpp").
     */
    private class AutoFix(val original: String, val corrected: String, val undoTo: String = original) {
        var learned = false
        var prevWordBefore: String? = null
        var prevForm: String? = null
        /** Ký tự đã chốt chữ (dấu cách hoặc dấu câu), Xoá sẽ bỏ cùng lúc trả lại chữ gốc. */
        var suffix = " "
        var isShortcut = false
    }
    /** Gõ tắt người dùng vừa Xoá để từ chối: Space ngay sau đó không bung lại nữa. */
    private var declinedShortcut: String? = null
    private var lastAutocorrect: AutoFix? = null
    /** Chữ vừa chốt (cho sửa lỗi theo ngữ cảnh) — độc lập với "học thói quen". */
    private var ctxPrev: String? = null
    /** Chữ trước vừa bị tự sửa (gốc → đã sửa): chữ sau có thể cho thấy chữ gốc mới đúng ("kình" + "địch"). */
    private var prevAuto: Pair<String, String>? = null

    /** Vị trí con trỏ theo dõi từ onUpdateSelection (dùng cho vuốt Space). */
    private var selStart = 0
    private var selEnd = 0
    private var lastSpaceTime = 0L

    /** Đang gõ vào thanh tìm kiếm của bàn phím (không gửi chữ vào ô nhập của app). */
    private var searchActive = false
    private val searchBuffer = StringBuilder()

    /** Nhận giọng nói. */
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    /** Phiên chẩn đoán của lần nghe đang chạy (để đánh dấu "đã dừng" khi người dùng dừng). */
    private var listeningSid = 0

    // ================================================================ lifecycle

    override fun onCreate() {
        super.onCreate()
        prefs = KeyboardPrefs(this)
        settings = prefs.load()
        telex = settings.telex
        vni = settings.vni
        feedback = KeyFeedback(this)
        prefs.sp.registerOnSharedPreferenceChangeListener(this)
        InputStats.load(statsPrefs) // số liệu đo nhập liệu (kiểm thử trên máy thật)
        TouchDiag.load(diagPrefs) // chẩn đoán cảm ứng (vkdiag)
        TouchDiag.saver = { InputStats.save(statsPrefs); TouchDiag.save(diagPrefs) } // ghi định kỳ
        com.vietkey.keyboard.update.UpdateJob.schedule(this) // ai chỉ dùng bàn phím, ít mở app vẫn được báo cập nhật
        // Nạp sẵn từ điển + bộ gõ ở luồng nền → phím đầu tiên không bị khựng
        Thread({
            runCatching { userDictFile().takeIf { it.exists() }?.reader(Charsets.UTF_8)?.use { UserDict.load(it) } }
            if (!Lexicon.loaded) runCatching {
                Lexicon.load(assets.open("vi_syllables.txt").reader(Charsets.UTF_8),
                    assets.open("en_words.txt").reader(Charsets.UTF_8))
            }
            if (!WordPairs.loaded) runCatching { WordPairs.load(assets.open("vi_pairs.txt").reader(Charsets.UTF_8)) }
            Dictionary.suggest("a")
            VietnameseTelexEngine.process("", 'a')
        }, "vietkey-warmup").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }.start()
    }

    override fun onDestroy() {
        InputStats.save(statsPrefs)
        TouchDiag.save(diagPrefs)
        TouchDiag.saver = null
        prefs.sp.unregisterOnSharedPreferenceChangeListener(this)
        feedback.release()
        recognizer?.destroy()
        recognizer = null
        suggestExec.shutdownNow()
        super.onDestroy()
    }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        // Telex (nút VI/EN) và vị trí bàn phím nổi do chính IME đổi → đã xử lý tại chỗ
        if (key == KeyboardPrefs.KEY_TELEX || key == KeyboardPrefs.KEY_FLOAT_X ||
            key == KeyboardPrefs.KEY_FLOAT_BOTTOM
        ) return
        settingsDirty = true
        // Nếu bàn phím đang hiện (vd. đổi theme trong màn xem trước), áp dụng ngay
        if (isInputViewShown) reloadSettings()
    }

    override fun onCreateInputView(): View {
        val view = layoutInflater.inflate(R.layout.keyboard_root, null) as KeyboardRootView
        view.keyboardView.listener = this
        view.toolbarListener = this
        root = view
        reloadSettings()
        return view
    }

    /** Hệ thống thiếu RAM / bàn phím đã ẩn lâu → bỏ bộ đệm vẽ (tự dựng lại khi hiện). */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        @Suppress("DEPRECATION")
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && !isInputViewShown) {
            root?.releaseCaches()
            // ảnh phím & hình nền bộ giao diện nhớ dùng chung → trả RAM khi bàn phím đang ẩn
            KeyboardRootView.trimSharedCaches()
        }
    }

    /** Không dùng chế độ toàn màn hình (extract view) khi xoay ngang. */
    override fun onEvaluateFullscreenMode(): Boolean = false

    private fun reloadSettings() {
        settingsDirty = false
        settings = prefs.load()
        telex = settings.telex
        vni = settings.vni
        SpellChecker.vni = vni
        VietnameseTelexEngine.modernToneStyle = settings.modernTone
        feedback.hapticEnabled = settings.haptic
        feedback.soundEnabled = settings.sound
        feedback.hapticStrength = settings.hapticStrength
        feedback.soundVolume = settings.soundVolume / 100f
        feedback.soundWhenSilent = settings.soundWhenSilent
        feedback.warmUp()
        GlassStyle.clarity = 0.90f
        val r = root ?: return
        r.applySettings(ThemePresets.resolve(this, settings), settings)
        r.setTelexState(telex)
        r.setSearchState(searchBuffer.toString() + composing, searchActive)
        renderKeyboard()
        applyWindowBlur()
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        directMode = false
        resetComposing()
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // ô mật khẩu: vkdiag/vktouch chỉ đếm số, không ghi phím; mỗi ô mới đặt lại → sang ô thường ghi lại bình thường
        TouchDiag.sensitive = isDiagSensitive(info)
        if (settingsDirty) reloadSettings()
        SpellChecker.vni = vni
        resetComposing()
        selStart = info.initialSelStart.coerceAtLeast(0)
        selEnd = info.initialSelEnd.coerceAtLeast(0)
        lastSpaceTime = 0L
        prevWord = null
        ctxPrev = null; prevAuto = null
        mainHandler.post { deliverPendingVoice() }

        mode = when (info.inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER,
            InputType.TYPE_CLASS_PHONE,
            InputType.TYPE_CLASS_DATETIME -> KeyboardMode.SYMBOLS
            else -> KeyboardMode.ALPHA
        }
        shiftState = ShiftState.OFF
        manualShift = false
        root?.keyboardView?.enterAction = enterActionFor(info)
        renderKeyboard()
        updateAutoCaps()
        updateSuggestions()
    }

    private fun userDictFile() = java.io.File(filesDir, "user_dict.txt")

    /** Lưu thói quen gõ xuống máy (luồng nền) nếu có thay đổi. */
    private fun saveUserDict() {
        if (!UserDict.dirty) return
        Thread({ UserDict.saveFile(userDictFile()) }, "vietkey-learn").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    /** Được học ở ô hiện tại? (tắt trong ô mật khẩu, ô email / web / không gợi ý, tab ẩn danh, thanh tìm kiếm, hoặc khi người dùng tắt) */
    private fun canLearn(): Boolean {
        if (!settings.learnHabits || searchActive || isPasswordField() || isNoCorrectField() || asksNoSuggestions()) return false
        val opts = currentInputEditorInfo?.imeOptions ?: 0
        return opts and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0
    }

    /** Từ chốt gần nhất (để học cặp từ & gợi ý từ tiếp theo); null sau dấu kết câu / Enter. */
    private var prevWord: String? = null

    override fun onFinishInputView(finishingInput: Boolean) {
        diag.stepActive("bàn phím ẩn (onFinishInputView)")
        if (searchActive) closeSearch()
        stopListening("bàn phím ẩn")
        // bàn phím ẩn → nhả hẳn dịch vụ nhận giọng nói (không giữ kết nối tới Google chạy ngầm)
        recognizer?.let { r -> mainHandler.postDelayed({ if (!isInputViewShown && recognizer === r) { r.destroy(); recognizer = null } }, 1500) }
        pauseWord()
        saveUserDict()
        root?.keyboardView?.cancelAllTouches()
        TouchDiag.sensitive = false // bàn phím xem trước trong app (khi IME ẩn) không phải ô mật khẩu
        InputStats.save(statsPrefs)
        TouchDiag.save(diagPrefs)
        super.onFinishInputView(finishingInput)
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int,
        newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        selStart = newSelStart
        selEnd = newSelEnd
        if (ownEdit) { lateReport = intArrayOf(newSelStart, newSelEnd, candidatesStart, candidatesEnd); return }
        cursorReported(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
    }

    /** Bàn phím đang tự chèn / xoá chữ cho phím vừa bấm. */
    private var ownEdit = false
    private var lateReport: IntArray? = null

    /**
     * Ô nhập nằm trong chính ứng dụng này ("Gõ thử tại đây…") báo vị trí con trỏ NGAY GIỮA lúc bàn phím đang chèn chữ (ứng dụng khác thì báo sau).
     * Xử lý ngay lúc đó sẽ tưởng người dùng dời con trỏ và bỏ từ đang gõ → bấm cách không còn gì để tự sửa.
     * Vì vậy chèn xong mới xét, và chỉ xét báo cáo cuối cùng.
     */
    private inline fun editing(block: () -> Unit) {
        if (ownEdit) { block(); return }
        ownEdit = true
        try { block() } finally {
            ownEdit = false
            lateReport?.let { r -> lateReport = null; cursorReported(r[0], r[1], r[2], r[3]) }
        }
    }

    private fun cursorReported(newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        if (searchActive) return
        // App không báo vùng soạn (-1) dù chữ vẫn nằm ngay trước con trỏ (Messenger, Claude…):
        // chuyển sang "sửa trực tiếp" thay vì chốt chữ giữa chừng (gây "Cùngx", "Rêst")
        if (composing.isNotEmpty() && candidatesStart == -1 && candidatesEnd == -1 && newSelStart == newSelEnd) {
            val expect = if (directMode) shown else composing.toString()
            val before = currentInputConnection?.getTextBeforeCursor(expect.length, 0)?.toString()
            if (expect.isNotEmpty() && before == expect) {
                if (!directMode) {
                    // Báo cáo -1 có thể là báo cáo CŨ (của lần Space trước, tới trễ) hoặc app giấu vùng soạn: vùng soạn có thể vẫn còn.
                    // Phải kết thúc nó trước, vì deleteSurroundingText bỏ qua vùng soạn và sẽ xoá nhầm chữ đứng trước từ đang gõ.
                    currentInputConnection?.finishComposingText()
                    directMode = true
                    shown = expect
                    // báo cáo của chính từ này (hoặc của Space ngay trước) chỉ lệch con trỏ thật tối đa bằng độ dài từ; lệch hơn → chưa biết
                    directEnd = cursorNow().takeIf { it - newSelStart in 0..expect.length } ?: -1
                } else if (directSel >= 0 && directSel - newSelStart > jumpSize(expect)) {
                    // con trỏ LÙI xa hơn cả từ đang gõ: người dùng đã chạm sang chỗ khác có chữ giống hệt (báo cáo trễ chỉ tiến lên)
                    directJumped = true
                }
                directSel = newSelStart
                return
            }
        }
        // Người dùng di chuyển con trỏ ra khỏi từ đang soạn → chốt từ
        if (composing.isNotEmpty() && (newSelStart != candidatesEnd || newSelEnd != candidatesEnd)) {
            resetComposing()
            currentInputConnection?.finishComposingText()
            updateSuggestions()
        }
        if (composing.isEmpty()) updateAutoCaps()
    }

    /**
     * Phần trong suốt phía trên bàn phím (chỗ cho bong bóng preview) không được tính là
     * vùng bàn phím: ứng dụng bên dưới vẫn nhìn thấy và chạm được.
     */
    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val r = root ?: return
        if (!isInputViewShown) return
        r.fillInsets(outInsets)
    }

    // ================================================================ rendering

    private fun renderKeyboard() {
        val kv = root?.keyboardView ?: return
        val label = settings.spaceLabel
        val ios = settings.iosBottomRow
        kv.keyboard = when (mode) {
            KeyboardMode.ALPHA -> KeyboardLayouts.alpha(settings.numberRow, label, ios)
            KeyboardMode.SYMBOLS -> KeyboardLayouts.symbols(label, ios)
            KeyboardMode.SYMBOLS2 -> KeyboardLayouts.symbols2(label, ios)
            KeyboardMode.EMOJI -> KeyboardLayouts.emoji(emojiPage)
        }
        kv.shiftState = if (mode == KeyboardMode.ALPHA) shiftState else ShiftState.OFF
    }

    private fun setMode(newMode: KeyboardMode) {
        mode = newMode
        if (newMode != KeyboardMode.ALPHA) shiftState = ShiftState.OFF
        renderKeyboard()
        if (newMode == KeyboardMode.ALPHA) updateAutoCaps()
    }

    private fun setShift(state: ShiftState) {
        shiftState = state
        root?.keyboardView?.shiftState = if (mode == KeyboardMode.ALPHA) state else ShiftState.OFF
    }

    private fun enterActionFor(info: EditorInfo): EnterAction {
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return EnterAction.DEFAULT
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> EnterAction(R.drawable.ic_search)
            EditorInfo.IME_ACTION_SEND -> EnterAction(R.drawable.ic_send)
            EditorInfo.IME_ACTION_GO -> EnterAction(R.drawable.ic_arrow_forward)
            EditorInfo.IME_ACTION_NEXT -> EnterAction(0, "Tiếp")
            EditorInfo.IME_ACTION_DONE -> EnterAction(R.drawable.ic_done)
            else -> EnterAction.DEFAULT
        }
    }

    // ================================================================ KeyboardView.Listener

    override fun onKeyDown(key: Key) = feedback.onKeyDown(key)

    /** Vùng chạm thông minh: "n" + chạm giữa h/b → "nh" có nghĩa, "nb" không → chọn h. */
    override fun chooseKey(primary: Key, alt: Key): Key {
        val chosen = chooseKeyInner(primary, alt)
        pendingAlt = chosen to (if (chosen === primary) alt else primary)
        return chosen
    }

    /** Phím vừa chọn khi chạm sát ranh giới + phím bên cạnh (để sửa lại cả từ khi chốt, vd "kình" → "mình"). */
    private var pendingAlt: Pair<Key, Key>? = null
    /** Các vị trí trong [rawKeys] đã chạm sát ranh giới: (vị trí, chữ của phím bên cạnh). */
    private val ambiguous = ArrayList<Pair<Int, Char>>(4)

    private fun chooseKeyInner(primary: Key, alt: Key): Key {
        if (searchActive || composing.isEmpty() || isPasswordField() || isNoCorrectField() || !settings.autoCorrect) return primary
        val word = telexWord()
        if (!Lexicon.isPrefix(word)) return primary // từ đang gõ đã lạ sẵn → không đoán
        fun next(k: Key): String {
            val c = k.label.firstOrNull() ?: return word
            return if (telex) compose(word, c) else word + c
        }
        return if (!Lexicon.isPrefix(next(primary)) && Lexicon.isPrefix(next(alt))) alt else primary
    }

    override fun onKey(key: Key) = editing { pressKey(key) }

    private fun pressKey(key: Key) {
        if (key.type != KeyType.SHIFT) manualShift = false
        when (key.type) {
            KeyType.CHAR -> {
                val pa = pendingAlt
                pendingAlt = null
                val before = rawKeys.length
                handleChar(key.output)
                // phím chữ vừa gõ là chạm sát ranh giới → ghi nhớ phím bên cạnh
                if (pa != null && pa.first === key && rawKeys.length == before + 1) {
                    pa.second.label.firstOrNull()?.let { ambiguous += before to it }
                }
            }
            KeyType.SPACE -> handleSpace()
            KeyType.DELETE -> handleDelete()
            KeyType.ENTER -> handleEnter()
            KeyType.SHIFT -> handleShift()
            KeyType.MODE -> when (key.code) {
                KeyCodes.MODE_SYMBOLS -> { commitComposing(); setMode(KeyboardMode.SYMBOLS) }
                KeyCodes.MODE_SYMBOLS2 -> setMode(KeyboardMode.SYMBOLS2)
                KeyCodes.MODE_ALPHA -> setMode(KeyboardMode.ALPHA)
            }
            KeyType.EMOJI_NAV -> {
                val total = KeyboardLayouts.EMOJI_PAGES.size
                emojiPage = if (key.code == KeyCodes.EMOJI_NEXT) (emojiPage + 1) % total
                else (emojiPage - 1 + total) % total
                renderKeyboard()
            }
            KeyType.EMOJI -> onEmojiClicked()
            KeyType.SPACER -> Unit
        }
    }

    override fun onLongPressText(text: String) = editing { handleChar(text) }

    override fun onSpaceLongPress() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    // ================================================================ key handling

    private val ic: InputConnection? get() = currentInputConnection?.let { timed(it) }

    /** Bọc kết nối nhập liệu để ĐO thời gian các lệnh đọc chữ (phải chờ app trả lời) – mọi lệnh khác chuyển thẳng. */
    private var timedFor: InputConnection? = null
    private var timedConn: InputConnection? = null
    private fun timed(c: InputConnection): InputConnection {
        if (c !== timedFor) { timedFor = c; timedConn = TimedConnection(c) }
        return timedConn!!
    }
    private class TimedConnection(target: InputConnection) : android.view.inputmethod.InputConnectionWrapper(target, false) {
        private inline fun <T> t(block: () -> T): T {
            val s = System.nanoTime()
            try { return block() } finally { InputStats.addIpc(System.nanoTime() - s) }
        }
        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? = t { super.getTextBeforeCursor(n, flags) }
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? = t { super.getTextAfterCursor(n, flags) }
        override fun getSelectedText(flags: Int): CharSequence? = t { super.getSelectedText(flags) }
        override fun getCursorCapsMode(reqModes: Int): Int = t { super.getCursorCapsMode(reqModes) }
        override fun getExtractedText(request: android.view.inputmethod.ExtractedTextRequest?, flags: Int):
            android.view.inputmethod.ExtractedText? = t { super.getExtractedText(request, flags) }
    }

    private fun handleChar(text: String) {
        if (searchActive) { searchChar(text); return }
        val conn = ic ?: return
        val isSingleLetter = mode == KeyboardMode.ALPHA && text.length == 1 && text[0].isLetter()
        if (vni && telex && mode == KeyboardMode.ALPHA && text.length == 1 && text[0] in '0'..'9' && !isPasswordField() && !isAddressField() &&
            vniDigit(conn, text[0])) {
            updateSuggestions()
            return
        }
        if (isSingleLetter) {
            val ch = if (shiftState != ShiftState.OFF) text[0].uppercaseChar() else text[0]
            if (telex && !isPasswordField() && !isAddressField()) {
                if (composing.isEmpty()) {
                    tail = lettersAfterCursor(conn)
                    if (tail.isNotEmpty()) {
                        val head = lettersBeforeCursor(conn)
                        ownStart = head.isEmpty()
                        if (!vni && editInsideWord(conn, head, ch)) { afterLetter(); return }
                    }
                    reattachWordBeforeCursor(conn)
                } else if (tail.isNotEmpty() && !vni && editInsideWord(conn, composing.toString(), ch)) { afterLetter(); return }
                rawKeys.append(ch)
                declinedShortcut = null
                // lệnh kiểm thử (vkstat / vkreset): hiện nguyên phím, Telex không ghép dấu ("vkrết")
                val newWord = if (StatsCommand.keepLiteral(rawKeys)) rawKeys.toString()
                    else compose(telexWord(), ch)
                val old = telexWord()
                toneStep = if (ch.lowercaseChar() in "sfrxj" && newWord != old && newWord.length == old.length) old to newWord
                    else toneStep?.takeIf { newWord.startsWith(it.second) }
                lastAutocorrect = null
                composing.setLength(0)
                composing.append(newWord)
                // "IPhone" gõ xong là đổi ngay thành "iPhone" (gửi tin mà không bấm Space vẫn đúng)
                if (!isNoCorrectField() && shiftState != ShiftState.CAPS && rawKeys.any { it.isLowerCase() } && lowerFirst(rawKeys.toString()) != null) {
                    composing.setCharAt(0, composing[0].lowercaseChar())
                    rawKeys.setCharAt(0, rawKeys[0].lowercaseChar())
                }
                if (vni) { rawKeys.setLength(0); rawKeys.append(composing) } // VNI: chữ cái không làm biến dạng từ
                // "Oppo" gõ đủ chữ là hiện ngay "Oppo" (không phải "Ôpp"), không chờ Space
                literal = null
                if (staysAsTyped(composing.toString(), rawKeys.toString())) {
                    literal = rawKeys.toString() to composing.toString()
                    composing.setLength(0)
                    composing.append(rawKeys)
                }
                steps += composing.toString() to rawKeys.toString()
                showComposing(conn, composing)
            } else {
                conn.commitText(ch.toString(), 1)
            }
            if (shiftState == ShiftState.SHIFT) setShift(ShiftState.OFF)
        } else {
            if (text.length == 1) resumeWord(conn)
            val hadWord = composing.isNotEmpty()
            commitComposing(correct = true)
            // tự sửa do dấu câu: Xoá ngay sau đó trả lại chữ gốc, giống như sau dấu cách
            val punctFix = lastAutocorrect?.takeIf { hadWord && text.length == 1 && text[0] in ".,?!;:" }
            lastAutocorrect = null
            if (text.any { it in ".?!;:\n" }) { prevWord = null; ctxPrev = null; prevAuto = null }
            // Dấu câu thông minh: "chữ ." → "chữ." (bỏ dấu cách thừa trước dấu câu)
            if (settings.smartPunct && text.length == 1 && text[0] in SMART_PUNCT && !isPasswordField()) {
                val b = conn.getTextBeforeCursor(2, 0)
                if (b != null && b.length == 2 && b[1] == ' ' && (b[0].isLetterOrDigit() || b[0] in "\"')")) {
                    conn.beginBatchEdit()
                    conn.deleteSurroundingText(1, 0)
                    conn.commitText(text, 1)
                    conn.endBatchEdit()
                    lastSpaceTime = 0L
                    updateSuggestions()
                    return
                }
            }
            // Ô số / điện thoại (OTP, PIN): chữ số 0–9 gửi bằng phím thật; còn lại commitText như cũ
            NumericKeys.deliver(currentInputEditorInfo?.inputType ?: 0, text,
                sendKey = { sendKeyChar(it) }, commit = { conn.commitText(it, 1) })
            punctFix?.let { it.suffix = text; lastAutocorrect = it }
        }
        updateSuggestions()
    }

    private fun afterLetter() {
        if (shiftState == ShiftState.SHIFT) setShift(ShiftState.OFF)
        updateSuggestions()
    }

    /** Chốt từ vì bàn phím bị ẩn, và nhớ phím đã gõ phòng khi người dùng gõ tiếp đúng từ đó. */
    private fun pauseWord() {
        val word = composing.toString()
        val p = if (isPasswordField() || tail.isNotEmpty() || (word.isEmpty() && ctxPrev == null)) null
            else Paused(steps.toList(), literal, toneStep, ctxPrev, prevWord, currentInputEditorInfo?.packageName)
        val times = UserDict.count(word)
        p?.prevForm = UserDict.formOf(word)
        commitComposing()
        if (word.isNotEmpty() && UserDict.count(word) > times) p?.learned = word
        paused = p
    }

    /** [word] ngay trước con trỏ đúng là từ đang gõ dở lúc ẩn bàn phím → lấy lại phím gốc của nó vào [rawKeys], [steps]. */
    private fun restoreKeys(p: Paused, word: String): Boolean {
        val at = p.steps.indexOfLast { it.first == word }
        if (at < 0) return false
        steps += p.steps.take(at + 1)
        rawKeys.append(p.steps[at].second)
        literal = p.literal?.takeIf { it.first == word }
        toneStep = p.toneStep?.takeIf { it.second == word }
        p.learned?.let { UserDict.unlearn(it, p.prevWord, prevForm = p.prevForm) }
        return true
    }

    /** Phím đầu tiên sau khi bàn phím hiện lại là dấu cách / dấu câu / Enter / Xoá: từ gõ dở trở lại trạng thái đang soạn để xử lý như thường. */
    private fun resumeWord(conn: android.view.inputmethod.InputConnection) {
        val p = paused ?: return
        if (p.steps.isEmpty() || composing.isNotEmpty()) return
        val word = p.steps.last().first
        if (p.app != currentInputEditorInfo?.packageName || (selStart != selEnd && selStart >= 0)) { paused = null; return }
        if (lettersBeforeCursor(conn) != word || lettersAfterCursor(conn).isNotEmpty()) { paused = null; return }
        reattachWordBeforeCursor(conn)
        if (composing.isNotEmpty()) showComposing(conn, composing)
    }

    private fun lettersBeforeCursor(conn: android.view.inputmethod.InputConnection): String =
        conn.getTextBeforeCursor(16, 0)?.toString().orEmpty().takeLastWhile { it.isLetter() }

    private fun lettersAfterCursor(conn: android.view.inputmethod.InputConnection): String {
        if (selStart != selEnd && selStart >= 0) return ""
        return conn.getTextAfterCursor(8, 0)?.toString().orEmpty().takeWhile { it.isLetter() }
    }

    /**
     * Phím dấu gõ ở GIỮA từ: đặt dấu theo cả từ, không chỉ phần trước con trỏ ("ho|ang" + f → "hoàng", không phải "hòang").
     * [head]: phần trước con trỏ, phần sau là [tail]. Trả về false nếu đây là phím chữ thường, để gõ chèn như bình thường.
     */
    private fun editInsideWord(conn: android.view.inputmethod.InputConnection, head: String, key: Char): Boolean {
        val k = key.lowercaseChar()
        val digit = key.isDigit()
        if (!digit && k !in "sfrxjzwaeod") return false
        if (head.isEmpty() || head.length + tail.length > 10) return false
        val hasVowel = head.any { VietnameseTelexEngine.isVowel(it) }
        if (k == 'd') { if (head.lowercase() != "d") return false } else if (k != '9' && !hasVowel) return false
        val full = head + tail
        val res = compose(full, key)
        val marked = res.length == full.length && res != full
        // chữ phía sau là một từ khác đứng sát con trỏ ("đinh|nhé" + f → "đình|nhé") → chỉ xét chữ trước con trỏ, gõ như bình thường
        if (separateTail(marked && VietnameseTelexEngine.isValidSyllable(res))) return false
        val cancelled = res.length == full.length + 1 && res.dropLast(1) != full && k !in "aeod"
        // chữ cái chỉ để chèn ("ca|d" + r → "card"); số thì để nơi gọi gõ thẳng ra
        if (!marked && !cancelled && (digit || k == 'd')) return false
        if (conn.getTextBeforeCursor(head.length, 0)?.toString() != head) return false
        val word = if (marked) res else if (cancelled) res.dropLast(1) else full
        conn.beginBatchEdit()
        conn.finishComposingText()
        conn.deleteSurroundingText(head.length, tail.length)
        conn.commitText(word.take(head.length) + (if (marked) "" else key.toString()), 1)
        conn.commitText(word.drop(head.length), 0) // 0: con trỏ đứng TRƯỚC phần vừa chèn
        conn.endBatchEdit()
        lastAutocorrect = null
        resetComposing()
        return true
    }

    /** [tail] là từ khác, không phải phần cuối của từ đang gõ. [joins]: ghép cả hai phần rồi bỏ dấu vẫn thành một âm tiết ("h|oang" → "hoàng"). */
    private fun separateTail(joins: Boolean): Boolean {
        val ownWord = Lexicon.isReal(tail.lowercase())
        return if (ownStart) ownWord || !joins else ownWord && !joins
    }

    /** Chữ số khi gõ VNI. false = số này không phải dấu ("covid" + 1, "nhà " + 5) → gõ ra chữ số như thường. */
    private fun vniDigit(conn: android.view.inputmethod.InputConnection, digit: Char): Boolean {
        if (composing.isEmpty()) {
            if (selStart != selEnd && selStart >= 0) return false
            val head = lettersBeforeCursor(conn)
            if (head.isEmpty() || head.length > 7) return false
            tail = lettersAfterCursor(conn)
            if (tail.isNotEmpty()) {
                ownStart = false
                if (editInsideWord(conn, head, digit)) return true
                if (!separateTail(false)) { tail = ""; return false }
            }
            if (compose(head, digit) == head + digit) return false
            conn.deleteSurroundingText(head.length, 0)
            composing.append(head)
        } else if (tail.isNotEmpty()) {
            if (editInsideWord(conn, composing.toString(), digit)) return true
            if (!separateTail(false)) return false
        }
        val old = composing.toString()
        val res = compose(old, digit)
        if (res == old + digit) return false
        lastAutocorrect = null
        declinedShortcut = null
        composing.setLength(0)
        composing.append(res.trimEnd(digit))
        rawKeys.setLength(0)
        rawKeys.append(composing)
        showComposing(conn, composing)
        if (res.endsWith(digit)) { // gõ lặp số: bỏ dấu, trả lại chữ số
            commitComposing()
            conn.commitText(digit.toString(), 1)
            return true
        }
        toneStep = if (digit in '1'..'5' && res.length == old.length) old to res else toneStep?.takeIf { res.startsWith(it.second) }
        steps += composing.toString() to rawKeys.toString()
        return true
    }

    /**
     * Người dùng có thể đã xoá chữ trước hoặc dời con trỏ sang chỗ khác → chữ đứng trước phải là chữ THẬT trong ô ([before] = chữ trước con trỏ),
     * không phải chữ gõ gần nhất. Không thì học nhầm cặp từ không đứng liền nhau.
     */
    private fun syncPrevWord(before: String) {
        val remembered = ctxPrev ?: return
        val text = before.dropLastWhile { it.isLetter() }.trimEnd(' ').trimEnd(',')
        val word = text.takeLastWhile { !it.isWhitespace() }
        if (word.isNotEmpty() && (word.endsWith(remembered) || remembered.endsWith(word))) return
        prevAuto = null
        if (word.isEmpty() || !word.last().isLetterOrDigit()) { ctxPrev = null; prevWord = null; return }
        ctxPrev = word
        prevWord = word.takeIf { w -> w.all { it.isLetter() } && w.length < before.length }
    }

    /**
     * Một số app (Messenger…) tự "chốt" chữ đang gõ giữa chừng → gõ tiếp dấu ra "Cùngx" thay vì "Cũng".
     * Nếu ngay trước con trỏ là một chữ (chưa có dấu cách) → kéo chữ đó về lại để gõ/sửa tiếp, như iPhone.
     */
    private fun reattachWordBeforeCursor(conn: android.view.inputmethod.InputConnection) {
        if (selStart != selEnd && selStart >= 0) return
        val before = conn.getTextBeforeCursor(24, 0)?.toString() ?: return
        val resumed = paused?.takeIf { it.app == currentInputEditorInfo?.packageName }
        paused = null
        if (resumed != null && ctxPrev == null) { ctxPrev = resumed.ctxPrev; prevWord = resumed.prevWord } // dòng dưới so lại với chữ thật trong ô
        syncPrevWord(before)
        val word = before.takeLastWhile { it.isLetter() }
        if (word.isEmpty() || word.length > 7) return
        // Kể cả khi mới có phụ âm: xoay màn / gập máy lúc vừa gõ "V" mà không kéo về thì "iệt" bị coi là một từ riêng → "Vbiệt".
        // Luôn kéo cả chữ về, kể cả khi phím vừa bấm là phụ âm thường: nếu không, app chốt
        // "thữ" giữa chừng → "c" mở từ mới → "j" không còn đặt dấu được → "thữcj".
        conn.deleteSurroundingText(word.length, 0)
        composing.append(word)
        if (resumed != null && restoreKeys(resumed, word)) return
        rawKeys.append(word)
        steps += word to word
    }

    private fun handleSpace() {
        if (searchActive) {
            commitComposing(correct = true)
            searchBuffer.append(' ')
            refreshSearch(); updateSuggestions()
            return
        }
        ic?.let { resumeWord(it) }
        if (statsCommand()) { updateSuggestions(); return }
        if (expandShortcut()) { updateSuggestions(); return }
        commitComposing(correct = true)
        val conn = ic ?: return
        val now = SystemClock.uptimeMillis()
        if (settings.doubleSpacePeriod && now - lastSpaceTime < DOUBLE_SPACE_MS && mode == KeyboardMode.ALPHA) {
            // Nhấn đúp Space: "chữ␣" → "chữ. "
            val before = conn.getTextBeforeCursor(2, 0)
            if (before != null && before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()) {
                conn.beginBatchEdit()
                conn.deleteSurroundingText(1, 0)
                conn.commitText(". ", 1)
                conn.endBatchEdit()
                lastSpaceTime = 0L
                updateSuggestions()
                return
            }
        }
        lastSpaceTime = now
        conn.commitText(" ", 1)
        updateSuggestions()
    }

    private val statsPrefs by lazy { getSharedPreferences("input_stats", MODE_PRIVATE) }
    private val diagPrefs by lazy { getSharedPreferences("touch_diag", MODE_PRIVATE) }

    /**
     * Kiểm thử trên máy thật: gõ "vkstat" + Space → dán bảng đo; "vkreset" + Space → đo lại từ đầu.
     * Chạy TRƯỚC tự sửa / gõ tắt / chèn dấu cách. Nhận được cả khi gõ EN hoặc app tự chốt chữ giữa chừng
     * (lệnh nằm sẵn trong ô). Lệnh đã nhận thì chữ lệnh bị xoá khỏi ô. vkreset chỉ xoá số liệu đo
     * (không đụng thói quen gõ, từ điển cá nhân, thói quen chạm). Tắt trong ô mật khẩu.
     */
    private fun statsCommand(): Boolean {
        if (isPasswordField() || searchActive) return false
        val conn = ic ?: return false
        val word = composing.toString()
        // chữ ngay trước con trỏ (gồm cả chữ đang soạn nếu app giữ vùng soạn). App không cho đọc (null) → chỉ dựa vào phím đã gõ
        val before = conn.getTextBeforeCursor(32, 0)?.toString()
        val tail = StatsCommand.committedTail(before, if (directMode) shown else word)
        val cmd = StatsCommand.match(rawKeys.toString(), word, tail) ?: return false
        // phần lệnh đã nằm sẵn trong ô mà không đọc được để xoá → không chạy (tránh để sót chữ lệnh)
        if (tail.isNotEmpty() && before == null) return false
        conn.beginBatchEdit()
        if (word.isNotEmpty()) {
            showComposing(conn, "")
            conn.finishComposingText()
        }
        resetComposing()
        if (tail.isNotEmpty()) conn.deleteSurroundingText(tail.length, 0)
        if (cmd == StatsCommand.RESET) { InputStats.reset(); TouchLog.reset(); TouchDiag.reset() }
        val text = when (cmd) {
            StatsCommand.STAT -> InputStats.report()
            StatsCommand.TOUCH -> TouchLog.report()
            StatsCommand.DIAG -> TouchDiag.report()
            else -> "[Vie-KeyBoard] Đã xoá số liệu đo, bắt đầu đo lại."
        }
        conn.commitText(text, 1)
        conn.endBatchEdit()
        lastAutocorrect = null
        lastSpaceTime = 0L
        InputStats.save(statsPrefs)
        TouchDiag.save(diagPrefs)
        return true
    }

    /**
     * Thay thế văn bản: nếu "từ" ngay trước con trỏ là một gõ tắt ("dc", "my3"...) thì thay bằng
     * cụm từ + dấu cách. Thử cả phím gốc (trước Telex) lẫn chữ đang hiện. Bấm Xóa ngay sau đó để hoàn tác.
     */
    private fun expandShortcut(): Boolean {
        val map = settings.shortcuts
        if (map.isEmpty() || isPasswordField() || isAddressField()) return false
        val conn = ic ?: return false
        val before = conn.getTextBeforeCursor(48, 0)?.toString() ?: return false
        // phần đã chốt của "từ" (trước đoạn đang soạn), vd. "my" trong "my3"
        val committedPart = before.dropLast(composing.length.coerceAtMost(before.length))
            .takeLastWhile { !it.isWhitespace() }
        val typed = committedPart + composing
        val raw = committedPart + rawKeys
        if (typed.isEmpty()) return false
        val declined = declinedShortcut
        declinedShortcut = null
        if (composing.isEmpty() && typed == declined) return false
        // "Washington DC": viết hoa cả chữ giữa câu thường là tên viết tắt, không phải gõ tắt "dc"
        val before1 = ctxPrev
        if (SpellChecker.isAllCaps(typed) && typed !in map && before1 != null && !SpellChecker.isAllCaps(before1)) return false
        val key = if (TextShortcuts.expand(map, raw) != null) raw else typed
        val expansion = TextShortcuts.expand(map, key) ?: return false
        conn.beginBatchEdit()
        if (composing.isNotEmpty()) {
            showComposing(conn, "")
            conn.finishComposingText()
            resetComposing()
        }
        if (committedPart.isNotEmpty()) conn.deleteSurroundingText(committedPart.length, 0)
        conn.commitText("$expansion ", 1)
        conn.endBatchEdit()
        lastAutocorrect = AutoFix(typed, expansion).apply { isShortcut = true }
        lastSpaceTime = 0L
        return true
    }

    /** Vuốt trên Space: di chuyển con trỏ theo từng ký tự (không làm vỡ emoji). */
    override fun onCursorMove(steps: Int) = editing { moveCursor(steps) }

    private fun moveCursor(steps: Int) {
        val conn = ic ?: return
        commitComposing()
        lastSpaceTime = 0L
        val count = kotlin.math.abs(steps)
        val newPos: Int
        if (steps < 0) {
            val before = conn.getTextBeforeCursor(count * 2, 0) ?: return
            var i = before.length
            var moved = 0
            while (moved < count && i > 0) {
                i -= if (i >= 2 && Character.isSurrogatePair(before[i - 2], before[i - 1])) 2 else 1
                moved++
            }
            val offset = before.length - i
            if (offset == 0) return
            newPos = selStart.coerceAtMost(selEnd) - offset
        } else {
            val after = conn.getTextAfterCursor(count * 2, 0) ?: return
            var i = 0
            var moved = 0
            while (moved < count && i < after.length) {
                i += if (i + 1 < after.length && Character.isSurrogatePair(after[i], after[i + 1])) 2 else 1
                moved++
            }
            if (i == 0) return
            newPos = selStart.coerceAtLeast(selEnd) + i
        }
        val pos = newPos.coerceAtLeast(0)
        conn.setSelection(pos, pos)
        // Cập nhật ngay, không chờ onUpdateSelection (bất đồng bộ) khi vuốt nhanh
        selStart = pos
        selEnd = pos
    }

    /** Lần Xóa vừa rồi chạm ranh giới từ (xóa hết chữ đang gõ / xóa dấu cách). */
    private var deleteHitBoundary = false
    override fun consumeRepeatPause(): Boolean = deleteHitBoundary.also { deleteHitBoundary = false }

    private fun handleDelete() {
        InputStats.delete(SystemClock.uptimeMillis())
        ambiguous.clear()
        deleteHitBoundary = false
        if (searchActive) {
            if (composing.isNotEmpty()) {
                composing.setLength(composing.length - 1)
                rawKeys.setLength(0); rawKeys.append(composing)
            } else if (searchBuffer.isNotEmpty()) {
                searchBuffer.setLength(searchBuffer.length - 1)
            }
            refreshSearch(); updateSuggestions()
            return
        }
        val conn = ic ?: return
        // Bấm Xóa ngay sau khi tự sửa → trả lại từ gốc
        lastAutocorrect?.let { fix ->
            lastAutocorrect = null
            val original = fix.undoTo
            val expect = fix.corrected + fix.suffix
            val before = conn.getTextBeforeCursor(expect.length, 0)?.toString()
            // chỉ khi hoàn tác THẬT SỰ thực hiện được (chữ đã sửa + dấu cách còn ngay trước con trỏ) mới ghi nhận
            if (before == expect) {
                InputStats.undo()
                conn.beginBatchEdit()
                conn.deleteSurroundingText(expect.length, 0)
                conn.commitText(original, 1)
                conn.endBatchEdit()
                if (canLearn()) {
                    UserDict.reject(original)
                    // chữ bị sửa không phải chữ người dùng muốn → gỡ phần đã học lúc chốt (số lần gõ, cặp từ)
                    if (fix.learned) UserDict.unlearn(fix.corrected, fix.prevWordBefore, prevForm = fix.prevForm)
                }
                // ngữ cảnh như thể người dùng đã chốt chữ gốc (không còn chữ đã sửa, không tự trả lại chữ trước)
                if (ctxPrev == fix.corrected || fix.suffix != " ") ctxPrev = original
                if (fix.isShortcut) declinedShortcut = original
                if (fix.learned) prevWord = original
                prevAuto = null
                updateSuggestions()
                return
            }
        }
        resumeWord(conn)
        if (composing.isNotEmpty()) {
            val step = toneStep?.takeIf { composing.toString() == it.second }
            if (step != null && (step.first.last() != step.second.last() || !VietnameseTelexEngine.hasVietnameseVowels(step.second))) {
                // chữ cuối đang mang đúng dấu vừa gõ → bỏ DẤU trước ("khồ" → "khô"), Xoá lần nữa mới bỏ chữ;
                // tên nước ngoài bị ghép dấu ("Toyot" + s → "Toýot") → bỏ đúng phím vừa gõ
                composing.setLength(0)
                composing.append(step.first)
                toneStep = null
            } else {
                composing.setLength(composing.length - 1)
                // step khác null ở đây = phím dấu gõ SAU chữ vừa cắt (k-h-o-o-n-f: "khồn" → "khồ") → cắt cặp đã nhớ theo cho khớp
                if (step != null) toneStep = if (composing.isEmpty()) null else step.first.dropLast(1) to step.second.dropLast(1)
            }
            // về đúng một bước đã gõ → lấy lại phím gốc của bước đó; không thì coi từ hiện tại là phím gốc
            val at = steps.indexOfLast { it.first == composing.toString() }
            val back = if (at >= 0) steps[at].second else composing.toString()
            while (steps.size > at + 1) steps.removeAt(steps.size - 1)
            rawKeys.setLength(0)
            rawKeys.append(back)
            if (composing.isEmpty()) {
                showComposing(conn, "")
                conn.finishComposingText()
                shown = ""
                deleteHitBoundary = true
            } else {
                showComposing(conn, composing)
            }
            updateSuggestions()
            return
        }
        // Dùng vị trí con trỏ đã theo dõi thay vì hỏi ứng dụng (mỗi lần hỏi là 1 IPC đồng bộ),
        // quan trọng khi giữ phím Xóa (20 lần/giây).
        when {
            selStart >= 0 && selEnd >= 0 && selStart != selEnd -> {
                conn.commitText("", 1)
                val p = minOf(selStart, selEnd)
                selStart = p; selEnd = p
            }
            selStart <= 0 ->
                // Không rõ vị trí (terminal, WebView...) hoặc ở đầu ô: gửi phím vật lý
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            else -> {
                // ký tự sắp xóa là dấu cách/xuống dòng → vừa sang chữ trước: dừng 1 nhịp
                val prev = conn.getTextBeforeCursor(2, 0)
                if (prev != null && prev.length == 2 && prev[1].isLetterOrDigit() && !prev[0].isLetterOrDigit()) deleteHitBoundary = true
                // Xóa theo code point để không làm vỡ emoji (cặp surrogate)
                conn.deleteSurroundingTextInCodePoints(1, 0)
            }
        }
        updateSuggestions()
    }

    private fun handleEnter() {
        if (searchActive) {
            commitComposing(correct = true)
            runSearch()
            return
        }
        ic?.let { resumeWord(it) }
        commitComposing(correct = true)
        prevWord = null
        ctxPrev = null; prevAuto = null
        // sendKeyChar('\n') tự thực hiện hành động của ô nhập (Tìm, Gửi...) nếu có,
        // nếu không thì gửi phím Enter (xuống dòng).
        sendKeyChar('\n')
        updateSuggestions()
    }

    /** Người dùng vừa tự bấm ⇧ (bật hoặc tắt): giữ tới khi gõ phím tiếp theo, báo cáo con trỏ tới trễ không được đổi lại. */
    private var manualShift = false

    private fun handleShift() {
        val now = SystemClock.uptimeMillis()
        val next = when (shiftState) {
            ShiftState.OFF -> ShiftState.SHIFT
            ShiftState.SHIFT ->
                if (settings.capsLock && now - lastShiftTapTime < DOUBLE_TAP_MS) ShiftState.CAPS else ShiftState.OFF
            ShiftState.CAPS -> ShiftState.OFF
        }
        lastShiftTapTime = now
        manualShift = true
        setShift(next)
    }

    /** App không giữ được vùng soạn → xoá chữ đang hiện rồi ghi chữ mới (thay cho setComposingText). */
    private var directMode = false
    private var shown = ""
    /** Vị trí cuối [shown] trong ô (hỏi lúc bắt đầu từ rồi tự cộng trừ); -1 = không biết. Chỉ dùng khi bấm gợi ý. */
    private var directEnd = -1
    /** Vị trí con trỏ ứng dụng báo gần nhất trong từ này (-1 = chưa có), và đã thấy con trỏ nhảy đi xa chưa. */
    private var directSel = -1
    private var directJumped = false

    /** Con trỏ lệch từ mức này trở lên là đã dời; lệch ít hơn có thể chỉ do ứng dụng trả lời chậm vài phím. */
    private fun jumpSize(word: String) = maxOf(word.length, 3)

    /** Hỏi ứng dụng vị trí con trỏ lúc này. -1 = đang bôi đen / ứng dụng không cho biết. */
    private fun cursorNow(): Int {
        val conn = ic ?: return -1
        if (Build.VERSION.SDK_INT >= 31) {
            val t = conn.getSurroundingText(1, 0, 0)
            if (t != null && t.offset >= 0) return if (t.selectionStart == t.selectionEnd) t.offset + t.selectionStart else -1
        }
        val t = conn.getExtractedText(ExtractedTextRequest(), 0) ?: return -1
        return if (t.selectionStart >= 0 && t.selectionStart == t.selectionEnd) t.startOffset + t.selectionStart else -1
    }

    /**
     * Sửa trực tiếp: chữ trước con trỏ có đúng là từ ĐANG GÕ không (không phải chữ giống hệt ở chỗ khác mà con trỏ vừa dời tới).
     * Chỉ coi là đã dời khi có bằng chứng; ứng dụng im lặng hoặc trả lời chậm vài phím thì vẫn là từ đang gõ.
     */
    private fun atTypedWord(conn: android.view.inputmethod.InputConnection): Boolean {
        if (shown.isEmpty() || selStart >= 0 && selEnd >= 0 && selStart != selEnd) return false
        if (conn.getTextBeforeCursor(shown.length, 0)?.toString() != shown) return false
        val now = cursorNow()
        if (now >= 0 && directEnd >= 0) {
            val d = kotlin.math.abs(now - directEnd)
            return d == 0 || d < jumpSize(shown)
        }
        if (directJumped) return false
        // báo cáo tới trễ thì con trỏ thật chỉ có thể ở PHÍA SAU vị trí đã báo; lùi hẳn về trước = đã dời mà chưa kịp báo
        return now < 0 || directSel < 0 || now >= directSel - jumpSize(shown)
    }

    private fun showComposing(conn: android.view.inputmethod.InputConnection, text: CharSequence) {
        if (!directMode) {
            conn.setComposingText(text, 1)
            shown = text.toString()
            return
        }
        // chỉ lấy mốc lúc BẮT ĐẦU từ: giữa từ thì con trỏ có thể đã sang chữ giống hệt ở chỗ khác
        if (shown.isEmpty()) directEnd = cursorNow()
        conn.beginBatchEdit()
        if (shown.isNotEmpty() && conn.getTextBeforeCursor(shown.length, 0)?.toString() == shown) {
            conn.deleteSurroundingText(shown.length, 0)
            if (directEnd >= 0) directEnd -= shown.length
        }
        if (text.isNotEmpty()) conn.commitText(text, 1)
        if (directEnd >= 0) directEnd += text.length
        conn.endBatchEdit()
        shown = text.toString()
    }

    private fun resetComposing() {
        shown = ""
        directEnd = -1; directSel = -1; directJumped = false
        composing.setLength(0)
        rawKeys.setLength(0)
        toneStep = null
        literal = null
        steps.clear()
        tail = ""
        ownStart = false
        ambiguous.clear()
    }

    /**
     * Chốt từ đang soạn. [correct] = true khi chốt bằng Space / dấu câu / Enter:
     * áp dụng tự sửa lỗi chính tả & khôi phục từ tiếng Anh.
     */
    private fun commitComposing(correct: Boolean = false) {
        if (composing.isEmpty()) return
        if (searchActive) {
            val word = composing.toString()
            val fixed = if (correct) SpellChecker.correct(word, rawKeys.toString(), settings.autoCorrect, settings.restoreEnglish) else null
            searchBuffer.append(fixed ?: word)
            resetComposing()
            refreshSearch()
            return
        }
        val conn = ic
        var finalWord = composing.toString()
        var applied: AutoFix? = null // lần tự sửa của chính lần chốt này
        // mới là phần đầu của một từ: không sửa, không học. Chèn từ mới sát trước một từ có sẵn rồi bấm cách / dấu câu thì đã là từ trọn vẹn.
        val partial = tail.isNotEmpty() && !(correct && separateTail(false))
        if (correct && !partial && conn != null && !isPasswordField()) {
            val word = composing.toString()
            val raw = rawKeys.toString()
            val loose = SpellChecker.isLooseHat(word, raw)
            val plain = isNoCorrectField() // ô không gợi ý: không tự sửa, chỉ trả lại phím đã gõ
            val asTyped = isLiteral() // đang hiện đúng phím đã gõ ("Oppo") → giữ nguyên
            val caseFix = if (plain) null else lowerFirst(raw)
            // từ người dùng hay gõ / đã hoàn tác → giữ nguyên, không tự sửa. "ôpp" ghi từ lần hoàn tác cũ thì không giữ.
            val rawKnown = loose && settings.learnHabits && UserDict.isKnown(raw)
            // "í" đã học từ "anh í" không được chặn "this is"; "mis", "Aus" học nhầm từ bản cũ không được chặn "miss", "Asus"
            val keep = !loose && settings.learnHabits && UserDict.isKnown(word) &&
                !SpellChecker.overridesLearned(word, raw, ctxPrev)
            if (!keep && !plain && !asTyped) InputStats.precompute(SpellChecker.isPrecomputed(word, rawKeys.toString(), settings.autoCorrect, settings.restoreEnglish, ctxPrev))
            val spell = if (asTyped) null else if (plain) raw.takeIf { loose }
                else caseFix ?: brandForm(raw) ?: if (rawKnown) raw else if (keep) null else SpellChecker.correct(
                word, raw, settings.autoCorrect, settings.restoreEnglish, ctxPrev
            )
            // từ có thật nhưng hiếm, và chỉ cần đổi 1 phím chạm sát ranh giới là ra từ rất phổ biến → đổi
            val touchFix = if (asTyped || plain || keep || spell != null || !settings.autoCorrect || WordPairs.has(ctxPrev, word)) null
                else touchCorrection(word)
            val fixed = spell ?: touchFix
            if (fixed != null && fixed != word) {
                showComposing(conn, fixed)
                // Trả lại đúng các phím đã gõ (tên riêng Ôpp → Oppo, tiếng Anh) KHÔNG phải tự sửa: Xoá ngay sau đó
                // chỉ xoá như thường, không "hoàn tác" về chữ Telex ghép ("Ôpp"), không ghi là đã từ chối.
                if (fixed == raw || fixed == caseFix) {
                    lastAutocorrect = null
                } else {
                    InputStats.autocorrect()
                    applied = AutoFix(word, fixed, if (loose) raw else word)
                    lastAutocorrect = applied
                }
                finalWord = fixed
            }
        }
        conn?.finishComposingText()
        resetComposing()
        val fixNow = applied
        val autoNow = fixNow?.let { it.original to it.corrected }
        if (correct && conn != null && settings.autoCorrect) revertPrevIfPaired(conn, finalWord)
        prevAuto = autoNow
        ctxPrev = finalWord
        // chốt vì ẩn bàn phím, đổi bảng phím…: có thể mới gõ dở ("nghiê") → chỉ học nếu là một từ đã biết
        if (canLearn() && !partial && (correct || isWholeWord(finalWord))) {
            fixNow?.prevWordBefore = prevWord
            fixNow?.prevForm = UserDict.formOf(finalWord)
            UserDict.learn(finalWord, prevWord)
            fixNow?.learned = true
            prevWord = finalWord
        }
    }

    private fun isWholeWord(w: String) = !Lexicon.loaded || Lexicon.isReal(w) || Lexicon.englishRank(w) >= 0 ||
        SpellChecker.isKnownName(w, w, null) || UserDict.count(w) > 0

    /**
     * Chữ trước bị tự sửa, nhưng chữ vừa gõ cho thấy chữ gốc mới đúng: "kình" → (tự sửa) "mình",
     * gõ tiếp "địch" → "kình địch" là cặp quen thuộc còn "mình địch" thì không → trả lại "kình".
     */
    private fun revertPrevIfPaired(conn: android.view.inputmethod.InputConnection, word: String) {
        val (orig, fixed) = prevAuto ?: return
        if (ctxPrev != fixed) return
        if (!WordPairs.has(orig, word) || WordPairs.has(fixed, word)) return
        val expect = "$fixed $word"
        if (conn.getTextBeforeCursor(expect.length, 0)?.toString() != expect) return
        conn.beginBatchEdit()
        conn.deleteSurroundingText(expect.length, 0)
        conn.commitText("$orig $word", 1)
        conn.endBatchEdit()
        if (canLearn() && prevWord == fixed) prevWord = orig
    }

    /** "IPhone" (Shift tự bật) → "iPhone", kể cả tên người dùng tự học; null = không phải loại tên này. */
    private fun lowerFirst(raw: String): String? =
        SpellChecker.lowerFirstForm(raw, if (settings.learnHabits) UserDict.formOf(raw) else null)

    /** "tiktok" → "TikTok", "Iphone" → "iPhone"; null nếu tắt tự sửa hoặc người dùng đã hoàn tác chữ này 2 lần. */
    private fun brandForm(raw: String): String? =
        if (!settings.autoCorrect) null
        else SpellChecker.brandForm(raw)?.takeUnless { settings.learnHabits && UserDict.isRejected(raw) }

    /** [composing] đang hiện đúng phím đã gõ thay cho chữ Telex ghép mũ từ xa. */
    private fun isLiteral() = literal?.first == composing.toString()

    /** Chữ để Telex tính tiếp: bình thường là chữ đang hiện. */
    private fun telexWord(): String = literal?.takeIf { it.first == composing.toString() }?.second ?: composing.toString()

    /** Bấm Space lúc này có trả lại đúng phím đã gõ không ([word] = "Ôpp", [raw] = "Oppo"). Dùng cùng cách tính với [commitComposing]. */
    private fun staysAsTyped(word: String, raw: String): Boolean {
        if (!SpellChecker.isLooseHat(word, raw)) return false
        if (isNoCorrectField() || settings.learnHabits && UserDict.isKnown(raw)) return true
        return SpellChecker.correct(word, raw, settings.autoCorrect, settings.restoreEnglish, ctxPrev) == raw
    }

    /** "kình" (chạm sát m/k) → "mình": từ mới phổ biến hơn ≥ 30 lần thì mới đổi. */
    private fun touchCorrection(word: String): String? {
        // chỉ xét từ có thật (từ sai / viết tắt / teencode đã có bộ sửa lỗi thường lo)
        if (vni || ambiguous.isEmpty() || !Lexicon.loaded || !Lexicon.isReal(word)) return null
        val raw = rawKeys.toString()
        val base = Lexicon.count(word)
        var best: String? = null
        var bestCount = maxOf(200, base * 30)
        for ((idx, alt) in ambiguous) {
            if (idx >= raw.length) continue
            val orig = raw[idx]
            val sb = StringBuilder(raw)
            sb.setCharAt(idx, if (orig.isUpperCase()) alt.uppercaseChar() else alt.lowercaseChar())
            val cand = if (telex) sb.fold("") { w, c -> VietnameseTelexEngine.process(w, c) } else sb.toString()
            if (cand == word) continue
            val n = Lexicon.count(cand)
            if (n >= bestCount) { best = cand; bestCount = n }
        }
        return best
    }

    private fun isPasswordField(): Boolean {
        val type = currentInputEditorInfo?.inputType ?: return false
        val variation = type and InputType.TYPE_MASK_VARIATION
        return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
    }

    /**
     * Ô địa chỉ email / địa chỉ web: chỉ gõ đúng phím bấm – không Telex, không gợi ý, không gõ tắt, không tự sửa, không học.
     * Ô chữ thường của trang web (WEB_EDIT_TEXT: bình luận, chat) KHÔNG thuộc loại này.
     */
    private fun isAddressField(): Boolean {
        val type = currentInputEditorInfo?.inputType ?: return false
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        val variation = type and InputType.TYPE_MASK_VARIATION
        return variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_URI
    }

    /** Ứng dụng yêu cầu "không gợi ý" ở ô này. */
    private fun asksNoSuggestions(): Boolean {
        val type = currentInputEditorInfo?.inputType ?: return false
        return type and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT && type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0
    }

    /**
     * Ô không được tự sửa: email, địa chỉ web, hoặc ứng dụng yêu cầu không gợi ý (tên đăng nhập, mã, dòng lệnh).
     * Khung chat như Gemini cũng gắn cờ "không gợi ý", nhưng đồng thời xin viết hoa đầu câu, tức là ô để viết câu văn → vẫn tự sửa
     * (chỉ không học từ, xem [canLearn]).
     */
    private fun isNoCorrectField(): Boolean {
        if (isAddressField()) return true
        val type = currentInputEditorInfo?.inputType ?: return false
        return asksNoSuggestions() && type and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES == 0
    }

    /**
     * Chỉ dùng cho chẩn đoán (không ảnh hưởng cách nhập): ô mật khẩu chữ như [isPasswordField], cộng thêm
     * ô mật khẩu dạng số (TYPE_CLASS_NUMBER + TYPE_NUMBER_VARIATION_PASSWORD) mà [isPasswordField] không nhận.
     */
    private fun isDiagSensitive(info: EditorInfo): Boolean {
        if (isPasswordField()) return true
        val type = info.inputType
        return (type and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER &&
            (type and InputType.TYPE_MASK_VARIATION) == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    /** Tự viết hoa đầu câu nếu ô nhập yêu cầu (TYPE_TEXT_FLAG_CAP_SENTENCES...). */
    private fun updateAutoCaps() {
        if (mode != KeyboardMode.ALPHA || shiftState == ShiftState.CAPS || composing.isNotEmpty() || manualShift) return
        // tắt tự viết hoa: không tự bật ⇧ (⇧ người dùng tự bấm vẫn giữ nguyên)
        if (!settings.autoCaps) return
        val info = currentInputEditorInfo ?: return
        // Ô nhập không yêu cầu viết hoa → khỏi gọi IPC getCursorCapsMode
        if (info.inputType and CAP_FLAGS == 0) {
            if (shiftState == ShiftState.SHIFT) setShift(ShiftState.OFF)
            return
        }
        val conn = ic ?: return
        val caps = conn.getCursorCapsMode(info.inputType) != 0
        setShift(if (caps) ShiftState.SHIFT else ShiftState.OFF)
    }

    /** Gợi ý & sửa lỗi tính trên luồng riêng → gõ phím không bao giờ bị khựng (từ dài cần dò ~vài chục nghìn biến thể). */
    private val suggestExec = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "vietkey-suggest").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }
    @Volatile private var suggestSeq = 0

    /** Không hiện gợi ý: đang tìm kiếm, người dùng tắt, hoặc ô email / web. */
    private fun suggestionsOff() = searchActive || !settings.suggestions || isAddressField()

    private fun updateSuggestions() {
        val seq = ++suggestSeq
        val r = root ?: return
        if (suggestionsOff()) {
            r.setSuggestions(emptyList())
            return
        }
        if (composing.isEmpty()) {
            // chưa gõ gì: gợi ý từ tiếp theo theo thói quen ("cảm" → "ơn")
            val next = if (canLearn()) UserDict.next(prevWord, 3) else emptyList()
            val cap = shiftState != ShiftState.OFF
            // đầu câu viết hoa chữ đầu, trừ tên giữ kiểu viết hoa riêng (iPhone, eBay không thành "IPhone", "EBay")
            r.setSuggestions(next.map { w -> if (cap && w.drop(1).none { it.isUpperCase() }) w.replaceFirstChar { it.uppercaseChar() } else w }, prediction = true)
            return
        }
        val job = suggestionJob()
        suggestExec.execute {
            if (seq != suggestSeq) return@execute // đã có phím mới → bỏ qua lượt cũ
            val (list, bold) = job { seq != suggestSeq } ?: return@execute
            mainHandler.post {
                if (seq == suggestSeq && root === r) r.setSuggestions(list, correction = bold)
            }
        }
    }

    /**
     * Chụp trạng thái lúc này, trả về phần tính 3 ô gợi ý cho từ đang gõ (chạy ở luồng nền): (3 ô, ô giữa là bản Space sẽ sửa → in đậm).
     * Tham số của phần tính: đã có phím mới chưa; có rồi thì dừng giữa chừng và trả về null.
     */
    private fun suggestionJob(): (() -> Boolean) -> Pair<List<String>, Boolean>? {
        val word = composing.toString()
        val raw = rawKeys.toString()
        val plain = isNoCorrectField() // không hiện bản tự sửa, không hiện từ đã học
        val learn = settings.learnHabits && !plain
        val autoCorrect = settings.autoCorrect && !plain
        val restoreEnglish = settings.restoreEnglish
        val prevCtx = ctxPrev
        val asTyped = isLiteral() // "Oppo": Space giữ nguyên → không hiện bản sửa in đậm
        val brand = if (plain || isPasswordField()) null else brandForm(raw)
        val precompute = !isPasswordField() && !plain && !asTyped && brand == null
        return job@{ stale ->
            // tính sẵn bản tự sửa cho lúc bấm Space (lấy từ bộ nhớ, không chạy trên luồng giao diện)
            if (precompute && !(learn && UserDict.isKnown(word))) SpellChecker.correct(word, raw, autoCorrect, restoreEnglish, prevCtx)
            if (stale()) return@job null
            val mine = learn && UserDict.isKnown(word)
            // đúng chữ sẽ ra khi bấm Space
            val fix = brand ?: if (precompute && !mine) SpellChecker.correct(word, raw, autoCorrect, restoreEnglish, prevCtx)?.takeIf { it != word } else null
            // 3 ô như iPhone: "chữ đang gõ" · gợi ý chính (bản sửa nếu có, in đậm) · gợi ý phụ
            // từ người dùng hay gõ được ưu tiên trước từ điển chung
            val learned = if (learn) UserDict.suggest(word, 2) else emptyList()
            val cands = (listOfNotNull(fix) + learned + Dictionary.suggest(word, 4)).distinct().filter { it != word }
            listOf(word, cands.getOrElse(0) { "" }, cands.getOrElse(1) { "" }) to (fix != null)
        }
    }

    // ================================================================ ToolbarListener

    override fun onSettingsClicked() {
        commitComposing()
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(intent)
        requestHideSelf(0)
    }

    override fun onEmojiClicked() {
        commitComposing()
        setMode(if (mode == KeyboardMode.EMOJI) KeyboardMode.ALPHA else KeyboardMode.EMOJI)
        updateSuggestions()
    }

    override fun onTelexClicked() {
        commitComposing()
        telex = !telex
        prefs.setTelex(telex)
        root?.setTelexState(telex)
        root?.keyboardView?.flashLanguage(if (telex) "VI" else "EN")
        notice(getString(if (vni) (if (telex) R.string.vni_on else R.string.vni_off) else if (telex) R.string.telex_on else R.string.telex_off))
        updateSuggestions()
    }

    override fun onSuggestionClicked(text: String) = editing { pickSuggestion(text) }

    private fun pickSuggestion(text: String) {
        if (searchActive) {
            searchBuffer.append(text).append(' ')
            resetComposing()
            refreshSearch(); updateSuggestions()
            return
        }
        val conn = ic ?: return
        val word = composing.toString()
        // bấm ô "chữ đang gõ" cũng phải giữ kiểu iPhone, không ghi nhớ thành "IPhone"
        val out = if (text != word) text else lowerFirst(text) ?: text
        replaceTyped(conn, word, "$out ")
        resetComposing()
        manualShift = false
        lastAutocorrect = null
        if (canLearn()) { UserDict.learn(out, prevWord, weight = 2); prevWord = out }
        updateSuggestions()
    }

    /**
     * Thay từ đang gõ [word] bằng [text]. Bình thường commitText tự thay vùng soạn. Hai trường hợp ứng dụng KHÔNG thay mà chèn thêm
     * ("khôgn" + "không" → "khôgnkhông"): đang sửa trực tiếp (không có vùng soạn), hoặc ứng dụng đã tự chốt chữ mà báo cáo chưa kịp tới.
     */
    private fun replaceTyped(conn: android.view.inputmethod.InputConnection, word: String, text: String) {
        if (word.isEmpty()) { conn.commitText(text, 1); return }
        if (directMode) {
            conn.beginBatchEdit()
            if (atTypedWord(conn)) conn.deleteSurroundingText(shown.length, 0)
            conn.commitText(text, 1)
            conn.endBatchEdit()
            return
        }
        val want = word.length + 2 // đủ dài để không nhầm với cùng chữ đó đứng ngay phía trước
        val before = conn.getTextBeforeCursor(want + word.length, 0)?.toString()
        conn.commitText(text, 1)
        if (before == null || !before.endsWith(word)) return
        val head = before.dropLast(word.length)
        val after = conn.getTextBeforeCursor(head.length + word.length + text.length + 2, 0)?.toString() ?: return
        // đầu ô: phải khớp trọn vẹn; giữa câu: khớp phần cuối
        fun ends(t: String) = if (head.length < want) after == t else after.endsWith(t)
        if (ends(head + text)) return // đã thay đúng
        val extra = listOf("", " ").firstOrNull { ends(head + word + it + text) } ?: return
        conn.beginBatchEdit()
        conn.deleteSurroundingText(word.length + extra.length + text.length, 0)
        conn.commitText(text, 1)
        conn.endBatchEdit()
    }

    // ---- thanh tìm kiếm

    private fun refreshSearch() {
        root?.setSearchState(searchBuffer.toString() + composing, searchActive)
    }

    /** Gõ một ký tự vào thanh tìm kiếm (vẫn dùng Telex). */
    private fun searchChar(text: String) {
        val isSingleLetter = mode == KeyboardMode.ALPHA && text.length == 1 && text[0].isLetter()
        val mark = vni && telex && mode == KeyboardMode.ALPHA && composing.isNotEmpty() && text.length == 1 && text[0] in '0'..'9' &&
            compose(composing.toString(), text[0]).length == composing.length
        if (isSingleLetter || mark) {
            val ch = if (shiftState != ShiftState.OFF) text[0].uppercaseChar() else text[0]
            if (telex) {
                val newWord = compose(composing.toString(), ch)
                composing.setLength(0); composing.append(newWord)
                rawKeys.append(ch)
            } else {
                composing.append(ch)
            }
            if (shiftState == ShiftState.SHIFT) setShift(ShiftState.OFF)
        } else {
            commitComposing(correct = true)
            searchBuffer.append(text)
        }
        refreshSearch()
        updateSuggestions()
    }

    override fun onSearchActivate() {
        if (searchActive) return
        commitComposing()
        searchActive = true
        refreshSearch()
        updateSuggestions()
    }

    override fun onSearchClose() = closeSearch()

    private fun closeSearch() {
        searchActive = false
        searchBuffer.setLength(0)
        resetComposing()
        refreshSearch()
        updateSuggestions()
    }

    /** Mở kết quả tìm kiếm Google trong trình duyệt. */
    private fun runSearch() {
        val q = searchBuffer.toString().trim()
        if (q.isEmpty()) return
        val url = "https://www.google.com/search?q=" + URLEncoder.encode(q, "UTF-8")
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Toast.makeText(this, "Không mở được trình duyệt", Toast.LENGTH_SHORT).show() }
        closeSearch()
        requestHideSelf(0)
    }

    // ---- nhấn giữ ☺: mở cài đặt (thay cho nút ⚙ cũ)

    override fun onEmojiLongPress() = onSettingsClicked()

    // ---- làm nhòe nội dung phía sau bàn phím (Android 12+, máy hỗ trợ) → kính thật

    /**
     * Không làm nhòe phía sau bàn phím: FLAG_BLUR_BEHIND của Android làm nhòe & tối TOÀN BỘ
     * màn hình phía sau cửa sổ bàn phím (cả nội dung app phía trên) → tắt hẳn, chỉ dọn cờ cũ.
     */
    private fun applyWindowBlur() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        window?.window?.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
    }

    // ---- quả địa cầu: nhấn giữ để chọn bàn phím khác

    override fun onGlobeLongPress() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    // ---- micro: gõ bằng giọng nói (dịch vụ nhận giọng nói của Android, thường là Google)

    override fun onMicClicked() {
        if (listening) { stopListening("người dùng bấm micro để dừng"); return }
        // phiên chẩn đoán mới (có mã riêng); nhật ký các phiên trước chưa gửi được vẫn giữ nguyên
        val sid = diag.start()
        diag.step(sid, "bấm micro (Android ${android.os.Build.VERSION.SDK_INT}, ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, ngôn ngữ ${if (telex) "vi-VN" else "en-US"})")
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            diag.step(sid, "mic: chưa có quyền RECORD_AUDIO → mở app để xin quyền")
            // Bàn phím không tự hỏi quyền được → mở app để cấp quyền micro
            try {
                startActivity(Intent(this, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_REQUEST_MIC, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                diag.step(sid, "mic: đã gọi mở màn hình xin quyền")
            } catch (e: Exception) {
                diag.step(sid, "mic: không mở được màn hình xin quyền: ${e.javaClass.simpleName}")
                notice("Chưa có quyền micro – mở app Vie-KeyBoard để cấp quyền")
                endVoice(this, sid, "không mở được màn hình xin quyền")
                return
            }
            // đã chuyển sang luồng xin quyền → phiên kết thúc ở trạng thái HUỶ (không phải thất bại, không treo);
            // cấp quyền xong người dùng bấm micro lại → phiên mới
            diag.cancel(sid, "chuyển sang màn hình xin quyền micro")
            requestHideSelf(0)
            return
        }
        diag.step(sid, "quyền micro: đã có")
        commitComposing()
        // Mỗi lần nói: phiên mới (phiên cũ có thể kẹt ở trạng thái "bận" → lỗi ở lần bấm sau)
        recognizer?.destroy()
        recognizer = null
        val rec = createRecognizer(sid)
        if (rec == null) {
            diag.step(sid, "mic: không tạo được SpeechRecognizer → hộp thoại dự phòng")
            openVoiceDialog("không tạo được bộ nhận giọng nói", sid); return
        }
        recognizer = rec
        diag.step(sid, "tạo SpeechRecognizer: OK")
        var noConnLogged = false
        rec.setRecognitionListener(object : RecognitionListener {
            /**
             * Callback của recognizer KHÁC recognizer hiện tại (phiên cũ đến muộn) → chỉ ghi vào phiên của nó,
             * không đụng recognizer / listening / micro / ô nhập của phiên mới. [rec] đã bị huỷ lúc bị thay.
             */
            private fun stale(cb: String): Boolean {
                if (recGuard.isCurrent(rec)) return false
                diag.step(sid, "$cb đến muộn: recognizer của phiên này đã được thay – bỏ qua")
                return true
            }

            override fun onReadyForSpeech(params: Bundle?) { diag.step(sid, "onReadyForSpeech") }
            override fun onBeginningOfSpeech() { diag.step(sid, "onBeginningOfSpeech") }
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() { diag.step(sid, "onEndOfSpeech") }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onPartialResults(partialResults: Bundle?) {
                if (stale("onPartialResults")) return
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                if (searchActive) root?.setSearchState(searchBuffer.toString() + text, true)
                else {
                    val c = ic
                    if (c == null && !noConnLogged) { noConnLogged = true; diag.step(sid, "onPartialResults: không còn InputConnection") }
                    c?.setComposingText(text, 1)
                }
            }

            override fun onResults(results: Bundle?) {
                if (stale("onResults")) return
                // huỷ ĐÚNG recognizer của phiên này; chỉ xoá biến dùng chung nếu nó vẫn trỏ tới [rec]
                mainHandler.post { recGuard.release(rec) }
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                // chỉ ghi có/không có chữ – KHÔNG ghi nội dung người dùng nói
                diag.step(sid, "onResults: có chữ=${!text.isNullOrBlank()}")
                if (!searchActive && ic == null) diag.step(sid, "onResults: không còn InputConnection – chữ không chèn được")
                if (!text.isNullOrBlank()) {
                    if (searchActive) { searchBuffer.append(text).append(' '); refreshSearch(); confirmVoiceSuccess(this@VietKeyIME, sid) }
                    else {
                        val inserted = ic?.commitText("$text ", 1) == true
                        if (inserted) confirmVoiceSuccess(this@VietKeyIME, sid)
                        else {
                            diag.step(sid, "onResults: chèn chữ không thành công (không có InputConnection hoặc commitText = false)")
                            endVoice(this@VietKeyIME, sid, "nhận được chữ nhưng không chèn được")
                        }
                    }
                } else {
                    ic?.finishComposingText()
                    if (diag.isStopped(sid)) diag.cancel(sid, "người dùng đã dừng, không có chữ")
                    else endVoice(this@VietKeyIME, sid, "nhận dạng xong nhưng không có chữ")
                }
                listening = false
                root?.setMicListening(false)
            }

            override fun onError(error: Int) {
                diag.step(sid, "onError: mã $error ${voiceErrorName(error)}")
                if (stale("onError")) return
                ic?.finishComposingText()
                listening = false
                root?.setMicListening(false)
                recGuard.release(rec)
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                        // đã dừng nghe → chỉ huỷ phiên, không báo "không nghe rõ"
                        if (diag.isStopped(sid)) diag.cancel(sid, "người dùng đã dừng (lỗi $error ${voiceErrorName(error)})")
                        else {
                            notice("Không nghe rõ, hãy thử lại")
                            endVoice(this@VietKeyIME, sid, "lỗi $error ${voiceErrorName(error)}")
                        }
                    }
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        notice("Chưa cấp quyền micro cho Vie-KeyBoard")
                        if (diag.isStopped(sid)) diag.cancel(sid, "người dùng đã dừng (lỗi $error ${voiceErrorName(error)})")
                        else endVoice(this@VietKeyIME, sid, "lỗi $error ${voiceErrorName(error)}")
                    }
                    // dịch vụ của máy không chạy được (không hỗ trợ tiếng Việt, bận, mất kết nối…)
                    // → mở hộp thoại nói của Google; ĐÃ dừng nghe (bấm micro / bàn phím ẩn) → không mở, huỷ phiên
                    else -> if (diag.isStopped(sid))
                        diag.cancel(sid, "người dùng đã dừng (lỗi $error ${voiceErrorName(error)}) – không mở hộp thoại dự phòng")
                    else openVoiceDialog("lỗi $error ${voiceErrorName(error)}", sid)
                }
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (telex) "vi-VN" else "en-US")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, if (telex) "vi-VN" else "en-US")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        val started = runCatching { rec.startListening(intent) }
        started.exceptionOrNull()?.let { e ->
            diag.step(sid, "startListening lỗi: ${e.javaClass.simpleName}: ${e.message}")
            // giải phóng ĐÚNG recognizer vừa tạo cho phiên này (không đụng recognizer của phiên khác)
            recGuard.release(rec)
            openVoiceDialog("startListening lỗi (${e.javaClass.simpleName})", sid); return
        }
        diag.step(sid, "startListening: đã gọi (ngôn ngữ ${if (telex) "vi-VN" else "en-US"})")
        listening = true
        listeningSid = sid
        root?.setMicListening(true)
    }

    /** Thông báo trên hàng gợi ý của bàn phím (luôn thấy được, kể cả khi máy ẩn Toast). */
    private fun notice(text: String) {
        val r = root
        if (r != null && isInputViewShown) r.showNotice(text) else Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    /** Huỷ đúng recognizer của từng phiên; chỉ xoá [recognizer] khi nó vẫn trỏ tới đối tượng đó. */
    private val recGuard by lazy {
        RecognizerGuard<SpeechRecognizer>(current = { recognizer }, clear = { recognizer = null }, destroy = { it.destroy() },
            onDestroyError = { Log.w(VOICE_TAG, "huỷ SpeechRecognizer lỗi: ${it.javaClass.simpleName}") })
    }

    /**
     * Ưu tiên dịch vụ nhận giọng nói của Google (nhận tiếng Việt tốt, Gboard cũng dùng);
     * máy không có thì dùng dịch vụ mặc định; không có dịch vụ nào → null.
     */
    private fun createRecognizer(sid: Int): SpeechRecognizer? {
        val query = runCatching {
            packageManager.queryIntentServices(Intent(android.speech.RecognitionService.SERVICE_INTERFACE), 0)
        }
        query.exceptionOrNull()?.let { diag.step(sid, "tìm RecognitionService lỗi: ${it.javaClass.simpleName}") }
        val services = query.getOrNull().orEmpty()
        if (services.isEmpty()) diag.step(sid, "không tìm thấy RecognitionService nào")
        else diag.step(sid, "RecognitionService: " + services.joinToString { it.serviceInfo.packageName + "/" + it.serviceInfo.name })
        val google = services.firstOrNull { it.serviceInfo.packageName == "com.google.android.googlequicksearchbox" }
            ?: services.firstOrNull { it.serviceInfo.packageName.startsWith("com.google.android") }
        val created = runCatching {
            if (google != null) SpeechRecognizer.createSpeechRecognizer(this,
                android.content.ComponentName(google.serviceInfo.packageName, google.serviceInfo.name))
            else if (SpeechRecognizer.isRecognitionAvailable(this)) SpeechRecognizer.createSpeechRecognizer(this)
            else null
        }
        val used = google?.serviceInfo?.let { it.packageName + "/" + it.name } ?: "mặc định của máy"
        created.exceptionOrNull()?.let { diag.step(sid, "createSpeechRecognizer($used) lỗi: ${it.javaClass.simpleName}: ${it.message}") }
        if (created.isSuccess) {
            if (created.getOrNull() == null) diag.step(sid, "isRecognitionAvailable = false, không có dịch vụ để dùng")
            else diag.step(sid, "dùng dịch vụ: $used")
        }
        return created.getOrNull()
    }

    /** Dự phòng: hộp thoại "Hãy nói…" của Google; chữ được chèn khi ô nhập nhận lại bàn phím. */
    private fun openVoiceDialog(reason: String, sid: Int) {
        listening = false
        root?.setMicListening(false)
        voicePending.setReason(sid, reason)
        diag.step(sid, "hộp thoại dự phòng: lý do = $reason")
        // máy không có ứng dụng nhận giọng nói → không mở hộp thoại: giữ bàn phím và ô nhập, báo trên hàng gợi ý, huỷ phiên
        val handler = runCatching {
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(packageManager)
        }
        handler.exceptionOrNull()?.let { e ->
            Log.w(VOICE_TAG, "[#$sid] kiểm tra ACTION_RECOGNIZE_SPEECH lỗi: ${e.javaClass.simpleName} – vẫn mở hộp thoại dự phòng")
        }
        if (handler.isSuccess && handler.getOrNull() == null) {
            diag.step(sid, "hộp thoại dự phòng: không có ứng dụng xử lý ACTION_RECOGNIZE_SPEECH → không mở")
            // phiên cũ đến muộn: chỉ ghi nhật ký, không hiện chữ đè lên phiên mới
            if (sid == diag.currentId) notice("Máy chưa có dịch vụ nhận giọng nói")
            diag.cancel(sid, "máy không có dịch vụ nhận giọng nói")
            return
        }
        val r = runCatching {
            startActivity(Intent(this, VoiceInputActivity::class.java)
                .putExtra(VoiceInputActivity.EXTRA_LANG, if (telex) "vi-VN" else "en-US")
                .putExtra(VoiceInputActivity.EXTRA_SID, sid)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }
        r.exceptionOrNull()?.let { diag.step(sid, "hộp thoại dự phòng: mở lỗi ${it.javaClass.simpleName}") }
            ?: diag.step(sid, "hộp thoại dự phòng: đã gọi mở")
        if (r.isFailure) {
            notice("Cần ứng dụng Google để gõ bằng giọng nói ($reason)")
            endVoice(this, sid, "không mở được hộp thoại dự phòng")
            return
        }
        // startActivity có thể bị hệ thống chặn ngầm (không báo lỗi) → kiểm tra hộp thoại CỦA PHIÊN NÀY có mở thật không
        mainHandler.postDelayed({
            if (diag.isActive(sid) && !diag.dialogStarted(sid)) {
                diag.step(sid, "hộp thoại dự phòng: sau 2,5 giây vẫn chưa mở (có thể bị hệ thống chặn)")
                // phiên cũ đến muộn: chỉ ghi nhật ký, không hiện chữ đè lên phiên mới
                if (sid == diag.currentId) notice("Không mở được hộp thoại giọng nói ($reason)")
                endVoice(this, sid, "hộp thoại dự phòng không mở được")
            }
        }, 2500)
    }

    /** Chèn chữ từ hộp thoại nói (nếu có) khi ô nhập nhận lại bàn phím. */
    private fun deliverPendingVoice() {
        if (!listening) diag.stepActive("bàn phím hiện lại")
        // chữ / lỗi của hộp thoại được giữ THEO PHIÊN; chỉ phiên mới nhất được chèn chữ / hiện lỗi,
        // kết quả của phiên cũ đến muộn chỉ ghi vào nhật ký phiên đó
        val plan = voicePending.take(diag.currentId)
        for (old in plan.stale) {
            diag.step(old, "kết quả hộp thoại đến muộn (đã có phiên mới hơn) – bỏ")
            endVoice(this, old, "kết quả hộp thoại đến sau khi đã có phiên mới")
        }
        val errShown = plan.errorSid != 0
        if (errShown) {
            val why = plan.errorReason
            notice(if (why != null) "Giọng nói không chạy: $why" else "Cần ứng dụng Google để gõ bằng giọng nói")
        }
        val text = plan.text
        val textSid = plan.textSid
        if (text.isNullOrBlank()) { showVoiceTraceIfFailed(noticeShown = errShown); return }
        val inserted = ic?.commitText("$text ", 1) == true
        // chữ thuộc phiên đã mở hộp thoại (textSid) – không đụng tới phiên khác
        if (inserted) confirmVoiceSuccess(this, textSid)
        else {
            diag.step(textSid, "chữ từ hộp thoại: chèn không thành công (không có InputConnection hoặc commitText = false)")
            endVoice(this, textSid, "nhận được chữ nhưng không chèn được")
        }
    }

    /**
     * Bản chẩn đoán, khi bàn phím hiện lại: thử gửi lại MỌI nhật ký đang chờ (mỗi phiên một thông báo riêng);
     * vẫn chưa gửi được → báo "bật Thông báo" (một lần cho các phiên đó). Gửi được → một dòng ngắn cho phiên
     * thất bại gần nhất chưa báo. Nhật ký đầy đủ nằm ở thông báo hệ thống – không dùng Toast.
     */
    private fun showVoiceTraceIfFailed(noticeShown: Boolean) {
        if (listening || voicePending.hasAnyText()) return
        if (diag.hasPending()) {
            flushVoiceReports(this)
            if (diag.hasPending()) return
        }
        val key = diag.takeShortNotice() ?: return
        if (!noticeShown) notice("Giọng nói: $key – xem thông báo")
    }

    /** Có nhật ký chưa gửi được → báo ngắn trên bàn phím (một lần cho mỗi phiên chờ, chỉ khi bàn phím đang hiện). */
    private fun showVoiceBlockedNotice() {
        if (root == null || !isInputViewShown) return
        if (diag.takeBlockedNotice()) notice("Chưa gửi được nhật ký giọng nói – hãy bật Thông báo cho Vie-KeyBoard trong Cài đặt")
    }

    private fun stopListening(why: String) {
        if (!listening) return
        val sid = listeningSid
        // phiên được đánh dấu "đã dừng" → kết quả trống / "không nghe rõ" sau đó là HUỶ, không phải thất bại
        diag.markStopped(sid, why)
        // ngoại lệ của SpeechRecognizer không được chặn các bước cập nhật trạng thái phía dưới
        runCatching { recognizer?.stopListening() }
            .exceptionOrNull()?.let { diag.step(sid, "stopListening lỗi: ${it.javaClass.simpleName}") }
        listening = false
        root?.setMicListening(false)
        // dịch vụ không trả kết quả sau khi dừng → huỷ phiên (không để phiên treo mãi)
        mainHandler.postDelayed({ diag.cancelIfStopped(sid, "đã dừng nghe, dịch vụ không trả kết quả sau 5 giây") }, 5000)
    }

    // ---- thả nổi
    override fun onExitSpecialMode() {
        prefs.setLayoutMode(LayoutMode.NORMAL)
    }

    override fun onFloatMoved(xDp: Int, bottomDp: Int) {
        prefs.setFloatPosition(xDp, bottomDp)
    }

    companion object {
        /** Chữ / lỗi / lý do từ hộp thoại nói (VoiceInputActivity), giữ riêng theo mã phiên, chờ chèn vào ô nhập. */
        @JvmField val voicePending = VoicePending()
        const val VOICE_TAG = "VieKeyVoice"

        /** Nhật ký chẩn đoán giọng nói: mỗi lần bấm micro là một phiên có mã riêng (không chứa nội dung người dùng). */
        @JvmField val diag = VoiceDiag(clock = { android.os.SystemClock.elapsedRealtime() }, log = { Log.w(VOICE_TAG, it) },
            // mã phiên bắt đầu từ số theo giờ → không trùng mã thông báo đã gửi trước khi app khởi động lại
            firstId = VoiceDiag.seedId(System.currentTimeMillis()))

        private const val VOICE_DIAG_CHANNEL = "voice_diag"

        /**
         * Kết thúc phiên [sid] (thất bại) rồi gửi các nhật ký đang chờ. Phiên đã xong / đã kết thúc → bỏ qua.
         * Chưa gửi được → nhật ký được GIỮ trong hàng chờ; báo một lần trên bàn phím; bàn phím hiện lại sẽ gửi lại.
         */
        @JvmStatic fun endVoice(ctx: android.content.Context, sid: Int, why: String) {
            if (diag.end(sid, why)) flushVoiceReports(ctx)
        }

        /**
         * Chữ của phiên [sid] đã chèn được → phiên thành công. Kể cả khi phiên đã bị kết thúc trước đó (vd. bàn phím
         * hiện lại sau hạn 3 giây): rời hàng chờ; nếu thông báo thất bại đã gửi thì gỡ thông báo đó.
         */
        @JvmStatic fun confirmVoiceSuccess(ctx: android.content.Context, sid: Int) {
            if (diag.done(sid)) runCatching {
                ctx.applicationContext.getSystemService(android.app.NotificationManager::class.java)
                    ?.cancel(VoiceDiag.notificationId(sid))
                Log.w(VOICE_TAG, "[#$sid] đã gỡ thông báo thất bại (chữ đã chèn được sau đó)")
            }
        }

        /** Gửi lần lượt mọi nhật ký đang chờ (mỗi phiên một thông báo riêng). */
        @JvmStatic fun flushVoiceReports(ctx: android.content.Context) {
            val app = ctx.applicationContext
            val failed = diag.flush { postVoiceNotification(app, it) }
            if (failed > 0) (ctx as? VietKeyIME)?.showVoiceBlockedNotice()
        }

        /** Gửi thông báo nhật ký của một phiên. Trả về false nếu chưa gửi được (không có quyền, thông báo bị tắt, lỗi). */
        private fun postVoiceNotification(app: android.content.Context, s: VoiceDiag.Session): Boolean {
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                Log.w(VOICE_TAG, "[#${s.id}] không gửi được thông báo nhật ký: chưa cho phép Thông báo")
                return false
            }
            return runCatching {
                val nm = app.getSystemService(android.app.NotificationManager::class.java) ?: return false
                if (!nm.areNotificationsEnabled()) {
                    Log.w(VOICE_TAG, "[#${s.id}] không gửi được thông báo nhật ký: Thông báo của app đang tắt")
                    return false
                }
                nm.createNotificationChannel(android.app.NotificationChannel(
                    VOICE_DIAG_CHANNEL, "Chẩn đoán giọng nói", android.app.NotificationManager.IMPORTANCE_DEFAULT))
                if (nm.getNotificationChannel(VOICE_DIAG_CHANNEL)?.importance == android.app.NotificationManager.IMPORTANCE_NONE) {
                    Log.w(VOICE_TAG, "[#${s.id}] không gửi được thông báo nhật ký: kênh Chẩn đoán giọng nói đang tắt")
                    return false
                }
                val trace = s.text()
                // mỗi phiên một mã thông báo riêng (không lặp lại) → nhật ký phiên sau không đè phiên trước
                val nid = VoiceDiag.notificationId(s.id)
                val open = android.app.PendingIntent.getActivity(app, nid,
                    Intent(app, VoiceInputActivity::class.java)
                        .putExtra(VoiceInputActivity.EXTRA_SHOW_TRACE, trace)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
                val n = android.app.Notification.Builder(app, VOICE_DIAG_CHANNEL)
                    .setSmallIcon(R.drawable.ic_mic)
                    .setContentTitle("Chẩn đoán giọng nói #${s.id} – chạm để xem đầy đủ")
                    .setContentText(s.why ?: "")
                    .setStyle(android.app.Notification.BigTextStyle().bigText(trace))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build()
                nm.notify(nid, n)
                Log.w(VOICE_TAG, "[#${s.id}] đã gửi thông báo nhật ký")
                true
            }.getOrElse { Log.w(VOICE_TAG, "[#${s.id}] không gửi được thông báo nhật ký: ${it.javaClass.simpleName}"); false }
        }

        /** Sau khi hộp thoại của phiên [sid] đóng hẳn: chờ bàn phím chèn chữ; phiên vẫn chưa xong → kết thúc & gửi nhật ký. */
        @JvmStatic fun scheduleVoiceReport(ctx: android.content.Context, sid: Int) {
            val app = ctx.applicationContext
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                endVoice(app, sid, if (voicePending.hasText(sid))
                    "đã nhận chữ nhưng chưa chèn được (bàn phím chưa hiện lại)" else "hộp thoại đóng, không có chữ")
            }, 3000)
        }

        /** Tên mã lỗi SpeechRecognizer.ERROR_* (giá trị theo SDK Android). */
        @JvmStatic fun voiceErrorName(code: Int): String = when (code) {
            1 -> "NETWORK_TIMEOUT"; 2 -> "NETWORK"; 3 -> "AUDIO"; 4 -> "SERVER"; 5 -> "CLIENT"
            6 -> "SPEECH_TIMEOUT"; 7 -> "NO_MATCH"; 8 -> "RECOGNIZER_BUSY"; 9 -> "INSUFFICIENT_PERMISSIONS"
            10 -> "TOO_MANY_REQUESTS"; 11 -> "SERVER_DISCONNECTED"; 12 -> "LANGUAGE_NOT_SUPPORTED"
            13 -> "LANGUAGE_UNAVAILABLE"; 14 -> "CANNOT_CHECK_SUPPORT"; 15 -> "CANNOT_LISTEN_TO_DOWNLOAD_EVENTS"
            else -> "UNKNOWN"
        }
        private const val DOUBLE_TAP_MS = 350L
        private const val SMART_PUNCT = ".,?!:;"
        private const val DOUBLE_SPACE_MS = 400L
        private const val CAP_FLAGS = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
            InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }
}

// ==== VoiceDiag: BEGIN – thuần Kotlin (không dùng API Android) để kiểm thử được ngoài Android
/**
 * Nhật ký chẩn đoán giọng nói theo PHIÊN. Mỗi lần bấm micro → một phiên có mã riêng; mọi callback mang mã
 * phiên của mình nên callback đến muộn chỉ ghi vào đúng phiên cũ, không chạm phiên mới.
 * Phiên thất bại → vào hàng chờ gửi; chỉ rời hàng chờ khi gửi được. Phiên thành công → bỏ đi.
 * Chỉ ghi các bước/mã lỗi/tên dịch vụ – không ghi nội dung người dùng nói hay nội dung ô nhập.
 */
class VoiceDiag(private val clock: () -> Long, private val log: (String) -> Unit, firstId: Int = 1) {
    class Session(val id: Int, val t0: Long) {
        internal val lines = StringBuilder()
        var why: String? = null; internal set
        internal var ended = false
        internal var reported = false
        internal var dialogStarted = false
        internal var noticeShown = false
        internal var blockedNoticeShown = false
        /** Lý do người dùng / hệ thống đã dừng nghe (null = chưa dừng). */
        internal var stopped: String? = null
        fun text(): String = lines.toString().trimEnd()
    }

    private var nextId = firstId
    private val sessions = ArrayList<Session>()   // cũ → mới
    @Volatile var currentId = 0; private set

    private fun find(id: Int) = sessions.firstOrNull { it.id == id }
    private fun isPending(s: Session) = s.ended && !s.reported

    /** Bắt đầu phiên mới; KHÔNG đụng tới các phiên cũ (kể cả phiên đang chờ gửi). */
    @Synchronized fun start(): Int {
        val s = Session(nextId++, clock())
        sessions.add(s); currentId = s.id
        while (sessions.size > MAX_SESSIONS) {
            // bỏ phiên cũ nhất KHÔNG chờ gửi trước; chỉ khi toàn phiên chờ gửi mới bỏ phiên chờ gửi cũ nhất
            val victim = sessions.firstOrNull { !isPending(it) && it.id != currentId } ?: sessions.first()
            log("[#${victim.id}] bỏ nhật ký cũ (giữ tối đa $MAX_SESSIONS phiên)")
            sessions.remove(victim)
        }
        return s.id
    }

    /** Ghi một bước vào ĐÚNG phiên [id]. Phiên đã gửi / đã xong / không còn → chỉ ghi log hệ thống. */
    @Synchronized fun step(id: Int, msg: String) {
        val s = find(id)
        val t = if (s == null) -1L else clock() - s.t0
        log("[#$id +${t}ms] $msg")
        if (s != null && !s.reported && s.lines.length < MAX_CHARS) s.lines.append('+').append(t).append("ms ").append(msg).append('\n')
    }

    /** Bước không gắn với callback (ẩn/hiện bàn phím): chỉ ghi vào phiên mới nhất nếu phiên đó còn đang chạy. */
    @Synchronized fun stepActive(msg: String) { if (isActive(currentId)) step(currentId, msg) }

    /** Phiên còn đang chạy (chưa xong, chưa kết thúc). */
    @Synchronized fun isActive(id: Int): Boolean = find(id)?.let { !it.ended } ?: false

    /**
     * Phiên [id] đã chèn được chữ → thành công, bỏ nhật ký. Áp dụng cả khi phiên đã bị kết thúc (quá hạn chờ):
     * phiên rời hàng chờ, không còn bị gửi / báo là thất bại.
     * Trả về true nếu thông báo thất bại của phiên đã được gửi trước đó (người gọi gỡ thông báo đó).
     */
    @Synchronized fun done(id: Int): Boolean {
        val s = find(id) ?: return false
        if (s.ended) log("[#$id] chèn được chữ sau khi phiên đã kết thúc (${s.why}) → xác nhận thành công")
        sessions.remove(s)
        return s.reported
    }

    /** Kết thúc phiên [id] (thất bại) → vào hàng chờ gửi. Trả về true nếu đây là lần kết thúc đầu tiên. */
    @Synchronized fun end(id: Int, why: String): Boolean {
        val s = find(id) ?: return false
        if (s.ended) return false
        step(id, "kết thúc phiên: $why")
        s.ended = true; s.why = why
        log("[#$id] NHẬT KÝ ĐẦY ĐỦ:\n" + s.text())
        return true
    }

    /** Đánh dấu phiên [id] đã bị dừng chủ động (bấm micro lần nữa / bàn phím ẩn). */
    @Synchronized fun markStopped(id: Int, why: String) {
        val s = find(id) ?: return
        if (s.ended || s.stopped != null) return
        s.stopped = why
        step(id, "dừng nghe: $why")
    }
    @Synchronized fun isStopped(id: Int): Boolean = find(id)?.stopped != null
    /** Huỷ phiên [id] (người dùng dừng): không phải thất bại → không vào hàng chờ gửi, bỏ nhật ký. */
    @Synchronized fun cancel(id: Int, why: String): Boolean {
        val s = find(id) ?: return false
        if (s.ended) return false
        step(id, "huỷ phiên: $why")
        sessions.remove(s)
        return true
    }
    /** Phiên đã dừng mà vẫn chưa kết thúc (dịch vụ không trả kết quả) → huỷ. */
    @Synchronized fun cancelIfStopped(id: Int, why: String): Boolean =
        if (find(id)?.let { !it.ended && it.stopped != null } == true) cancel(id, why) else false

    @Synchronized fun markDialogStarted(id: Int) { find(id)?.dialogStarted = true }
    @Synchronized fun dialogStarted(id: Int): Boolean = find(id)?.dialogStarted ?: false

    @Synchronized fun hasPending(): Boolean = sessions.any { isPending(it) }
    @Synchronized fun pendingIds(): List<Int> = sessions.filter { isPending(it) }.map { it.id }
    @Synchronized fun textOf(id: Int): String? = find(id)?.text()

    /** Gửi lần lượt mọi phiên đang chờ ([post] trả true = đã gửi). Trả về số phiên chưa gửi được (vẫn giữ). */
    @Synchronized fun flush(post: (Session) -> Boolean): Int {
        var failed = 0
        for (s in sessions.filter { isPending(it) }) if (post(s)) s.reported = true else failed++
        return failed
    }

    /** true (một lần) nếu có phiên chờ gửi chưa được báo "bật Thông báo"; đánh dấu các phiên đó đã báo. */
    @Synchronized fun takeBlockedNotice(): Boolean {
        val p = sessions.filter { isPending(it) && !it.blockedNoticeShown }
        if (p.isEmpty()) return false
        p.forEach { it.blockedNoticeShown = true; it.noticeShown = true }
        return true
    }

    /**
     * Dòng ngắn cho phiên thất bại gần nhất đã gửi mà chưa báo trên bàn phím; null nếu không có.
     * Chỉ đánh dấu ĐÚNG phiên được chọn – các phiên khác giữ nguyên để lần sau báo riêng.
     */
    @Synchronized fun takeShortNotice(): String? {
        val s = sessions.lastOrNull { it.ended && it.reported && !it.noticeShown } ?: return null
        s.noticeShown = true
        return s.text().lineSequence().map { it.substringAfter(' ') }
            .lastOrNull { !it.startsWith("bàn phím ") && !it.startsWith("HT on") && !it.startsWith("kết thúc phiên") }
            ?: s.why
    }

    companion object {
        const val MAX_SESSIONS = 6
        const val MAX_CHARS = 1500
        /** Dải mã thông báo riêng của nhật ký giọng nói (xa mã thông báo cập nhật 6107). */
        const val NOTIF_BASE = 5_000_000
        /** Mỗi mã phiên → một mã thông báo riêng, không quay vòng (mã phiên luôn tăng). */
        fun notificationId(sessionId: Int): Int = NOTIF_BASE + sessionId
        /** Mã phiên đầu tiên theo giờ (giây, vòng 1 triệu) → phiên sau khi khởi động lại không trùng phiên trước. */
        fun seedId(nowMillis: Long): Int = ((nowMillis / 1000) % 1_000_000).toInt() + 1
    }
}

/**
 * Dữ liệu trả về từ hộp thoại nói (VoiceInputActivity), giữ RIÊNG theo mã phiên: phiên A đến muộn không ghi đè /
 * xoá dữ liệu phiên B. Khi bàn phím hiện lại chỉ phiên mới nhất được chèn chữ / hiện lỗi.
 * (Chữ chỉ nằm trong bộ nhớ để chèn – không ghi log.)
 */
class VoicePending {
    class Entry { var text: String? = null; var error = false; var reason: String? = null }
    /** Kết quả cho lần bàn phím hiện lại: chữ & lỗi của phiên mới nhất; các phiên cũ có kết quả muộn. */
    class Plan(val textSid: Int, val text: String?, val errorSid: Int, val errorReason: String?, val stale: List<Int>)

    private val map = LinkedHashMap<Int, Entry>()   // cũ → mới
    private fun entry(sid: Int): Entry {
        val e = map.getOrPut(sid) { Entry() }
        while (map.size > MAX) map.remove(map.keys.first())
        return e
    }

    @Synchronized fun setReason(sid: Int, reason: String) { entry(sid).reason = reason }
    @Synchronized fun addReason(sid: Int, extra: String) { val e = entry(sid); e.reason = (e.reason?.let { "$it; " } ?: "") + extra }
    @Synchronized fun setError(sid: Int) { entry(sid).error = true }
    @Synchronized fun setText(sid: Int, text: String) { entry(sid).text = text }
    @Synchronized fun hasText(sid: Int): Boolean = map[sid]?.text != null
    @Synchronized fun hasAnyText(): Boolean = map.values.any { it.text != null }
    @Synchronized fun reason(sid: Int): String? = map[sid]?.reason

    /** Lấy (và xoá) mọi mục có chữ hoặc lỗi. Chỉ phiên [currentId] được chèn / báo lỗi; phiên khác → [Plan.stale]. */
    @Synchronized fun take(currentId: Int): Plan {
        var textSid = 0; var text: String? = null; var errSid = 0; var errReason: String? = null
        val stale = ArrayList<Int>()
        for ((sid, e) in map.entries.filter { it.value.text != null || it.value.error }.map { it.key to it.value }) {
            map.remove(sid)
            if (sid != currentId) { stale.add(sid); continue }
            if (e.text != null) { textSid = sid; text = e.text }
            if (e.error) { errSid = sid; errReason = e.reason }
        }
        return Plan(textSid, text, errSid, errReason, stale)
    }

    companion object { const val MAX = 6 }
}

/**
 * Giữ đúng đối tượng recognizer của từng phiên: callback của recognizer [r] chỉ huỷ [r]; biến dùng chung chỉ
 * bị xoá khi vẫn trỏ tới [r] (không huỷ / không xoá recognizer của phiên mới).
 */
class RecognizerGuard<T : Any>(
    private val current: () -> T?,
    private val clear: () -> Unit,
    private val destroy: (T) -> Unit,
    /** Nhận ngoại lệ khi huỷ (để ghi log); không ném tiếp. */
    private val onDestroyError: (Throwable) -> Unit = {},
) {
    fun isCurrent(r: T): Boolean = current() === r
    /**
     * Xoá biến dùng chung nếu nó vẫn là [r] (làm TRƯỚC, nên luôn chạy), rồi huỷ [r]. Lỗi khi huỷ được bắt lại,
     * không làm gián đoạn callback. Không bao giờ xoá / huỷ recognizer khác [r].
     * Trả về true nếu [r] là recognizer hiện tại.
     */
    fun release(r: T): Boolean {
        val cur = current() === r
        if (cur) clear()
        try {
            destroy(r)
        } catch (e: Exception) {
            // chính việc báo lỗi cũng không được làm gián đoạn callback; Error của destroy(r) không bị bắt
            try { onDestroyError(e) } catch (_: Exception) {}
        }
        return cur
    }
}
// ==== VoiceDiag: END
