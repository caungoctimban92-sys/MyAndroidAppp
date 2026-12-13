package com.vietkey.keyboard.ime

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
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
import com.vietkey.keyboard.prefs.LayoutMode
import com.vietkey.keyboard.theme.KeyboardTheme
import com.vietkey.keyboard.theme.ThemePresets
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Khung chứa toàn bộ bàn phím: vẽ nền (gradient hoặc ảnh + lớp phủ tối),
 * chứa thanh công cụ, KeyboardView, lớp bong bóng preview;
 * điều khiển 3 chế độ Thường / Một tay / Thả nổi.
 * Dùng chung cho InputMethodService và phần xem trước trong app cài đặt.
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
        fun onOneHandSwitchSide() {}
        fun onExitSpecialMode() {}
        fun onFloatMoved(xDp: Int, bottomDp: Int) {}
    }

    lateinit var keyboardView: KeyboardView
        private set
    private lateinit var content: LinearLayout
    private lateinit var keyboardRow: FrameLayout
    private lateinit var sidePanel: LinearLayout
    private lateinit var floatBar: FrameLayout
    private lateinit var floatGrip: View
    private lateinit var overlay: KeyPreviewOverlay
    private lateinit var btnSettings: ImageButton
    private lateinit var btnEmoji: ImageButton
    private lateinit var btnTelex: TextView
    private lateinit var btnSideSwitch: ImageButton
    private lateinit var btnSideFull: ImageButton
    private lateinit var btnFloatDock: ImageButton
    private lateinit var suggestionScroll: HorizontalScrollView
    private lateinit var suggestionContainer: LinearLayout

    var toolbarListener: ToolbarListener? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private var theme: KeyboardTheme = ThemePresets.NEON
    private var settings: KeyboardSettings? = null
    private val mode: LayoutMode get() = settings?.layoutMode ?: LayoutMode.NORMAL

    /** Chiều cao vùng trong suốt phía trên dành cho bong bóng preview. */
    var keyboardTop: Int = 0
        private set

    // vị trí thả nổi (dp), có thể thay đổi khi kéo
    private var floatXDp = 0f
    private var floatBottomDp = 120f
    private val floatBarHeight get() = dp(26f).toInt()

    // nền
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private var bgSource: Bitmap? = null       // ảnh gốc đã thu nhỏ
    private var bgBaked: Bitmap? = null        // đã cắt + phủ tối, đúng kích thước vùng phím
    private var bgBitmapKey: String? = null
    private var bgToken = 0
    private var lastDim = -1
    private var bgShader: Shader? = null
    private var bgShaderKey: String? = null
    private val srcRect = Rect()
    private val dstRect = RectF()
    private val bgRect = RectF()
    private val clipPath = Path()

    private var telexOn = true
    private var previewMode = false

    init {
        setWillNotDraw(false)
        clipChildren = false
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        content = findViewById(R.id.keyboard_content)
        keyboardRow = findViewById(R.id.keyboard_row)
        keyboardView = findViewById(R.id.keyboard_view)
        sidePanel = findViewById(R.id.side_panel)
        floatBar = findViewById(R.id.float_bar)
        floatGrip = findViewById(R.id.float_grip)
        overlay = findViewById(R.id.key_preview_overlay)
        btnSettings = findViewById(R.id.btn_settings)
        btnEmoji = findViewById(R.id.btn_emoji)
        btnTelex = findViewById(R.id.btn_telex)
        btnSideSwitch = findViewById(R.id.btn_side_switch)
        btnSideFull = findViewById(R.id.btn_side_full)
        btnFloatDock = findViewById(R.id.btn_float_dock)
        suggestionScroll = findViewById(R.id.suggestion_scroll)
        suggestionContainer = findViewById(R.id.suggestion_container)

        btnSettings.setOnClickListener { toolbarListener?.onSettingsClicked() }
        btnEmoji.setOnClickListener { toolbarListener?.onEmojiClicked() }
        btnTelex.setOnClickListener { toolbarListener?.onTelexClicked() }
        btnSideSwitch.setOnClickListener { toolbarListener?.onOneHandSwitchSide() }
        btnSideFull.setOnClickListener { toolbarListener?.onExitSpecialMode() }
        btnFloatDock.setOnClickListener { toolbarListener?.onExitSpecialMode() }
        setupFloatDrag()

        keyboardView.previewListener = object : KeyboardView.PreviewListener {
            private val tmp = RectF()
            private fun toOverlay(r: RectF): RectF {
                tmp.set(r)
                tmp.offset(
                    (content.left + keyboardRow.left + keyboardView.left).toFloat(),
                    (content.top + keyboardRow.top + keyboardView.top).toFloat()
                )
                return tmp
            }

            override fun showPreview(label: String, keyRect: RectF) = overlay.show(label, toOverlay(keyRect))
            override fun hidePreview() = overlay.hide()
            override fun showAccentPanel(items: List<String>, selected: Int, panelRect: RectF) =
                overlay.showAccentPanel(items, selected, toOverlay(panelRect))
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

    /** Dùng trong app cài đặt: không áp dụng insets điều hướng, không đẩy bàn phím nổi lên cao. */
    fun setPreviewMode(enabled: Boolean) {
        previewMode = enabled
        if (enabled) setPadding(0, 0, 0, 0)
    }

    // ============================================================ đo & đặt vị trí

    /**
     * Chiều cao = (vùng bong bóng) + (thanh kéo nếu thả nổi) + thanh công cụ + phím
     * (+ khoảng cách tới đáy khi thả nổi) + đệm thanh điều hướng.
     * Lớp overlay (match_parent) KHÔNG được quyết định chiều cao.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val innerW = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        val s = settings
        val clLp = content.layoutParams as LayoutParams
        val kbLp = keyboardView.layoutParams as LayoutParams
        val spLp = sidePanel.layoutParams as LayoutParams

        when (mode) {
            LayoutMode.NORMAL -> {
                clLp.width = ViewGroup.LayoutParams.MATCH_PARENT
                clLp.leftMargin = 0
                clLp.topMargin = keyboardTop
                kbLp.width = ViewGroup.LayoutParams.MATCH_PARENT
                kbLp.gravity = Gravity.TOP or Gravity.START
            }
            LayoutMode.ONE_HAND -> {
                val right = s?.oneHandRight ?: true
                val kbW = innerW * (s?.oneHandWidthPercent ?: 80) / 100
                clLp.width = ViewGroup.LayoutParams.MATCH_PARENT
                clLp.leftMargin = 0
                clLp.topMargin = keyboardTop
                kbLp.width = kbW
                kbLp.gravity = Gravity.TOP or (if (right) Gravity.END else Gravity.START)
                spLp.width = innerW - kbW
                spLp.gravity = if (right) Gravity.START else Gravity.END
            }
            LayoutMode.FLOATING -> {
                val fw = (innerW * 0.9f).toInt()
                val center = (innerW - fw) / 2
                val offset = dp(floatXDp).toInt().coerceIn(-center, center)
                clLp.width = fw
                clLp.leftMargin = center + offset
                clLp.topMargin = keyboardTop + floatBarHeight
                kbLp.width = ViewGroup.LayoutParams.MATCH_PARENT
                kbLp.gravity = Gravity.TOP or Gravity.START
                val fbLp = floatBar.layoutParams as LayoutParams
                fbLp.width = fw
                fbLp.leftMargin = clLp.leftMargin
                fbLp.topMargin = keyboardTop
                measureChildWithMargins(floatBar, widthMeasureSpec, 0, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), 0)
            }
        }
        measureChildWithMargins(content, widthMeasureSpec, 0, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), 0)
        var height = content.measuredHeight + clLp.topMargin + paddingTop + paddingBottom
        if (mode == LayoutMode.FLOATING && !previewMode) height += dp(floatBottomDp).toInt()
        if (mode == LayoutMode.FLOATING && previewMode) height += dp(8f).toInt()
        overlay.measure(
            MeasureSpec.makeMeasureSpec(innerW, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec((height - paddingTop - paddingBottom).coerceAtLeast(0), MeasureSpec.EXACTLY)
        )
        setMeasuredDimension(width, height)
    }

    /** Insets cho InputMethodService: vùng nào app được dùng, vùng nào nhận chạm. */
    fun fillInsets(outInsets: InputMethodService.Insets) {
        if (!isAttachedToWindow || height == 0) return
        val loc = IntArray(2)
        getLocationInWindow(loc)
        if (mode == LayoutMode.FLOATING) {
            // Ứng dụng không bị thu nhỏ: bàn phím nổi đè lên nội dung, chỉ phần bàn phím nhận chạm
            val bottom = loc[1] + height
            outInsets.contentTopInsets = bottom
            outInsets.visibleTopInsets = bottom
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
            outInsets.touchableRegion.set(
                loc[0] + content.left, loc[1] + floatBar.top,
                loc[0] + content.right, loc[1] + content.bottom
            )
        } else {
            val visibleTop = loc[1] + keyboardTop
            outInsets.contentTopInsets = visibleTop
            outInsets.visibleTopInsets = visibleTop
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
            outInsets.touchableRegion.set(0, visibleTop, width, loc[1] + height)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupFloatDrag() {
        var startRawX = 0f
        var startRawY = 0f
        var startX = 0f
        var startBottom = 0f
        floatBar.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawX = e.rawX; startRawY = e.rawY
                    startX = floatXDp; startBottom = floatBottomDp
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val innerW = width - paddingLeft - paddingRight
                    val maxX = (innerW - innerW * 0.9f) / 2f / density
                    val maxBottom = resources.displayMetrics.heightPixels * 0.55f / density
                    floatXDp = (startX + (e.rawX - startRawX) / density).coerceIn(-maxX, maxX)
                    floatBottomDp = (startBottom - (e.rawY - startRawY) / density).coerceIn(0f, maxBottom)
                    requestLayout()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    toolbarListener?.onFloatMoved(floatXDp.roundToInt(), floatBottomDp.roundToInt())
                    true
                }
                else -> false
            }
        }
    }

    // ============================================================ settings

    fun applySettings(theme: KeyboardTheme, settings: KeyboardSettings) {
        this.theme = theme
        this.settings = settings
        floatXDp = settings.floatOffsetXDp.toFloat()
        floatBottomDp = settings.floatBottomDp.toFloat()
        keyboardView.applySettings(theme, settings)
        overlay.setTheme(theme, keyboardView.currentRowHeight)
        loadBackground(settings)

        // Vùng trong suốt phía trên để bong bóng của hàng phím đầu không bị cắt
        val toolbarH = dp(44f)
        val needed = keyboardView.currentRowHeight * 1.25f - toolbarH - dp(4f) - dp(6f) + dp(4f)
        keyboardTop = if (settings.keyPopup) max(0f, needed).toInt() else 0

        sidePanel.visibility = if (settings.layoutMode == LayoutMode.ONE_HAND) View.VISIBLE else View.GONE
        floatBar.visibility = if (settings.layoutMode == LayoutMode.FLOATING) View.VISIBLE else View.GONE
        bgBaked = null
        styleToolbar()
        requestLayout()
        invalidate()
    }

    // ============================================================ background (async + baked)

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
        c.drawColor(ColorUtils.setAlphaComponent(Color.BLACK, (255 * dim).toInt()))
        return out
    }

    /** Giải phóng bộ đệm vẽ khi hệ thống thiếu RAM; sẽ tự dựng lại ở lần vẽ sau. */
    fun releaseCaches() {
        bgBaked = null
        bgShader = null
        keyboardView.releaseCaches()
    }

    // ============================================================ toolbar

    private fun styleToolbar() {
        val c = theme.toolbarColor
        val tint = ColorStateList.valueOf(c)
        btnSettings.imageTintList = tint
        btnEmoji.imageTintList = tint
        btnFloatDock.imageTintList = tint
        for (b in listOf(btnSideSwitch, btnSideFull)) {
            b.imageTintList = ColorStateList.valueOf(theme.glowColor)
            b.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ColorUtils.setAlphaComponent(theme.glowColor, 40))
                setStroke(dp(1f).toInt(), ColorUtils.setAlphaComponent(theme.glowColor, 170))
            }
        }
        floatGrip.background = GradientDrawable().apply {
            cornerRadius = dp(3f)
            setColor(ColorUtils.setAlphaComponent(theme.toolbarColor, 200))
        }
        floatBar.background = GradientDrawable().apply {
            cornerRadii = floatArrayOf(dp(16f), dp(16f), dp(16f), dp(16f), 0f, 0f, 0f, 0f)
            setColor(ColorUtils.setAlphaComponent(theme.backgroundTop, 230))
        }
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
        btnTelex.background = GradientDrawable().apply {
            cornerRadius = dp(14f)
            if (telexOn) {
                setColor(ColorUtils.setAlphaComponent(accent, 50))
                setStroke(dp(1.2f).toInt(), accent)
            } else {
                setColor(0)
                setStroke(dp(1.2f).toInt(), ColorUtils.setAlphaComponent(theme.toolbarColor, 140))
            }
        }
        btnTelex.setTextColor(if (telexOn) accent else theme.toolbarColor)
    }

    // ============================================================ suggestions (view pool)

    private val suggestionViews = ArrayList<TextView>(MAX_SUGGESTIONS)
    private val dividerViews = ArrayList<View>(MAX_SUGGESTIONS)
    private var shownSuggestions: List<String> = emptyList()
    private var highlightFirst = true

    private fun ensureSuggestionPool() {
        if (suggestionViews.isNotEmpty()) return
        val outValue = TypedValue()
        val bgRes = if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true))
            outValue.resourceId else 0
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
                if (bgRes != 0) setBackgroundResource(bgRes)
                setOnClickListener { toolbarListener?.onSuggestionClicked(text.toString()) }
            }
            suggestionViews += tv
            suggestionContainer.addView(
                tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT)
            )
        }
    }

    private fun styleSuggestions() {
        suggestionViews.forEachIndexed { i, tv ->
            tv.setTextColor(if (i == 0 && highlightFirst) theme.glowColor else theme.textColor)
        }
        dividerViews.forEach { it.setBackgroundColor(ColorUtils.setAlphaComponent(theme.toolbarColor, 60)) }
    }

    /** [words] trống → ẩn thanh gợi ý. [correction] = từ đầu là bản sửa lỗi (in đậm). */
    fun setSuggestions(words: List<String>, correction: Boolean = false) {
        if (words == shownSuggestions && suggestionViews.firstOrNull()?.paint?.isFakeBoldText == correction) return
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
            if (i == 0) { tv.paint.isFakeBoldText = correction; tv.invalidate() }
            if (i > 0) dividerViews[i - 1].visibility = if (word == null) View.GONE else View.VISIBLE
        }
        styleSuggestions()
        if (suggestionScroll.scrollX != 0) suggestionScroll.scrollTo(0, 0)
    }

    // ============================================================ drawing

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= keyboardTop) return
        val floating = mode == LayoutMode.FLOATING
        val radius = dp(22f)
        if (floating) {
            bgRect.set(
                content.left.toFloat(), floatBar.top.toFloat(),
                content.right.toFloat(), content.bottom.toFloat()
            )
            // bóng đổ mềm dưới bàn phím nổi
            for (i in 8 downTo 1) {
                shadowPaint.color = Color.argb(10, 0, 0, 0)
                val sp = dp(1.5f) * i
                canvas.drawRoundRect(bgRect.left - sp, bgRect.top - sp / 2, bgRect.right + sp,
                    bgRect.bottom + sp * 1.5f, radius + sp, radius + sp, shadowPaint)
            }
            clipPath.reset()
            clipPath.addRoundRect(bgRect, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clipPath)
        } else {
            bgRect.set(0f, keyboardTop.toFloat(), w.toFloat(), h.toFloat())
        }
        val bw = bgRect.width().toInt()
        val bh = bgRect.height().toInt()

        val src = bgSource
        if (src != null && bw > 0 && bh > 0) {
            var baked = bgBaked
            if (baked == null || baked.width != bw || baked.height != bh) {
                baked = bakeBackground(src, bw, bh)
                bgBaked = baked
            }
            canvas.drawBitmap(baked, bgRect.left, bgRect.top, null)
        } else {
            val key = "${bgRect.top}-${bgRect.bottom}-${theme.id}"
            if (bgShader == null || bgShaderKey != key) {
                bgShader = LinearGradient(
                    0f, bgRect.top, 0f, bgRect.bottom,
                    theme.backgroundTop, theme.backgroundBottom, Shader.TileMode.CLAMP
                )
                bgShaderKey = key
            }
            bgPaint.shader = bgShader
            canvas.drawRect(bgRect, bgPaint)
            bgPaint.shader = null
        }
        if (floating) canvas.restore()

        // Viền kính: sáng mép trên (theme kính) hoặc viền cong 3D quanh bàn phím nổi
        if (theme.glassHighlight || floating) {
            if (floating) {
                linePaint.style = Paint.Style.STROKE
                linePaint.strokeWidth = dp(1f)
                linePaint.color = Color.WHITE
                linePaint.shader = LinearGradient(
                    0f, bgRect.top, 0f, bgRect.bottom,
                    intArrayOf(Color.argb(200, 255, 255, 255), Color.argb(30, 255, 255, 255),
                        ColorUtils.setAlphaComponent(theme.glowColor, 150)),
                    floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
                )
                bgRect.inset(dp(0.5f), dp(0.5f))
                canvas.drawRoundRect(bgRect, radius, radius, linePaint)
                linePaint.shader = null
            } else {
                linePaint.style = Paint.Style.FILL
                linePaint.color = ColorUtils.setAlphaComponent(theme.glowColor, 90)
                canvas.drawRect(0f, bgRect.top, w.toFloat(), bgRect.top + dp(1f), linePaint)
            }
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
