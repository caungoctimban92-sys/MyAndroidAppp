package com.vietkey.keyboard.ime

import android.animation.ValueAnimator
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
import android.graphics.drawable.LayerDrawable
import android.inputmethodservice.InputMethodService
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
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
import com.vietkey.keyboard.ui.GlassDrawable
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Khung chứa toàn bộ bàn phím:
 *  - thanh tìm kiếm kính nổi (tùy chọn)
 *  - tấm bàn phím: thanh gợi ý, KeyboardView, hàng dưới (quả địa cầu · micro)
 *  - lớp bong bóng preview
 * Vẽ nền (gradient / ảnh + lớp phủ tối); theme kiểu iOS dùng tấm kính bo góc lớn lùi khỏi mép.
 * Điều khiển 2 chế độ Thường / Thả nổi. Dùng chung cho IME và phần xem trước trong app.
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
        fun onExitSpecialMode() {}
        fun onFloatMoved(xDp: Int, bottomDp: Int) {}
        fun onGlobeLongPress() {}
        fun onMicClicked() {}
        fun onSearchActivate() {}
        fun onSearchClose() {}
    }

    lateinit var keyboardView: KeyboardView
        private set
    private lateinit var content: LinearLayout
    private lateinit var keyboardRow: FrameLayout
    private lateinit var floatBar: FrameLayout
    private lateinit var floatGrip: View
    private lateinit var overlay: KeyPreviewOverlay
    private lateinit var btnSettings: ImageButton
    private lateinit var btnEmoji: ImageButton
    private lateinit var btnTelex: TextView
    private lateinit var btnFloatDock: ImageButton
    private lateinit var suggestionScroll: HorizontalScrollView
    private lateinit var suggestionContainer: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var decoText: DecoTextView
    private lateinit var btnGlobe: ImageButton
    private lateinit var btnMic: ImageButton
    private lateinit var searchBar: LinearLayout
    private lateinit var searchField: LinearLayout
    private lateinit var searchIcon: ImageView
    private lateinit var searchText: TextView
    private lateinit var btnSearchClose: ImageButton
    /** Hàng gợi ý từ nổi (cùng chỗ với thanh tìm kiếm). */
    private lateinit var suggestRow: View

    var toolbarListener: ToolbarListener? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private var theme: KeyboardTheme = ThemePresets.DEFAULT
    private var settings: KeyboardSettings? = null
    private val mode: LayoutMode get() = settings?.layoutMode ?: LayoutMode.NORMAL

    /** Mép trên vùng nhìn thấy / nhận chạm (dưới vùng trong suốt dành cho bong bóng). */
    var keyboardTop: Int = 0
        private set

    private val searchVisible: Boolean
        get() = settings?.searchBar == true && mode == LayoutMode.NORMAL && !previewMode && !searchTooTall
    /**
     * Có thanh tìm kiếm thì bàn phím che quá nhiều màn hình (màn nhỏ, xoay ngang, có hàng số / VNI) → tự ẩn thanh đó.
     * Cài đặt của người dùng giữ nguyên: màn đủ chỗ thì thanh hiện lại. Tính lại mỗi lần [applySettings] (xoay / gập máy cũng gọi).
     */
    private var searchTooTall = false
    /** Hàng nổi phía trên tấm phím: thanh tìm kiếm và/hoặc gợi ý từ. */
    private val rowVisible: Boolean
        get() = !previewMode && (searchVisible || settings?.suggestions == true)
    private var hasSuggestions = false

    private fun searchMakesTooTall(settings: KeyboardSettings): Boolean {
        val screen = resources.configuration.screenHeightDp * density
        if (screen <= 0f) return false
        val bottom = if (settings.iosBottomRow) dp(38f + maxOf(0, settings.bottomPadDp)) else 0f
        val total = keyboardView.alphaHeight(resources.displayMetrics.widthPixels.toFloat(), settings.numberRow) + bottom +
            (if (settings.suggestions) suggestRowH else noRowGap) + searchHeight + searchGap
        val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        return total > screen * (if (landscape) MAX_SHARE_LANDSCAPE else MAX_SHARE_PORTRAIT)
    }
    /** Kiểu iPhone: hàng gợi ý nằm BÊN TRONG tấm bàn phím (chế độ thường). */
    private val suggestInPanel: Boolean
        get() = !previewMode && settings?.suggestions == true
    private val suggestRowH get() = dp(42f).toInt()
    /** Khi tắt văn bản dự đoán: chừa khoảng trên để hàng phím đầu không chạm góc bo của tấm phím. */
    private val noRowGap get() = dp(4f).toInt()
    /** Mép trên tấm bàn phím (gồm cả hàng gợi ý bên trong). */
    private var panelTop = 0
    private val searchHeight get() = dp(46f).toInt()
    private val searchGap get() = dp(8f).toInt()
    /** Lề tấm kính kiểu iOS so với mép màn hình. */
    private val panelInset: Int get() = 0
    private val panelRadius get() = dp(22f)

    // vị trí thả nổi (dp)
    private var floatXDp = 0f
    private var floatBottomDp = 120f
    private val floatBarHeight get() = dp(26f).toInt()

    // nền
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private var bgSource: Bitmap? = null
    private var bgBaked: Bitmap? = null
    private var bgBitmapKey: String? = null
    private var bgToken = 0
    private var bgShader: Shader? = null
    private var bgShaderKey: String? = null
    private val srcRect = Rect()
    private val dstRect = RectF()
    private val bgRect = RectF()
    private val clipPath = Path()
    private val innerRect = RectF()

    private var telexOn = true
    private var previewMode = false
    private var micAnim: ValueAnimator? = null

    init {
        setWillNotDraw(false)
        clipChildren = false
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        content = findViewById(R.id.keyboard_content)
        keyboardRow = findViewById(R.id.keyboard_row)
        keyboardView = findViewById(R.id.keyboard_view)
        floatBar = findViewById(R.id.float_bar)
        floatGrip = findViewById(R.id.float_grip)
        overlay = findViewById(R.id.key_preview_overlay)
        btnSettings = findViewById(R.id.btn_settings)
        btnEmoji = findViewById(R.id.btn_emoji)
        btnTelex = findViewById(R.id.btn_telex)
        btnFloatDock = findViewById(R.id.btn_float_dock)
        suggestionScroll = findViewById(R.id.suggestion_scroll)
        suggestionContainer = findViewById(R.id.suggestion_container)
        bottomBar = findViewById(R.id.bottom_bar)
        decoText = findViewById(R.id.deco_text)
        btnGlobe = findViewById(R.id.btn_globe)
        btnMic = findViewById(R.id.btn_mic)
        searchBar = findViewById(R.id.search_bar)
        searchField = findViewById(R.id.search_field)
        searchIcon = findViewById(R.id.search_icon)
        searchText = findViewById(R.id.search_text)
        btnSearchClose = findViewById(R.id.btn_search_close)
        suggestRow = findViewById(R.id.keyboard_toolbar)
        // kiểu iPhone: không còn nút trên thanh gợi ý (VI/EN = quả địa cầu, emoji = phím ☺, cài đặt = nhấn giữ ☺)
        btnSettings.visibility = View.GONE
        btnTelex.visibility = View.GONE
        btnEmoji.visibility = View.GONE

        btnSettings.setOnClickListener { toolbarListener?.onSettingsClicked() }
        btnEmoji.setOnClickListener { toolbarListener?.onEmojiClicked() }
        btnTelex.setOnClickListener { toolbarListener?.onTelexClicked() }
        btnFloatDock.setOnClickListener { toolbarListener?.onExitSpecialMode() }
        btnGlobe.setOnTouchListener(GlobeGuard())
        btnMic.setOnClickListener { toolbarListener?.onMicClicked() }
        searchField.setOnClickListener { toolbarListener?.onSearchActivate() }
        btnSearchClose.setOnClickListener { toolbarListener?.onSearchClose() }
        setupFloatDrag()

        // phím đổi vị trí (đổi bàn phím chữ / số…) → vẽ lại mặt kính khúc xạ
        keyboardView.onKeysLaidOut = { invalidate() }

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
                // hàng địa cầu / micro hạ xuống gần thanh vuốt (như iPhone): chỉ chừa một nửa vùng điều hướng
                // "Khoảng đệm dưới" âm → hạ bàn phím (không thấp hơn 0)
                val lower = settings?.let { if (it.layoutMode == LayoutMode.FLOATING) 0 else minOf(0, it.bottomPadDp) } ?: 0
                v.setPadding(nav.left, 0, nav.right, (nav.bottom / 2 + dp(lower.toFloat()).toInt()).coerceAtLeast(0))
            }
            insets
        }
    }

    /** Dùng trong app cài đặt: không insets điều hướng, không thanh tìm kiếm, thả nổi hiển thị gọn. */
    fun setPreviewMode(enabled: Boolean) {
        previewMode = enabled
        if (enabled) setPadding(0, 0, 0, 0)
    }

    // ============================================================ đo & đặt vị trí

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val innerW = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        val clLp = content.layoutParams as LayoutParams
        val unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)

        val height: Int
        if (mode == LayoutMode.FLOATING) {
            val fw = (innerW * FLOAT_WIDTH).toInt()
            val center = (innerW - fw) / 2
            val offset = dp(floatXDp).toInt().coerceIn(-center, center)
            clLp.width = fw
            clLp.leftMargin = center + offset
            clLp.rightMargin = 0
            clLp.bottomMargin = 0
            val fbLp = floatBar.layoutParams as LayoutParams
            fbLp.width = fw
            fbLp.leftMargin = clLp.leftMargin
            measureChildWithMargins(floatBar, widthMeasureSpec, 0, unspecified, 0)
            clLp.topMargin = 0
            measureChildWithMargins(content, widthMeasureSpec, 0, unspecified, 0)
            // hàng gợi ý nằm TRONG tấm bàn phím, ngay dưới thanh kéo (như chế độ thường)
            val rowBlock = if (suggestInPanel) suggestRowH else 0
            val block = floatBarHeight + content.measuredHeight + rowBlock
            if (previewMode) {
                fbLp.topMargin = keyboardTop
                clLp.topMargin = keyboardTop + floatBarHeight
                height = keyboardTop + block + dp(8f).toInt() + paddingTop + paddingBottom
            } else {
                // Cửa sổ phủ cả màn hình (trong suốt); kéo chỉ dời tấm bàn phím → kéo được mọi hướng.
                val avail = when (MeasureSpec.getMode(heightMeasureSpec)) {
                    MeasureSpec.UNSPECIFIED -> resources.displayMetrics.heightPixels
                    else -> MeasureSpec.getSize(heightMeasureSpec)
                }
                height = avail
                val maxBottom = (height - paddingTop - paddingBottom - block - dp(8f).toInt()).coerceAtLeast(0)
                val bottomPx = dp(floatBottomDp).toInt().coerceIn(0, maxBottom)
                clLp.topMargin = height - paddingBottom - bottomPx - content.measuredHeight
                fbLp.topMargin = clLp.topMargin - rowBlock - floatBarHeight
                if (suggestInPanel) {
                    val tLp = suggestRow.layoutParams as LayoutParams
                    tLp.width = fw - dp(16f).toInt()
                    tLp.height = suggestRowH - dp(4f).toInt()
                    tLp.leftMargin = clLp.leftMargin + dp(8f).toInt()
                    tLp.rightMargin = 0
                    tLp.topMargin = clLp.topMargin - rowBlock + dp(2f).toInt()
                    measureChildWithMargins(suggestRow, widthMeasureSpec, 0, unspecified, 0)
                }
            }
        } else {
            val inset = panelInset
            var top = keyboardTop
            // thanh tìm kiếm: viên kính nổi phía trên tấm bàn phím
            if (searchVisible) {
                val lpRow = searchBar.layoutParams as LayoutParams
                lpRow.width = ViewGroup.LayoutParams.MATCH_PARENT
                lpRow.topMargin = top
                lpRow.leftMargin = dp(10f).toInt()
                lpRow.rightMargin = dp(10f).toInt()
                measureChildWithMargins(searchBar, widthMeasureSpec, 0, unspecified, 0)
                top += searchHeight + searchGap
            }
            panelTop = top
            // hàng gợi ý: nằm trong tấm bàn phím, ngay trên hàng phím đầu (như iPhone)
            if (suggestInPanel) {
                val lpRow = suggestRow.layoutParams as LayoutParams
                lpRow.width = ViewGroup.LayoutParams.MATCH_PARENT
                lpRow.height = suggestRowH - dp(4f).toInt()
                lpRow.topMargin = top + dp(4f).toInt()
                lpRow.leftMargin = inset + dp(8f).toInt()
                lpRow.rightMargin = inset + dp(8f).toInt()
                measureChildWithMargins(suggestRow, widthMeasureSpec, 0, unspecified, 0)
                top += suggestRowH
            } else {
                top += noRowGap
            }
            clLp.width = ViewGroup.LayoutParams.MATCH_PARENT
            clLp.leftMargin = inset
            clLp.rightMargin = inset
            clLp.bottomMargin = inset
            clLp.topMargin = top
            measureChildWithMargins(content, widthMeasureSpec, 0, unspecified, 0)
            height = content.measuredHeight + clLp.topMargin + clLp.bottomMargin + paddingTop + paddingBottom
        }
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
        var lastRawX = 0f
        var lastRawY = 0f
        floatBar.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastRawX = e.rawX; lastRawY = e.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val innerW = width - paddingLeft - paddingRight
                    val maxX = innerW * (1f - FLOAT_WIDTH) / 2f / density
                    val block = floatBarHeight + content.height + (if (suggestInPanel) suggestRowH else 0)
                    val maxBottom = (height - paddingTop - paddingBottom - block - dp(8f)).coerceAtLeast(0f) / density
                    floatXDp = (floatXDp + (e.rawX - lastRawX) / density).coerceIn(-maxX, maxX)
                    floatBottomDp = (floatBottomDp - (e.rawY - lastRawY) / density).coerceIn(0f, maxBottom)
                    lastRawX = e.rawX; lastRawY = e.rawY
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
        searchTooTall = searchMakesTooTall(settings)
        overlay.setTheme(theme, keyboardView.currentRowHeight)
        loadBackground(settings)

        // Vùng trong suốt phía trên cho bong bóng của hàng phím đầu (thanh tìm kiếm cũng tính là chỗ trống)
        val toolbarH = dp(44f)
        var needed = keyboardView.currentRowHeight * 1.25f - toolbarH - dp(4f) - dp(6f) + dp(4f)
        if (!previewMode) {
            if (searchVisible) needed -= searchHeight + searchGap
            if (suggestInPanel) needed -= suggestRowH else needed -= noRowGap
        }
        keyboardTop = if (settings.keyPopup) max(0f, needed).toInt() else 0

        floatBar.visibility = if (settings.layoutMode == LayoutMode.FLOATING) View.VISIBLE else View.GONE
        updateRowVisibility(animate = false)
        // Hàng dưới kiểu iOS: quả địa cầu thay nút VI/EN, phím ☺ thay nút emoji trên thanh công cụ
        val ios = settings.iosBottomRow
        bottomBar.visibility = if (ios) View.VISIBLE else View.GONE
        btnMic.visibility = if (settings.showMic) View.VISIBLE else View.INVISIBLE
        // "Khoảng đệm dưới" dương → hàng địa cầu/micro cao thêm (nút vẫn sát phím, phần đệm nằm dưới)
        val raise = if (settings.layoutMode == LayoutMode.FLOATING) 0 else maxOf(0, settings.bottomPadDp)
        bottomBar.layoutParams = bottomBar.layoutParams.apply { height = dp(38f + raise).toInt() }
        // quả địa cầu, micro & dòng chữ trang trí luôn thẳng hàng giữa phần đệm
        bottomBar.gravity = Gravity.CENTER_VERTICAL
        if (!theme.isTet) decoText.setSafeRange(Float.NaN, Float.NaN)
        decoText.setStyle(
            if (settings.decoOn && settings.decoText.isNotBlank())
                theme.packDeco?.let { (f, c, i) -> DecoTextView.Style(settings.decoText, f, c, i) }
                    ?: DecoTextView.Style(settings.decoText, settings.decoFont, settings.decoColor, settings.decoIcon)
            else null
        )
        if (!previewMode) ViewCompat.requestApplyInsets(this)
        bgBaked = null
        styleToolbar()
        requestLayout()
        invalidate()
    }

    // ============================================================ background (async + baked)

    private fun loadBackground(settings: KeyboardSettings) {
        val path = settings.bgImagePath
        val key = if (theme.isAngel) "angel" else if (theme.isTet) "tet" else if (theme.isDevil) "devil" else if (theme.isCar) "car" else if (theme.isNeon) "neon" else if (theme.isXmas) "xmas" else if (theme.isCute) "cute" else if (theme.isGlassRain) "thuytinh" else when (settings.bgKind) {
            KeyboardSettings.BG_DRUM -> "drum"
            KeyboardSettings.BG_PHOTO -> path?.let { "$it@${settings.bgImageStamp}" }
            else -> null
        }
        if (key == bgBitmapKey) return
        bgBitmapKey = key
        bgSource = null
        bgBaked = null
        lensSource = null
        if (key == null) return
        val token = ++bgToken
        BG_CACHE.get(key)?.let { bgSource = it; invalidate(); return }
        if (key == "thuytinh") {
            // nền Thủy Tinh vẽ bằng code (vài ms) ngay tại chỗ → bàn phím không bao giờ trống nền, không chờ nạp ảnh
            val bmp = glassRainBackground(); BG_CACHE.put(key, bmp); bgSource = bmp; invalidate(); return
        }
        val targetW = resources.displayMetrics.widthPixels
        BG_EXECUTOR.execute {
            val bmp = if (key == "drum" || key == "angel" || key == "tet" || key == "devil" || key == "car" || key == "neon" || key == "xmas" || key == "cute") runCatching {
                BitmapFactory.decodeResource(resources, when (key) {
                    "angel" -> com.vietkey.keyboard.R.drawable.angel_bg
                    "tet" -> com.vietkey.keyboard.R.drawable.tet_bg
                    "devil" -> com.vietkey.keyboard.R.drawable.devil_bg
                    "car" -> com.vietkey.keyboard.R.drawable.car_bg
                    "neon" -> com.vietkey.keyboard.R.drawable.neon_bg
                    "xmas" -> com.vietkey.keyboard.R.drawable.xmas_bg
                    "cute" -> com.vietkey.keyboard.R.drawable.cute_bg
                    else -> com.vietkey.keyboard.R.drawable.app_bg
                })
            }.getOrNull() else decodeSampled(path!!, targetW)
            if (bmp != null) BG_CACHE.put(key, bmp)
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
        // Thiên thần: giữ nguyên ảnh sáng (phím tự có viền vàng), không làm tối, không kính khúc xạ
        if (theme.hasFixedBg) { lensSource = null; return out }
        // Tự đo độ sáng ảnh rồi làm tối vừa đủ để chữ trắng trên phím luôn rõ
        // (ảnh phong cảnh sáng → tối nhiều; trống đồng vốn tối → gần như giữ nguyên). Tối: sâu hơn.
        val dark = theme.id.startsWith(ThemePresets.GLASS_DARK.id)
        val probe = Bitmap.createScaledBitmap(out, 48, 48, true)
        val probePx = IntArray(48 * 48).also { probe.getPixels(it, 0, 48, 0, 0, 48, 48) }
        if (probe !== out) probe.recycle()
        val mean = GlassRefraction.meanLuminance(probePx, 1)
        // chỉ làm tối nhẹ: ảnh vẫn rõ (phím tự có kính đục để chữ rõ)
        val dim = GlassRefraction.dimFor(mean, if (dark) 0.34f else 0.62f, if (dark) 0.12f else 0f)
        c.drawColor(ColorUtils.setAlphaComponent(Color.BLACK, (255 * dim).toInt()))
        // tấm nền: ảnh rõ nét ; chỉ bên trong phím mới nhòe kiểu kính (nguồn khúc xạ)
        lensSource = blurredCopy(out, 4, 3).let { b ->
            IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h); b.recycle() }
        }
        lensSourceW = w; lensSourceH = h
        return out
    }

    /** Thu nhỏ [div] lần → làm nhòe hộp → phóng lại: nhòe mượt mà rẻ. */
    private fun blurredCopy(src: Bitmap, div: Int, radius: Int): Bitmap {
        val sw = (src.width / div).coerceAtLeast(1)
        val sh = (src.height / div).coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(src, sw, sh, true)
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        val b = GlassRefraction.boxBlur(px, sw, sh, radius)
        small.setPixels(b, 0, sw, 0, 0, sw, sh)
        val up = Bitmap.createScaledBitmap(small, src.width, src.height, true)
        if (up !== small) small.recycle()
        return up
    }

    // ---- lớp kính khúc xạ cho phím (tính ở luồng nền, chỉ khi bố cục / hình nền đổi)
    private var lensSource: IntArray? = null
    private var lensSourceW = 0
    private var lensSourceH = 0
    private var lensLayer: Bitmap? = null
    private var lensLayerSig: String? = null
    private var lensPendingSig: String? = null

    private fun drawLensLayer(canvas: Canvas) {
        val srcPx = lensSource ?: return
        if (lensSourceW != bgRect.width().toInt() || lensSourceH != bgRect.height().toInt()) return
        val ox = content.left + keyboardRow.left + keyboardView.left - bgRect.left
        val oy = content.top + keyboardRow.top + keyboardView.top - bgRect.top
        val faces = keyboardView.keyFaces()
        if (faces.isEmpty()) return
        for (i in faces.indices) faces[i] += if (i % 2 == 0) ox else oy
        val sig = "${lensSourceW}x$lensSourceH|${System.identityHashCode(srcPx)}|${faces.contentHashCode()}|${theme.id}"
        val layer = lensLayer
        if (layer != null && lensLayerSig == sig) {
            canvas.drawBitmap(layer, bgRect.left, bgRect.top, null)
            return
        }
        if (lensPendingSig == sig) return
        lensPendingSig = sig
        val w = lensSourceW; val h = lensSourceH
        val d = resources.displayMetrics.density
        val params = GlassRefraction.Params(
            radius = keyboardView.keyCornerRadius, edge = 7f * d, magnitude = 9.5f * d, rim = 2.4f * d,
            // Sáng: kính trắng sữa (chữ đen) ; Tối: kính đen trong (chữ trắng)
            tint = if (theme.isDark) 0.42f else 0.58f,
            tintWhite = !theme.isDark,
            rimLight = 0.95f, shadow = 3.5f * d,
        )
        BG_EXECUTOR.execute {
            val px = runCatching { GlassRefraction.render(srcPx, w, h, faces, params) }.getOrNull()
            val bmp = px?.let { runCatching { Bitmap.createBitmap(it, w, h, Bitmap.Config.ARGB_8888) }.getOrNull() }
            post {
                if (lensPendingSig == sig && bmp != null) {
                    // không recycle ảnh cũ: luồng vẽ GPU có thể vẫn đang dùng → để GC thu hồi
                    lensLayer = bmp
                    lensLayerSig = sig
                    invalidate()
                } else bmp?.recycle()
            }
        }
    }

    /** Giải phóng bộ đệm vẽ khi hệ thống thiếu RAM; sẽ tự dựng lại ở lần vẽ sau. */
    fun releaseCaches() {
        bgBaked = null
        lensLayer = null
        lensLayerSig = null
        lensPendingSig = null
        bgShader = null
        keyboardView.releaseCaches()
    }

    // ============================================================ toolbar, hàng dưới, tìm kiếm

    private fun pill(color: Int, radiusDp: Float) = GradientDrawable().apply {
        cornerRadius = dp(radiusDp)
        setColor(color)
    }

    private val searchTint: Int
        get() = if (theme.isDark) Color.argb(200, 30, 32, 38) else Color.argb(225, 246, 247, 250)

    private fun styleToolbar() {
        val c = theme.toolbarColor
        val tint = ColorStateList.valueOf(c)
        btnSettings.imageTintList = tint
        btnEmoji.imageTintList = tint
        btnFloatDock.imageTintList = tint
        btnMic.imageTintList = tint
        // nút cài đặt: viên tròn nhỏ cùng kiểu viên gợi ý
        btnSettings.background = pill(theme.pillColor, 20f)
        floatGrip.background = pill(ColorUtils.setAlphaComponent(theme.toolbarColor, 200), 3f)
        // thanh kéo nằm trên cùng tấm kính → không cần nền riêng (trước đây tạo thành một dải tách biệt)
        floatBar.background = null
        btnSearchClose.background = LayerDrawable(arrayOf(
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(searchTint) },
            GlassDrawable(context.applicationContext, 23f, 0, 1.2f),
        ))
        searchIcon.imageTintList = ColorStateList.valueOf(ColorUtils.setAlphaComponent(panelTextColor, 170))
        btnSearchClose.imageTintList = ColorStateList.valueOf(panelTextColor)
        searchText.setTextColor(panelTextColor)
        searchText.setHintTextColor(ColorUtils.setAlphaComponent(panelTextColor, 110))
        setSearchState(searchText.text.toString().removeSuffix("|"), false)
        updateTelexButton()
        styleSuggestions()
    }

    fun setTelexState(on: Boolean) {
        telexOn = on
        keyboardView.languageTag = if (on) "VI" else "EN"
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
        // quả địa cầu: màu thường khi gõ tiếng Việt, màu nhấn khi đang gõ tiếng Anh
        btnGlobe.imageTintList = ColorStateList.valueOf(if (telexOn) theme.toolbarColor else theme.glowColor)
    }

    /** Hiển thị nội dung trong thanh tìm kiếm; [active] = phím đang gõ vào thanh tìm kiếm. */
    fun setSearchState(text: String, active: Boolean) {
        searchText.text = if (active) "$text|" else text
        searchField.background = LayerDrawable(arrayOf(
            pill(searchTint, 23f).apply { if (active) setStroke(dp(1.4f).toInt(), theme.glowColor) },
            GlassDrawable(context.applicationContext, 23f, 0, 1.2f),
        ))
    }

    /** Micro đang nghe: biểu tượng chuyển màu nhấn và nhấp nháy. */
    private val noticeRestore = Runnable { val w = shownSuggestions; shownSuggestions = emptyList(); setSuggestions(w) }

    /**
     * Thông báo ngắn ngay trên hàng gợi ý (≈3 giây) – thay cho Toast (nhiều máy Oppo/Realme ẩn Toast của app).
     */
    fun showNotice(text: String) {
        ensureSuggestionPool()
        removeCallbacks(noticeRestore)
        suggestionViews.forEachIndexed { i, tv ->
            tv.tag = null
            if (i == 1) { tv.text = text; tv.paint.isFakeBoldText = false; tv.visibility = View.VISIBLE }
            else tv.visibility = View.INVISIBLE
        }
        if (!hasSuggestions) { hasSuggestions = true; updateRowVisibility(animate = false) }
        postDelayed(noticeRestore, 3200)
    }

    fun setMicListening(listening: Boolean) {
        micAnim?.cancel()
        btnMic.alpha = 1f
        btnMic.imageTintList = ColorStateList.valueOf(if (listening) theme.glowColor else theme.toolbarColor)
        if (listening) {
            micAnim = ValueAnimator.ofFloat(1f, 0.35f).apply {
                duration = 600
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { btnMic.alpha = it.animatedValue as Float }
                start()
            }
        }
    }

    // ============================================================ suggestions (view pool)

    private val suggestionViews = ArrayList<TextView>(MAX_SUGGESTIONS)
    private var shownSuggestions: List<String> = emptyList()

    private fun ensureSuggestionPool() {
        if (suggestionViews.isNotEmpty()) return
        val pad = dp(8f).toInt()
        // 3 ô bằng nhau phủ kín hàng (kiểu iPhone) – không cuộn
        suggestionScroll.isFillViewport = true
        suggestionScroll.isHorizontalScrollBarEnabled = false
        for (i in 0 until MAX_SUGGESTIONS) {
            val tv = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                gravity = Gravity.CENTER
                setPadding(pad, 0, pad, 0)
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                // giá trị thật nằm ở tag (ô trái hiển thị kèm ngoặc kép)
                setOnClickListener { (tag as? String)?.let { w -> toolbarListener?.onSuggestionClicked(w) } }
            }
            suggestionViews += tv
            suggestionContainer.addView(tv, LinearLayout.LayoutParams(0, dp(36f).toInt(), 1f).apply {
                marginStart = 0; marginEnd = 0
            })
        }
        styleSuggestions()
    }

    /** Kiểu iPhone: chữ trơn trên nền tấm phím, ngăn cách bằng vạch mảnh; chạm thì sáng nhẹ. */
    private fun styleSuggestions() {
        suggestionViews.forEachIndexed { i, tv ->
            // chữ gợi ý nằm trên tấm nền (không phải trên phím) → dùng màu thanh công cụ
            val sc = panelTextColor
            tv.setTextColor(if (i == 0) ColorUtils.setAlphaComponent(sc, 190) else sc)
            // tấm kính rất trong → nền app lộ phía sau: quầng sáng/tối quanh chữ để luôn đọc được
            tv.setShadowLayer(dp(4f), 0f, 0f, if (theme.isDark) Color.argb(200, 0, 0, 0) else Color.argb(230, 255, 255, 255))
            tv.background = android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), pill(ColorUtils.setAlphaComponent(panelTextColor, 30), 10f))
            }
        }
        suggestionContainer.apply {
            dividerDrawable = GradientDrawable().apply {
                setColor(ColorUtils.setAlphaComponent(panelTextColor, 45))
                setSize(dp(1f).toInt().coerceAtLeast(1), dp(22f).toInt())
            }
            showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
            dividerPadding = dp(7f).toInt()
        }
    }

    /**
     * 3 ô kiểu iPhone: [0] chữ đang gõ (hiện trong ngoặc kép), [1] gợi ý chính, [2] gợi ý phụ.
     * [words] trống → ẩn thanh gợi ý. [correction] = ô giữa là bản sẽ tự sửa khi bấm Space (in đậm).
     * Ô không có chữ vẫn giữ chỗ để 3 ô luôn bằng nhau.
     */
    private var shownPrediction = false

    /** [prediction] = gợi ý từ tiếp theo (chưa gõ gì): ô trái không có ngoặc kép. */
    fun setSuggestions(words: List<String>, correction: Boolean = false, prediction: Boolean = false) {
        if (words == shownSuggestions && prediction == shownPrediction &&
            suggestionViews.getOrNull(1)?.paint?.isFakeBoldText == correction) return
        shownSuggestions = words
        shownPrediction = prediction
        ensureSuggestionPool()
        for (i in 0 until MAX_SUGGESTIONS) {
            val word = words.getOrNull(i)?.takeIf { it.isNotEmpty() }
            val tv = suggestionViews[i]
            tv.tag = word
            if (word == null) {
                tv.visibility = View.INVISIBLE
            } else {
                val shown = if (i == 0 && !prediction) "\u201C$word\u201D" else word
                if (tv.text.toString() != shown) tv.text = shown
                tv.visibility = View.VISIBLE
            }
            if (i == 1) { tv.paint.isFakeBoldText = correction; tv.invalidate() }
        }
        val now = words.isNotEmpty()
        if (now != hasSuggestions) { hasSuggestions = now; updateRowVisibility(animate = true) }
    }

    /** Đang gõ → hiện gợi ý; không gõ → hiện thanh tìm kiếm (nếu bật). Chuyển mờ dần 150ms. */
    private fun updateRowVisibility(animate: Boolean) {
        if (!previewMode) {
            // cố định như iPhone: thanh tìm kiếm phía trên, hàng gợi ý luôn giữ chỗ trong tấm phím
            searchBar.alpha = 1f; suggestRow.alpha = 1f
            searchBar.visibility = if (searchVisible) View.VISIBLE else View.GONE
            suggestRow.visibility = if (suggestInPanel) View.VISIBLE else View.GONE
            return
        }
        if (!rowVisible) {
            searchBar.visibility = View.GONE
            suggestRow.visibility = View.GONE
            return
        }
        val showSuggest = hasSuggestions && settings?.suggestions == true
        val showSearch = !showSuggest && searchVisible
        fun fade(v: View, show: Boolean) {
            v.animate().cancel()
            if (!animate) { v.alpha = 1f; v.visibility = if (show) View.VISIBLE else View.INVISIBLE; return }
            if (show) {
                if (v.visibility != View.VISIBLE) { v.alpha = 0f; v.visibility = View.VISIBLE }
                v.animate().alpha(1f).setDuration(150).start()
            } else if (v.visibility == View.VISIBLE) {
                v.animate().alpha(0f).setDuration(150).withEndAction { v.visibility = View.INVISIBLE; v.alpha = 1f }.start()
            }
        }
        fade(suggestRow, showSuggest)
        fade(searchBar, showSearch)
    }

    // ============================================================ drawing

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= keyboardTop) return
        val floating = mode == LayoutMode.FLOATING
        val rounded = floating || theme.iosPanel
        // Chế độ thường: tấm kính tràn hết 2 bên & xuống đáy màn hình, chỉ bo & có viền ở mép trên (như iPhone)
        val edge = !floating && theme.iosPanel && !previewMode
        val radius = panelRadius
        when {
            floating -> bgRect.set(content.left.toFloat(), floatBar.top.toFloat(), content.right.toFloat(), content.bottom.toFloat())
            edge -> bgRect.set(0f, min(panelTop, content.top).toFloat(), w.toFloat(), h.toFloat())
            theme.iosPanel -> bgRect.set(content.left.toFloat(), min(panelTop, content.top).toFloat(), content.right.toFloat(),
                content.bottom.toFloat())
            else -> bgRect.set(0f, min(panelTop, content.top).toFloat(), w.toFloat(), h.toFloat())
        }
        if (rounded) {
            // bóng đổ mềm dưới tấm kính (tấm tràn mép thì chỉ có bóng phía trên)
            // Kính lỏng trong suốt: không vẽ lớp bóng (nằm dưới tấm kính trong → lộ thành dải xám ở mép trên)
            if (theme.isLiquid) Unit
            else if (edge) for (i in 4 downTo 1) {
                shadowPaint.color = Color.argb(if (theme.isDark) 16 else 9, 0, 0, 0)
                val sp = dp(1.2f) * i
                canvas.drawRoundRect(bgRect.left, bgRect.top - sp, bgRect.right, bgRect.top + radius * 2,
                    radius + sp, radius + sp, shadowPaint)
            } else for (i in 6 downTo 1) {
                shadowPaint.color = Color.argb(if (theme.isDark) 14 else 8, 0, 0, 0)
                val sp = dp(1.2f) * i
                canvas.drawRoundRect(bgRect.left - sp, bgRect.top - sp / 3, bgRect.right + sp,
                    bgRect.bottom + sp, radius + sp, radius + sp, shadowPaint)
            }
            clipPath.reset()
            if (edge) clipPath.addRoundRect(bgRect, floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f), Path.Direction.CW)
            else clipPath.addRoundRect(bgRect, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clipPath)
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
            canvas.drawBitmap(baked, bgRect.left, bgRect.top, bitmapPaint)
            drawLensLayer(canvas)
            if (theme.isTet && !floating) drawTetPad(canvas)
        } else {
            val key = "${bgRect.top}-${bgRect.bottom}-${theme.id}"
            if (bgShader == null || bgShaderKey != key) {
                bgShader = LinearGradient(0f, bgRect.top, 0f, bgRect.bottom,
                    theme.backgroundTop, theme.backgroundBottom, Shader.TileMode.CLAMP)
                bgShaderKey = key
            }
            bgPaint.shader = bgShader
            bgPaint.alpha = panelAlpha()
            canvas.drawRect(bgRect, bgPaint)
            bgPaint.alpha = 255
            bgPaint.shader = null
        }
        if (rounded && theme.isLiquid) {
            drawLiquidGlassEdge(canvas, edge, radius)
            canvas.restore()
            return
        }
        if (rounded) {
            // --- Kính lỏng 2,5D (trong vùng cắt bo góc) ---
            linePaint.style = Paint.Style.FILL
            linePaint.color = Color.WHITE
            // vệt phản chiếu dọc mép trên: sáng → tan dần sau ~22dp
            linePaint.shader = LinearGradient(0f, bgRect.top, 0f, bgRect.top + dp(22f),
                Color.argb(if (theme.isDark) 34 else 60, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP)
            canvas.drawRect(bgRect.left, bgRect.top, bgRect.right, bgRect.top + dp(22f), linePaint)
            // bóng trong ở mép dưới → cảm giác tấm kính có độ dày, mép cong xuống (không cần khi tràn đáy)
            if (!edge) {
                linePaint.shader = LinearGradient(0f, bgRect.bottom - dp(16f), 0f, bgRect.bottom,
                    Color.argb(0, 0, 0, 0), Color.argb(if (theme.isDark) 60 else 28, 0, 0, 0), Shader.TileMode.CLAMP)
                canvas.drawRect(bgRect.left, bgRect.bottom - dp(16f), bgRect.right, bgRect.bottom, linePaint)
            }
            // Trong suốt: dải dưới cùng (hàng địa cầu/micro) đục dần → không lộ thanh icon của app phía sau
            if (theme.id == ThemePresets.CLEAR.id) drawBottomStrip(canvas, edge, 228) // chồng lên nền 150 → đục ≈ 96%
            linePaint.shader = null
            canvas.restore()

            if (edge) {
                // chỉ viền cong ở mép trên, tan dần xuống 2 bên (không viền ở 2 cạnh & đáy)
                val fadeTo = bgRect.top + radius + dp(4f)
                canvas.save()
                canvas.clipRect(bgRect.left, bgRect.top - dp(2f), bgRect.right, fadeTo)
                linePaint.style = Paint.Style.STROKE
                linePaint.color = Color.WHITE
                val bevel = dp(1.6f)
                linePaint.strokeWidth = bevel
                linePaint.shader = LinearGradient(0f, bgRect.top, 0f, fadeTo,
                    Color.argb(if (theme.isDark) 70 else 120, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP)
                innerRect.set(bgRect.left + dp(1f) + bevel / 2f, bgRect.top + dp(1f) + bevel / 2f,
                    bgRect.right - dp(1f) - bevel / 2f, bgRect.bottom + radius)
                val ir = (radius - dp(1f) - bevel / 2f).coerceAtLeast(0f)
                canvas.drawRoundRect(innerRect, ir, ir, linePaint)
                linePaint.strokeWidth = dp(1f)
                linePaint.shader = LinearGradient(0f, bgRect.top, 0f, fadeTo,
                    Color.argb(if (theme.isDark) 190 else 240, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP)
                innerRect.set(bgRect.left + dp(0.5f), bgRect.top + dp(0.5f), bgRect.right - dp(0.5f), bgRect.bottom + radius)
                canvas.drawRoundRect(innerRect, radius, radius, linePaint)
                linePaint.shader = null
                canvas.restore()
                return
            }

            linePaint.style = Paint.Style.STROKE
            linePaint.color = Color.WHITE
            // gờ kính bên trong (2,5D): sáng ở đỉnh, tan ở giữa, sẫm nhẹ ở đáy
            val bevel = dp(1.6f)
            linePaint.strokeWidth = bevel
            linePaint.shader = LinearGradient(0f, bgRect.top, 0f, bgRect.bottom,
                intArrayOf(Color.argb(if (theme.isDark) 70 else 120, 255, 255, 255), Color.argb(0, 255, 255, 255),
                    Color.argb(0, 255, 255, 255), Color.argb(if (theme.isDark) 50 else 26, 0, 0, 0)),
                floatArrayOf(0f, 0.22f, 0.8f, 1f), Shader.TileMode.CLAMP)
            innerRect.set(bgRect); innerRect.inset(dp(1f) + bevel / 2f, dp(1f) + bevel / 2f)
            val ir = (radius - dp(1f) - bevel / 2f).coerceAtLeast(0f)
            canvas.drawRoundRect(innerRect, ir, ir, linePaint)
            // viền ngoài mảnh 1dp: sáng ở đỉnh → gần trong suốt → ánh màu nhấn ở đáy
            linePaint.strokeWidth = dp(1f)
            linePaint.shader = LinearGradient(0f, bgRect.top, 0f, bgRect.bottom,
                intArrayOf(Color.argb(if (theme.isDark) 190 else 240, 255, 255, 255), Color.argb(40, 255, 255, 255),
                    Color.argb(22, 255, 255, 255), ColorUtils.setAlphaComponent(theme.glowColor, if (theme.isDark) 120 else 70)),
                floatArrayOf(0f, 0.25f, 0.7f, 1f), Shader.TileMode.CLAMP)
            bgRect.inset(dp(0.5f), dp(0.5f))
            canvas.drawRoundRect(bgRect, radius, radius, linePaint)
            linePaint.shader = null
        } else if (theme.glassHighlight) {
            linePaint.style = Paint.Style.FILL
            linePaint.shader = null
            linePaint.color = ColorUtils.setAlphaComponent(theme.glowColor, 90)
            canvas.drawRect(0f, bgRect.top, w.toFloat(), bgRect.top + dp(1f), linePaint)
        }
    }

    /**
     * Tấm nền khi không có hình nền: mờ đục như iPhone (≈93%) → nội dung app phía sau không lộ qua
     * khe phím, chữ luôn rõ. (Android không cho bàn phím làm nhòe màn hình phía sau.)
     */
    /**
     * Giao diện Kính lỏng: tấm nền trong suốt 100%, chỉ vẽ cạnh kính cong 3D (viền ~12dp):
     * mép tối dần ra ngoài (cạnh cong xuống), vệt sáng mảnh chạy theo mép trên & uốn ở 2 góc,
     * đường viền ngoài tối mảnh. Mép trên đậm nhất, 2 cạnh bên nhạt dần.
     */
    private fun drawBottomStrip(canvas: Canvas, edge: Boolean, alpha: Int) {
        if (!edge) return
        val kvBottom = content.top + keyboardRow.top + keyboardView.bottom.toFloat()
        val from = kvBottom - dp(14f)
        val to = kvBottom + dp(4f)
        linePaint.style = Paint.Style.FILL
        linePaint.shader = LinearGradient(0f, from, 0f, to,
            ColorUtils.setAlphaComponent(theme.backgroundBottom, 0),
            ColorUtils.setAlphaComponent(theme.backgroundBottom, alpha), Shader.TileMode.CLAMP)
        canvas.drawRect(bgRect.left, from, bgRect.right, bgRect.bottom, linePaint)
        linePaint.shader = null
    }

    private fun drawLiquidGlassEdge(canvas: Canvas, edge: Boolean, radius: Float) {
        val bev = dp(8f)
        val ext = if (edge) radius * 2f else 0f // tràn đáy: kéo hình xuống dưới để không vẽ mép đáy
        // tràn mép: viền chỉ ở mép trên & 2 góc bo, tắt hẳn trước khi xuống 2 cạnh bên
        val fade = if (edge) bgRect.top + radius + dp(2f) else bgRect.top + radius + bev
        fun ring(inset: Float, stroke: Float, top: Int, side: Int, white: Boolean) {
            linePaint.strokeWidth = stroke
            val c = if (white) 255 else 0
            linePaint.shader = LinearGradient(0f, bgRect.top, 0f, fade,
                Color.argb(top, c, c, c), Color.argb(side, c, c, c), Shader.TileMode.CLAMP)
            innerRect.set(bgRect.left + inset, bgRect.top + inset, bgRect.right - inset, bgRect.bottom - inset + ext)
            val r = (radius - inset).coerceAtLeast(0f)
            canvas.drawRoundRect(innerRect, r, r, linePaint)
        }
        linePaint.style = Paint.Style.STROKE
        linePaint.color = Color.WHITE
        // kiểu "Liquid Glass Clear": chỉ một viền trắng sắc (không vạch kẻ bên trong)
        ring(dp(0.75f), dp(1.5f), 185, if (edge) 0 else 150, true)
        // vệt sáng cong ở góc trên trái (và chút ánh ở góc trên phải)
        linePaint.shader = null
        linePaint.strokeCap = Paint.Cap.ROUND
        val ins = dp(0.9f)
        val rr = (radius - ins).coerceAtLeast(1f)
        linePaint.strokeWidth = dp(3f)
        linePaint.color = Color.argb(235, 255, 255, 255)
        innerRect.set(bgRect.left + ins, bgRect.top + ins, bgRect.left + ins + rr * 2, bgRect.top + ins + rr * 2)
        canvas.drawArc(innerRect, 188f, 74f, false, linePaint)
        linePaint.strokeWidth = dp(2f)
        linePaint.color = Color.argb(110, 255, 255, 255)
        innerRect.set(bgRect.right - ins - rr * 2, bgRect.top + ins, bgRect.right - ins, bgRect.top + ins + rr * 2)
        canvas.drawArc(innerRect, 300f, 30f, false, linePaint)
        if (!edge) { // thả nổi: thêm vệt sáng góc dưới phải như thẻ kính
            linePaint.strokeWidth = dp(3f)
            linePaint.color = Color.argb(200, 255, 255, 255)
            innerRect.set(bgRect.right - ins - rr * 2, bgRect.bottom - ins - rr * 2, bgRect.right - ins, bgRect.bottom - ins)
            canvas.drawArc(innerRect, 8f, 74f, false, linePaint)
        }
        linePaint.strokeCap = Paint.Cap.BUTT
        linePaint.color = Color.WHITE
        linePaint.shader = null
        linePaint.style = Paint.Style.FILL
    }

    /**
     * Quả địa cầu chống chạm nhầm (bàn tay cầm máy hay chạm vào góc trái dưới):
     *  - bỏ qua vùng chạm to (bàn tay / gốc ngón cái), chạm sát mép trái/dưới màn hình;
     *  - bỏ qua khi vừa gõ phím (< 0,3 giây) hoặc đang có ngón khác trên bàn phím;
     *  - chỉ đổi khi là cú bấm gọn: nhả trong 0,5 giây, không trượt, nhả vẫn trên nút.
     * Nhấn giữ (≥ 0,5 giây, không trượt) → chọn bàn phím khác như cũ.
     */
    private inner class GlobeGuard : View.OnTouchListener {
        private var valid = false
        private var downTime = 0L
        private var downX = 0f
        private var downY = 0f
        private var longFired = false
        private val longPress = Runnable {
            if (valid) { longFired = true; btnGlobe.isPressed = false; toolbarListener?.onGlobeLongPress() }
        }

        override fun onTouch(v: View, ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val dm = resources.displayMetrics
                    val now = SystemClock.uptimeMillis()
                    val palm = ev.getTouchMajor(0) > dp(24f) || ev.getSize(0) > 0.45f
                    val edge = ev.rawX < dp(5f) || ev.rawY > dm.heightPixels - dp(4f)
                    val typing = now - keyboardView.lastKeyTime < 300L || keyboardView.isTouching
                    valid = !palm && !edge && !typing
                    downTime = now; downX = ev.rawX; downY = ev.rawY; longFired = false
                    if (valid) {
                        v.isPressed = true
                        v.postDelayed(longPress, 500L)
                    }
                }
                MotionEvent.ACTION_MOVE -> if (valid) {
                    if (kotlin.math.hypot(ev.rawX - downX, ev.rawY - downY) > dp(10f) || ev.pointerCount > 1 ||
                        ev.getTouchMajor(0) > dp(24f)) {
                        valid = false; v.isPressed = false; v.removeCallbacks(longPress)
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN -> { valid = false; v.isPressed = false; v.removeCallbacks(longPress) }
                MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(longPress)
                    v.isPressed = false
                    val inside = ev.x >= 0 && ev.y >= 0 && ev.x <= v.width && ev.y <= v.height
                    if (valid && !longFired && inside && SystemClock.uptimeMillis() - downTime < 500L) {
                        v.playSoundEffect(android.view.SoundEffectConstants.CLICK)
                        toolbarListener?.onTelexClicked()
                    }
                    valid = false
                }
                MotionEvent.ACTION_CANCEL -> { valid = false; v.isPressed = false; v.removeCallbacks(longPress) }
            }
            return true
        }
    }

    // ---- Tết: ảnh kỳ lân & pháo ở đệm dưới — co giãn theo chiều cao đệm, giữ đúng tỉ lệ (không méo)
    private var tetPad: Bitmap? = null
    private val padRect = Rect()
    private val padDst = RectF()
    private val decoRect = Rect()

    private fun drawTetPad(canvas: Canvas) {
        if (bottomBar.visibility != View.VISIBLE || bottomBar.height <= 0) return
        val art = tetPad ?: runCatching {
            BitmapFactory.decodeResource(resources, com.vietkey.keyboard.R.drawable.tet_pad)
        }.getOrNull()?.also { tetPad = it } ?: return
        padRect.set(0, 0, bottomBar.width, bottomBar.height)
        offsetDescendantRectToMyCoords(bottomBar, padRect)
        val h = padRect.height().toFloat()
        // vừa chiều cao; nếu rộng quá màn hình thì vừa chiều ngang (vẫn giữ tỉ lệ)
        val scale = min(h / art.height, width.toFloat() / art.width)
        val w = art.width * scale
        val ah = art.height * scale
        val left = (width - w) / 2f
        val top = padRect.top + (h - ah) / 2f
        padDst.set(left, top, left + w, top + ah)
        canvas.drawBitmap(art, null, padDst, bitmapPaint)
        // chữ trang trí nằm giữa kỳ lân (bên trái) và pháo (bên phải)
        decoRect.set(0, 0, 1, 1)
        offsetDescendantRectToMyCoords(decoText, decoRect)
        val off = decoRect.left.toFloat()
        decoText.setSafeRange(left + w * TET_TEXT_FROM - off, left + w * TET_TEXT_TO - off)
    }

    /** Màu chữ đặt thẳng trên tấm nền (gợi ý, tìm kiếm): Trong suốt có chữ phím đen nhưng nền tấm vẫn tối-trong → chữ trắng. */
    private val panelTextColor get() = if (theme.clearLike || theme.hasFixedBg) theme.toolbarColor else theme.textColor

    private fun panelAlpha(): Int = when {
        theme.isLiquid -> 26 // Kính lỏng: ánh rất nhẹ ≈10% (phím có viền + bóng nên vẫn nổi trên nền trắng)
        theme.id == ThemePresets.CLEAR.id -> 150
        else -> 252
    }



    companion object {
        /** Phần chiều cao màn hình tối đa bàn phím được che khi còn thanh tìm kiếm. */
        private const val MAX_SHARE_PORTRAIT = 0.55f
        private const val MAX_SHARE_LANDSCAPE = 0.80f

        /** Hình nền đã giải nén (3 nền gần nhất) → đổi bộ giao diện qua lại hiện nền ngay. */
        private val BG_CACHE = object : android.util.LruCache<String, Bitmap>(3) {}
        /** Hệ thống thiếu RAM → bỏ hình nền & ảnh phím đã nhớ. */
        fun trimSharedCaches() { BG_CACHE.evictAll(); KeyboardView.trimSharedCaches() }
        private const val MAX_SUGGESTIONS = 3
        /** Bàn phím thả nổi rộng 84% màn hình → còn chỗ để kéo sang hai bên. */
        private const val FLOAT_WIDTH = 0.84f
        /** Khoảng trống giữa kỳ lân và pháo trong ảnh đệm Tết (tỉ lệ theo bề ngang ảnh). */
        private const val TET_TEXT_FROM = 0.30f
        private const val TET_TEXT_TO = 0.72f

        /**
         * Nền Thủy Tinh: chuyển màu pastel cam đào → hồng → xanh nhạt theo đường chéo, vệt sáng mềm
         * và giọt nước li ti (như ảnh mẫu). Vẽ một lần, nhớ trong BG_CACHE.
         */
        fun glassRainBackground(): Bitmap {
            val w = 960; val h = 560
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(Color.rgb(252, 222, 176), Color.rgb(247, 186, 160), Color.rgb(247, 204, 184), Color.rgb(194, 211, 229)),
                floatArrayOf(0f, 0.36f, 0.62f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            fun blob(x: Float, y: Float, r: Float, col: Int) {
                p.shader = android.graphics.RadialGradient(x, y, r, col, col and 0x00FFFFFF, Shader.TileMode.CLAMP)
                c.drawCircle(x, y, r, p)
            }
            blob(w * 1f, 0f, w * 0.55f, Color.argb(215, 186, 207, 230))
            blob(w * 0.08f, h * 1f, w * 0.42f, Color.argb(170, 252, 218, 168))
            blob(w * 0.55f, h * 0.55f, w * 0.32f, Color.argb(110, 253, 226, 210))
            // vệt sáng chéo mềm
            c.save(); c.rotate(18f, w * 0.62f, 0f)
            p.shader = LinearGradient(w * 0.62f - 80f, 0f, w * 0.62f + 80f, 0f,
                intArrayOf(Color.TRANSPARENT, Color.argb(52, 255, 255, 255), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.drawRect(w * 0.62f - 80f, -h.toFloat(), w * 0.62f + 80f, h * 2f, p)
            c.restore()
            // giọt nước li ti (cố định, không ngẫu nhiên mỗi lần)
            val rnd = java.util.Random(7)
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
            repeat(42) {
                val x = rnd.nextFloat() * w; val y = rnd.nextFloat() * h; val r = 2.2f + rnd.nextFloat() * 5.5f
                p.shader = null; p.color = Color.argb(26, 115, 75, 64); c.drawCircle(x, y + r * 0.3f, r * 1.05f, p)
                p.shader = android.graphics.RadialGradient(x - r * 0.3f, y - r * 0.3f, r * 1.2f,
                    intArrayOf(Color.argb(165, 255, 255, 255), Color.argb(30, 255, 255, 255), Color.argb(110, 255, 255, 255)),
                    floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
                c.drawCircle(x, y, r, p)
                stroke.strokeWidth = maxOf(0.8f, r * 0.13f); stroke.color = Color.argb(175, 255, 255, 255); c.drawCircle(x, y, r, stroke)
                p.shader = null; p.color = Color.argb(240, 255, 255, 255); c.drawCircle(x - r * 0.35f, y - r * 0.35f, r * 0.26f, p)
            }
            return out
        }

        private val BG_EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor { r ->
            Thread(r, "vietkey-bg").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }
        }
    }
}
