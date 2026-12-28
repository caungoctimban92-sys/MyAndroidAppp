package com.vietkey.keyboard.ime

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.vietkey.keyboard.R
import com.vietkey.keyboard.prefs.KeyboardSettings
import com.vietkey.keyboard.theme.KeyboardTheme
import com.vietkey.keyboard.theme.ThemePresets
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Nhãn/biểu tượng cho phím Enter theo imeOptions của ô nhập. */
data class EnterAction(val iconRes: Int, val label: String? = null) {
    companion object {
        val DEFAULT = EnterAction(R.drawable.ic_enter)
    }
}

/**
 * View tự vẽ toàn bộ phím bằng Canvas: nhanh, mượt, dễ tùy biến theme.
 * Nền (màu/ảnh) do KeyboardRootView vẽ; view này trong suốt.
 */
class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        /** Rung/âm thanh ngay khi ngón tay chạm xuống. */
        fun onKeyDown(key: Key)
        /** Phím được "gõ" (khi nhấc tay, hoặc lặp với phím Xóa). */
        fun onKey(key: Key)
        /** Nhấn giữ phím có ký tự phụ. */
        fun onLongPressText(text: String)
        /** Nhấn giữ phím Space. */
        fun onSpaceLongPress()
        /** Vuốt ngang trên Space: số bước di chuyển con trỏ (âm = sang trái). */
        fun onCursorMove(steps: Int)
        /** Nhấn giữ phím ☺: mở cài đặt. */
        fun onEmojiLongPress() {}
        /** Giữ Xóa vừa xóa hết 1 chữ (chạm ranh giới từ) → dừng 1 nhịp để kịp nhả tay. */
        fun consumeRepeatPause(): Boolean = false
        /**
         * Chạm sát ranh giới 2 phím chữ: chọn phím nào hợp với từ đang gõ (như iPhone).
         * Trả về [alt] nếu chỉ [alt] tạo ra từ có nghĩa; mặc định giữ [primary].
         */
        fun chooseKey(primary: Key, alt: Key): Key = primary
    }

    interface PreviewListener {
        fun showPreview(label: String, keyRect: RectF)
        fun hidePreview()
        /** Menu chọn dấu khi nhấn giữ nguyên âm. [panelRect] theo tọa độ KeyboardView. */
        fun showAccentPanel(items: List<String>, selected: Int, panelRect: RectF)
        fun hideAccentPanel()
    }

    var listener: Listener? = null
    var previewListener: PreviewListener? = null

    var keyboard: Keyboard? = null
        set(value) {
            cancelAllTouches()
            field = value
            cacheValid = false
            requestLayout()
            invalidate()
        }

    var theme: KeyboardTheme = ThemePresets.NEON
        private set
    private var settings: KeyboardSettings? = null

    // Chỉ dựng lại lớp phím tĩnh khi giá trị thực sự thay đổi
    var shiftState: ShiftState = ShiftState.OFF
        set(value) { if (field != value) { field = value; invalidateKeyCache() } }

    var enterAction: EnterAction = EnterAction.DEFAULT
        set(value) { if (field != value) { field = value; invalidateKeyCache() } }

    // ---------------------------------------------------------------- static key layer cache
    /**
     * Toàn bộ phím ở trạng thái "không nhấn" được vẽ sẵn vào một Bitmap.
     * Mỗi lần chạm chỉ cần vẽ bitmap này (GPU dùng lại texture) + 1–2 phím đang nhấn,
     * thay vì vẽ lại ~35 phím mỗi khung hình.
     */
    private var keyCache: Bitmap? = null
    private var cacheValid = false

    private fun invalidateKeyCache() {
        cacheValid = false
        invalidate()
    }

    /** Giải phóng bộ nhớ đệm khi hệ thống thiếu RAM (gọi từ onTrimMemory). */
    fun releaseCaches() {
        keyCache = null // không recycle(): RenderThread có thể còn giữ khung hình trước
        cacheValid = false
        drawableCache.clear()
    }

    private fun ensureKeyCache(kb: Keyboard): Bitmap? {
        if (width <= 0 || height <= 0) return null
        var bmp = keyCache
        if (cacheValid && bmp != null && bmp.width == width && bmp.height == height) return bmp
        if (bmp == null || bmp.width != width || bmp.height != height) {
            bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            keyCache = bmp
        } else {
            bmp.eraseColor(Color.TRANSPARENT)
        }
        val c = Canvas(bmp)
        for (row in kb.rows) for (key in row) {
            if (key.type != KeyType.SPACER) drawKey(c, key, 0f)
        }
        if (theme.isCute) drawCuteDecor(c, kb)
        cacheValid = true
        return bmp
    }

    // ---------------------------------------------------------------- metrics
    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private var rowHeight = dp(BASE_ROW_HEIGHT_DP)
    private var keyGap = dp(6f)
    /** Khe dọc giữa các hàng rộng hơn khe ngang (như iPhone) → ít bấm nhầm hàng trên/dưới. */
    private var keyGapY = dp(10f)
    private var cornerRadius = dp(8f)
    private var keyOpacity = 1f
    private var showHints = false
    private var showSpaceTag = true
    private val clipPathTmp = android.graphics.Path()
    private val specPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Chữ nhỏ ở góc phím Space: "VI" khi bật Telex, "EN" khi tắt. */
    var languageTag: String = "VI"
        set(value) { if (field != value) { field = value; invalidateKeyCache() } }
    private var glassClarity = 0.75f
    private val edgeMatrix = Matrix()
    /** Viền cong 3D: sáng ở mép trên, mờ giữa, ánh màu nhấn ở mép dưới (dựng lại khi đổi theme). */
    private var edgeShader: LinearGradient? = null
    private var edgeShaderTheme: String? = null

    private fun edgeShaderFor(): LinearGradient {
        val cached = edgeShader
        if (cached != null && edgeShaderTheme == theme.id) return cached
        val g = theme.glowColor
        val shader = LinearGradient(
            0f, 0f, 0f, 1f,
            intArrayOf(
                Color.argb(200, 255, 255, 255),
                Color.argb(30, 255, 255, 255),
                Color.argb(14, 255, 255, 255),
                ColorUtils.setAlphaComponent(g, 70),
            ),
            floatArrayOf(0f, 0.35f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
        edgeShader = shader
        edgeShaderTheme = theme.id
        return shader
    }
    private var popupEnabled = true
    private val padTop get() = dp(6f)
    private val padBottom get() = dp(4f)
    private val padSide get() = dp(2.8f) // lề 2 bên nhìn thấy ≈ 6dp như iPhone (đo ảnh thật)

    val currentRowHeight: Float get() = rowHeight

    // ---------------------------------------------------------------- paints
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val normalTypeface: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    // Neon: nét vừa (semi-bold, ~600) như ảnh mẫu — không mảnh như thường, không dày như bold
    private val neonTypeface: Typeface =
        if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.SANS_SERIF, 600, false)
        else Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val tetTypeface: Typeface = Typeface.create("sans-serif", Typeface.BOLD) // chữ đậm như ảnh mẫu Tết
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) // chữ dày hơn như iPhone
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val highlightShader = LinearGradient(
        0f, 0f, 0f, 1f,
        Color.argb(56, 255, 255, 255), Color.argb(0, 255, 255, 255),
        Shader.TileMode.CLAMP
    )
    private val shaderMatrix = Matrix()
    private val tmpRect = RectF()
    private val drawableCache = HashMap<Int, Drawable>()

    // ---------------------------------------------------------------- touch state
    private val uiHandler = Handler(Looper.getMainLooper())
    private var activePointerId = -1
    private var activeKey: Key? = null
    private var longPressFired = false
    private val releaseTimes = HashMap<Key, Long>()

    private val longPressRunnable = Runnable { onLongPress() }
    private var repeatCount = 0
    private val repeatRunnable = object : Runnable {
        override fun run() {
            val key = activeKey ?: return
            listener?.onKey(key)
            repeatCount++
            // như iPhone: ~11 ký tự/giây; dừng 1 nhịp ở ranh giới từ để không lấn sang chữ trước
            val pause = listener?.consumeRepeatPause() == true
            // giữ lâu (~1,3 giây) → tăng tốc như iPhone
            val step = if (repeatCount > 15) REPEAT_FAST_MS else REPEAT_INTERVAL_MS
            uiHandler.postDelayed(this, if (pause) REPEAT_WORD_PAUSE_MS else step)
        }
    }
    private val hidePreviewRunnable = Runnable { previewListener?.hidePreview() }

    init {
        isHapticFeedbackEnabled = false
        isSoundEffectsEnabled = false
    }

    // ================================================================= config

    fun applySettings(theme: KeyboardTheme, settings: KeyboardSettings) {
        this.theme = theme
        if (theme.isGlassRain) preloadSkins(resources, GLASS_SKINS)
        this.settings = settings
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val orientationScale = if (landscape) 0.72f else 1f
        keyGap = dp(settings.keyGapDp.toFloat())
        keyGapY = dp(9.5f) * (0.75f + settings.keyGapDp / 20f) * orientationScale // khe dọc nhìn thấy ≈ 11dp như iPhone
        this.landscape = landscape
        // ước lượng theo bề ngang màn hình (trừ lề tấm kính); onMeasure tính lại theo bề ngang thật
        rowHeight = fitRowHeight(resources.displayMetrics.widthPixels - dp(12f))
        cornerRadius = dp(settings.cornerRadiusDp.toFloat())
        // Độ trong suốt kính 50–100% → mặt phím trong hơn (hệ số 1.0 → 0.5)
        glassClarity = settings.glassPercent / 100f
        // Theme kính: mặt phím trong theo thanh "Độ trong suốt kính" (90% → mặt phím chỉ còn ~20% màu gốc).
        // Theme phím đặc (Mặc định, Obsidian, Light): phím luôn đặc như iOS.
        keyOpacity = if (theme.clearLike) 1f   // Trong suốt: dùng thẳng độ trong của màu phím
        else if (theme.glassHighlight) ((1f - glassClarity) * 2f).coerceIn(0.08f, 1f)
        // Theme phím đặc (Mặc định…): phím gần như đục như iPhone (80–100%) để chữ luôn rõ;
        // phần trong suốt nằm ở tấm nền phía sau phím
        else 1f
        showHints = settings.showHints
        showSpaceTag = settings.iosBottomRow
        popupEnabled = settings.keyPopup
        drawableCache.clear()
        cacheValid = false
        requestLayout()
        invalidate()
    }

    // ================================================================= layout

    private var landscape = false

    /**
     * Chiều cao hàng theo tỷ lệ phím iPhone: mặt phím cao ≈ 1,32 × bề ngang phím
     * (trước đây cố định 56dp → phím hẹp mà cao ≈ 1,8 lần, trông dài).
     */
    private fun fitRowHeight(widthPx: Float): Float {
        if (landscape) return dp(BASE_ROW_HEIGHT_DP) * 0.72f
        val units = keyboard?.maxRowWeight?.takeIf { it > 0f } ?: 10f
        val keyW = (widthPx - padSide * 2) / units - keyGap
        val keyH = (keyW * KEY_ASPECT).coerceIn(dp(36f), dp(54f))
        return keyH + keyGapY
    }

    /** Hàng số (nếu bật) thấp hơn hàng chữ: mặt phím ≈ 84% → bàn phím không bị nặng phần trên. */
    private fun rowHeightAt(i: Int): Float {
        val kb = keyboard
        return if (i == 0 && kb != null && kb.shortFirstRow) (rowHeight - keyGapY) * NUMBER_ROW_SCALE + keyGapY else rowHeight
    }

    /** Chiều cao (px) phần phím của bảng chữ cái khi rộng [widthPx], không phụ thuộc bảng đang mở (ký hiệu, emoji). */
    fun alphaHeight(widthPx: Float, numberRow: Boolean): Float {
        val row = fitRowHeight(widthPx)
        val numbers = if (numberRow) (row - keyGapY) * NUMBER_ROW_SCALE + keyGapY else 0f
        return row * 4 + numbers + padTop + padBottom
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        if (width > 0) rowHeight = fitRowHeight(width.toFloat())
        val rows = keyboard?.rows?.size ?: 4
        var total = 0f
        for (i in 0 until rows) total += rowHeightAt(i)
        val height = (total + padTop + padBottom).toInt()
        setMeasuredDimension(width, height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutKeys()
        updateDiagScreen()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateDiagScreen()
    }

    /**
     * (chẩn đoán vkdiag) Nhãn màn hình: độ phân giải gốc của tấm màn đang bật (Display.Mode, không phụ thuộc
     * kích thước cửa sổ hay bàn phím) + dọc/ngang. Màn ngoài và màn trong của máy gập có độ phân giải gốc khác nhau.
     */
    private fun updateDiagScreen() {
        val m = runCatching { display?.mode }.getOrNull() ?: return
        val a = min(m.physicalWidth, m.physicalHeight)
        val b = max(m.physicalWidth, m.physicalHeight)
        val orient = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "ngang" else "dọc"
        TouchDiag.setScreen("${a}x$b $orient")
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        layoutKeys()
    }

    /** Gọi sau khi vị trí phím thay đổi (để vẽ lại mặt kính khúc xạ). */
    var onKeysLaidOut: (() -> Unit)? = null

    /** Bán kính bo góc phím (px). */
    val keyCornerRadius: Float get() = cornerRadius

    /**
     * Mặt phím (đã trừ khe) theo toạ độ của view: [l, t, r, b] liên tiếp.
     * Dùng cho GlassRefraction – cùng cách co mặt phím như khi vẽ.
     */
    fun keyFaces(): FloatArray {
        val kb = keyboard ?: return FloatArray(0)
        val out = ArrayList<Float>(kb.rows.sumOf { it.size } * 4)
        for (row in kb.rows) for (key in row) {
            if (key.type == KeyType.SPACER) continue
            val b = key.bounds
            out += b.left + keyGap / 2f; out += b.top + keyGapY / 2f
            out += b.right - keyGap / 2f; out += b.bottom - keyGapY / 2f
        }
        return out.toFloatArray()
    }

    private fun layoutKeys() {
        val kb = keyboard ?: return
        if (width == 0) return
        val unit = (width - padSide * 2) / kb.maxRowWeight
        var y = padTop
        for ((ri, row) in kb.rows.withIndex()) {
            val rh = rowHeightAt(ri)
            val rowWeight = row.sumOf { it.width.toDouble() }.toFloat()
            var x = padSide + (kb.maxRowWeight - rowWeight) * unit / 2f
            var ci = 0
            for (key in row) {
                key.row = kb.rows.indexOf(row)
                if (key.type != KeyType.SPACER) key.col = ci++
                val w = key.width * unit
                key.bounds.set(x, y, x + w, y + rh)
                cacheValid = false
                x += w
            }
            y += rh
        }
        onKeysLaidOut?.invoke()
    }

    // ================================================================= drawing

    override fun onDraw(canvas: Canvas) {
        val kb = keyboard ?: return
        // 1. Lớp phím tĩnh (chỉ dựng lại khi layout/theme/shift đổi)
        ensureKeyCache(kb)?.let { canvas.drawBitmap(it, 0f, 0f, null) }

        // 2. Chỉ vẽ thêm các phím đang nhấn / đang mờ dần (100ms)
        val now = SystemClock.uptimeMillis()
        var animating = false
        val iter = releaseTimes.entries.iterator()
        while (iter.hasNext()) {
            val (key, t) = iter.next()
            if (key === activeKey) continue
            val p = 1f - (now - t) / PRESS_FADE_MS.toFloat()
            if (p <= 0f) { iter.remove(); continue }
            animating = true
            drawPressOverlay(canvas, key, p)
        }
        activeKey?.let { k -> drawPressOverlay(canvas, k, 1f) }
        drawLanguageFlash(canvas)
        if (animating) postInvalidateOnAnimation()
    }

    /**
     * Bộ giao diện dùng ảnh phím (Thiên Thần, Tết, Ác Quỷ, Siêu Xe): viền/gờ tối trong ảnh làm phím trông nhỏ hơn
     * phím Neon (viền sáng sát mép) → vẽ to ra lấn bớt khe, cho cảm giác phím to như Neon.
     * Vùng chạm không đổi (vẫn theo cả ô phím).
     */
    private fun growPackKey(r: RectF) {
        if (theme.isAngel || theme.isTet || theme.isDevil || theme.isCar || theme.isXmas || theme.isCute || theme.isGlassRain) {
            // Thiên Thần: viền vàng sáng sát mép nên chỉ to ra một nửa, chừa khe như ảnh mẫu
            // Giáng Sinh: viền sáng sát mép → gần như không phóng, chừa khe rõ như ảnh mẫu
            val k = if (theme.isAngel) 0.5f else if (theme.isXmas) 0.15f else 1f
            val gx = min(dp(1.6f), keyGap * 0.42f) * k
            val gy = min(dp(2.4f), keyGapY * 0.3f) * k
            r.inset(-gx, -gy)
        }
    }

    /** Vẽ hiệu ứng nhấn chồng lên phím đã có sẵn trong cache. */
    private fun drawPressOverlay(canvas: Canvas, key: Key, press: Float) {
        if (key.type == KeyType.SPACER) return
        val r = tmpRect
        r.set(key.bounds)
        r.inset(keyGap / 2f, keyGapY / 2f)
        growPackKey(r)
        if (r.width() <= 0f || r.height() <= 0f) return
        val radius = if (theme.isGlassRain) min(r.width(), r.height()) / 2f else min(cornerRadius, min(r.width(), r.height()) / 2f)
        val pressedColor = if (key.type == KeyType.ENTER && !theme.isGlassRain)
            ColorUtils.blendARGB(theme.accentKeyColor, Color.WHITE, 0.25f) else theme.pressedKeyColor
        fillPaint.shader = null
        fillPaint.color = ColorUtils.setAlphaComponent(
            pressedColor, (Color.alpha(pressedColor) * max(keyOpacity, 0.6f) * press).toInt().coerceIn(0, 255)
        )
        canvas.drawRoundRect(r, radius, radius, fillPaint)
        if (!theme.iosPanel) drawGlow(canvas, r, radius, press)
        drawKeyContent(canvas, key, r)
    }

    /** Shift đang bật kiểu iPhone: phím trắng, mũi tên đen. */
    private val shiftLit get() = theme.iosPanel && shiftState != ShiftState.OFF

    private fun baseColorFor(key: Key): Int = when (key.type) {
        KeyType.SHIFT -> if (shiftLit) 0xF2FFFFFF.toInt() else theme.specialKeyColor
        KeyType.CHAR, KeyType.SPACE -> theme.keyColor
        KeyType.ENTER -> theme.accentKeyColor
        else -> theme.specialKeyColor
    }

    private fun textColorFor(key: Key): Int = if (theme.isTet) tetTextColor(key) else if (theme.isCar) carTextColor(key)
        else if (theme.isNeon) neonColor(key)
        else if (theme.isCute) cuteTextColor(key)
        else if (theme.isGlassRain) theme.textColor
        else if (theme.isXmas) (if (key.type == KeyType.MODE || key.type == KeyType.ENTER || key.type == KeyType.SHIFT ||
            key.type == KeyType.DELETE || key.type == KeyType.EMOJI_NAV) Color.WHITE else 0xFF1E1E1E.toInt())
        else when (key.type) {
        KeyType.CHAR, KeyType.SPACE -> theme.textColor
        KeyType.ENTER -> theme.accentTextColor
        KeyType.SHIFT -> if (shiftLit) 0xFF111114.toInt() else if (shiftState != ShiftState.OFF) theme.glowColor else theme.specialTextColor
        else -> theme.specialTextColor
    }

    private fun carTextColor(key: Key): Int = when {
        key.type == KeyType.ENTER || key.type == KeyType.SHIFT || key.type == KeyType.DELETE -> 0xFF151515.toInt()
        key.type == KeyType.MODE || key.type == KeyType.SPACE || key.type == KeyType.EMOJI_NAV -> 0xFFF5C842.toInt()
        key.type == KeyType.CHAR && key.label.length == 1 && key.label[0].isDigit() -> 0xFFF5C842.toInt()
        else -> Color.WHITE
    }

    /** Tết: chữ kem trên phím đỏ, đỏ sẫm trên phím kem/vàng; Enter mũi tên vàng; Shift bật → vàng. */
    private fun tetTextColor(key: Key): Int = when {
        key.type == KeyType.ENTER -> TET_GOLD
        key.type == KeyType.SHIFT -> if (shiftState != ShiftState.OFF) TET_GOLD else TET_CREAM
        key.type == KeyType.SPACE -> TET_DARK
        furOf(key) == Fur.RED -> TET_CREAM
        else -> TET_DARK
    }

    private fun withOpacity(color: Int, factor: Float): Int {
        val a = (Color.alpha(color) * factor).toInt().coerceIn(0, 255)
        return ColorUtils.setAlphaComponent(color, a)
    }

    private fun drawKey(canvas: Canvas, key: Key, press: Float) {
        val r = tmpRect
        r.set(key.bounds)
        r.inset(keyGap / 2f, keyGapY / 2f)
        growPackKey(r)
        if (r.width() <= 0f || r.height() <= 0f) return
        val radius = min(cornerRadius, min(r.width(), r.height()) / 2f)
        if (theme.isAngel) {
            drawAngelKey(canvas, key, r, radius, press)
            drawKeyContent(canvas, key, r)
            return
        }
        if (theme.isTet) {
            drawTetKey(canvas, key, r, radius)
            drawKeyContent(canvas, key, r)
            return
        }
        if (theme.isNeon) {
            drawNeonKey(canvas, key, r, radius)
            drawKeyContent(canvas, key, r)
            return
        }
        if (theme.isCute) {
            drawCuteKey(canvas, key, r)
            drawKeyContent(canvas, key, r)
            return
        }
        if (theme.isGlassRain) {
            drawGlassRainKey(canvas, key, r)
            drawKeyContent(canvas, key, r)
            return
        }
        if (theme.isDevil || theme.isCar || theme.isXmas) {
            drawDevilKey(canvas, key, r, radius)
            drawKeyContent(canvas, key, r)
            return
        }

        // 1. Bóng đổ
        theme.keyShadowColor?.let { shadow ->
            fillPaint.shader = null
            // phím kính: bóng mảnh & nhạt hơn (không tạo dải tối dày ở đáy phím)
            val glass = theme.glassHighlight
            fillPaint.color = withOpacity(shadow, keyOpacity * (if (glass) 0.6f else 1f))
            val off = if (glass) dp(0.8f) else dp(1.2f)
            r.offset(0f, off)
            canvas.drawRoundRect(r, radius, radius, fillPaint)
            r.offset(0f, -off)
        }

        // 2. Mặt phím (pha màu nhấn theo tiến độ animation 100ms)
        val base = baseColorFor(key)
        val pressedColor = if (key.type == KeyType.ENTER)
            ColorUtils.blendARGB(base, Color.WHITE, 0.25f) else theme.pressedKeyColor
        val fill = if (press > 0f) ColorUtils.blendARGB(base, pressedColor, press) else base
        fillPaint.shader = null
        fillPaint.color = withOpacity(fill, keyOpacity)
        canvas.drawRoundRect(r, radius, radius, fillPaint)

        // 3. Vệt sáng mặt kính
        if (theme.glassHighlight) {
            shaderMatrix.setScale(1f, r.height() * 0.65f)
            shaderMatrix.postTranslate(0f, r.top)
            highlightShader.setLocalMatrix(shaderMatrix)
            highlightPaint.shader = highlightShader
            highlightPaint.alpha = (255 * keyOpacity).toInt().coerceIn(40, 255)
            canvas.drawRoundRect(r, radius, radius, highlightPaint)
        }

        // 4. Viền: theme kính dùng viền cong 3D (gradient dọc), theme khác dùng viền phẳng
        if (theme.glassHighlight) {
            // Viền kính 2,5D mảnh & tinh tế:
            //  - gờ cong bên trong: sáng mềm ở mép trên, sẫm mềm ở mép dưới (thay đường tối cứng);
            //  - viền ngoài 0,6dp: sáng ở đỉnh → gần trong suốt ở thân;
            //  - vệt phản chiếu mảnh góc trên-trái.
            drawGlassBevel(canvas, r, radius)
            val sw = dp(0.6f)
            edgeMatrix.setScale(1f, r.height())
            edgeMatrix.postTranslate(0f, r.top)
            val shader = edgeShaderFor()
            shader.setLocalMatrix(edgeMatrix)
            strokePaint.shader = shader
            strokePaint.strokeWidth = sw
            strokePaint.alpha = 205
            r.inset(sw / 2f, sw / 2f)
            canvas.drawRoundRect(r, radius, radius, strokePaint)
            r.inset(-sw / 2f, -sw / 2f)
            strokePaint.shader = null
            strokePaint.alpha = 255
            drawGlassSpecular(canvas, r, radius)
        } else theme.borderColor?.let { border ->
            val sw = dp(theme.borderWidthDp)
            strokePaint.strokeWidth = sw
            strokePaint.shader = null
            strokePaint.color = withOpacity(border, max(keyOpacity, 0.5f))
            r.inset(sw / 2f, sw / 2f)
            canvas.drawRoundRect(r, radius, radius, strokePaint)
            r.inset(-sw / 2f, -sw / 2f)
        }

        // 5. Viền phát sáng khi chạm (Glow)
        if (press > 0f && !theme.iosPanel) drawGlow(canvas, r, radius, press)

        // 6. Nội dung phím
        drawKeyContent(canvas, key, r)
    }

    // ================================================================= giao diện Thiên thần

    private var angelWingL: Bitmap? = null
    private var angelWingR: Bitmap? = null
    private val angelPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val angelRect = RectF()

    private val glossPath = android.graphics.Path()
    /** Phím vẽ bằng ảnh tách từ ảnh mẫu (0 = tự vẽ). Enter: có mũi tên sẵn khi là Enter thường. */
    private fun angelBakedRes(key: Key): Int = when {
        keyboard?.mode == KeyboardMode.EMOJI -> 0
        key.type == KeyType.SPACE -> R.drawable.angel_space
        key.type == KeyType.DELETE -> R.drawable.angel_delete
        key.type == KeyType.SHIFT -> if (shiftState == ShiftState.OFF) R.drawable.angel_shift else R.drawable.angel_shift_blank
        key.type == KeyType.ENTER -> if (enterHasBakedArrow) R.drawable.angel_enter else R.drawable.angel_enter_blank
        else -> 0
    }
    private val enterHasBakedArrow get() = enterAction.label == null && enterAction.iconRes == R.drawable.ic_enter

    /** Phím đã có sẵn biểu tượng trong ảnh (Xoá, Enter thường, Shift tắt, emoji Ác quỷ) → không vẽ đè icon. */
    private fun angelIconBaked(key: Key): Boolean = (theme.isAngel || theme.isDevil || theme.isCar || theme.isXmas || theme.isCute || theme.isGlassRain) && keyboard?.mode != KeyboardMode.EMOJI &&
        (key.type == KeyType.DELETE || (key.type == KeyType.ENTER && enterHasBakedArrow) ||
            (key.type == KeyType.SHIFT && shiftState == ShiftState.OFF) ||
            ((theme.isDevil || theme.isCar || theme.isXmas) && key.type == KeyType.EMOJI))

    /** Ảnh phím của bộ giao diện: dùng chung cho mọi bàn phím (cả bản xem trước) → đổi qua lại không giải nén lại. */
    private fun angelBmp(name: String, res: Int): Bitmap? = SKIN_CACHE.get(res) ?: runCatching {
        BitmapFactory.decodeResource(resources, res)
    }.getOrNull()?.also { SKIN_CACHE.put(res, it) }

    private var angelHaloBmp: Bitmap? = null
    private fun angelHalo(): Bitmap? = angelHaloBmp ?: runCatching {
        BitmapFactory.decodeResource(resources, R.drawable.angel_halo)
    }.getOrNull()?.also { angelHaloBmp = it }

    private fun angelWings(): Pair<Bitmap, Bitmap>? {
        if (angelWingL == null) runCatching {
            angelWingL = BitmapFactory.decodeResource(resources, R.drawable.angel_wing_l)
            angelWingR = BitmapFactory.decodeResource(resources, R.drawable.angel_wing_r)
        }
        val l = angelWingL ?: return null
        val rr = angelWingR ?: return null
        return l to rr
    }

    /** Phím kính trắng sữa, viền vàng ánh kim, hào quang nhỏ phía trên & đôi cánh nhỏ ở 2 góc dưới (như ảnh mẫu). */
    private fun drawAngelKey(canvas: Canvas, key: Key, r: RectF, radius: Float, press: Float) {
        val op = keyOpacity.coerceIn(0.35f, 1f)
        val bakedRes = angelBakedRes(key)
        if (bakedRes != 0) {
            angelBmp("k$bakedRes", bakedRes)?.let { sp ->
                theme.keyShadowColor?.let {
                    fillPaint.shader = null; fillPaint.color = withOpacity(it, op * 0.45f)
                    r.offset(0f, dp(0.8f)); canvas.drawRoundRect(r, radius, radius, fillPaint); r.offset(0f, -dp(0.8f))
                }
                // phím lấy nguyên từ ảnh mẫu: Space (khung hoa văn + cánh lớn), Xoá, Enter
                angelPaint.alpha = 255
                canvas.drawBitmap(sp, null, r, angelPaint)
                if (press > 0f) { fillPaint.color = Color.argb((60 * press).toInt(), 255, 255, 255); canvas.drawRoundRect(r, radius, radius, fillPaint) }
                return
            }
        }
        // 1. bóng rất nhẹ, sát phím (như ảnh mẫu: phím kính nổi nhẹ, không có gờ dày)
        theme.keyShadowColor?.let {
            fillPaint.shader = null
            fillPaint.color = withOpacity(it, op * 0.45f)
            r.offset(0f, dp(0.8f)); canvas.drawRoundRect(r, radius, radius, fillPaint); r.offset(0f, -dp(0.8f))
        }
        // 2. mặt kính TRONG: lớp trắng rất mỏng, nhìn xuyên thấy nền (trong hơn ở dưới)
        val face = if (press > 0f) ColorUtils.blendARGB(Color.argb(70, 255, 255, 255), theme.pressedKeyColor, press)
            // Shift / Xoá / Enter: kính vàng ấm như ảnh mẫu
            else if (key.type == KeyType.ENTER || key.type == KeyType.SHIFT || key.type == KeyType.DELETE) Color.argb(150, 255, 232, 178)
            else Color.argb(78, 226, 236, 246) // kính ánh xanh bạc như ảnh mẫu
        val a = Color.alpha(face)
        fillPaint.shader = LinearGradient(0f, r.top, 0f, r.bottom,
            ColorUtils.setAlphaComponent(face, min(255, a + 30)), ColorUtils.setAlphaComponent(face, (a * 0.55f).toInt()),
            Shader.TileMode.CLAMP)
        fillPaint.color = Color.BLACK
        fillPaint.alpha = (255 * op).toInt()
        canvas.drawRoundRect(r, radius, radius, fillPaint)
        // 3. vệt bóng kính hình lưỡi liềm ở góc trên bên trái (như ảnh mẫu)
        val ins = dp(1.6f)
        canvas.save()
        angelRect.set(r.left + ins, r.top + ins, r.right - ins, r.bottom - ins)
        glossPath.reset(); glossPath.addRoundRect(angelRect, radius - ins, radius - ins, android.graphics.Path.Direction.CW)
        canvas.clipPath(glossPath)
        angelRect.set(r.left - r.width() * 0.25f, r.top - r.height() * 0.55f, r.left + r.width() * 0.62f, r.top + r.height() * 0.3f)
        fillPaint.shader = LinearGradient(r.left, r.top, r.left + r.width() * 0.5f, r.top + r.height() * 0.3f,
            Color.argb(210, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP)
        canvas.drawOval(angelRect, fillPaint)
        canvas.restore()
        fillPaint.shader = null
        fillPaint.alpha = 255
        // 4. viền vàng MẢNH + chỉ trắng rất mảnh bên trong
        val sw = dp(0.9f)
        strokePaint.shader = LinearGradient(0f, r.top, 0f, r.bottom, ANGEL_GOLD, ANGEL_GOLD_POS, Shader.TileMode.CLAMP)
        strokePaint.strokeWidth = sw
        strokePaint.alpha = 255
        r.inset(sw / 2f, sw / 2f); canvas.drawRoundRect(r, radius, radius, strokePaint); r.inset(-sw / 2f, -sw / 2f)
        strokePaint.shader = null
        strokePaint.color = Color.argb(150, 255, 255, 255)
        strokePaint.strokeWidth = dp(0.5f)
        val ii = dp(1.5f)
        angelRect.set(r.left + ii, r.top + ii, r.right - ii, r.bottom - ii)
        canvas.drawRoundRect(angelRect, radius - ii, radius - ii, strokePaint)
        // 5. trang trí (không vẽ ở bàn phím emoji / phím quá thấp)
        if (keyboard?.mode == KeyboardMode.EMOJI || r.height() < dp(26f)) return
        val wings = angelWings() ?: return
        val (wl, wr) = wings
        if (key.type == KeyType.SPACE) {
            val h = r.height() * 0.66f
            val w = h * wl.width / wl.height
            angelPaint.alpha = 215
            angelRect.set(r.centerX() - w - dp(2f), r.centerY() - h / 2f, r.centerX() - dp(2f), r.centerY() + h / 2f)
            canvas.drawBitmap(wl, null, angelRect, angelPaint)
            angelRect.set(r.centerX() + dp(2f), r.centerY() - h / 2f, r.centerX() + w + dp(2f), r.centerY() + h / 2f)
            canvas.drawBitmap(wr, null, angelRect, angelPaint)
            return
        }
        val isDigit = key.type == KeyType.CHAR && key.label.length == 1 && key.label[0].isDigit()
        if (isDigit) {
            // phím số: lấp lánh như ảnh mẫu (không hào quang)
            drawSparkle(canvas, r.right - r.width() * 0.22f, r.top + r.height() * 0.2f, r.width() * 0.1f)
            drawSparkle(canvas, r.left + r.width() * 0.2f, r.bottom - r.height() * 0.24f, r.width() * 0.08f)
            drawSparkle(canvas, r.right - r.width() * 0.2f, r.bottom - r.height() * 0.2f, r.width() * 0.06f)
            return
        }
        // hào quang: dùng đúng hình hào quang tách từ ảnh mẫu (vòng vàng chanh nhạt phát sáng, đặt chéo).
        // Phím chữ: góc trên bên phải; phím chức năng: giữa phía trên (xoay lại cho nằm ngang).
        val corner = key.type == KeyType.CHAR
        val halo = angelHalo() ?: return
        val hw = r.width() * (if (corner) 0.34f else 0.36f)
        val hh = hw * halo.height / halo.width
        val hcx = if (corner) r.left + r.width() * 0.765f else r.centerX()
        val hcy = r.top + r.height() * (if (corner) 0.175f else 0.15f)
        angelRect.set(hcx - hw / 2f, hcy - hh / 2f, hcx + hw / 2f, hcy + hh / 2f)
        canvas.save()
        if (!corner) canvas.rotate(-20f, hcx, hcy)
        angelPaint.alpha = 255
        // vẽ 2 lớp: mặt phím trắng sữa sáng hơn ảnh mẫu → hào quang cần đậm hơn một chút cho rõ
        canvas.drawBitmap(halo, null, angelRect, angelPaint)
        canvas.drawBitmap(halo, null, angelRect, angelPaint)
        canvas.restore()
        if (corner) {
            drawSparkle(canvas, r.right - r.width() * 0.13f, r.top + r.height() * 0.36f, r.width() * 0.045f)
            drawSparkle(canvas, r.left + r.width() * 0.13f, r.top + r.height() * 0.4f, r.width() * 0.03f)
        }
        // cánh nhỏ 2 góc dưới
        // to & rõ như ảnh mẫu (~1/3 chiều cao phím mỗi bên)
        // lông vũ ở 2 góc dưới: tách đúng từ ảnh mẫu, to rõ (~30% bề ngang phím mỗi bên)
        val fl = angelBmp("fl", R.drawable.angel_feather_l) ?: wl
        val fr = angelBmp("fr", R.drawable.angel_feather_r) ?: wr
        val unitW = min(r.width(), r.height() / 1.2f) // phím rộng (Shift, Enter) vẫn giữ cỡ lông như phím chữ
        val w = unitW * 0.32f
        val h = w * fl.height / fl.width
        val by = r.bottom - r.height() * 0.07f
        angelPaint.alpha = 255
        angelRect.set(r.left + unitW * 0.07f, by - h, r.left + unitW * 0.07f + w, by)
        canvas.drawBitmap(fl, null, angelRect, angelPaint)
        angelRect.set(r.right - unitW * 0.07f - w, by - h, r.right - unitW * 0.07f, by)
        canvas.drawBitmap(fr, null, angelRect, angelPaint)
    }

    // ================================================================= giao diện Neon

    private val neonHsv = FloatArray(3)

    /**
     * Màu neon theo vị trí như ảnh mẫu: 2 hàng trên xanh lá → vàng → cam → đỏ (trái → phải),
     * 2 hàng dưới xanh ngọc → xanh dương → tím → hồng.
     */
    private fun neonColorAt(xFrac: Float, rowIdx: Int, rows: Int): Int {
        val t = xFrac.coerceIn(0f, 1f)
        val fromBottom = rows - 1 - rowIdx
        var h = when {
            fromBottom <= 0 -> interp(t, NEON_BOTTOM)          // hàng dưới cùng: xanh dương → tím → hồng
            fromBottom == 1 -> interp(t, NEON_ZROW)            // hàng Z: xanh ngọc → xanh dương → tím → hồng đỏ
            fromBottom == 2 -> 130f - 130f * t                 // hàng A: xanh lá → vàng → đỏ
            else -> 130f - 112f * t                            // hàng số & Q: xanh lá → vàng → cam
        }
        if (h >= 360f) h -= 360f
        if (h < 0f) h += 360f
        neonHsv[0] = h; neonHsv[1] = 0.68f; neonHsv[2] = 1f
        return Color.HSVToColor(neonHsv)
    }

    /** Nội suy tuyến tính theo các mốc (t, hue). */
    private fun interp(t: Float, pts: FloatArray): Float {
        var i = 0
        while (i + 3 < pts.size && t > pts[i + 2]) i += 2
        val t0 = pts[i]; val h0 = pts[i + 1]; val t1 = pts[i + 2]; val h1 = pts[i + 3]
        return h0 + (h1 - h0) * ((t - t0) / (t1 - t0)).coerceIn(0f, 1f)
    }

    private fun neonColor(key: Key, xFrac: Float = (key.bounds.centerX() / width.coerceAtLeast(1))): Int =
        neonColorAt(xFrac, key.row, keyboard?.rows?.size ?: 5)

    private fun drawNeonKey(canvas: Canvas, key: Key, r: RectF, radius: Float) {
        // mặt phím đen
        fillPaint.shader = null
        fillPaint.color = Color.rgb(4, 4, 10) // mặt phím đen tuyền như ảnh mẫu
        canvas.drawRoundRect(r, radius, radius, fillPaint)
        val sw = dp(1.8f)
        val inset = sw / 2f
        angelRect.set(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset)
        val c = neonColor(key)
        if (key.type == KeyType.SPACE) {
            // phím cách: viền chuyển màu theo chiều ngang (tím → hồng như ảnh mẫu)
            val w = width.coerceAtLeast(1).toFloat()
            strokePaint.shader = LinearGradient(r.left, 0f, r.right, 0f,
                neonColor(key, r.left / w), neonColor(key, r.right / w), Shader.TileMode.CLAMP)
        } else {
            strokePaint.shader = null
            strokePaint.color = c
        }
        // đo trên ảnh mẫu: quầng 4 cạnh rất nhẹ (~35%, ~5dp); cạnh đáy sáng mạnh hắt xuống ~8dp
        canvas.save()
        // quầng chỉ toả RA NGOÀI, mặt phím bên trong giữ đen tuyền
        glossPath.reset(); glossPath.addRoundRect(r, radius, radius, android.graphics.Path.Direction.CW)
        canvas.clipOutPath(glossPath)
        strokePaint.strokeWidth = sw
        strokePaint.alpha = 90
        strokePaint.setShadowLayer(dp(2.5f), 0f, 0f, ColorUtils.setAlphaComponent(c, 110))
        canvas.drawRoundRect(angelRect, radius, radius, strokePaint)
        canvas.restore()
        canvas.save()
        canvas.clipRect(r.left + radius * 0.6f, r.bottom - dp(2f), r.right - radius * 0.6f, r.bottom + dp(12f))
        strokePaint.strokeWidth = sw * 1.3f
        strokePaint.alpha = 230
        strokePaint.setShadowLayer(dp(2.8f), 0f, dp(2f), ColorUtils.setAlphaComponent(c, 245))
        canvas.drawRoundRect(angelRect, radius, radius, strokePaint)
        canvas.restore()
        strokePaint.clearShadowLayer()
        strokePaint.alpha = 255
        strokePaint.strokeWidth = sw
        canvas.drawRoundRect(angelRect, radius, radius, strokePaint)
        strokePaint.shader = null
    }

    // ================================================================= giao diện Ác quỷ

    /** Ảnh phím tách từ ảnh mẫu Ác quỷ. */
    private fun devilRes(key: Key): Int = if (theme.isCar) carRes(key) else if (theme.isXmas) xmasRes(key) else when {
        keyboard?.mode == KeyboardMode.EMOJI -> if (key.type == KeyType.SPACE) R.drawable.devil_space else R.drawable.devil_num
        key.type == KeyType.SPACE -> R.drawable.devil_space
        key.type == KeyType.DELETE -> R.drawable.devil_delete
        key.type == KeyType.SHIFT -> if (shiftState == ShiftState.OFF) R.drawable.devil_shift else R.drawable.devil_shift_blank
        key.type == KeyType.ENTER -> if (enterHasBakedArrow) R.drawable.devil_enter else R.drawable.devil_enter_blank
        key.type == KeyType.EMOJI -> R.drawable.devil_emoji
        key.type == KeyType.MODE || key.type == KeyType.EMOJI_NAV -> R.drawable.devil_mode
        key.type == KeyType.CHAR && key.label.length == 1 && key.label[0].isDigit() -> R.drawable.devil_num
        else -> R.drawable.devil_key // phím chữ: kính đen, lửa dưới chân
    }

    /** Ảnh phím tách từ ảnh mẫu Giáng Sinh; phím chữ/số xen kẽ trơn, bông tuyết, nhựa ruồi như ảnh mẫu. */
    private fun xmasRes(key: Key): Int {
        val v = (key.col * 7 + key.row * 3) % 8 // 0..4 trơn, 5..6 tuyết, 7 nhựa ruồi
        val digit = key.type == KeyType.CHAR && key.label.length == 1 && key.label[0].isDigit()
        return when {
            keyboard?.mode == KeyboardMode.EMOJI -> if (key.type == KeyType.SPACE) R.drawable.xmas_space else R.drawable.xmas_key
            key.type == KeyType.SPACE -> R.drawable.xmas_space
            key.type == KeyType.DELETE -> R.drawable.xmas_delete
            key.type == KeyType.SHIFT -> if (shiftState == ShiftState.OFF) R.drawable.xmas_shift else R.drawable.xmas_shift_blank
            key.type == KeyType.ENTER -> if (enterHasBakedArrow) R.drawable.xmas_enter else R.drawable.xmas_enter_blank
            key.type == KeyType.EMOJI -> R.drawable.xmas_emoji
            key.type == KeyType.MODE || key.type == KeyType.EMOJI_NAV -> R.drawable.xmas_mode
            digit -> when (v) { 5, 6 -> R.drawable.xmas_num_snow; 7 -> R.drawable.xmas_num_holly; else -> R.drawable.xmas_num }
            else -> when (v) { 5, 6 -> R.drawable.xmas_key_snow; 7 -> R.drawable.xmas_key_holly; else -> R.drawable.xmas_key }
        }
    }

    /** Ảnh phím tách từ ảnh mẫu Siêu xe. */
    private fun carRes(key: Key): Int = when {
        keyboard?.mode == KeyboardMode.EMOJI -> if (key.type == KeyType.SPACE) R.drawable.car_space else R.drawable.car_num
        key.type == KeyType.SPACE -> R.drawable.car_space
        key.type == KeyType.DELETE -> R.drawable.car_delete
        key.type == KeyType.SHIFT -> if (shiftState == ShiftState.OFF) R.drawable.car_shift else R.drawable.car_enter_blank
        key.type == KeyType.ENTER -> if (enterHasBakedArrow) R.drawable.car_enter else R.drawable.car_enter_blank
        key.type == KeyType.EMOJI -> R.drawable.car_emoji
        key.type == KeyType.MODE || key.type == KeyType.EMOJI_NAV -> R.drawable.car_num
        key.type == KeyType.CHAR && key.label.length == 1 && key.label[0].isDigit() -> R.drawable.car_num
        else -> R.drawable.car_key
    }

    private fun drawDevilKey(canvas: Canvas, key: Key, r: RectF, radius: Float) {
        val b = angelBmp("d" + devilRes(key), devilRes(key)) ?: return
        fillPaint.shader = null
        fillPaint.color = 0x66000000
        r.offset(0f, dp(1f)); canvas.drawRoundRect(r, radius, radius, fillPaint); r.offset(0f, -dp(1f))
        angelPaint.alpha = 255
        canvas.drawBitmap(b, null, r, angelPaint)
    }

    // ================================================================= giao diện Cute

    private val isDigitKey: (Key) -> Boolean = { it.type == KeyType.CHAR && it.label.length == 1 && it.label[0].isDigit() }

    /** Ảnh phím tách từ ảnh mẫu Cute; phím trắng/số hồng xen 3 & 2 vân lông cho tự nhiên. */
    private fun cuteRes(key: Key): Int {
        val v = (key.col * 7 + key.row * 3) % 3
        return when {
            keyboard?.mode == KeyboardMode.EMOJI -> if (key.type == KeyType.SPACE) R.drawable.cute_space else R.drawable.cute_key
            key.type == KeyType.SPACE -> R.drawable.cute_space
            key.type == KeyType.DELETE -> R.drawable.cute_delete
            key.type == KeyType.SHIFT -> if (shiftState == ShiftState.OFF) R.drawable.cute_shift else R.drawable.cute_shift_blank
            key.type == KeyType.ENTER -> if (enterHasBakedArrow) R.drawable.cute_enter else R.drawable.cute_enter_blank
            key.type == KeyType.EMOJI -> R.drawable.cute_emoji
            key.type == KeyType.MODE || key.type == KeyType.EMOJI_NAV -> R.drawable.cute_mode
            isDigitKey(key) -> if (v == 2) R.drawable.cute_num2 else R.drawable.cute_num
            else -> when (v) { 1 -> R.drawable.cute_key2; 2 -> R.drawable.cute_key3; else -> R.drawable.cute_key }
        }
    }

    /** Ảnh phím Cute có lề 7px quanh mặt phím (mép lông mềm + bóng đổ sẵn) → vẽ tràn ra đúng phần lề. */
    private fun drawCuteKey(canvas: Canvas, key: Key, r: RectF) {
        val res = cuteRes(key)
        val b = angelBmp("c$res", res) ?: return
        val mx = r.width() * CUTE_MARGIN / (b.width - 2 * CUTE_MARGIN)
        val my = r.height() * CUTE_MARGIN / (b.height - 2 * CUTE_MARGIN)
        angelRect.set(r.left - mx, r.top - my, r.right + mx, r.bottom + my)
        angelPaint.alpha = 255
        canvas.drawBitmap(b, null, angelRect, angelPaint)
    }

    /** Nơ hồng chéo góc Shift & Xoá, tim lông hai bên hàng A…L (như ảnh mẫu). */
    private fun drawCuteDecor(c: Canvas, kb: Keyboard) {
        if (kb.mode != KeyboardMode.ALPHA) return
        val bow = angelBmp("cute_bow", R.drawable.cute_bow)
        val heart = angelBmp("cute_heart", R.drawable.cute_heart)
        for (row in kb.rows) {
            for (key in row) if (bow != null && (key.type == KeyType.SHIFT || key.type == KeyType.DELETE)) {
                val r = tmpRect; r.set(key.bounds); r.inset(keyGap / 2f, keyGapY / 2f); growPackKey(r)
                val w = min(r.height() * 0.62f, r.width() * 0.55f); val h = w * bow.height / bow.width
                val cx = r.right - w * 0.18f; val cy = r.top + h * 0.12f
                c.save(); c.rotate(-12f, cx, cy)
                angelRect.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                c.drawBitmap(bow, null, angelRect, angelPaint); c.restore()
            }
            val first = row.firstOrNull { it.type != KeyType.SPACER } ?: continue
            val last = row.lastOrNull { it.type != KeyType.SPACER } ?: continue
            if (heart == null || first.type != KeyType.CHAR || isDigitKey(first)) continue
            val gapL = first.bounds.left + keyGap / 2f
            val gapR = width - (last.bounds.right - keyGap / 2f)
            if (gapL < dp(9f) || gapR < dp(9f)) continue
            val hw = min(min(gapL, gapR) * 0.78f, dp(16f)); val hh = hw * heart.height / heart.width
            val cy = first.bounds.centerY()
            for ((cx, rot) in listOf(gapL / 2f to 12f, width - gapR / 2f to -12f)) {
                c.save(); c.rotate(rot, cx, cy)
                angelRect.set(cx - hw / 2f, cy - hh / 2f, cx + hw / 2f, cy + hh / 2f)
                c.drawBitmap(heart, null, angelRect, angelPaint); c.restore()
            }
        }
    }

    /** Chữ hồng thêu trên phím trắng; chỉ trắng viền hồng trên phím số / 123; trắng trên phím đỏ. */
    private fun cuteTextColor(key: Key): Int = when {
        key.type == KeyType.SPACE || key.type == KeyType.EMOJI -> CUTE_PINK
        key.type == KeyType.CHAR && !isDigitKey(key) && keyboard?.mode != KeyboardMode.EMOJI -> CUTE_PINK
        else -> CUTE_WHITE
    }

    private val cuteTypeface: Typeface by lazy {
        runCatching { Typeface.createFromAsset(context.assets, "fonts/nunito.ttf") }.getOrDefault(tetTypeface)
    }

    /** Vân chỉ chéo (nhân lên màu chữ) cho chữ thêu. */
    private var cuteStitch: Bitmap? = null
    private fun cuteStitchShader(color: Int, top: Float, bottom: Float): Shader {
        val n = max(4, dp(2.4f).toInt())
        val bmp = cuteStitch ?: Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888).also { b ->
            val cv = Canvas(b); cv.drawColor(Color.WHITE)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = n * 0.38f; this.color = Color.rgb(214, 214, 214) }
            // vạch chéo liền mạch khi lát
            for (o in -1..1) cv.drawLine(o * n.toFloat(), n.toFloat(), o * n + n.toFloat(), 0f, p)
            cuteStitch = b
        }
        val stitch = android.graphics.BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        val light = ColorUtils.blendARGB(color, Color.WHITE, 0.16f)
        val dark = ColorUtils.blendARGB(color, Color.BLACK, 0.12f)
        val vert = LinearGradient(0f, top, 0f, bottom, intArrayOf(light, color, dark), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        return android.graphics.ComposeShader(vert, stitch, android.graphics.PorterDuff.Mode.MULTIPLY)
    }

    /** Chữ thêu nổi: bóng đổ mềm, viền chỉ đậm, mặt chữ vân chỉ chéo sáng trên tối dưới. */
    private fun drawCuteText(canvas: Canvas, text: String, cx: Float, cy: Float) {
        val fillColor = textPaint.color
        val white = fillColor == CUTE_WHITE
        val ts = textPaint.textSize
        val top = cy + textPaint.ascent() * 0.72f; val bottom = cy + textPaint.descent() * 0.2f
        textPaint.style = Paint.Style.STROKE
        textPaint.strokeJoin = Paint.Join.ROUND
        if (white) {
            // chỉ trắng viền hồng như phím số ảnh mẫu
            textPaint.strokeWidth = max(dp(1.4f), ts * 0.11f)
            textPaint.color = CUTE_EDGE
            textPaint.setShadowLayer(dp(1.3f), 0f, dp(0.9f), 0x665A2837)
        } else {
            textPaint.strokeWidth = max(dp(0.8f), ts * 0.045f)
            textPaint.color = ColorUtils.blendARGB(fillColor, Color.BLACK, 0.3f)
            textPaint.setShadowLayer(dp(1.3f), 0f, dp(1f), 0x735A2837)
        }
        canvas.drawText(text, cx, cy, textPaint)
        textPaint.clearShadowLayer()
        // mép trên sáng (gờ chỉ nổi)
        textPaint.style = Paint.Style.FILL
        textPaint.color = if (white) 0xFFFFFFFF.toInt() else ColorUtils.blendARGB(fillColor, Color.WHITE, 0.45f)
        canvas.drawText(text, cx, cy - max(0.6f, ts * 0.025f), textPaint)
        textPaint.color = fillColor
        textPaint.shader = cuteStitchShader(fillColor, top, bottom)
        canvas.drawText(text, cx, cy, textPaint)
        textPaint.shader = null
    }

    // ================================================================= giao diện Thủy Tinh

    /** Màu giọt phím chữ như ảnh mẫu: vàng hổ phách, xanh nước biển, xanh ngọc nhạt, còn lại thủy tinh trong. */
    private fun glassRes(key: Key): Int = when {
        keyboard?.mode == KeyboardMode.EMOJI -> if (key.type == KeyType.SPACE) R.drawable.glass_space else R.drawable.glass_key_clear
        key.type == KeyType.SPACE -> R.drawable.glass_space
        key.type == KeyType.DELETE -> R.drawable.glass_delete
        key.type == KeyType.SHIFT -> if (shiftState == ShiftState.OFF) R.drawable.glass_shift else R.drawable.glass_shift_blank
        key.type == KeyType.ENTER -> if (enterHasBakedArrow) R.drawable.glass_enter else R.drawable.glass_enter_blank
        key.type == KeyType.EMOJI -> R.drawable.glass_emoji
        key.type == KeyType.MODE || key.type == KeyType.EMOJI_NAV -> R.drawable.glass_mode
        key.type == KeyType.CHAR && keyboard?.mode == KeyboardMode.ALPHA && key.label.length == 1 -> when (key.label[0].uppercaseChar()) {
            'R', 'T', 'S', 'H', 'J', 'Z', 'X' -> R.drawable.glass_key_yellow
            'W', 'O', 'D', 'B' -> R.drawable.glass_key_blue
            'Q', 'E', 'Y', 'F', 'P' -> R.drawable.glass_key_aqua
            else -> R.drawable.glass_key_clear
        }
        else -> R.drawable.glass_key_clear
    }

    /** Phím có biểu tượng in sẵn trong ảnh → kéo dãn ở hai dải gần mép, không kéo qua biểu tượng. */
    private fun glassBakedIcon(res: Int) = res == R.drawable.glass_shift || res == R.drawable.glass_delete || res == R.drawable.glass_enter

    private val glassShadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glassSrc = android.graphics.Rect()
    private val glassDst = RectF()
    private val glassXs = IntArray(6); private val glassXd = FloatArray(6)
    private val glassYs = IntArray(6); private val glassYd = FloatArray(6)

    /**
     * Giọt thủy tinh: bóng đổ mềm + ảnh giọt kéo dãn kiểu 9 mảnh (giữ nguyên mép cong & vệt sáng),
     * chỉ vẽ một lần vào lớp phím đệm sẵn (keyCache) nên không tốn gì lúc gõ.
     */
    private fun drawGlassRainKey(canvas: Canvas, key: Key, r: RectF) {
        val res = glassRes(key)
        val b = angelBmp("g$res", res) ?: return
        val rad = min(r.width(), r.height()) / 2f
        glassShadow.color = 0x38784830
        glassShadow.maskFilter = glassBlur ?: android.graphics.BlurMaskFilter(dp(3.5f), android.graphics.BlurMaskFilter.Blur.NORMAL).also { glassBlur = it }
        r.offset(0f, dp(2.6f)); canvas.drawRoundRect(r, rad, rad, glassShadow); r.offset(0f, -dp(2.6f))
        val baked = glassBakedIcon(res)
        val sc = min(r.width() / b.width, r.height() / b.height)
        val nx = glassAxis(b.width, r.width(), sc, if (baked) 0.18f else 0.5f, if (baked) 0.82f else 0.5f, glassXs, glassXd)
        val ny = glassAxis(b.height, r.height(), sc, if (baked) 0.2f else 0.5f, if (baked) 0.8f else 0.5f, glassYs, glassYd)
        angelPaint.alpha = 255
        for (i in 0 until nx - 1) for (j in 0 until ny - 1) {
            if (glassXs[i + 1] <= glassXs[i] || glassYs[j + 1] <= glassYs[j]) continue
            glassSrc.set(glassXs[i], glassYs[j], glassXs[i + 1], glassYs[j + 1])
            glassDst.set(r.left + glassXd[i], r.top + glassYd[j], r.left + glassXd[i + 1], r.top + glassYd[j + 1])
            canvas.drawBitmap(b, glassSrc, glassDst, angelPaint)
        }
    }
    private var glassBlur: android.graphics.MaskFilter? = null

    /**
     * Chia một chiều ảnh thành các mảnh: phóng đều theo [s]; nếu ô phím còn dư thì kéo dãn 1 cột/hàng điểm ảnh
     * ở vị trí [a] (và [b] nếu khác) để lấp phần dư. Trả về số mốc cắt.
     */
    private fun glassAxis(src: Int, dst: Float, s: Float, a: Float, b: Float, cs: IntArray, cd: FloatArray): Int {
        val extra = dst - src * s
        if (extra <= 0.5f) { cs[0] = 0; cs[1] = src; cd[0] = 0f; cd[1] = dst; return 2 }
        val ia = (src * a).toInt().coerceIn(1, src - 2)
        val ib = (src * b).toInt().coerceIn(ia, src - 2)
        if (ia == ib) {
            cs[0] = 0; cs[1] = ia; cs[2] = ia + 1; cs[3] = src
            cd[0] = 0f; cd[1] = ia * s; cd[2] = cd[1] + s + extra; cd[3] = dst
            return 4
        }
        cs[0] = 0; cs[1] = ia; cs[2] = ia + 1; cs[3] = ib; cs[4] = ib + 1; cs[5] = src
        cd[0] = 0f; cd[1] = ia * s; cd[2] = cd[1] + s + extra / 2f; cd[3] = cd[2] + (ib - ia - 1) * s
        cd[4] = cd[3] + s + extra / 2f; cd[5] = dst
        return 6
    }

    // ================================================================= giao diện Tết

    private enum class Fur { RED, CREAM, GOLD }
    private val tetSrc = android.graphics.Rect()
    private val tetDst = RectF()

    private fun tetSkin(@Suppress("UNUSED_PARAMETER") name: String, res: Int): Bitmap? = angelBmp(name, res)

    /** Màu lông của phím: đỏ / kem / vàng xen kẽ như ảnh mẫu; số & phím chức năng màu vàng. */
    private fun furOf(key: Key): Fur = when (key.type) {
        KeyType.SHIFT, KeyType.ENTER -> Fur.RED
        KeyType.DELETE, KeyType.MODE, KeyType.EMOJI -> Fur.GOLD
        KeyType.CHAR -> if (key.label.length == 1 && key.label[0].isDigit()) Fur.GOLD
            else if (keyboard?.mode == KeyboardMode.EMOJI) Fur.CREAM
            else when (key.col % 3) { 0 -> Fur.RED; 1 -> Fur.CREAM; else -> Fur.GOLD }
        else -> Fur.CREAM
    }

    private fun drawTetKey(canvas: Canvas, key: Key, r: RectF, radius: Float) {
        // bóng đỏ sẫm mềm dưới phím
        fillPaint.shader = null
        fillPaint.color = withOpacity(theme.keyShadowColor ?: 0, 1f)
        r.offset(0f, dp(1.6f)); canvas.drawRoundRect(r, radius, radius, fillPaint); r.offset(0f, -dp(1.6f))
        val emojiMode = keyboard?.mode == KeyboardMode.EMOJI
        if (key.type == KeyType.EMOJI) {
            // phím emoji: đầu kỳ lân, giữ tỉ lệ, căn giữa
            val b = tetSkin("emoji", R.drawable.tet_key_emoji) ?: return
            val s = min(r.width() / b.width, r.height() / b.height)
            val w = b.width * s; val h = b.height * s
            tetDst.set(r.centerX() - w / 2f, r.centerY() - h / 2f, r.centerX() + w / 2f, r.centerY() + h / 2f)
            canvas.drawBitmap(b, null, tetDst, tetPaint)
            return
        }
        if (key.type == KeyType.SPACE && !emojiMode) {
            tetSkin("space", R.drawable.tet_key_space)?.let { drawSliced(canvas, it, r, 0.36f) }
            return
        }
        val b = when (furOf(key)) {
            Fur.RED -> tetSkin("red", R.drawable.tet_key_red)
            Fur.CREAM -> tetSkin("cream", R.drawable.tet_key_cream)
            Fur.GOLD -> tetSkin("gold", R.drawable.tet_key_gold)
        } ?: return
        drawSliced(canvas, b, r, 0.45f)
    }

    private val tetPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /**
     * Vẽ ảnh phím theo 3 lát: 2 đầu giữ tỉ lệ theo chiều cao, phần giữa lặp lại (phản chiếu xen kẽ)
     * → phím rộng (Space, Enter, Shift) không bị kéo méo lông. Phím hẹp: ghép nửa trái + nửa phải.
     */
    private fun drawSliced(canvas: Canvas, b: Bitmap, r: RectF, cap: Float) {
        val s = r.height() / b.height
        val capSrc = (b.width * cap).toInt()
        val capW = capSrc * s
        if (capW * 2f >= r.width()) {
            val halfSrc = (r.width() / 2f / s).toInt().coerceIn(1, b.width / 2)
            tetSrc.set(0, 0, halfSrc, b.height); tetDst.set(r.left, r.top, r.centerX() + 0.5f, r.bottom)
            canvas.drawBitmap(b, tetSrc, tetDst, tetPaint)
            tetSrc.set(b.width - halfSrc, 0, b.width, b.height); tetDst.set(r.centerX() - 0.5f, r.top, r.right, r.bottom)
            canvas.drawBitmap(b, tetSrc, tetDst, tetPaint)
            return
        }
        tetSrc.set(0, 0, capSrc, b.height); tetDst.set(r.left, r.top, r.left + capW, r.bottom)
        canvas.drawBitmap(b, tetSrc, tetDst, tetPaint)
        tetSrc.set(b.width - capSrc, 0, b.width, b.height); tetDst.set(r.right - capW, r.top, r.right, r.bottom)
        canvas.drawBitmap(b, tetSrc, tetDst, tetPaint)
        // giữa: lát giữa ảnh, lặp & phản chiếu xen kẽ
        val midSrcW = (b.width - 2 * capSrc).coerceAtLeast(1)
        val tileW = midSrcW * s
        val x0 = r.left + capW - 0.5f
        val x1 = r.right - capW + 0.5f
        canvas.save()
        canvas.clipRect(x0, r.top, x1, r.bottom)
        var x = x0
        var flip = false
        tetSrc.set(capSrc, 0, capSrc + midSrcW, b.height)
        while (x < x1) {
            tetDst.set(x, r.top, x + tileW + 0.5f, r.bottom)
            if (flip) {
                canvas.save(); canvas.scale(-1f, 1f, tetDst.centerX(), 0f)
                canvas.drawBitmap(b, tetSrc, tetDst, tetPaint); canvas.restore()
            } else canvas.drawBitmap(b, tetSrc, tetDst, tetPaint)
            x += tileW
            flip = !flip
        }
        canvas.restore()
    }

    private val sparklePath = android.graphics.Path()

    /** Ngôi sao 4 cánh nhỏ lấp lánh (trang trí Thiên thần). */
    private fun drawSparkle(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val t = size * 0.22f
        sparklePath.reset()
        sparklePath.moveTo(cx, cy - size); sparklePath.lineTo(cx + t, cy - t); sparklePath.lineTo(cx + size, cy)
        sparklePath.lineTo(cx + t, cy + t); sparklePath.lineTo(cx, cy + size); sparklePath.lineTo(cx - t, cy + t)
        sparklePath.lineTo(cx - size, cy); sparklePath.lineTo(cx - t, cy - t); sparklePath.close()
        fillPaint.shader = null
        fillPaint.color = ANGEL_HALO
        fillPaint.setShadowLayer(dp(2f), 0f, 0f, ANGEL_HALO_GLOW)
        canvas.drawPath(sparklePath, fillPaint)
        fillPaint.clearShadowLayer()
    }

    private fun drawGlow(canvas: Canvas, r: RectF, radius: Float, press: Float) {
        run {
            for (i in 3 downTo 1) {
                val spread = dp(1.6f) * i
                glowPaint.strokeWidth = spread
                glowPaint.color = ColorUtils.setAlphaComponent(
                    theme.glowColor, (press * 70f / i).toInt().coerceIn(0, 255)
                )
                tmpGlow.set(r)
                tmpGlow.inset(-spread / 2f, -spread / 2f)
                canvas.drawRoundRect(tmpGlow, radius + spread / 2f, radius + spread / 2f, glowPaint)
            }
            strokePaint.shader = null
            strokePaint.strokeWidth = dp(1.4f)
            strokePaint.color = ColorUtils.setAlphaComponent(theme.glowColor, (press * 230).toInt())
            canvas.drawRoundRect(r, radius, radius, strokePaint)
        }

    }

    private val tmpGlow = RectF()

    /** Vệt phản chiếu cong ở góc trên-trái + dải khúc xạ sáng mờ sát đáy (kính lỏng). */
    /** Gờ cong 2,5D bên trong mặt phím: dải sáng mềm ở trên, dải sẫm mềm ở dưới. */
    private fun drawGlassBevel(canvas: Canvas, r: RectF, radius: Float) {
        clipPathTmp.reset()
        clipPathTmp.addRoundRect(r, radius, radius, android.graphics.Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPathTmp)
        val top = dp(5f)
        bandPaint.shader = LinearGradient(0f, r.top, 0f, r.top + top,
            Color.argb(70, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawRect(r.left, r.top, r.right, r.top + top, bandPaint)
        val bot = dp(4f)
        bandPaint.shader = LinearGradient(0f, r.bottom - bot, 0f, r.bottom,
            Color.TRANSPARENT, Color.argb(38, 0, 0, 0), Shader.TileMode.CLAMP)
        canvas.drawRect(r.left, r.bottom - bot, r.right, r.bottom, bandPaint)
        canvas.restore()
    }

    private fun drawGlassSpecular(canvas: Canvas, r: RectF, radius: Float) {
        clipPathTmp.reset()
        clipPathTmp.addRoundRect(r, radius, radius, android.graphics.Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPathTmp)
        val inset = dp(1f)
        val endX = r.left + r.width() * 0.5f
        specPaint.strokeWidth = dp(0.7f)
        specPaint.shader = LinearGradient(r.left, 0f, endX, 0f,
            intArrayOf(Color.TRANSPARENT, Color.argb(190, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.25f, 1f), Shader.TileMode.CLAMP)
        val rr = (radius - inset).coerceAtLeast(0f)
        tmpGlow.set(r.left + inset, r.top + inset, r.left + inset + 2 * rr, r.top + inset + 2 * rr)
        canvas.drawArc(tmpGlow, 185f, 85f, false, specPaint)
        canvas.drawLine(r.left + inset + rr, r.top + inset, endX, r.top + inset, specPaint)
        val bandH = dp(6f)
        bandPaint.shader = LinearGradient(0f, r.bottom - bandH, 0f, r.bottom,
            Color.TRANSPARENT, Color.argb(34, 255, 255, 255), Shader.TileMode.CLAMP)
        canvas.drawRect(r.left, r.bottom - bandH, r.right, r.bottom, bandPaint)
        canvas.restore()
    }

    private fun drawKeyContent(canvas: Canvas, key: Key, r: RectF) {
        if (angelIconBaked(key)) return
        val color = textColorFor(key)
        val iconRes = iconFor(key)
        if (iconRes != 0) {
            if (theme.isAngel) {
                // như ảnh mẫu: icon trắng có viền vàng (vẽ bóng vàng hơi to hơn phía sau)
                drawIcon(canvas, iconRes, r, ANGEL_TEXT_EDGE, 1.14f)
                drawIcon(canvas, iconRes, r, Color.WHITE)
            } else drawIcon(canvas, iconRes, r, color)
            return
        }
        val label = displayLabel(key)
        if (key.type == KeyType.SPACE && showSpaceTag && keyboard?.mode != KeyboardMode.EMOJI) {
            hintPaint.color = ColorUtils.setAlphaComponent(color, 140)
            hintPaint.textSize = rowHeight * 0.19f
            if (theme.isGlassRain) canvas.drawText(languageTag, r.right - r.height() * 0.42f, r.bottom - r.height() * 0.24f, hintPaint)
            else canvas.drawText(languageTag, r.right - dp(8f), r.bottom - dp(7f), hintPaint)
        }
        if (theme.isNeon && key.type == KeyType.SPACE && keyboard?.mode != KeyboardMode.EMOJI && label.isEmpty()) {
            // như ảnh mẫu: tên bàn phím giữa phím cách, chữ đậm tím → hồng
            textPaint.typeface = tetTypeface
            textPaint.clearShadowLayer()
            textPaint.textSize = rowHeight * 0.3f
            val t = "Vie-KeyBoard"
            val tw = textPaint.measureText(t)
            if (tw > r.width() - dp(30f)) textPaint.textSize *= (r.width() - dp(30f)) / tw
            val w2 = textPaint.measureText(t)
            textPaint.shader = LinearGradient(r.centerX() - w2 / 2f, 0f, r.centerX() + w2 / 2f, 0f,
                Color.rgb(176, 110, 255), Color.rgb(236, 96, 214), Shader.TileMode.CLAMP)
            textPaint.color = Color.WHITE
            canvas.drawText(t, r.centerX(), r.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint)
            textPaint.shader = null
            return
        }
        if (label.isEmpty()) return

        val emoji = keyboard?.mode == KeyboardMode.EMOJI && key.type == KeyType.CHAR

        textPaint.color = color
        // phím kính trên hình nền: bóng mờ quanh chữ trắng để đọc rõ cả trên vùng ảnh sáng
        // Trong suốt: chữ trắng đậm + bóng nhẹ như iPhone
        textPaint.isFakeBoldText = false
        textPaint.typeface = if (theme.isCute && !emoji) cuteTypeface else if (theme.isTet || theme.isAngel || theme.isDevil || theme.isCar || theme.isGlassRain) tetTypeface else if (theme.isNeon) neonTypeface else normalTypeface
        if (theme.isDevil && !emoji) textPaint.setShadowLayer(dp(4f), 0f, 0f, 0xE6FF3A12.toInt())
        else if (theme.isNeon && !emoji) textPaint.clearShadowLayer() // chữ neon nét, không quầng
        else if (theme.isTet && !emoji && furOf(key) == Fur.RED) textPaint.setShadowLayer(dp(1.5f), 0f, dp(0.8f), 0x995A0000.toInt())
        else if (theme.id.endsWith("_img")) {
            if (theme.isDark) textPaint.setShadowLayer(dp(3f), 0f, dp(0.8f), 0xB3000000.toInt())
            else textPaint.setShadowLayer(dp(2.5f), 0f, 0f, 0xCCFFFFFF.toInt())
        }
        else textPaint.clearShadowLayer()
        textPaint.textSize = when {
            emoji -> rowHeight * 0.46f
            key.type == KeyType.SPACE -> rowHeight * 0.27f
            key.type == KeyType.ENTER -> rowHeight * 0.30f
            label.length == 1 -> rowHeight * 0.42f * (if (key.bounds.height() < rowHeight - 1f) 0.88f else 1f)
            else -> rowHeight * 0.29f
        }
        if (key.type == KeyType.SPACE) {
            textPaint.color = ColorUtils.setAlphaComponent(color, (Color.alpha(color) * 0.75f).toInt())
        }
        val maxWidth = r.width() - dp(6f)
        // Một ký tự (m, w…) không vừa phím hẹp (bàn phím xem trước) → thu nhỏ chữ, không thêm "…"
        if (label.length <= 2 && maxWidth > 0f) {
            val w = textPaint.measureText(label)
            if (w > maxWidth) textPaint.textSize = textPaint.textSize * maxWidth / w
        }
        val text = if (label.length <= 2) label else ellipsize(label, maxWidth)
        val cx = r.centerX()
        val cy = r.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        if (theme.isAngel && !emoji) {
            // chữ trắng viền vàng + bóng ấm nhẹ (như ảnh mẫu)
            val fillColor = textPaint.color
            textPaint.style = Paint.Style.STROKE
            textPaint.strokeJoin = Paint.Join.ROUND
            textPaint.strokeWidth = max(dp(0.8f), textPaint.textSize * 0.04f)
            textPaint.color = ColorUtils.setAlphaComponent(ANGEL_TEXT_EDGE, Color.alpha(fillColor))
            textPaint.setShadowLayer(dp(1.6f), 0f, dp(0.8f), 0x66784E14)
            canvas.drawText(text, cx, cy, textPaint)
            textPaint.style = Paint.Style.FILL
            textPaint.clearShadowLayer()
            textPaint.color = fillColor
        }
        if (theme.isCute && !emoji && key.type != KeyType.SPACE) {
            drawCuteText(canvas, text, cx, r.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f)
        } else canvas.drawText(text, cx, cy, textPaint)

        // Ký tự phụ ở góc trên bên phải
        val hint = key.hint
        if (hint != null && showHints && keyboard?.mode == KeyboardMode.ALPHA) {
            hintPaint.color = theme.hintColor
            hintPaint.textSize = rowHeight * 0.21f
            canvas.drawText(hint, r.right - dp(4f), r.top + dp(2.5f) + hintPaint.textSize, hintPaint)
        }
    }

    private fun ellipsize(text: String, maxWidth: Float): String {
        if (textPaint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && textPaint.measureText(text, 0, end) + textPaint.measureText("…") > maxWidth) end--
        return text.substring(0, end) + "…"
    }

    private fun displayLabel(key: Key): String = when (key.type) {
        // như iPhone: mặt phím luôn in hoa (tuỳ chọn); chữ gõ ra vẫn theo Shift
        KeyType.CHAR -> if (key.isLetter && (shiftState != ShiftState.OFF || settings?.upperLabels != false)) key.label.uppercase() else key.label
        KeyType.ENTER -> enterAction.label ?: ""
        else -> key.label
    }

    private fun iconFor(key: Key): Int = when (key.type) {
        KeyType.SHIFT -> when (shiftState) {
            ShiftState.OFF -> R.drawable.ic_shift
            ShiftState.SHIFT -> R.drawable.ic_shift_on
            ShiftState.CAPS -> R.drawable.ic_caps_lock
        }
        KeyType.DELETE -> R.drawable.ic_backspace
        KeyType.EMOJI -> R.drawable.ic_emoji
        KeyType.ENTER -> if (enterAction.label == null) enterAction.iconRes else 0
        else -> 0
    }

    private fun drawIcon(canvas: Canvas, res: Int, r: RectF, color: Int, scale: Float = 1f) {
        val d = drawableCache.getOrPut(res) {
            ContextCompat.getDrawable(context, res)!!.mutate()
        }
        d.setTint(color)
        val size = (min(r.height(), r.width()) * 0.48f * scale).toInt()
        val left = (r.centerX() - size / 2f).toInt()
        val top = (r.centerY() - size / 2f).toInt()
        d.setBounds(left, top, left + size, top + size)
        d.draw(canvas)
    }

    // ================================================================= touch

    /**
     * Ngón tay chạm thường thấp hơn điểm mắt nhắm (nhất là ngón cái) → nâng điểm chạm lên một chút
     * (Gboard/iPhone cũng bù như vậy). Sau đó, nếu điểm chạm sát mép phím chữ bên cạnh, hỏi IME xem
     * phím nào ra từ có nghĩa.
     */
    private fun findKey(rawX: Float, rawY: Float): Key? {
        // bù theo thói quen chạm của chính người dùng (học dần), ban đầu ≈ nâng 3dp
        val y = rawY - rowHeight * biasY.coerceIn(-0.05f, 0.25f)
        val x = rawX - keyUnitW() * biasX.coerceIn(-0.15f, 0.15f)
        val key = findKeyExact(x, y) ?: return null
        if (key.type != KeyType.CHAR || !key.isLetter || keyboard?.mode != KeyboardMode.ALPHA) return key
        val alt = neighbourNear(key, x, y) ?: return key
        InputStats.borderTap()
        TouchDiag.add(TouchDiag.M.BORDER_DOWN)
        val chosen = listener?.chooseKey(key, alt) ?: key
        downHow = if (chosen === key) "ranh giới, giữ ${key.label}" else "ranh giới→${chosen.label} (từ điển)"
        diagBorder = true
        diagAlt = chosen !== key
        return chosen
    }

    // ---- học thói quen chạm: mỗi người chạm lệch tâm phím theo một kiểu riêng (thường thấp hơn,
    // hơi lệch về phía tay cầm). Ghi lại độ lệch của các lần gõ chữ, trung bình trượt → dịch vùng chạm theo.
    private val touchPrefs = context.getSharedPreferences("touch_model", Context.MODE_PRIVATE)
    private var biasX = touchPrefs.getFloat("bx", 0f)
    private var biasY = touchPrefs.getFloat("by", TOUCH_LIFT)
    private var learnTaps = 0
    private val touchResetListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { sp, k ->
        if (k == "gen") { biasX = sp.getFloat("bx", 0f); biasY = sp.getFloat("by", TOUCH_LIFT); touchDirty = false }
    }.also { touchPrefs.registerOnSharedPreferenceChangeListener(it) }
    private var downRawX = 0f
    private var downRawY = 0f
    /** Phím nhận được lúc chạm xuống (để chỉ học thói quen chạm từ những lần gõ gọn, không trượt). */
    private var downKey: Key? = null
    /** Thời điểm sự kiện chạm gần nhất (để đo độ trễ xử lý phím). */
    private var touchEventTime = 0L
    /** Lần chạm này đã được tính "ngón lăn nhẹ nhưng vẫn giữ đúng phím". */
    private var rollCounted = false
    /** Ngưỡng chạm chuẩn của Android (px): di chuyển quá mức này trước khi đủ 380 ms = lăn/trượt, không phải giữ. */
    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    /** Ngưỡng huỷ nhấn giữ: nhỏ hơn giữa ngưỡng chạm chuẩn và 4dp (lăn đầu ngón tại chỗ chỉ dịch vài dp). */
    private val lpSlop = TouchRules.longPressSlop(touchSlop, resources.displayMetrics.density)
    /** Điểm neo để đo di chuyển cho nhấn giữ: chỗ chạm xuống, hoặc chỗ ngón tay vừa trượt sang phím mới. */
    private var lpAnchorX = 0f
    private var lpAnchorY = 0f
    /** Nhấn giữ của phím đang chạm đã bị huỷ vì ngón tay di chuyển. */
    private var lpCanceled = false
    /** Thời điểm chạm xuống (để thống kê thời gian giữ ngón tay của lần chạm thường). */
    private var downEventTime = 0L
    /** Lần nhấc tay gần nhất (để nhận ra màn hình báo "nhấc rồi chạm lại" tức thì khi ngón tay lăn). */
    private var lastUpTime = -1000L
    private var lastUpX = 0f
    private var lastUpY = 0f
    /** Vị trí hiện tại của ngón đang gõ (để nhận ra "ngón thứ hai" do màn hình tách một đầu ngón). */
    private var curX = 0f
    private var curY = 0f
    // ---- nhật ký chạm (vktouch)
    private var downHow = ""
    private var maxDx = 0f
    private var maxDy = 0f
    private var lpState = ""
    // ---- chẩn đoán (vkdiag): lần chạm này rơi vào dải mép / từ điển đã đổi sang phím bên cạnh
    private var diagBorder = false
    private var diagAlt = false
    // ---- chẩn đoán (vkdiag): lần chạm kết thúc vì đâu, vào lúc nào (thời điểm của CHÍNH sự kiện kết thúc)
    private var diagEnd = TouchDiag.End.UP
    private var diagEndTime = 0L

    private fun keyUnitW(): Float {
        val kb = keyboard ?: return 0f
        return if (kb.maxRowWeight > 0f) (width - padSide * 2) / kb.maxRowWeight else 0f
    }

    private fun learnTouch(key: Key) {
        if (key.type != KeyType.CHAR || !key.isLetter || keyboard?.mode != KeyboardMode.ALPHA) return
        // ngón tay đã trượt sang phím khác → điểm chạm không nói gì về thói quen chạm phím này
        if (key !== downKey) return
        val b = key.bounds
        if (b.width() <= 0f || rowHeight <= 0f) return
        val fx = ((downRawX - b.centerX()) / keyUnitW().coerceAtLeast(1f)).coerceIn(-0.5f, 0.5f)
        // điểm chạm thật so với tâm phím đã chọn (tính cả phần bù hiện tại)
        val fy = ((downRawY - b.centerY()) / rowHeight).coerceIn(-0.5f, 0.5f)
        biasX += (fx - biasX) * TOUCH_LEARN_RATE
        biasY += (fy - biasY) * TOUCH_LEARN_RATE
        touchDirty = true
        if (++learnTaps % 40 == 0) saveTouchModel()
    }

    /** Bàn phím này đã học thêm từ lần nạp/lưu gần nhất. Bàn phím xem trước trong app chưa học gì
     *  thì KHÔNG được ghi (nếu không sẽ đè giá trị cũ của nó lên dữ liệu bàn phím thật vừa học). */
    private var touchDirty = false

    fun saveTouchModel() {
        if (!touchDirty) return
        touchDirty = false
        touchPrefs.edit().putFloat("bx", biasX).putFloat("by", biasY).apply()
    }

    /** Xoá thói quen chạm đã học (cùng lúc với "Xoá dữ liệu đã học"). */
    fun resetTouchModel() {
        biasX = 0f; biasY = TOUCH_LIFT
        touchDirty = true
        saveTouchModel()
    }

    /** Phím chữ kề bên nếu điểm chạm nằm trong dải mép (≈ 30% ngang / 28% dọc) phía nó. */
    private fun neighbourNear(key: Key, x: Float, y: Float): Key? {
        val b = key.bounds
        val w = b.width(); val h = b.height()
        val fx = (x - b.left) / w; val fy = (y - b.top) / h
        // độ "lấn" sang mỗi phía (0 = giữa phím, 1 = sát mép)
        val sideX = if (fx < 0.5f) (0.5f - fx) * 2f else (fx - 0.5f) * 2f
        val sideY = if (fy < 0.5f) (0.5f - fy) * 2f else (fy - 0.5f) * 2f
        val probeX: Float; val probeY: Float
        if (sideX >= sideY) {
            if (sideX < 0.40f) return null
            probeX = if (fx < 0.5f) b.left - w * 0.3f else b.right + w * 0.3f; probeY = b.centerY()
        } else {
            if (sideY < 0.44f) return null
            probeX = x; probeY = if (fy < 0.5f) b.top - h * 0.3f else b.bottom + h * 0.3f
        }
        val n = findKeyExact(probeX, probeY) ?: return null
        return n.takeIf { it !== key && it.type == KeyType.CHAR && it.isLetter }
    }

    private fun findKeyExact(x: Float, y: Float): Key? {
        val kb = keyboard ?: return null
        if (kb.rows.isEmpty()) return null
        var rowIndex = kb.rows.size - 1
        var acc = padTop
        for (i in kb.rows.indices) { acc += rowHeightAt(i); if (y < acc) { rowIndex = i; break } }
        val row = kb.rows[rowIndex]
        var best: Key? = null
        var bestDist = Float.MAX_VALUE
        for (key in row) {
            if (key.type == KeyType.SPACER) continue
            if (x >= key.bounds.left && x < key.bounds.right) return key
            val d = min(abs(x - key.bounds.left), abs(x - key.bounds.right))
            if (d < bestDist) { bestDist = d; best = key }
        }
        return best
    }

    // ---------------------------------------------------------------- gestures
    private enum class Gesture { NONE, SPACE_SWIPE, ACCENT_PANEL }

    private var gesture = Gesture.NONE
    private var downX = 0f
    private var swipeAnchorX = 0f
    private var accentItems: List<String> = emptyList()
    private var accentIndex = 0
    private var accentItemWidth = 0f
    private val accentPanelRect = RectF()

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        InputStats.beginEvent(SystemClock.uptimeMillis()) // đo: thời gian chờ hàng đợi / xử lý (vkstat)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                TouchDiag.add(TouchDiag.M.TOUCH_DOWN)
                val idx0 = event.actionIndex
                val nx = event.getX(idx0); val ny = event.getY(idx0)
                val unit = keyUnitW()
                // Màn cảm ứng báo nhiễu khi đầu ngón lăn / biến dạng tại chỗ → bỏ qua, không sinh thêm ký tự:
                //  - "nhấc rồi chạm lại" tức thì, ngay chỗ cũ (ra thêm g, hoặc h nếu điểm chạm đã lệch qua ranh giới);
                //  - "ngón thứ hai" ngay sát ngón đang gõ (bị hiểu là gõ hai ngón → chốt g rồi nhận phím mới).
                if (event.actionMasked == MotionEvent.ACTION_DOWN && activeKey == null &&
                    TouchRules.isChatter(event.eventTime - lastUpTime, kotlin.math.hypot(nx - lastUpX, ny - lastUpY), unit)) {
                    TouchLog.chatter(findKeyExact(nx, ny)?.label ?: "?", event.eventTime - lastUpTime,
                        kotlin.math.hypot(nx - lastUpX, ny - lastUpY) / density)
                    TouchDiag.add(TouchDiag.M.FILTER_CHATTER)
                    return true
                }
                if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && activeKey != null &&
                    TouchRules.isSplitPointer(event.eventTime - downEventTime, kotlin.math.hypot(nx - curX, ny - curY), unit)) {
                    TouchLog.split(activeKey?.label ?: "?", event.eventTime - downEventTime, kotlin.math.hypot(nx - curX, ny - curY) / density)
                    TouchDiag.add(TouchDiag.M.FILTER_SPLIT)
                    return true
                }
                touchEventTime = event.eventTime
                diagEnd = if (event.actionMasked == MotionEvent.ACTION_DOWN) TouchDiag.End.MISSED_UP else TouchDiag.End.OTHER_FINGER
                diagEndTime = event.eventTime
                // Gõ nhanh 2 ngón: ngón trước được "nhả" (commit) ngay khi ngón sau chạm
                if (activeKey != null) releaseActive(commit = true)
                rollCounted = false
                val idx = event.actionIndex
                activePointerId = event.getPointerId(idx)
                val x = event.getX(idx)
                downRawX = x
                downRawY = event.getY(idx)
                downKey = null
                downEventTime = event.eventTime
                lpAnchorX = x; lpAnchorY = downRawY; lpCanceled = false
                curX = x; curY = downRawY
                downHow = "chính xác"; maxDx = 0f; maxDy = 0f; lpState = ""
                diagBorder = false; diagAlt = false
                findKey(x, downRawY)?.let {
                    downX = x
                    swipeAnchorX = x
                    downKey = it
                    pressKey(it, fresh = true)
                }
                if (downKey == null) TouchDiag.add(TouchDiag.M.NO_KEY)
            }
            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(activePointerId)
                if (idx >= 0) {
                    curX = event.getX(idx); curY = event.getY(idx)
                    maxDx = max(maxDx, abs(curX - downRawX)); maxDy = max(maxDy, abs(curY - downRawY))
                    onPointerMove(curX, curY)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == activePointerId) {
                    touchEventTime = event.eventTime
                    lastUpTime = event.eventTime
                    lastUpX = event.getX(event.actionIndex); lastUpY = event.getY(event.actionIndex)
                    diagEnd = TouchDiag.End.UP; diagEndTime = event.eventTime
                    releaseActive(commit = true)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                diagEnd = TouchDiag.End.CANCEL; diagEndTime = event.eventTime
                releaseActive(commit = false)
            }
        }
        return true
    }

    private fun onPointerMove(x: Float, y: Float) {
        val current = activeKey ?: return
        // Ngón tay đã di chuyển rõ (vượt ngưỡng chạm chuẩn) khi nhấn giữ chưa kích hoạt → đây là lăn/trượt,
        // không phải giữ: huỷ nhấn giữ (G lăn sang H không ra "&"). Đứng yên vẫn nhấn giữ như cũ.
        // Không áp dụng: phím lặp (Xoá), bảng chọn dấu đã mở, nhấn giữ đã kích hoạt; vuốt Space tự huỷ riêng.
        if (gesture == Gesture.NONE && !longPressFired && !lpCanceled && !current.isRepeatable &&
            TouchRules.movedBeyondSlop(x - lpAnchorX, y - lpAnchorY, lpSlop)) {
            uiHandler.removeCallbacks(longPressRunnable)
            lpCanceled = true
            lpState = "huỷ (dịch ${"%.0f".format(max(abs(x - lpAnchorX), abs(y - lpAnchorY)) / density)}dp)"
            if (current.hint != null || accentVariantsFor(current).isNotEmpty()) InputStats.longPressCanceled()
        }
        when (gesture) {
            Gesture.ACCENT_PANEL -> {
                // Trượt ngón tay để chọn biến thể dấu
                val i = ((x - accentPanelRect.left) / accentItemWidth).toInt()
                    .coerceIn(0, accentItems.size - 1)
                if (i != accentIndex) {
                    accentIndex = i
                    previewListener?.showAccentPanel(accentItems, accentIndex, accentPanelRect)
                }
                return
            }
            Gesture.SPACE_SWIPE -> {
                val steps = ((x - swipeAnchorX) / dp(SWIPE_STEP_DP)).toInt()
                if (steps != 0) {
                    swipeAnchorX += steps * dp(SWIPE_STEP_DP)
                    listener?.onCursorMove(steps)
                }
                return
            }
            Gesture.NONE -> Unit
        }

        // Bắt đầu vuốt trên phím Space
        if (current.type == KeyType.SPACE && abs(x - downX) > dp(SWIPE_START_DP)) {
            gesture = Gesture.SPACE_SWIPE
            uiHandler.removeCallbacks(longPressRunnable)
            swipeAnchorX = downX + (if (x > downX) 1 else -1) * dp(SWIPE_START_DP)
            onPointerMove(x, y)
            return
        }

        // Trượt sang phím khác: chuyển highlight + preview, không commit phím cũ
        if (longPressFired || current.isRepeatable || current.type == KeyType.SPACE) return
        // Gõ nhanh, ngón tay lăn nhẹ 1–2mm lúc nhấc lên → KHÔNG đổi sang phím bên cạnh (lỗi "chạm ra chữ kế bên").
        // Chỉ đổi phím khi ngón tay thật sự trượt đi (≥ ~nửa bề ngang phím) so với chỗ chạm xuống.
        if (current === downKey && TouchRules.isRoll(x - downRawX, y - downRawY, keyUnitW(), rowHeight, dp(10f))) {
            // (thống kê) ngón tay đã lăn qua ranh giới nhưng vẫn giữ đúng phím ban đầu
            if (!rollCounted) {
                val under = findKeyExact(x - keyUnitW() * biasX.coerceIn(-0.15f, 0.15f), y - rowHeight * biasY.coerceIn(-0.05f, 0.25f))
                if (under != null && under !== current) { rollCounted = true; InputStats.rollKept() }
            }
            return
        }
        // khi trượt: lấy đúng phím dưới ngón tay (không hỏi từ điển – nhanh, không nhảy phím)
        val key = findKeyExact(x - keyUnitW() * biasX.coerceIn(-0.15f, 0.15f), y - rowHeight * biasY.coerceIn(-0.05f, 0.25f))
        if (key != null && key !== current) {
            releaseTimes[current] = SystemClock.uptimeMillis()
            uiHandler.removeCallbacks(longPressRunnable)
            InputStats.slideSwitch()
            // phím mới: đo lại từ chỗ này (đứng yên trên phím mới vẫn nhấn giữ được như trước)
            lpAnchorX = x; lpAnchorY = y; lpCanceled = false
            pressKey(key, fresh = false)
        }
    }

    private fun accentVariantsFor(key: Key): List<String> {
        if (keyboard?.mode != KeyboardMode.ALPHA || !key.isLetter) return emptyList()
        val upper = shiftState != ShiftState.OFF
        val items = VietnameseTelexEngine.accentVariants(key.label[0], upper).toMutableList()
        if (items.isNotEmpty()) key.hint?.let { items += it } // ký tự phụ ở cuối menu
        return items
    }

    /** Lần chạm phím gần nhất (để quả địa cầu bỏ qua chạm nhầm khi đang gõ). */
    var lastKeyTime = 0L
        private set
    /** Đang có ngón tay đặt trên phím. */
    val isTouching: Boolean get() = activeKey != null

    // ---- báo đổi ngôn ngữ: chữ VI/EN to ở giữa phím cách, mờ dần ~1 giây
    private var flashText: String? = null
    private var flashStart = 0L
    private val flashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    fun flashLanguage(tag: String) {
        flashText = tag
        flashStart = SystemClock.uptimeMillis()
        invalidate()
    }

    private fun drawLanguageFlash(canvas: Canvas) {
        val t = flashText ?: return
        val k = keyboard?.rows?.flatten()?.firstOrNull { it.type == KeyType.SPACE } ?: run { flashText = null; return }
        val p = (SystemClock.uptimeMillis() - flashStart) / 1000f
        if (p >= 1f) { flashText = null; return }
        val alpha = if (p < 0.7f) 1f else (1f - p) / 0.3f
        flashPaint.textSize = rowHeight * 0.42f
        flashPaint.color = ColorUtils.setAlphaComponent(textColorFor(k), (255 * alpha).toInt())
        val cy = k.bounds.centerY() - (flashPaint.descent() + flashPaint.ascent()) / 2f
        canvas.drawText(t, k.bounds.centerX(), cy, flashPaint)
        postInvalidateOnAnimation()
    }

    private fun pressKey(key: Key, fresh: Boolean) {
        lastKeyTime = SystemClock.uptimeMillis()
        activeKey = key
        longPressFired = false
        releaseTimes.remove(key)
        uiHandler.removeCallbacks(hidePreviewRunnable)
        if (fresh) listener?.onKeyDown(key)

        if (popupEnabled && key.type == KeyType.CHAR) {
            previewListener?.showPreview(if (key.isLetter && shiftState == ShiftState.OFF) key.label else displayLabel(key), key.bounds)
        } else {
            previewListener?.hidePreview()
        }

        if (key.isRepeatable) {
            if (fresh) {
                TouchDiag.backspaceDown(SystemClock.uptimeMillis())
                listener?.onKey(key)
                InputStats.keyDone(key.type, touchEventTime, SystemClock.uptimeMillis())
                repeatCount = 0
                listener?.consumeRepeatPause() // nhấn 1 lần không tính
                uiHandler.postDelayed(repeatRunnable, REPEAT_START_DELAY_MS)
            }
        } else if (key.hint != null || key.type == KeyType.SPACE || key.type == KeyType.EMOJI || accentVariantsFor(key).isNotEmpty()) {
            uiHandler.postDelayed(longPressRunnable, LONG_PRESS_MS)
        }
        invalidate()
    }

    private fun onLongPress() {
        val key = activeKey ?: return
        if (gesture != Gesture.NONE) return
        val variants = accentVariantsFor(key)
        when {
            variants.isNotEmpty() -> openAccentPanel(key, variants)
            keyboard?.mode == KeyboardMode.ALPHA && key.hint != null -> {
                longPressFired = true
                listener?.onLongPressText(key.hint)
                InputStats.longPressHint(key.hint, SystemClock.uptimeMillis(), recordChar = !TouchDiag.sensitive)
                TouchDiag.add(TouchDiag.M.HINT_LP)
                lpState = "kích hoạt → ${key.hint}"
                if (popupEnabled) previewListener?.showPreview(key.hint, key.bounds)
            }
            key.type == KeyType.EMOJI -> {
                longPressFired = true
                TouchDiag.add(TouchDiag.M.EMOJI_LP)
                lpState = "giữ Emoji"
                listener?.onEmojiLongPress()
            }
            key.type == KeyType.SPACE -> {
                longPressFired = true
                TouchDiag.add(TouchDiag.M.SPACE_LP)
                lpState = "giữ Space → bảng chọn bàn phím"
                listener?.onSpaceLongPress()
            }
        }
    }

    private fun openAccentPanel(key: Key, items: List<String>) {
        InputStats.accentOpened()
        TouchDiag.add(TouchDiag.M.ACCENT_OPEN)
        lpState = "mở bảng dấu"
        longPressFired = true
        gesture = Gesture.ACCENT_PANEL
        accentItems = items
        accentIndex = 0
        accentItemWidth = max(key.bounds.width() * 0.9f, dp(34f))
        val panelW = accentItemWidth * items.size
        var left = key.bounds.centerX() - accentItemWidth / 2f // mục đầu nằm ngay trên phím
        if (left + panelW > width - dp(2f)) left = width - dp(2f) - panelW
        if (left < dp(2f)) left = dp(2f)
        val bottom = key.bounds.top + dp(6f)
        accentPanelRect.set(left, bottom - rowHeight, left + panelW, bottom)
        previewListener?.hidePreview()
        previewListener?.showAccentPanel(accentItems, accentIndex, accentPanelRect)
        listener?.onKeyDown(key) // rung nhẹ báo menu đã mở
    }

    private fun releaseActive(commit: Boolean) {
        if (activeKey != null) lastKeyTime = SystemClock.uptimeMillis()
        uiHandler.removeCallbacks(longPressRunnable)
        uiHandler.removeCallbacks(repeatRunnable)
        val key = activeKey
        activeKey = null
        activePointerId = -1
        if (key != null) {
            diagRelease(key, commit, diagEnd, diagEndTime)
            // nhật ký chạm (vktouch): phím lúc chạm xuống → phím cuối, ký tự ra, độ dịch, thời gian giữ, nhấn giữ
            val out = when {
                !commit -> "(huỷ)"
                gesture == Gesture.ACCENT_PANEL -> accentItems.getOrNull(accentIndex) ?: ""
                gesture == Gesture.SPACE_SWIPE -> "(vuốt)"
                longPressFired -> ""
                key.isRepeatable -> "(lặp)"
                else -> key.label.ifEmpty { key.type.name }
            }
            TouchLog.add(downKey?.label?.ifEmpty { downKey?.type?.name ?: "" } ?: "?", downHow,
                key.label.ifEmpty { key.type.name }, out, maxDx / density, maxDy / density,
                touchEventTime - downEventTime, lpState)
            when (gesture) {
                Gesture.ACCENT_PANEL ->
                    if (commit) accentItems.getOrNull(accentIndex)?.let { listener?.onLongPressText(it); InputStats.accentChosen() }
                Gesture.SPACE_SWIPE -> Unit // vuốt xong không gõ dấu cách
                Gesture.NONE ->
                    if (commit && !longPressFired && !key.isRepeatable) {
                        learnTouch(key)
                        listener?.onKey(key)
                        InputStats.keyDone(key.type, touchEventTime, SystemClock.uptimeMillis())
                        InputStats.tap(touchEventTime - downEventTime)
                    }
            }
            releaseTimes[key] = SystemClock.uptimeMillis()
        }
        if (gesture == Gesture.ACCENT_PANEL) previewListener?.hideAccentPanel()
        gesture = Gesture.NONE
        longPressFired = false
        uiHandler.removeCallbacks(hidePreviewRunnable)
        uiHandler.postDelayed(hidePreviewRunnable, PREVIEW_LINGER_MS)
        invalidate()
        // (vkdiag) ghi bền định kỳ – chạy sau sự kiện chạm, không nằm trong thời gian xử lý phím
        if (TouchDiag.takeSaveDue()) uiHandler.post { TouchDiag.saver?.invoke() }
    }

    /**
     * (chẩn đoán vkdiag) Ghi ĐÚNG MỘT kết quả cuối cho lần chạm vừa kết thúc. Chỉ đọc trạng thái, không đổi gì.
     * Thứ tự kiểm tra khớp với [releaseActive]: Xoá → bảng dấu → đã nhấn giữ → vuốt Space → huỷ → chạm thường.
     * [end]/[endTime]: kiểu và thời điểm của chính sự kiện kết thúc (UP, ngón khác chạm, thiếu UP, CANCEL, ẩn bàn phím).
     */
    private fun diagRelease(key: Key, commit: Boolean, end: TouchDiag.End, endTime: Long) {
        val start = downKey
        val switched = start != null && key !== start
        if (switched) TouchDiag.add(TouchDiag.M.KEY_SWITCHED)
        if (end == TouchDiag.End.MISSED_UP) TouchDiag.add(TouchDiag.M.MISSED_UP)
        if (key.isRepeatable) {
            if (key === start) {
                // Xoá được chạm xuống trực tiếp: kết quả cuối (BS_DOWN) đã tính lúc chạm xuống; ở đây chỉ ghi thời gian giữ / lặp
                TouchDiag.backspaceUp(endTime - downEventTime, repeatCount, end)
            } else {
                // trượt từ phím khác sang Xoá: pressKey(fresh=false) không xoá, releaseActive không gọi onKey → không có tác dụng
                TouchDiag.add(TouchDiag.M.SLID_TO_BS)
            }
            return
        }
        val hidden = end == TouchDiag.End.HIDDEN
        when {
            gesture == Gesture.ACCENT_PANEL -> when {
                !commit || hidden -> TouchDiag.add(TouchDiag.M.ACCENT_CANCEL)
                accentItems.getOrNull(accentIndex) != null ->
                    TouchDiag.accentPicked(moved = accentIndex > 0, now = endTime)
                else -> TouchDiag.add(TouchDiag.M.UNCLASSIFIED) // releaseActive không chèn gì, không rõ vì sao
            }
            longPressFired -> Unit // ký tự phụ / Space / Emoji: kết quả cuối đã tính lúc nhấn giữ kích hoạt
            gesture == Gesture.SPACE_SWIPE -> TouchDiag.add(TouchDiag.M.SPACE_SWIPE)
            hidden -> TouchDiag.add(TouchDiag.M.INTERRUPTED)
            !commit -> TouchDiag.add(TouchDiag.M.CANCELED)
            key.type == KeyType.SPACE -> TouchDiag.add(TouchDiag.M.TAP_SPACE)
            key.type == KeyType.ENTER -> TouchDiag.add(TouchDiag.M.TAP_ENTER)
            key.isLetter -> {
                TouchDiag.add(TouchDiag.M.TAP_LETTER)
                if (switched && start!!.isLetter) TouchDiag.keyPair(start.label, key.label) // tự bỏ qua ở ô mật khẩu
                if (!switched && diagBorder) {
                    TouchDiag.add(TouchDiag.M.BORDER_LETTER_TAP)
                    if (diagAlt) TouchDiag.add(TouchDiag.M.BORDER_ALT_CHOSEN)
                }
            }
            key.type == KeyType.CHAR -> TouchDiag.add(TouchDiag.M.TAP_OTHER_CHAR)
            else -> TouchDiag.add(TouchDiag.M.TAP_OTHER)
        }
    }

    fun cancelAllTouches() {
        activeKey?.let { diagRelease(it, commit = false, end = TouchDiag.End.HIDDEN, endTime = SystemClock.uptimeMillis()) }
        downKey = null
        uiHandler.removeCallbacks(longPressRunnable)
        uiHandler.removeCallbacks(repeatRunnable)
        activeKey = null
        activePointerId = -1
        longPressFired = false
        gesture = Gesture.NONE
        releaseTimes.clear()
        previewListener?.hidePreview()
        previewListener?.hideAccentPanel()
    }

    override fun onDetachedFromWindow() {
        saveTouchModel()
        super.onDetachedFromWindow()
        releaseCaches()
        cancelAllTouches()
        uiHandler.removeCallbacksAndMessages(null)
    }

    companion object {
        /** Hệ thống thiếu RAM → bỏ ảnh phím đã nhớ (sẽ giải nén lại khi cần). */
        fun trimSharedCaches() = SKIN_CACHE.evictAll()

        /** Ảnh phím Thủy Tinh: giải nén sẵn ở luồng nền ngay khi chọn theme → bàn phím hiện ra không phải chờ. */
        private val GLASS_SKINS = intArrayOf(
            R.drawable.glass_key_clear, R.drawable.glass_key_yellow, R.drawable.glass_key_blue, R.drawable.glass_key_aqua,
            R.drawable.glass_space, R.drawable.glass_shift, R.drawable.glass_shift_blank, R.drawable.glass_delete,
            R.drawable.glass_enter, R.drawable.glass_enter_blank, R.drawable.glass_mode, R.drawable.glass_emoji,
        )
        private val SKIN_EXECUTOR = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "vietkey-skin").apply { priority = Thread.NORM_PRIORITY - 1; isDaemon = true }
        }
        private fun preloadSkins(res: android.content.res.Resources, ids: IntArray) {
            if (ids.all { SKIN_CACHE.get(it) != null }) return
            SKIN_EXECUTOR.execute {
                for (id in ids) if (SKIN_CACHE.get(id) == null) runCatching { BitmapFactory.decodeResource(res, id) }.getOrNull()?.let { SKIN_CACHE.put(id, it) }
            }
        }
        const val BASE_ROW_HEIGHT_DP = 56f
        /** Ảnh phím các bộ giao diện đã giải nén, giới hạn ~40MB (đủ 2–3 bộ gần nhất). */
        private val SKIN_CACHE = object : android.util.LruCache<Int, Bitmap>(40 * 1024 * 1024) {
            override fun sizeOf(key: Int, value: Bitmap) = value.allocationByteCount
        }
        private const val CUTE_MARGIN = 7 // lề quanh mặt phím trong ảnh phím Cute (px ảnh gốc)
        private const val CUTE_PINK = 0xFFD44E74.toInt()
        private const val CUTE_WHITE = 0xFFFCF6F8.toInt()
        private const val CUTE_EDGE = 0xFFE27092.toInt()
        /** Tỷ lệ cao / rộng của mặt phím chữ trên iPhone. */
        private const val KEY_ASPECT = 1.22f // đo theo ảnh iPhone thật (iOS 26): phím ~1,23 cao/rộng khi nhìn
        private const val NUMBER_ROW_SCALE = 0.84f
        private const val TOUCH_LIFT = 0.07f // ban đầu ≈ 3,5dp (5dp làm hàng dưới hay lọt lên hàng trên: m → k)
        private const val TOUCH_LEARN_RATE = 0.02f // ~50 lần gõ gần nhất
        private const val PRESS_FADE_MS = 100L
        private const val LONG_PRESS_MS = TouchRules.LONG_PRESS_MS
        private val ANGEL_GOLD = intArrayOf(
            Color.rgb(246, 222, 160), Color.rgb(205, 160, 80), Color.rgb(228, 192, 118),
        )
        private val ANGEL_GOLD_POS = floatArrayOf(0f, 0.55f, 1f)
        private val ANGEL_ICON = Color.rgb(176, 128, 50)
        private val ANGEL_TEXT_EDGE = Color.rgb(201, 158, 86) // viền chữ vàng nhạt, mảnh như ảnh mẫu
        // hào quang như ảnh mẫu: vàng kem nhạt, phát sáng
        private val ANGEL_HALO = Color.rgb(246, 230, 140) // vàng chanh nhạt như ảnh mẫu
        private val ANGEL_HALO_CORE = Color.rgb(255, 252, 214)
        private val ANGEL_HALO_GLOW = Color.argb(220, 255, 236, 150)
        // màu neon lấy theo ảnh mẫu (mốc vị trí ngang → hue)
        private val NEON_ZROW = floatArrayOf(0f, 180f, 0.2f, 185f, 0.3f, 200f, 0.4f, 225f, 0.5f, 285f, 0.6f, 330f, 0.75f, 345f, 1f, 355f)
        private val NEON_BOTTOM = floatArrayOf(0f, 200f, 0.2f, 205f, 0.35f, 255f, 0.5f, 285f, 0.65f, 320f, 0.85f, 350f, 1f, 355f)
        private val TET_CREAM = Color.rgb(255, 241, 214)
        private val TET_DARK = Color.rgb(142, 26, 26)
        private val TET_GOLD = Color.rgb(244, 200, 80)
        private const val REPEAT_START_DELAY_MS = 420L
        private const val REPEAT_INTERVAL_MS = 65L // ~15 ký tự/giây
        private const val REPEAT_FAST_MS = 40L // giữ lâu: ~25 ký tự/giây
        private const val REPEAT_WORD_PAUSE_MS = 280L
        private const val PREVIEW_LINGER_MS = 70L
        private const val SWIPE_START_DP = 14f
        private const val SWIPE_STEP_DP = 11f
    }
}
