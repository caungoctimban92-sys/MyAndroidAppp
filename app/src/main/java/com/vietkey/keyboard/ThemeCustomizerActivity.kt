package com.vietkey.keyboard

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText
import com.vietkey.keyboard.ime.Key
import com.vietkey.keyboard.ime.KeyCodes
import com.vietkey.keyboard.ime.KeyFeedback
import com.vietkey.keyboard.ime.KeyType
import com.vietkey.keyboard.ime.KeyboardLayouts
import com.vietkey.keyboard.ime.KeyboardMode
import com.vietkey.keyboard.ime.KeyboardRootView
import com.vietkey.keyboard.ime.KeyboardView
import com.vietkey.keyboard.ime.ShiftState
import com.vietkey.keyboard.prefs.KeyboardPrefs
import com.vietkey.keyboard.prefs.KeyboardSettings
import com.vietkey.keyboard.theme.ThemePresets
import com.vietkey.keyboard.util.applySystemBarsPadding
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * Màn hình tùy chỉnh giao diện. Mọi thay đổi được lưu ngay vào SharedPreferences;
 * bàn phím xem trước phía dưới cập nhật trực tiếp, và IME sẽ tự nạp lại cấu hình.
 */
class ThemeCustomizerActivity : AppCompatActivity() {

    private lateinit var prefs: KeyboardPrefs
    private lateinit var preview: KeyboardRootView
    private lateinit var feedback: KeyFeedback
    private lateinit var imageStatus: TextView

    private var binding = false // chặn vòng lặp khi đang đổ dữ liệu vào control

    // Trạng thái riêng của bàn phím xem trước
    private var previewMode = KeyboardMode.ALPHA
    private var previewShift = ShiftState.OFF
    private var previewEmojiPage = 0
    private var previewTelex = true

    private val pickImage = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) importBackground(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_theme_customizer)
        findViewById<android.view.View>(R.id.customizer_root).applySystemBarsPadding()

        prefs = KeyboardPrefs(this)
        feedback = KeyFeedback(this)
        imageStatus = findViewById(R.id.image_status)

        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }

        setupPreview()
        setupControls()
        bindFromPrefs()
    }

    // ================================================================ controls

    private fun setupControls() {
        findViewById<RadioGroup>(R.id.theme_group).setOnCheckedChangeListener { _, id ->
            if (binding) return@setOnCheckedChangeListener
            val themeId = when (id) {
                R.id.rb_obsidian -> ThemePresets.OBSIDIAN.id
                R.id.rb_light -> ThemePresets.LIGHT.id
                else -> ThemePresets.NEON.id
            }
            prefs.setTheme(themeId)
            refreshPreview()
        }

        findViewById<MaterialButton>(R.id.btn_pick_image).setOnClickListener {
            pickImage.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
        findViewById<MaterialButton>(R.id.btn_clear_image).setOnClickListener {
            prefs.sp.getString(KeyboardPrefs.KEY_BG_PATH, null)?.let { File(it).delete() }
            prefs.setBackgroundImage(null)
            bindFromPrefs()
        }

        bindSlider(R.id.slider_dim, R.id.label_dim, R.string.label_dim) { prefs.setDim(it) }
        bindSlider(R.id.slider_opacity, R.id.label_opacity, R.string.label_opacity) { prefs.setKeyOpacity(it) }
        bindSlider(R.id.slider_height, R.id.label_height, R.string.label_height) { prefs.setHeight(it) }
        bindSlider(R.id.slider_corner, R.id.label_corner, R.string.label_corner) { prefs.setCorner(it) }
        bindSlider(R.id.slider_gap, R.id.label_gap, R.string.label_gap) { prefs.setGap(it) }

        bindSwitch(R.id.switch_number_row) { prefs.setNumberRow(it) }
        bindSwitch(R.id.switch_popup) { prefs.setKeyPopup(it) }
        bindSwitch(R.id.switch_haptic) { prefs.setHaptic(it) }
        bindSwitch(R.id.switch_sound) { prefs.setSound(it) }
        bindSwitch(R.id.switch_modern_tone) { prefs.setModernTone(it) }

        findViewById<TextInputEditText>(R.id.space_label_input).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (binding) return
                prefs.setSpaceLabel(s?.toString().orEmpty())
                refreshPreview()
            }
        })

        findViewById<MaterialButton>(R.id.btn_reset).setOnClickListener {
            prefs.sp.getString(KeyboardPrefs.KEY_BG_PATH, null)?.let { File(it).delete() }
            prefs.resetAppearance()
            bindFromPrefs()
        }
    }

    private fun bindSlider(sliderId: Int, labelId: Int, formatRes: Int, save: (Int) -> Unit) {
        val slider = findViewById<Slider>(sliderId)
        val label = findViewById<TextView>(labelId)
        slider.addOnChangeListener { _, value, _ ->
            label.text = getString(formatRes, value.toInt())
            if (!binding) {
                save(value.toInt())
                refreshPreview()
            }
        }
    }

    private fun bindSwitch(id: Int, save: (Boolean) -> Unit) {
        findViewById<MaterialSwitch>(id).setOnCheckedChangeListener { _, checked ->
            if (!binding) {
                save(checked)
                refreshPreview()
            }
        }
    }

    /** Đổ cấu hình đang lưu vào các control. */
    private fun bindFromPrefs() {
        binding = true
        val s = prefs.load()
        findViewById<RadioGroup>(R.id.theme_group).check(
            when (s.themeId) {
                ThemePresets.OBSIDIAN.id -> R.id.rb_obsidian
                ThemePresets.LIGHT.id -> R.id.rb_light
                else -> R.id.rb_neon
            }
        )
        setSlider(R.id.slider_dim, R.id.label_dim, R.string.label_dim, s.dimPercent)
        setSlider(R.id.slider_opacity, R.id.label_opacity, R.string.label_opacity, s.keyOpacityPercent)
        setSlider(R.id.slider_height, R.id.label_height, R.string.label_height, s.heightPercent)
        setSlider(R.id.slider_corner, R.id.label_corner, R.string.label_corner, s.cornerRadiusDp)
        setSlider(R.id.slider_gap, R.id.label_gap, R.string.label_gap, s.keyGapDp)
        findViewById<MaterialSwitch>(R.id.switch_number_row).isChecked = s.numberRow
        findViewById<MaterialSwitch>(R.id.switch_popup).isChecked = s.keyPopup
        findViewById<MaterialSwitch>(R.id.switch_haptic).isChecked = s.haptic
        findViewById<MaterialSwitch>(R.id.switch_sound).isChecked = s.sound
        findViewById<MaterialSwitch>(R.id.switch_modern_tone).isChecked = s.modernTone
        findViewById<TextInputEditText>(R.id.space_label_input).setText(s.spaceLabel)
        imageStatus.setText(if (s.bgImagePath != null) R.string.image_set else R.string.image_none)
        binding = false
        refreshPreview()
    }

    private fun setSlider(sliderId: Int, labelId: Int, formatRes: Int, value: Int) {
        findViewById<Slider>(sliderId).value = value.toFloat()
        findViewById<TextView>(labelId).text = getString(formatRes, value)
    }

    // ================================================================ background image

    private fun importBackground(uri: Uri) {
        Thread {
            val path = runCatching {
                val bmp = decodeScaled(uri, MAX_BG_SIZE)
                val file = File(filesDir, BG_FILE_NAME)
                FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                bmp.recycle()
                file.absolutePath
            }.getOrNull()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (path == null) {
                    Toast.makeText(this, R.string.image_error, Toast.LENGTH_SHORT).show()
                } else {
                    prefs.setBackgroundImage(path)
                    bindFromPrefs()
                }
            }
        }.start()
    }

    /** Giải mã ảnh, thu nhỏ cạnh dài về [maxSize] px, xoay đúng chiều EXIF (API 28+). */
    private fun decodeScaled(uri: Uri, maxSize: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val longest = max(w, h)
                if (longest > maxSize) {
                    val scale = maxSize.toFloat() / longest
                    decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSize) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error("Không giải mã được ảnh")
    }

    // ================================================================ preview keyboard

    private fun setupPreview() {
        val container = findViewById<android.widget.FrameLayout>(R.id.preview_container)
        preview = layoutInflater.inflate(R.layout.keyboard_root, container, false) as KeyboardRootView
        preview.setPreviewMode(true)
        container.addView(preview)

        preview.keyboardView.listener = object : KeyboardView.Listener {
            override fun onKeyDown(key: Key) = feedback.onKeyDown(key)

            override fun onKey(key: Key) {
                when (key.type) {
                    KeyType.SHIFT -> {
                        previewShift = when (previewShift) {
                            ShiftState.OFF -> ShiftState.SHIFT
                            ShiftState.SHIFT -> ShiftState.CAPS
                            ShiftState.CAPS -> ShiftState.OFF
                        }
                        preview.keyboardView.shiftState = previewShift
                    }
                    KeyType.MODE -> {
                        previewMode = when (key.code) {
                            KeyCodes.MODE_SYMBOLS -> KeyboardMode.SYMBOLS
                            KeyCodes.MODE_SYMBOLS2 -> KeyboardMode.SYMBOLS2
                            else -> KeyboardMode.ALPHA
                        }
                        renderPreviewKeyboard()
                    }
                    KeyType.EMOJI_NAV -> {
                        val total = KeyboardLayouts.EMOJI_PAGES.size
                        previewEmojiPage = if (key.code == KeyCodes.EMOJI_NEXT)
                            (previewEmojiPage + 1) % total else (previewEmojiPage - 1 + total) % total
                        renderPreviewKeyboard()
                    }
                    KeyType.CHAR -> if (previewShift == ShiftState.SHIFT) {
                        previewShift = ShiftState.OFF
                        preview.keyboardView.shiftState = previewShift
                    }
                    else -> Unit
                }
            }

            override fun onLongPressText(text: String) = Unit
            override fun onSpaceLongPress() = Unit
            override fun onCursorMove(steps: Int) = Unit
        }

        preview.toolbarListener = object : KeyboardRootView.ToolbarListener {
            override fun onSettingsClicked() = Unit
            override fun onEmojiClicked() {
                previewMode = if (previewMode == KeyboardMode.EMOJI) KeyboardMode.ALPHA else KeyboardMode.EMOJI
                renderPreviewKeyboard()
            }
            override fun onTelexClicked() {
                previewTelex = !previewTelex
                preview.setTelexState(previewTelex)
            }
            override fun onSuggestionClicked(text: String) = Unit
        }
        preview.setSuggestions(listOf("Tiếng", "Việt", "tiếp", "tiền"))
    }

    private fun refreshPreview() {
        if (!::preview.isInitialized) return
        val s = prefs.load()
        feedback.hapticEnabled = s.haptic
        feedback.soundEnabled = s.sound
        previewTelex = s.telex
        preview.applySettings(ThemePresets.byId(s.themeId), s)
        preview.setTelexState(previewTelex)
        preview.setSuggestions(listOf("Tiếng", "Việt", "tiếp", "tiền"))
        renderPreviewKeyboard(s)
    }

    private fun renderPreviewKeyboard(s: KeyboardSettings = prefs.load()) {
        val label = s.spaceLabel.ifBlank { getString(R.string.default_space_label) }
        preview.keyboardView.keyboard = when (previewMode) {
            KeyboardMode.ALPHA -> KeyboardLayouts.alpha(s.numberRow, label)
            KeyboardMode.SYMBOLS -> KeyboardLayouts.symbols(label)
            KeyboardMode.SYMBOLS2 -> KeyboardLayouts.symbols2(label)
            KeyboardMode.EMOJI -> KeyboardLayouts.emoji(previewEmojiPage)
        }
        preview.keyboardView.shiftState =
            if (previewMode == KeyboardMode.ALPHA) previewShift else ShiftState.OFF
    }

    override fun onDestroy() {
        feedback.release()
        super.onDestroy()
    }

    companion object {
        private const val BG_FILE_NAME = "keyboard_background.jpg"
        private const val MAX_BG_SIZE = 1440
    }
}
