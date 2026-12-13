package com.vietkey.keyboard.ime

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.vietkey.keyboard.R
import com.vietkey.keyboard.prefs.KeyboardSettings
import com.vietkey.keyboard.theme.KeyboardTheme
import com.vietkey.keyboard.theme.ThemePresets
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * Khung chứa toàn bộ bàn phím: vẽ nền (gradient hoặc ảnh + lớp phủ tối),
 * chứa thanh công cụ, KeyboardView và lớp bong bóng preview.
 * Dùng chung cho InputMethodService và màn hình xem trước trong Theme Customizer.
 */
class KeyboardRootView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    interface ToolbarListener {
        fun onSettingsClicked()
        fun onEmojiClicked()
        fun onTelexClicked()
        fun onSuggestionClicked(text: String)
    }

    lateinit var keyboardView: KeyboardView
        private set
    private lateinit var content: LinearLayout
    private lateinit var overlay: KeyPreviewOverlay
    private lateinit var btnSettings: ImageButton
    private lateinit var btnEmoji: ImageButton
    private lateinit var btnTelex: TextView
    private lateinit var suggestionScroll: HorizontalScrollView
    private lateinit var suggestionContainer: LinearLayout

    var toolbarListener: ToolbarListener? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private var theme: KeyboardTheme = ThemePresets.NEON
    private var settings: KeyboardSettings? = null

    /** Chiều cao vùng trong suốt phía trên dành cho bong bóng preview. */
    var keyboardTop: Int = 0
        private set

    // nền
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint()
    private var bgSource: Bitmap? = null       // ảnh gốc đã thu nhỏ
    private var bgBaked: Bitmap? = null        // đã cắt + phủ tối, đúng kích thước vùng phím
    private var bgBitmapKey: String? = null
    private var bgToken = 0
    private var lastDim = -1
    private var bgShader: Shader? = null
    private var bgShaderKey: Triple<Int, Int, String>? = null
    private val srcRect = Rect()
    private val dstRect = RectF()

    private var telexOn = true
    private var previewMode = false

    init {
        setWillNotDraw(false)
        clipChildren = false
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        content = findViewById(R.id.keyboard_content)
        keyboardView = findViewById(R.id.keyboard_view)
        overlay = findViewById(R.id.key_preview_overlay)
        btnSettings = findViewById(R.id.btn_settings)
        btnEmoji = findViewById(R.id.btn_emoji)
        btnTelex = findViewById(R.id.btn_telex)
        suggestionScroll = findViewById(R.id.suggestion_scroll)
        suggestionContainer = findViewById(R.id.suggestion_container)

        btnSettings.setOnClickListener { toolbarListener?.onSettingsClicked() }
        btnEmoji.setOnClickListener { toolbarListener?.onEmojiClicked() }
        btnTelex.setOnClickListener { toolbarListener?.onTelexClicked() }

        keyboardView.previewListener = object : KeyboardView.PreviewListener {
            private val tmp = RectF()
            override fun showPreview(label: String, keyRect: RectF) {
                tmp.set(keyRect)
                tmp.offset(
                    (content.left + keyboardView.left).toFloat(),
                    (content.top + keyboardView.top).toFloat()
                )
                overlay.show(label, tmp)
            }

            override fun hidePreview() = overlay.hide()

            override fun showAccentPanel(items: List<String>, selected: Int, panelRect: RectF) {
                tmp.set(panelRect)
                tmp.offset(
                    (content.left + keyboardView.left).toFloat(),
                    (content.top + keyboardView.top).toFloat()
                )
                overlay.showAccentPanel(items, selected, tmp)
            }

            override fun hideAccentPanel() = overlay.hideAccentPanel()
        }

        // Đệm phía dưới bằng thanh điều hướng (khi hệ thống vẽ IME tràn viền)
        ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            if (!previewMode) {
                val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
                v.setPadding(nav.left, 0, nav.right, nav.bottom)
            }
            insets
        }
    }

    /**
     * Chiều cao = thanh công cụ + phím (+ vùng trong suốt cho bong bóng + đệm thanh điều hướng).
     * Lớp overlay (match_parent) KHÔNG được quyết định chiều cao, nếu không nó sẽ chiếm cả màn hình.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        measureChildWithMargins(
            content, widthMeasureSpec, 0,
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), 0
        )
        val lp = content.layoutParams as LayoutParams
        val height = content.measuredHeight + lp.topMargin + lp.bottomMargin + paddingTop + paddingBottom
        overlay.measure(
            MeasureSpec.makeMeasureSpec((width - paddingLeft - paddingRight).coerceAtLeast(0), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec((height - paddingTop - paddingBottom).coerceAtLeast(0), MeasureSpec.EXACTLY)
        )
        setMeasuredDimension(width, height)
    }

    /** Dùng trong Activity xem trước: không áp dụng insets điều hướng. */
    fun setPreviewMode(enabled: Boolean) {
        previewMode = enabled
        if (enabled) setPadding(0, 0, 0, 0)
    }

    // ============================================================ settings

    fun applySettings(theme: KeyboardTheme, settings: KeyboardSettings) {
        this.theme = theme
        this.settings = settings
        keyboardView.applySettings(theme, settings)
        overlay.setTheme(theme, keyboardView.currentRowHeight)
        loadBackground(settings)

        // Vùng trong suốt phía trên để bong bóng của hàng phím đầu không bị cắt
        val toolbarH = dp(44f)
        val needed = keyboardView.currentRowHeight * 1.25f - toolbarH - dp(4f) - dp(6f) + dp(4f)
        keyboardTop = if (settings.keyPopup) max(0f, needed).toInt() else 0
        (content.layoutParams as LayoutParams).topMargin = keyboardTop
        content.requestLayout()

        styleToolbar()
        invalidate()
    }

    // ============================================================ background (async + baked)

    /**
     * Ảnh nền được giải mã ở luồng nền (không chặn UI), thu nhỏ theo độ rộng màn hình.
     * Sau đó được "nướng" sẵn (cắt center-crop + phủ lớp tối) thành đúng kích thước vùng bàn phím,
     * nên mỗi khung hình chỉ là 1 lệnh drawBitmap không co giãn.
     */
    private fun loadBackground(settings: KeyboardSettings) {
        val path = settings.bgImagePath
        val key = path?.let { "$it@${settings.bgImageStamp}" }
        if (key == bgBitmapKey) {
            if (lastDim != settings.dimPercent) { lastDim = settings.dimPercent; bgBaked = null }
            return
        }
        bgBitmapKey = key
        lastDim = settings.dimPercent
        bgSource = null
        bgBaked = null
        if (path == null) return
        val token = ++bgToken
        val targetW = resources.displayMetrics.widthPixels
        BG_EXECUTOR.execute {
            val bmp = decodeSampled(path, targetW)
            post {
                if (token == bgToken) {
                    bgSource = bmp
                    bgBaked = null
                    invalidate()
                }
            }
        }
    }

    private fun decodeSampled(path: String, targetW: Int): Bitmap? = runCatching {
        if (!File(path).exists()) return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetW) sample *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    private fun bakeBackground(src: Bitmap, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val scale = max(w.toFloat() / src.width, h.toFloat() / src.height)
        val srcW = (w / scale).toInt().coerceAtMost(src.width)
        val srcH = (h / scale).toInt().coerceAtMost(src.height)
        val sx = (src.width - srcW) / 2
        val sy = (src.height - srcH) / 2
        srcRect.set(sx, sy, sx + srcW, sy + srcH)
        dstRect.set(0f, 0f, w.toFloat(), h.toFloat())
        c.drawBitmap(src, srcRect, dstRect, bitmapPaint)
        val dim = (settings?.dimPercent ?: 0) / 100f
        c.drawColor(ColorUtils.setAlphaComponent(0xFF000000.toInt(), (255 * dim).toInt()))
        return out
    }

    /** Giải phóng bộ đệm vẽ khi hệ thống thiếu RAM; sẽ tự dựng lại ở lần vẽ sau. */
    fun releaseCaches() {
        bgBaked = null
        bgShader = null
        keyboardView.releaseCaches()
    }

    private fun styleToolbar() {
        val c = theme.toolbarColor
        val tint = ColorStateList.valueOf(c)
        btnSettings.imageTintList = tint
        btnEmoji.imageTintList = tint
        updateTelexButton()
        styleSuggestions()
    }

    fun setTelexState(on: Boolean) {
        telexOn = on
        updateTelexButton()
    }

    private fun updateTelexButton() {
        val accent = theme.glowColor
        btnTelex.text = if (telexOn) "VI" else "EN"
        val bg = GradientDrawable().apply {
            cornerRadius = dp(14f)
            if (telexOn) {
                setColor(ColorUtils.setAlphaComponent(accent, 50))
                setStroke(dp(1.2f).toInt(), accent)
            } else {
                setColor(0)
                setStroke(dp(1.2f).toInt(), ColorUtils.setAlphaComponent(theme.toolbarColor, 140))
            }
        }
        btnTelex.background = bg
        btnTelex.setTextColor(if (telexOn) accent else theme.toolbarColor)
    }

    // ============================================================ suggestions (view pool)

    private val suggestionViews = ArrayList<TextView>(MAX_SUGGESTIONS)
    private val dividerViews = ArrayList<View>(MAX_SUGGESTIONS)
    private var shownSuggestions: List<String> = emptyList()
    private var itemBackgroundRes = 0

    /** Tạo sẵn các ô gợi ý một lần; về sau chỉ đổi chữ / ẩn hiện (không tạo view mới mỗi phím). */
    private fun ensureSuggestionPool() {
        if (suggestionViews.isNotEmpty()) return
        val outValue = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)) {
            itemBackgroundRes = outValue.resourceId
        }
        val pad = dp(14f).toInt()
        for (i in 0 until MAX_SUGGESTIONS) {
            if (i > 0) {
                val divider = View(context)
                dividerViews += divider
                suggestionContainer.addView(divider, LinearLayout.LayoutParams(dp(1f).toInt(), dp(18f).toInt()))
            }
            val tv = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                gravity = Gravity.CENTER
                setPadding(pad, 0, pad, 0)
                minWidth = dp(56f).toInt()
                isSingleLine = true
                if (itemBackgroundRes != 0) setBackgroundResource(itemBackgroundRes)
                setOnClickListener { toolbarListener?.onSuggestionClicked(text.toString()) }
            }
            suggestionViews += tv
            suggestionContainer.addView(
                tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT)
            )
        }
        styleSuggestions()
    }

    private fun styleSuggestions() {
        suggestionViews.forEachIndexed { i, tv -> tv.setTextColor(if (i == 0) theme.glowColor else theme.textColor) }
        dividerViews.forEach { it.setBackgroundColor(ColorUtils.setAlphaComponent(theme.toolbarColor, 60)) }
    }

    fun setSuggestions(words: List<String>) {
        if (words == shownSuggestions) return // không đổi → không đụng tới layout
        shownSuggestions = words
        ensureSuggestionPool()
        for (i in 0 until MAX_SUGGESTIONS) {
            val word = words.getOrNull(i)
            val tv = suggestionViews[i]
            if (word == null) {
                tv.visibility = View.GONE
            } else {
                if (tv.text.toString() != word) tv.text = word
                tv.visibility = View.VISIBLE
            }
            if (i > 0) dividerViews[i - 1].visibility = if (word == null) View.GONE else View.VISIBLE
        }
        if (suggestionScroll.scrollX != 0) suggestionScroll.scrollTo(0, 0)
    }

    // ============================================================ drawing

    override fun onDraw(canvas: Canvas) {
        val top = keyboardTop
        val w = width
        val h = height
        if (h <= top || w <= 0) return
        val areaH = h - top

        val src = bgSource
        if (src != null) {
            var baked = bgBaked
            if (baked == null || baked.width != w || baked.height != areaH) {
                baked = bakeBackground(src, w, areaH)
                bgBaked = baked
            }
            canvas.drawBitmap(baked, 0f, top.toFloat(), null)
        } else {
            if (bgShader == null || bgShaderKey != Triple(top, h, theme.id)) {
                bgShader = LinearGradient(
                    0f, top.toFloat(), 0f, h.toFloat(),
                    theme.backgroundTop, theme.backgroundBottom, Shader.TileMode.CLAMP
                )
                bgShaderKey = Triple(top, h, theme.id)
            }
            bgPaint.shader = bgShader
            canvas.drawRect(0f, top.toFloat(), w.toFloat(), h.toFloat(), bgPaint)
            bgPaint.shader = null
        }

        // Đường viền sáng mảnh ở mép trên cho theme kính
        if (theme.glassHighlight) {
            linePaint.color = ColorUtils.setAlphaComponent(theme.glowColor, 90)
            canvas.drawRect(0f, top.toFloat(), w.toFloat(), top + dp(1f), linePaint)
        }
    }

    companion object {
        private const val MAX_SUGGESTIONS = 5

        /** Một luồng nền dùng chung để giải mã ảnh, không tạo thread mới mỗi lần. */
        private val BG_EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor { r ->
            Thread(r, "vietkey-bg").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }
        }
    }
}
