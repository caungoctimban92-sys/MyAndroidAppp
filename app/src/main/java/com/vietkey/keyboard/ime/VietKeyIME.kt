package com.vietkey.keyboard.ime

import android.content.Intent
import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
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

    /** Lần tự sửa gần nhất (từ gốc, từ đã sửa) – bấm Xóa ngay sau đó để hoàn tác. */
    private var lastAutocorrect: Pair<String, String>? = null

    /** Vị trí con trỏ theo dõi từ onUpdateSelection (dùng cho vuốt Space). */
    private var selStart = 0
    private var selEnd = 0
    private var lastSpaceTime = 0L

    // ================================================================ lifecycle

    override fun onCreate() {
        super.onCreate()
        prefs = KeyboardPrefs(this)
        settings = prefs.load()
        telex = settings.telex
        feedback = KeyFeedback(this)
        prefs.sp.registerOnSharedPreferenceChangeListener(this)
        // Nạp sẵn từ điển + bộ gõ ở luồng nền → phím đầu tiên không bị khựng
        Thread({
            Dictionary.suggest("a")
            VietnameseTelexEngine.process("", 'a')
        }, "vietkey-warmup").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }.start()
    }

    override fun onDestroy() {
        prefs.sp.unregisterOnSharedPreferenceChangeListener(this)
        feedback.release()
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
        val r = root ?: return
        r.applySettings(ThemePresets.byId(settings.themeId), settings)
        r.setTelexState(telex)
        renderKeyboard()
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        resetComposing()
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (settingsDirty) reloadSettings()
        resetComposing()
        selStart = info.initialSelStart.coerceAtLeast(0)
        selEnd = info.initialSelEnd.coerceAtLeast(0)
        lastSpaceTime = 0L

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

    override fun onFinishInputView(finishingInput: Boolean) {
        commitComposing()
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
        val label = settings.spaceLabel.ifBlank { getString(R.string.default_space_label) }
        kv.keyboard = when (mode) {
            KeyboardMode.ALPHA -> KeyboardLayouts.alpha(settings.numberRow, label)
            KeyboardMode.SYMBOLS -> KeyboardLayouts.symbols(label)
            KeyboardMode.SYMBOLS2 -> KeyboardLayouts.symbols2(label)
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

    override fun onKey(key: Key) {
        when (key.type) {
            KeyType.CHAR -> handleChar(key.output)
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
            KeyType.SPACER -> Unit
        }
    }

    override fun onLongPressText(text: String) = handleChar(text)

    override fun onSpaceLongPress() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    // ================================================================ key handling

    private val ic: InputConnection? get() = currentInputConnection

    private fun handleChar(text: String) {
        val conn = ic ?: return
        val isSingleLetter = mode == KeyboardMode.ALPHA && text.length == 1 && text[0].isLetter()
        if (isSingleLetter) {
            val ch = if (shiftState != ShiftState.OFF) text[0].uppercaseChar() else text[0]
            if (telex && !isPasswordField()) {
                val newWord = VietnameseTelexEngine.process(composing.toString(), ch)
                rawKeys.append(ch)
                lastAutocorrect = null
                composing.setLength(0)
                composing.append(newWord)
                conn.setComposingText(composing, 1)
            } else {
                conn.commitText(ch.toString(), 1)
            }
            if (shiftState == ShiftState.SHIFT) setShift(ShiftState.OFF)
        } else {
            commitComposing(correct = true)
            lastAutocorrect = null
            conn.commitText(text, 1)
        }
        updateSuggestions()
    }

    private fun handleSpace() {
        commitComposing(correct = true)
        val conn = ic ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastSpaceTime < DOUBLE_SPACE_MS && mode == KeyboardMode.ALPHA) {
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

    private fun handleDelete() {
        val conn = ic ?: return
        // Bấm Xóa ngay sau khi tự sửa → trả lại từ gốc
        lastAutocorrect?.let { (original, corrected) ->
            lastAutocorrect = null
            val expect = "$corrected "
            val before = conn.getTextBeforeCursor(expect.length, 0)?.toString()
            if (before == expect) {
                conn.beginBatchEdit()
                conn.deleteSurroundingText(expect.length, 0)
                conn.commitText(original, 1)
                conn.endBatchEdit()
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
                conn.setComposingText("", 1)
                conn.finishComposingText()
            } else {
                conn.setComposingText(composing, 1)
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
            else ->
                // Xóa theo code point để không làm vỡ emoji (cặp surrogate)
                conn.deleteSurroundingTextInCodePoints(1, 0)
        }
        updateSuggestions()
    }

    private fun handleEnter() {
        commitComposing(correct = true)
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
                if (now - lastShiftTapTime < DOUBLE_TAP_MS) ShiftState.CAPS else ShiftState.OFF
            ShiftState.CAPS -> ShiftState.OFF
        }
        lastShiftTapTime = now
        setShift(next)
    }

    private fun resetComposing() {
        composing.setLength(0)
        rawKeys.setLength(0)
    }

    /**
     * Chốt từ đang soạn. [correct] = true khi chốt bằng Space / dấu câu / Enter:
     * áp dụng tự sửa lỗi chính tả & khôi phục từ tiếng Anh.
     */
    private fun commitComposing(correct: Boolean = false) {
        if (composing.isEmpty()) return
        val conn = ic
        if (correct && conn != null && !isPasswordField()) {
            val word = composing.toString()
            val fixed = SpellChecker.correct(
                word, rawKeys.toString(), settings.autoCorrect, settings.restoreEnglish
            )
            if (fixed != null && fixed != word) {
                conn.setComposingText(fixed, 1)
                lastAutocorrect = word to fixed
            }
        }
        conn?.finishComposingText()
        resetComposing()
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

    private fun updateSuggestions() {
        val r = root ?: return
        if (composing.isEmpty()) {
            r.setSuggestions(emptyList())
            return
        }
        if (!settings.suggestions) {
            r.setSuggestions(emptyList())
            return
        }
        val word = composing.toString()
        val fix = if (settings.autoCorrect) SpellChecker.suggestion(word) else null
        if (fix != null && fix != word) {
            // Từ đầu (in đậm) là bản sửa sẽ được áp dụng khi bấm Space
            r.setSuggestions((listOf(fix, word) + Dictionary.suggest(word, 3)).distinct(), correction = true)
        } else {
            r.setSuggestions(listOf(word) + Dictionary.suggest(word, 4))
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
        Toast.makeText(
            this, if (telex) R.string.telex_on else R.string.telex_off, Toast.LENGTH_SHORT
        ).show()
        updateSuggestions()
    }

    override fun onSuggestionClicked(text: String) {
        val conn = ic ?: return
        // commitText thay thế vùng composing hiện tại
        conn.commitText("$text ", 1)
        resetComposing()
        lastAutocorrect = null
        updateSuggestions()
    }

    // ---- một tay / thả nổi
    override fun onOneHandSwitchSide() {
        prefs.setOneHandRight(!settings.oneHandRight)
    }

    override fun onExitSpecialMode() {
        prefs.setLayoutMode(LayoutMode.NORMAL)
    }

    override fun onFloatMoved(xDp: Int, bottomDp: Int) {
        prefs.setFloatPosition(xDp, bottomDp)
    }

    companion object {
        private const val DOUBLE_TAP_MS = 350L
        private const val DOUBLE_SPACE_MS = 400L
        private const val CAP_FLAGS = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
            InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }
}
