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
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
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
    private var telex = true

    /**
     * Lần tự sửa gần nhất – bấm Xóa ngay sau đó để hoàn tác.
     * [learned]: chữ đã sửa đã được học (tính là đã gõ, kèm cặp [prevWordBefore] → chữ đã sửa) → hoàn tác phải gỡ.
     * [prevForm]: kiểu viết hoa đã ghi cho chữ đã sửa ngay trước lần học đó → hoàn tác trả lại đúng kiểu này.
     */
    private class AutoFix(val original: String, val corrected: String) {
        var learned = false
        var prevWordBefore: String? = null
        var prevForm: String? = null
    }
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

    // ================================================================ lifecycle

    override fun onCreate() {
        super.onCreate()
        prefs = KeyboardPrefs(this)
        settings = prefs.load()
        telex = settings.telex
        feedback = KeyFeedback(this)
        prefs.sp.registerOnSharedPreferenceChangeListener(this)
        InputStats.load(statsPrefs) // số liệu đo nhập liệu (kiểm thử trên máy thật)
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
        if (settingsDirty) reloadSettings()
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
        root?.keyboardView?.enterAction = enterActionFor(info)
        renderKeyboard()
        updateAutoCaps()
        updateSuggestions()
    }

    private fun userDictFile() = java.io.File(filesDir, "user_dict.txt")

    /** Lưu thói quen gõ xuống máy (luồng nền) nếu có thay đổi. */
    private fun saveUserDict() {
        if (!UserDict.dirty) return
        Thread({
            synchronized(SAVE_LOCK) { // hai lần lưu liền nhau không ghi đè lẫn nhau
                runCatching {
                    val tmp = java.io.File(filesDir, "user_dict.tmp")
                    tmp.writer(Charsets.UTF_8).use { UserDict.save(it) }
                    tmp.renameTo(userDictFile())
                }
            }
        }, "vietkey-learn").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    /** Được học ở ô hiện tại? (tắt trong ô mật khẩu, tab ẩn danh, thanh tìm kiếm, hoặc khi người dùng tắt) */
    private fun canLearn(): Boolean {
        if (!settings.learnHabits || searchActive || isPasswordField()) return false
        val opts = currentInputEditorInfo?.imeOptions ?: 0
        return opts and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0
    }

    /** Từ chốt gần nhất (để học cặp từ & gợi ý từ tiếp theo); null sau dấu kết câu / Enter. */
    private var prevWord: String? = null

    override fun onFinishInputView(finishingInput: Boolean) {
        if (searchActive) closeSearch()
        stopListening()
        // bàn phím ẩn → nhả hẳn dịch vụ nhận giọng nói (không giữ kết nối tới Google chạy ngầm)
        recognizer?.let { r -> mainHandler.postDelayed({ if (!isInputViewShown && recognizer === r) { r.destroy(); recognizer = null } }, 1500) }
        commitComposing()
        saveUserDict()
        InputStats.save(statsPrefs)
        root?.keyboardView?.cancelAllTouches()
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
        if (searchActive) return
        // App không báo vùng soạn (-1) dù chữ vẫn nằm ngay trước con trỏ (Messenger, Claude…):
        // chuyển sang "sửa trực tiếp" thay vì chốt chữ giữa chừng (gây "Cùngx", "Rêst")
        if (composing.isNotEmpty() && candidatesStart == -1 && candidatesEnd == -1 && newSelStart == newSelEnd) {
            val expect = if (directMode) shown else composing.toString()
            val before = currentInputConnection?.getTextBeforeCursor(expect.length, 0)?.toString()
            if (expect.isNotEmpty() && before == expect) {
                if (!directMode) { directMode = true; shown = expect }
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
        if (searchActive || composing.isEmpty() || isPasswordField() || !settings.autoCorrect) return primary
        val word = composing.toString()
        if (!Lexicon.isPrefix(word)) return primary // từ đang gõ đã lạ sẵn → không đoán
        fun next(k: Key): String {
            val c = k.label.firstOrNull() ?: return word
            return if (telex) VietnameseTelexEngine.process(word, c) else word + c
        }
        return if (!Lexicon.isPrefix(next(primary)) && Lexicon.isPrefix(next(alt))) alt else primary
    }

    override fun onKey(key: Key) {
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

    override fun onLongPressText(text: String) = handleChar(text)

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
        if (isSingleLetter) {
            val ch = if (shiftState != ShiftState.OFF) text[0].uppercaseChar() else text[0]
            if (telex && !isPasswordField()) {
                if (composing.isEmpty()) reattachWordBeforeCursor(conn, ch)
                rawKeys.append(ch)
                // lệnh kiểm thử (vkstat / vkreset): hiện nguyên phím, Telex không ghép dấu ("vkrết")
                val newWord = if (StatsCommand.keepLiteral(rawKeys)) rawKeys.toString()
                    else VietnameseTelexEngine.process(composing.toString(), ch)
                lastAutocorrect = null
                composing.setLength(0)
                composing.append(newWord)
                showComposing(conn, composing)
            } else {
                conn.commitText(ch.toString(), 1)
            }
            if (shiftState == ShiftState.SHIFT) setShift(ShiftState.OFF)
        } else {
            commitComposing(correct = true)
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
        }
        updateSuggestions()
    }

    /**
     * Một số app (Messenger…) tự "chốt" chữ đang gõ giữa chừng → gõ tiếp dấu ra "Cùngx" thay vì "Cũng".
     * Nếu ngay trước con trỏ là một chữ (chưa có dấu cách) → kéo chữ đó về lại để gõ/sửa tiếp, như iPhone.
     */
    private fun reattachWordBeforeCursor(conn: android.view.inputmethod.InputConnection, ch: Char) {
        if (selStart != selEnd && selStart >= 0) return
        val before = conn.getTextBeforeCursor(16, 0)?.toString() ?: return
        val word = before.takeLastWhile { it.isLetter() }
        if (word.isEmpty() || word.length > 7) return
        // phần đầu lệnh kiểm thử bị app chốt sẵn ("vkr" + e) → luôn kéo về để nhận đủ lệnh
        val cmdPart = StatsCommand.keepLiteral(word + ch)
        if (!cmdPart && word.none { Dictionary.removeDiacritics(it.lowercaseChar().toString()) in "aeiouy" }) return
        // Luôn kéo cả chữ về, kể cả khi phím vừa bấm là phụ âm thường: nếu không, app chốt
        // "thữ" giữa chừng → "c" mở từ mới → "j" không còn đặt dấu được → "thữcj".
        conn.deleteSurroundingText(word.length, 0)
        composing.append(word)
        rawKeys.append(word)
    }

    private fun handleSpace() {
        if (searchActive) {
            commitComposing(correct = true)
            searchBuffer.append(' ')
            refreshSearch(); updateSuggestions()
            return
        }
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
        if (cmd == StatsCommand.RESET) { InputStats.reset(); TouchLog.reset() }
        val text = when (cmd) {
            StatsCommand.STAT -> InputStats.report()
            StatsCommand.TOUCH -> TouchLog.report()
            else -> "[Vie-KeyBoard] Đã xoá số liệu đo, bắt đầu đo lại."
        }
        conn.commitText(text, 1)
        conn.endBatchEdit()
        lastAutocorrect = null
        lastSpaceTime = 0L
        InputStats.save(statsPrefs)
        return true
    }

    /**
     * Thay thế văn bản: nếu "từ" ngay trước con trỏ là một gõ tắt ("dc", "my3"...) thì thay bằng
     * cụm từ + dấu cách. Thử cả phím gốc (trước Telex) lẫn chữ đang hiện. Bấm Xóa ngay sau đó để hoàn tác.
     */
    private fun expandShortcut(): Boolean {
        val map = settings.shortcuts
        if (map.isEmpty() || isPasswordField()) return false
        val conn = ic ?: return false
        val before = conn.getTextBeforeCursor(48, 0)?.toString() ?: return false
        // phần đã chốt của "từ" (trước đoạn đang soạn), vd. "my" trong "my3"
        val committedPart = before.dropLast(composing.length.coerceAtMost(before.length))
            .takeLastWhile { !it.isWhitespace() }
        val typed = committedPart + composing
        val raw = committedPart + rawKeys
        if (typed.isEmpty()) return false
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
        lastAutocorrect = AutoFix(typed, expansion)
        lastSpaceTime = 0L
        return true
    }

    /** Vuốt trên Space: di chuyển con trỏ theo từng ký tự (không làm vỡ emoji). */
    override fun onCursorMove(steps: Int) {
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
            val original = fix.original
            val expect = "${fix.corrected} "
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
                if (ctxPrev == fix.corrected) ctxPrev = original
                if (fix.learned) prevWord = original
                prevAuto = null
                updateSuggestions()
                return
            }
        }
        if (composing.isNotEmpty()) {
            composing.setLength(composing.length - 1)
            // không suy ngược được phím gốc → coi từ hiện tại là phím gốc
            rawKeys.setLength(0)
            rawKeys.append(composing)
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
        commitComposing(correct = true)
        prevWord = null
        ctxPrev = null; prevAuto = null
        // sendKeyChar('\n') tự thực hiện hành động của ô nhập (Tìm, Gửi...) nếu có,
        // nếu không thì gửi phím Enter (xuống dòng).
        sendKeyChar('\n')
        updateSuggestions()
    }

    private fun handleShift() {
        val now = SystemClock.uptimeMillis()
        val next = when (shiftState) {
            ShiftState.OFF -> ShiftState.SHIFT
            ShiftState.SHIFT ->
                if (settings.capsLock && now - lastShiftTapTime < DOUBLE_TAP_MS) ShiftState.CAPS else ShiftState.OFF
            ShiftState.CAPS -> ShiftState.OFF
        }
        lastShiftTapTime = now
        setShift(next)
    }

    /** App không giữ được vùng soạn → xoá chữ đang hiện rồi ghi chữ mới (thay cho setComposingText). */
    private var directMode = false
    private var shown = ""

    private fun showComposing(conn: android.view.inputmethod.InputConnection, text: CharSequence) {
        if (!directMode) {
            conn.setComposingText(text, 1)
            shown = text.toString()
            return
        }
        conn.beginBatchEdit()
        if (shown.isNotEmpty() && conn.getTextBeforeCursor(shown.length, 0)?.toString() == shown) {
            conn.deleteSurroundingText(shown.length, 0)
        }
        if (text.isNotEmpty()) conn.commitText(text, 1)
        conn.endBatchEdit()
        shown = text.toString()
    }

    private fun resetComposing() {
        shown = ""
        composing.setLength(0)
        rawKeys.setLength(0)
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
        if (correct && conn != null && !isPasswordField()) {
            val word = composing.toString()
            // từ người dùng hay gõ / đã hoàn tác → giữ nguyên, không tự sửa
            val keep = settings.learnHabits && UserDict.isKnown(word)
            if (!keep) InputStats.precompute(SpellChecker.isPrecomputed(word, rawKeys.toString(), settings.autoCorrect, settings.restoreEnglish, ctxPrev))
            val spell = if (keep) null else SpellChecker.correct(
                word, rawKeys.toString(), settings.autoCorrect, settings.restoreEnglish, ctxPrev
            )
            // từ có thật nhưng hiếm, và chỉ cần đổi 1 phím chạm sát ranh giới là ra từ rất phổ biến → đổi
            val touchFix = if (keep || spell != null || !settings.autoCorrect || WordPairs.has(ctxPrev, word)) null
                else touchCorrection(word)
            val fixed = spell ?: touchFix
            if (fixed != null && fixed != word) {
                showComposing(conn, fixed)
                // Trả lại đúng các phím đã gõ (tên riêng Ôpp → Oppo, tiếng Anh) KHÔNG phải tự sửa: Xoá ngay sau đó
                // chỉ xoá như thường, không "hoàn tác" về chữ Telex ghép ("Ôpp"), không ghi là đã từ chối.
                if (fixed == rawKeys.toString()) {
                    lastAutocorrect = null
                } else {
                    InputStats.autocorrect()
                    applied = AutoFix(word, fixed)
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
        if (canLearn()) {
            fixNow?.prevWordBefore = prevWord
            fixNow?.prevForm = UserDict.formOf(finalWord)
            UserDict.learn(finalWord, prevWord)
            fixNow?.learned = true
            prevWord = finalWord
        }
    }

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

    /** "kình" (chạm sát m/k) → "mình": từ mới phổ biến hơn ≥ 30 lần thì mới đổi. */
    private fun touchCorrection(word: String): String? {
        // chỉ xét từ có thật (từ sai / viết tắt / teencode đã có bộ sửa lỗi thường lo)
        if (ambiguous.isEmpty() || !Lexicon.loaded || !Lexicon.isReal(word)) return null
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

    /** Tự viết hoa đầu câu nếu ô nhập yêu cầu (TYPE_TEXT_FLAG_CAP_SENTENCES...). */
    private fun updateAutoCaps() {
        if (mode != KeyboardMode.ALPHA || shiftState == ShiftState.CAPS || composing.isNotEmpty()) return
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

    private fun updateSuggestions() {
        val seq = ++suggestSeq
        val r = root ?: return
        if (searchActive || !settings.suggestions) {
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
        val word = composing.toString()
        val raw = rawKeys.toString()
        val learn = settings.learnHabits
        val autoCorrect = settings.autoCorrect
        val restoreEnglish = settings.restoreEnglish
        val prevCtx = ctxPrev
        val precompute = !isPasswordField()
        suggestExec.execute {
            if (seq != suggestSeq) return@execute // đã có phím mới → bỏ qua lượt cũ
            // tính sẵn bản tự sửa cho lúc bấm Space (lấy từ bộ nhớ, không chạy trên luồng giao diện)
            if (precompute && !(learn && UserDict.isKnown(word))) SpellChecker.correct(word, raw, autoCorrect, restoreEnglish, prevCtx)
            if (seq != suggestSeq) return@execute
            val mine = learn && UserDict.isKnown(word)
            val fix = if (autoCorrect && !mine) SpellChecker.suggestion(word, raw)?.takeIf { it != word } else null
            // 3 ô như iPhone: "chữ đang gõ" · gợi ý chính (bản sửa nếu có, in đậm) · gợi ý phụ
            // từ người dùng hay gõ được ưu tiên trước từ điển chung
            val learned = if (learn) UserDict.suggest(word, 2) else emptyList()
            val cands = (listOfNotNull(fix) + learned + Dictionary.suggest(word, 4)).distinct().filter { it != word }
            val list = listOf(word, cands.getOrElse(0) { "" }, cands.getOrElse(1) { "" })
            mainHandler.post {
                if (seq == suggestSeq && root === r) r.setSuggestions(list, correction = fix != null)
            }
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
        notice(getString(if (telex) R.string.telex_on else R.string.telex_off))
        updateSuggestions()
    }

    override fun onSuggestionClicked(text: String) {
        if (searchActive) {
            searchBuffer.append(text).append(' ')
            resetComposing()
            refreshSearch(); updateSuggestions()
            return
        }
        val conn = ic ?: return
        // commitText thay thế vùng composing hiện tại
        conn.commitText("$text ", 1)
        resetComposing()
        lastAutocorrect = null
        if (canLearn()) { UserDict.learn(text, prevWord, weight = 2); prevWord = text }
        updateSuggestions()
    }

    // ---- thanh tìm kiếm

    private fun refreshSearch() {
        root?.setSearchState(searchBuffer.toString() + composing, searchActive)
    }

    /** Gõ một ký tự vào thanh tìm kiếm (vẫn dùng Telex). */
    private fun searchChar(text: String) {
        val isSingleLetter = mode == KeyboardMode.ALPHA && text.length == 1 && text[0].isLetter()
        if (isSingleLetter) {
            val ch = if (shiftState != ShiftState.OFF) text[0].uppercaseChar() else text[0]
            if (telex) {
                val newWord = VietnameseTelexEngine.process(composing.toString(), ch)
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
        if (listening) { stopListening(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            // Bàn phím không tự hỏi quyền được → mở app để cấp quyền micro
            startActivity(Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_REQUEST_MIC, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            requestHideSelf(0)
            return
        }
        commitComposing()
        // Mỗi lần nói: phiên mới (phiên cũ có thể kẹt ở trạng thái "bận" → lỗi ở lần bấm sau)
        recognizer?.destroy()
        recognizer = null
        val rec = createRecognizer()
        if (rec == null) { openVoiceDialog(); return }
        recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                if (searchActive) root?.setSearchState(searchBuffer.toString() + text, true)
                else ic?.setComposingText(text, 1)
            }

            override fun onResults(results: Bundle?) {
                recognizer?.let { r -> mainHandler.post { r.destroy(); if (recognizer === r) recognizer = null } }
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!text.isNullOrBlank()) {
                    if (searchActive) { searchBuffer.append(text).append(' '); refreshSearch() }
                    else ic?.commitText("$text ", 1)
                } else {
                    ic?.finishComposingText()
                }
                listening = false
                root?.setMicListening(false)
            }

            override fun onError(error: Int) {
                ic?.finishComposingText()
                listening = false
                root?.setMicListening(false)
                recognizer?.destroy(); recognizer = null
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        notice("Không nghe rõ, hãy thử lại")
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        notice("Chưa cấp quyền micro cho Vie-KeyBoard")
                    // dịch vụ của máy không chạy được (không hỗ trợ tiếng Việt, bận, mất kết nối…)
                    // → mở hộp thoại nói của Google
                    else -> openVoiceDialog()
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
        if (runCatching { rec.startListening(intent) }.isFailure) { openVoiceDialog(); return }
        listening = true
        root?.setMicListening(true)
    }

    /** Thông báo trên hàng gợi ý của bàn phím (luôn thấy được, kể cả khi máy ẩn Toast). */
    private fun notice(text: String) {
        val r = root
        if (r != null && isInputViewShown) r.showNotice(text) else Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    /**
     * Ưu tiên dịch vụ nhận giọng nói của Google (nhận tiếng Việt tốt, Gboard cũng dùng);
     * máy không có thì dùng dịch vụ mặc định; không có dịch vụ nào → null.
     */
    private fun createRecognizer(): SpeechRecognizer? {
        val services = runCatching {
            packageManager.queryIntentServices(Intent(android.speech.RecognitionService.SERVICE_INTERFACE), 0)
        }.getOrNull().orEmpty()
        val google = services.firstOrNull { it.serviceInfo.packageName == "com.google.android.googlequicksearchbox" }
            ?: services.firstOrNull { it.serviceInfo.packageName.startsWith("com.google.android") }
        return runCatching {
            if (google != null) SpeechRecognizer.createSpeechRecognizer(this,
                android.content.ComponentName(google.serviceInfo.packageName, google.serviceInfo.name))
            else if (SpeechRecognizer.isRecognitionAvailable(this)) SpeechRecognizer.createSpeechRecognizer(this)
            else null
        }.getOrNull()
    }

    /** Dự phòng: hộp thoại "Hãy nói…" của Google; chữ được chèn khi ô nhập nhận lại bàn phím. */
    private fun openVoiceDialog() {
        listening = false
        root?.setMicListening(false)
        val ok = runCatching {
            startActivity(Intent(this, VoiceInputActivity::class.java)
                .putExtra(VoiceInputActivity.EXTRA_LANG, if (telex) "vi-VN" else "en-US")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }.isSuccess
        if (!ok) notice("Cần ứng dụng Google để gõ bằng giọng nói")
    }

    /** Chèn chữ từ hộp thoại nói (nếu có) khi ô nhập nhận lại bàn phím. */
    private fun deliverPendingVoice() {
        val text = pendingVoiceText
        if (pendingVoiceError) {
            pendingVoiceError = false
            notice("Cần ứng dụng Google để gõ bằng giọng nói")
        }
        if (text.isNullOrBlank()) return
        pendingVoiceText = null
        ic?.commitText("$text ", 1)
    }

    private fun stopListening() {
        if (!listening) return
        recognizer?.stopListening()
        listening = false
        root?.setMicListening(false)
    }

    // ---- thả nổi
    override fun onExitSpecialMode() {
        prefs.setLayoutMode(LayoutMode.NORMAL)
    }

    override fun onFloatMoved(xDp: Int, bottomDp: Int) {
        prefs.setFloatPosition(xDp, bottomDp)
    }

    companion object {
        private val SAVE_LOCK = Any()
        /** Chữ nhận từ hộp thoại nói (VoiceInputActivity), chờ chèn vào ô nhập. */
        @Volatile @JvmStatic var pendingVoiceText: String? = null
        @Volatile @JvmStatic var pendingVoiceError = false
        private const val DOUBLE_TAP_MS = 350L
        private const val SMART_PUNCT = ".,?!:;"
        private const val DOUBLE_SPACE_MS = 400L
        private const val CAP_FLAGS = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
            InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }
}
