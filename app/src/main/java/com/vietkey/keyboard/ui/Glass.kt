package com.vietkey.keyboard.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import com.vietkey.keyboard.theme.KeyboardTheme
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Màu & thông số chung của giao diện Liquid Glass. */
object GlassStyle {
    // Bảng màu app – tên giữ như cũ để khỏi sửa nhiều chỗ. Giá trị đổi theo giao diện app (apply()).
    @JvmStatic var CYAN = 0xFFF2C66D.toInt()      // màu nhấn chính (Trống đồng: vàng kim · Đơn giản: xanh iOS)
    @JvmStatic var VIOLET = 0xFFC9822F.toInt()    // màu nhấn phụ
    @JvmStatic var PINK = 0xFFE0503C.toInt()      // màu cảnh báo
    @JvmStatic var TEXT = 0xFFFFFFFF.toInt()
    @JvmStatic var TEXT_DIM = 0x8CFFFFFF.toInt()
    /** Màu chữ/biểu tượng đặt trên nền màu nhấn (nút ✓, nút +). */
    @JvmStatic var ON_ACCENT = 0xFF3C0608.toInt()

    /** Giao diện app "Đơn giản" kiểu iOS: nền phẳng, thẻ đặc, không hiệu ứng kính. */
    @JvmStatic var simple = false
        private set
    @JvmStatic var simpleDark = false
        private set
    /** Giao diện app "Tết 2027": nền nhung đỏ, thẻ viền chỉ vàng khâu nổi, nút & ô nhập màu kem. */
    @JvmStatic var tet = false
        private set
    /** Tết 2027: vàng kim, kem, đỏ đậm (chữ trên nền kem). */
    const val TET_GOLD = 0xFFF6D27E.toInt()
    const val TET_CREAM = 0xFFF8ECD6.toInt()
    const val TET_INK = 0xFF8A1A1E.toInt()
    /** Chữ nằm thẳng trên ảnh nền (ngoài thẻ): kem sáng, có bóng đỏ sẫm. */
    const val TET_PHOTO_TEXT = 0xFFFFF4E4.toInt()
    /** Màu nền trang (dùng cho các lớp mờ dần ở đầu / cuối trang). */
    @JvmStatic var PAGE_BG = 0xFF2D0406.toInt()
        private set
    /** Màu thẻ đặc (nền ô dính, bảng chọn…). */
    @JvmStatic var CARD = 0xFF420909.toInt()
        private set
    @JvmStatic var SEPARATOR = 0x16FFFFFF
        private set
    @JvmStatic var SWITCH_ON = 0xFF34C759.toInt()
        private set

    fun apply(simpleStyle: Boolean, dark: Boolean, tetStyle: Boolean = false) {
        simple = simpleStyle
        simpleDark = dark
        tet = tetStyle && !simpleStyle
        if (tet) {
            // thẻ màu be → chữ đỏ sẫm, màu nhấn đỏ (đọc rõ trên nền be)
            CYAN = 0xFFB3262C.toInt(); VIOLET = 0xFFD9A24A.toInt(); PINK = 0xFFD9363A.toInt()
            TEXT = 0xFF6E1418.toInt(); TEXT_DIM = 0xFF8A4A3E.toInt(); ON_ACCENT = 0xFFFFF4E4.toInt()
            PAGE_BG = 0xFF8C1418.toInt(); CARD = 0xFFF3E6CF.toInt(); SEPARATOR = 0x55B08A5A
        } else if (!simpleStyle) {
            CYAN = 0xFFF2C66D.toInt(); VIOLET = 0xFFC9822F.toInt(); PINK = 0xFFE0503C.toInt()
            TEXT = 0xFFFFFFFF.toInt(); TEXT_DIM = 0x8CFFFFFF.toInt(); ON_ACCENT = 0xFF3C0608.toInt()
            PAGE_BG = 0xFF2D0406.toInt(); CARD = 0xFF420909.toInt(); SEPARATOR = 0x16FFFFFF
        } else if (dark) {
            CYAN = 0xFF0A84FF.toInt(); VIOLET = 0xFF0A84FF.toInt(); PINK = 0xFFFF453A.toInt()
            TEXT = 0xFFFFFFFF.toInt(); TEXT_DIM = 0xFF98989D.toInt(); ON_ACCENT = 0xFFFFFFFF.toInt()
            PAGE_BG = 0xFF000000.toInt(); CARD = 0xFF1C1C1E.toInt(); SEPARATOR = 0xFF38383A.toInt()
            SWITCH_ON = 0xFF30D158.toInt()
        } else {
            CYAN = 0xFF007AFF.toInt(); VIOLET = 0xFF007AFF.toInt(); PINK = 0xFFFF3B30.toInt()
            TEXT = 0xFF000000.toInt(); TEXT_DIM = 0xFF8E8E93.toInt(); ON_ACCENT = 0xFFFFFFFF.toInt()
            PAGE_BG = 0xFFF2F2F7.toInt(); CARD = 0xFFFFFFFF.toInt(); SEPARATOR = 0xFFE5E5EA.toInt()
            SWITCH_ON = 0xFF34C759.toInt()
        }
    }
    /** Lớp ánh đỏ sẫm phủ dưới mặt kính trong app. */
    const val APP_TINT = 0xA82C0406.toInt()   // ≈66% đỏ sẫm: chữ nổi rõ trên hoa văn trống đồng
    /** Ánh khúc xạ ở mép dưới viền kính trong app (vàng nhạt); bàn phím vẫn dùng ánh xanh. */
    const val APP_EDGE = 0xFFFFD99A.toInt()

    /** Độ trong suốt kính 0.5–1.0 (từ thanh trượt 50–100%). */
    @JvmStatic var clarity: Float = 0.90f

    /** Hệ số độ đục mặt kính: kính càng trong, mặt càng mờ nhạt. */
    val fillFactor: Float get() = 1.5f - clarity

    /** Vẽ lại toàn bộ cây view (khi đổi độ trong suốt kính). */
    fun invalidateTree(v: View) {
        v.invalidate()
        v.background?.invalidateSelf()
        if (v is ViewGroup) for (i in 0 until v.childCount) invalidateTree(v.getChildAt(i))
    }
}

private fun Context.dp(v: Float) = v * resources.displayMetrics.density

/**
 * Nền app: ảnh trống đồng (cắt vừa màn hình, đứng yên khi cuộn) + lớp đỏ sẫm mỏng để chữ dễ đọc.
 */
class ImageBackgroundDrawable(private val bitmap: android.graphics.Bitmap) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val matrix = android.graphics.Matrix()
    private val shade = Paint().apply { color = Color.argb(72, 30, 0, 0) }

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        val s = max(bounds.width() / bitmap.width.toFloat(), bounds.height() / bitmap.height.toFloat())
        matrix.setScale(s, s)
        matrix.postTranslate(bounds.left + (bounds.width() - bitmap.width * s) / 2f, bounds.top + (bounds.height() - bitmap.height * s) / 2f)
    }

    override fun draw(canvas: Canvas) {
        canvas.drawColor(0xFF3A0508.toInt())
        canvas.drawBitmap(bitmap, matrix, paint)
        canvas.drawRect(bounds, shade)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

/**
 * Nền "chất lỏng": gradient tối + các đốm màu loang (cyan, tím, hồng).
 */
class LiquidBackgroundDrawable : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var base: LinearGradient? = null
    private val blobs = ArrayList<Pair<RadialGradient, RectF>>()

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        base = LinearGradient(0f, 0f, 0f, h, 0xFF080D1C.toInt(), 0xFF0D0A1F.toInt(), Shader.TileMode.CLAMP)
        blobs.clear()
        fun blob(cx: Float, cy: Float, r: Float, color: Int, alpha: Int) {
            val g = RadialGradient(cx, cy, r, ColorUtils.setAlphaComponent(color, alpha),
                ColorUtils.setAlphaComponent(color, 0), Shader.TileMode.CLAMP)
            blobs += g to RectF(cx - r, cy - r, cx + r, cy + r)
        }
        blob(w * 0.9f, h * 0.10f, w * 0.6f, GlassStyle.CYAN, 70)
        blob(w * 0.05f, h * 0.47f, w * 0.65f, GlassStyle.VIOLET, 75)
        blob(w * 0.95f, h * 0.85f, w * 0.6f, GlassStyle.PINK, 45)
        blob(w * 0.35f, h * 1.0f, w * 0.5f, GlassStyle.CYAN, 30)
    }

    override fun draw(canvas: Canvas) {
        paint.shader = base
        canvas.drawRect(bounds, paint)
        for ((g, r) in blobs) { paint.shader = g; canvas.drawRect(r, paint) }
        paint.shader = null
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

/**
 * Mặt kính mờ với viền cong 3D mảnh:
 *  - mặt: trắng trong suốt (độ đục theo GlassStyle.clarity) + vệt phản chiếu nửa trên
 *  - viền ngoài 1dp: sáng ở mép trên-trái → nhạt giữa → ánh cyan ở mép dưới
 *  - viền trong mảnh màu tối → cảm giác độ dày của kính
 */
class GlassDrawable(
    private val ctx: Context,
    var radiusDp: Float = 22f,
    var tintColor: Int = 0,
    var strength: Float = 1f,
) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()

    private val path = android.graphics.Path()

    /** Trong app (Activity) mặt kính ánh đỏ, viền ánh vàng; trong bàn phím giữ nguyên. */
    private val appStyle = ctx is android.app.Activity

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val r = min(ctx.dp(radiusDp), min(b.width(), b.height()) / 2f)
        rect.set(b)
        if (appStyle && GlassStyle.simple) {
            // Đơn giản kiểu iOS: thẻ đặc phẳng, không viền kính / vệt sáng
            fill.shader = null
            fill.color = GlassStyle.CARD
            val rr = min(r, ctx.dp(14f))
            canvas.drawRoundRect(rect, rr, rr, fill)
            if (tintColor != 0) { fill.color = tintColor; canvas.drawRoundRect(rect, rr, rr, fill) }
            return
        }

        if (appStyle && GlassStyle.tet) { TetPaint.card(ctx, canvas, rect, min(r, ctx.dp(20f)), tintColor); return }

        // 1. Mặt kính: trong suốt theo thanh trượt (90% → chỉ phủ 10% trắng)
        fill.shader = null
        fill.color = Color.argb(((1f - GlassStyle.clarity) * 255 * min(strength, 1.3f)).toInt().coerceIn(8, 160), 255, 255, 255)
        canvas.drawRoundRect(rect, r, r, fill)
        if (appStyle) {
            fill.color = GlassStyle.APP_TINT
            canvas.drawRoundRect(rect, r, r, fill)
        }
        if (tintColor != 0) {
            fill.color = tintColor
            canvas.drawRoundRect(rect, r, r, fill)
        }

        // 2. Viền ngoài 0.8dp: sáng ở đỉnh → gần trong suốt ở giữa → ánh khúc xạ cyan ở đáy
        val sw = ctx.dp(0.8f)
        stroke.strokeWidth = sw
        stroke.color = Color.WHITE
        stroke.shader = LinearGradient(rect.left, rect.top, rect.left + rect.width() * 0.2f, rect.bottom,
            intArrayOf(
                Color.argb((235 * strength).toInt().coerceIn(0, 255), 255, 255, 255),
                Color.argb((40 * strength).toInt().coerceIn(0, 255), 255, 255, 255),
                Color.argb((13 * strength).toInt().coerceIn(0, 255), 255, 255, 255),
                ColorUtils.setAlphaComponent(if (appStyle) GlassStyle.APP_EDGE else 0xFF8CEBFF.toInt(), (140 * strength).toInt().coerceIn(0, 255)),
            ),
            floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
        rect.inset(sw / 2, sw / 2)
        canvas.drawRoundRect(rect, r, r, stroke)
        rect.set(b)

        // 3. Đường viền trong rất mảnh: sáng mờ ở trên, tối ở dưới → độ dày của kính
        val ins = ctx.dp(1.6f)
        stroke.strokeWidth = ctx.dp(0.6f)
        stroke.shader = LinearGradient(0f, rect.top, 0f, rect.bottom,
            intArrayOf(Color.argb(77, 255, 255, 255), Color.TRANSPARENT, Color.argb(56, 0, 0, 0)),
            floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        rect.inset(ins, ins)
        canvas.drawRoundRect(rect, max(0f, r - ins), max(0f, r - ins), stroke)
        rect.set(b)

        // 4. Vệt phản chiếu cong ở góc trên-trái + dải khúc xạ sáng mờ sát đáy
        path.reset()
        path.addRoundRect(rect, r, r, android.graphics.Path.Direction.CW)
        canvas.save()
        canvas.clipPath(path)
        val inset = ctx.dp(1.1f)
        val endX = rect.left + min(rect.width() * 0.55f, ctx.dp(220f))
        stroke.strokeWidth = ctx.dp(1.2f)
        stroke.shader = LinearGradient(rect.left, 0f, endX, 0f,
            intArrayOf(Color.TRANSPARENT, Color.argb((230 * strength).toInt().coerceIn(0, 255), 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.22f, 1f), Shader.TileMode.CLAMP)
        val rr = max(0f, r - inset)
        val arc = RectF(rect.left + inset, rect.top + inset, rect.left + inset + 2 * rr, rect.top + inset + 2 * rr)
        canvas.drawArc(arc, 185f, 85f, false, stroke)
        canvas.drawLine(rect.left + inset + rr, rect.top + inset, endX, rect.top + inset, stroke)
        val bandH = min(ctx.dp(10f), rect.height() / 3)
        fill.color = Color.WHITE
        fill.shader = LinearGradient(0f, rect.bottom - bandH, 0f, rect.bottom,
            Color.TRANSPARENT, Color.argb(30, 150, 230, 255), Shader.TileMode.CLAMP)
        canvas.drawRect(rect.left, rect.bottom - bandH, rect.right, rect.bottom, fill)
        fill.shader = null
        canvas.restore()
        stroke.shader = null
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Công tắc kính (46×26dp). */
class GlassSwitch(context: Context) : View(context) {
    var isChecked = false
        private set
    var onChange: ((Boolean) -> Unit)? = null
    private var pos = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        setOnClickListener { setChecked(!isChecked, animate = true, notify = true) }
        isClickable = true
    }

    fun setChecked(v: Boolean, animate: Boolean = false, notify: Boolean = false) {
        if (v == isChecked && !animate) { pos = if (v) 1f else 0f; invalidate(); return }
        isChecked = v
        val target = if (v) 1f else 0f
        if (animate) {
            ValueAnimator.ofFloat(pos, target).apply {
                duration = 160
                addUpdateListener { pos = it.animatedValue as Float; invalidate() }
            }.start()
        } else { pos = target; invalidate() }
        if (notify) onChange?.invoke(v)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(context.dp(50f).toInt(), context.dp(30f).toInt())

    override fun onDraw(canvas: Canvas) {
        val d = context.dp(1f)
        rect.set(2 * d, 2 * d, width - 2 * d, height - 2 * d)
        val r = rect.height() / 2
        if (GlassStyle.simple) {
            // công tắc iOS: rãnh xanh lá khi bật, xám khi tắt, núm trắng có bóng nhẹ
            paint.style = Paint.Style.FILL
            paint.shader = null
            val off = if (GlassStyle.simpleDark) 0xFF39393D.toInt() else 0xFFE9E9EB.toInt()
            paint.color = ColorUtils.blendARGB(off, GlassStyle.SWITCH_ON, pos)
            canvas.drawRoundRect(rect, r, r, paint)
            val kx = rect.left + r + (rect.width() - 2 * r) * pos
            paint.color = 0x22000000
            canvas.drawCircle(kx, rect.centerY() + d, r - 2 * d, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(kx, rect.centerY(), r - 2 * d, paint)
            return
        }
        if (GlassStyle.tet) { TetPaint.switch(context, canvas, rect, pos, paint); return }
        paint.style = Paint.Style.FILL
        paint.shader = null
        // rãnh TẮT: xám mờ
        paint.color = Color.argb(38, 255, 255, 255)
        canvas.drawRoundRect(rect, r, r, paint)
        // rãnh BẬT: gradient cyan → tím đậm, hiện dần theo pos
        if (pos > 0f) {
            paint.color = Color.WHITE
            paint.alpha = (255 * pos).toInt()
            paint.shader = LinearGradient(rect.left, 0f, rect.right, 0f,
                ColorUtils.setAlphaComponent(GlassStyle.CYAN, 235),
                ColorUtils.setAlphaComponent(GlassStyle.VIOLET, 220), Shader.TileMode.CLAMP)
            canvas.drawRoundRect(rect, r, r, paint)
        }
        // viền kính
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.8f * d
        paint.color = Color.WHITE
        paint.shader = LinearGradient(0f, rect.top, 0f, rect.bottom,
            Color.argb(170, 255, 255, 255), Color.argb(30, 255, 255, 255), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, r, r, paint)
        // núm: TẮT = xám nhạt bên trái, BẬT = trắng sáng bên phải + quầng cyan
        val kx = rect.left + r + (rect.width() - 2 * r) * pos
        val ky = rect.centerY()
        paint.style = Paint.Style.FILL
        if (pos > 0f) {
            paint.color = Color.WHITE
            // quầng sáng nằm gọn trong rãnh (trước đây tràn ra ngoài view nên bị cắt thành ô vuông)
            paint.shader = RadialGradient(kx, ky, r * 1.6f,
                ColorUtils.setAlphaComponent(Color.WHITE, (90 * pos).toInt()), 0, Shader.TileMode.CLAMP)
            canvas.save()
            canvas.clipRect(rect)
            canvas.drawRoundRect(rect, r, r, paint)
            canvas.restore()
        }
        paint.shader = null
        paint.color = ColorUtils.blendARGB(0xFF8A93A6.toInt(), Color.WHITE, pos)
        canvas.drawCircle(kx, ky, r - 3f * d, paint)
    }
}

/** Thanh trượt kính: rãnh mảnh, phần đã chọn gradient tím→cyan, núm kính phát sáng. */
class GlassSlider(context: Context, val min: Int, val max: Int, val step: Int) : View(context) {
    var value: Int = min
        set(v) { field = v.coerceIn(min, max); invalidate() }
    var onChange: ((Int) -> Unit)? = null
    var onRelease: ((Int) -> Unit)? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val knob = GlassDrawable(context, 14f, Color.argb(70, 255, 255, 255), 1.4f)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), context.dp(40f).toInt())

    private val pad get() = context.dp(14f)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val frac = ((e.x - pad) / (width - 2 * pad)).coerceIn(0f, 1f)
                val raw = min + frac * (max - min)
                val snapped = (min + ((raw - min) / step).roundToInt() * step).coerceIn(min, max)
                if (snapped != value) { value = snapped; onChange?.invoke(value) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                onRelease?.invoke(value)
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val d = context.dp(1f)
        val cy = height / 2f
        val left = pad
        val right = width - pad
        val frac = if (max == min) 0f else (value - min).toFloat() / (max - min)
        val kx = left + (right - left) * frac
        rect.set(left, cy - 3 * d, right, cy + 3 * d)
        paint.shader = null
        paint.color = Color.argb(26, 255, 255, 255)
        canvas.drawRoundRect(rect, 3 * d, 3 * d, paint)
        rect.set(left, cy - 3 * d, kx, cy + 3 * d)
        paint.color = Color.WHITE
        paint.shader = LinearGradient(left, 0f, max(kx, left + 1), 0f, GlassStyle.VIOLET, GlassStyle.CYAN, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, 3 * d, 3 * d, paint)
        paint.shader = RadialGradient(kx, cy, 22 * d, ColorUtils.setAlphaComponent(GlassStyle.CYAN, 110), 0, Shader.TileMode.CLAMP)
        canvas.drawCircle(kx, cy, 22 * d, paint)
        paint.shader = null
        knob.setBounds((kx - 12 * d).toInt(), (cy - 12 * d).toInt(), (kx + 12 * d).toInt(), (cy + 12 * d).toInt())
        knob.draw(canvas)
    }
}

/** Bàn phím thu nhỏ để xem trước một theme. */
class ThemePreviewView(context: Context, private val theme: KeyboardTheme) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * 0.62f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val d = context.dp(1f)
        val w = width.toFloat()
        val h = height.toFloat()
        rect.set(0f, 0f, w, h)
        paint.shader = LinearGradient(0f, 0f, 0f, h, theme.backgroundTop, theme.backgroundBottom, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, 12 * d, 12 * d, paint)
        paint.shader = null
        val rows = listOf(10, 9, 9, 5)
        val unit = (w - 8 * d) / 10
        val kh = (h - 10 * d) / 4
        rows.forEachIndexed { r, n ->
            val widths = when (r) {
                2 -> listOf(1.5f) + List(7) { 1f } + listOf(1.5f)
                3 -> listOf(1.5f, 1f, 5f, 1f, 1.5f)
                else -> List(n) { 1f }
            }
            var x = 4 * d + (10 - widths.sum()) * unit / 2
            widths.forEachIndexed { j, wd ->
                rect.set(x + 1.3f * d, 5 * d + r * kh + 1.3f * d, x + wd * unit - 1.3f * d, 5 * d + (r + 1) * kh - 1.3f * d)
                val accent = r == 3 && j == 4
                paint.style = Paint.Style.FILL
                paint.color = if (accent) theme.accentKeyColor else theme.keyColor
                canvas.drawRoundRect(rect, 3 * d, 3 * d, paint)
                theme.borderColor?.let {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 0.6f * d
                    paint.color = it
                    canvas.drawRoundRect(rect, 3 * d, 3 * d, paint)
                }
                x += wd * unit
            }
        }
        paint.style = Paint.Style.FILL
    }
}


/**
 * Nét vẽ giao diện app "Tết 2027" (theo ảnh mẫu): thẻ màu be viền vàng có đường chỉ khâu,
 * nút đỏ viền vàng, ô kem viền đỏ khâu chỉ, công tắc vàng có hoa đào.
 * Mỗi lớp dùng bút riêng và đặt lại độ đục trước khi vẽ (tránh lỗi lớp trước làm mờ lớp sau).
 */
object TetPaint {
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val stitch = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r2 = RectF()

    private fun opaque(p: Paint) { p.color = Color.WHITE; p.alpha = 255 }

    private fun stitchLine(c: Canvas, rect: RectF, r: Float, ins: Float, d: Float, color: Int) {
        if (rect.width() <= 44 * d || rect.height() <= 30 * d) return
        stitch.strokeWidth = 1.1f * d; stitch.color = color; stitch.shader = null
        stitch.pathEffect = android.graphics.DashPathEffect(floatArrayOf(4.5f * d, 3f * d), 0f)
        r2.set(rect); r2.inset(ins, ins); c.drawRoundRect(r2, max(0f, r - ins), max(0f, r - ins), stitch)
    }

    /** Thẻ màu be: mặt be sáng, viền vàng ánh kim, đường chỉ nâu nhạt nét đứt. */
    fun card(ctx: Context, c: Canvas, rect: RectF, r: Float, tintColor: Int) {
        val d = ctx.resources.displayMetrics.density
        opaque(body)
        body.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, 0xFFF9F0DF.toInt(), 0xFFEFE0C6.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, r, r, body); body.shader = null
        if (tintColor != 0) { tint.shader = null; tint.color = tintColor; c.drawRoundRect(rect, r, r, tint) }
        val sw = 2f * d
        opaque(edge); edge.pathEffect = null; edge.strokeWidth = sw
        edge.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, 0xFFF7D78C.toInt(), 0xFFC8963E.toInt(), Shader.TileMode.CLAMP)
        r2.set(rect); r2.inset(sw / 2, sw / 2); c.drawRoundRect(r2, r, r, edge); edge.shader = null
        stitchLine(c, rect, r, 5.5f * d, d, 0xB0B48E5E.toInt())
    }

    /** Nút / tab đang chọn: đỏ viền vàng, đường chỉ vàng nét đứt. */
    fun red(ctx: Context, c: Canvas, rect: RectF, r: Float) {
        val d = ctx.resources.displayMetrics.density
        opaque(body)
        body.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, 0xFFB5222A.toInt(), 0xFF8C1418.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, r, r, body); body.shader = null
        val sw = 1.8f * d
        opaque(edge); edge.pathEffect = null; edge.strokeWidth = sw
        edge.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, 0xFFFFE8A8.toInt(), 0xFFC4903A.toInt(), Shader.TileMode.CLAMP)
        r2.set(rect); r2.inset(sw / 2, sw / 2); c.drawRoundRect(r2, r, r, edge); edge.shader = null
        stitchLine(c, rect, r, 5f * d, d, 0xD0F2C978.toInt())
    }

    /** Ô kem (ô nhập, nút chưa chọn, thanh tab): kem sáng, viền đỏ, đường chỉ đỏ nét đứt. */
    fun cream(ctx: Context, c: Canvas, rect: RectF, r: Float) {
        val d = ctx.resources.displayMetrics.density
        opaque(body)
        body.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, 0xFFFBF2E2.toInt(), 0xFFEEDCBD.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, r, r, body); body.shader = null
        val sw = 1.8f * d
        edge.shader = null; edge.pathEffect = null; edge.strokeWidth = sw; edge.color = 0xFFB3262C.toInt()
        r2.set(rect); r2.inset(sw / 2, sw / 2); c.drawRoundRect(r2, r, r, edge)
        stitchLine(c, rect, r, 4.6f * d, d, 0xA6B3262C.toInt())
    }

    /** Khung tiêu đề mục: thẻ đỏ viền vàng có đường vàng mảnh bên trong. */
    fun tag(ctx: Context, c: Canvas, rect: RectF) {
        val d = ctx.resources.displayMetrics.density
        val r = 5f * d
        shadow.color = 0x55280000; r2.set(rect); r2.offset(0f, 2f * d); c.drawRoundRect(r2, r, r, shadow)
        opaque(body)
        body.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, 0xFFBA262E.toInt(), 0xFF8E1519.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, r, r, body); body.shader = null
        opaque(edge); edge.pathEffect = null; edge.strokeWidth = 1.4f * d
        edge.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, 0xFFFFE6A2.toInt(), 0xFFC7953C.toInt(), Shader.TileMode.CLAMP)
        r2.set(rect); r2.inset(0.7f * d, 0.7f * d); c.drawRoundRect(r2, r, r, edge); edge.shader = null
        edge.strokeWidth = 0.7f * d; edge.color = 0x8CFAD685.toInt()
        r2.set(rect); r2.inset(2.8f * d, 2.8f * d); c.drawRoundRect(r2, r * 0.6f, r * 0.6f, edge)
    }

    /** Công tắc: BẬT = rãnh vàng, núm kem, hoa đào nhỏ bên trái; TẮT = rãnh be xám, núm trắng. */
    fun switch(ctx: Context, c: Canvas, rect: RectF, pos: Float, p: Paint) {
        val d = ctx.resources.displayMetrics.density
        val r = rect.height() / 2
        p.style = Paint.Style.FILL; p.shader = null
        p.color = ColorUtils.blendARGB(0xFFD9C6B2.toInt(), 0xFFE8B85A.toInt(), pos)
        c.drawRoundRect(rect, r, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f * d
        p.color = ColorUtils.blendARGB(0xFFBFA68C.toInt(), 0xFFC8963E.toInt(), pos)
        c.drawRoundRect(rect, r, r, p)
        p.style = Paint.Style.FILL
        if (pos > 0.5f) {
            val fx = rect.left + r; val fy = rect.centerY(); val pr = r * 0.32f
            val a = (255 * (pos - 0.5f) * 2).toInt().coerceIn(0, 255)
            p.color = ColorUtils.setAlphaComponent(0xFFF6A3B4.toInt(), a)
            for (i in 0 until 5) {
                val ang = Math.toRadians(-90.0 + i * 72.0)
                c.drawCircle(fx + (pr * 0.9f * Math.cos(ang)).toFloat(), fy + (pr * 0.9f * Math.sin(ang)).toFloat(), pr * 0.62f, p)
            }
            p.color = ColorUtils.setAlphaComponent(0xFFE8506E.toInt(), a); c.drawCircle(fx, fy, pr * 0.35f, p)
        }
        val kx = rect.left + r + (rect.width() - 2 * r) * pos
        p.color = 0x33000000; c.drawCircle(kx, rect.centerY() + d, r - 2.5f * d, p)
        p.color = ColorUtils.blendARGB(0xFFFFFFFF.toInt(), 0xFFFBF3E4.toInt(), pos)
        c.drawCircle(kx, rect.centerY(), r - 2.5f * d, p)
    }
}

/** Ô kem viền đỏ khâu chỉ (ô nhập, nút chưa chọn, thanh tab) cho giao diện Tết 2027. */
class TetCreamDrawable(ctx: Context, radiusDp: Float) : Drawable() {
    private val c0 = ctx; private val rd = radiusDp; private val rect = RectF()
    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        rect.set(bounds); TetPaint.cream(c0, canvas, rect, min(c0.dp(rd), min(rect.width(), rect.height()) / 2f))
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Nút / tab đang chọn: đỏ viền vàng khâu chỉ. */
class TetRedDrawable(ctx: Context, radiusDp: Float) : Drawable() {
    private val c0 = ctx; private val rd = radiusDp; private val rect = RectF()
    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        rect.set(bounds); TetPaint.red(c0, canvas, rect, min(c0.dp(rd), min(rect.width(), rect.height()) / 2f))
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * Khung tiêu đề mục (BÀN PHÍM, ỨNG DỤNG…): thẻ đỏ viền vàng, đồng xu treo bên trái, cành mai bên phải.
 * Đặt làm nền của TextView; TextView chừa lề [padLeft] / [padRight] cho đồng xu & cành mai.
 */
class TetTagDrawable(private val ctx: Context) : Drawable() {
    private val rect = RectF()
    private val dst = RectF()
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val cord = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE6B45A.toInt() }
    override fun draw(canvas: Canvas) {
        val b = bounds; if (b.isEmpty) return
        val d = ctx.resources.displayMetrics.density
        rect.set(b.left + 10f * d, b.top + 8f * d, b.right - 16f * d, b.bottom.toFloat() - 2f * d)
        TetPaint.tag(ctx, canvas, rect)
        bmp(ctx, com.vietkey.keyboard.R.drawable.tet27_coin)?.let { coin ->
            val s = 17f * d
            cord.strokeWidth = 1.2f * d
            canvas.drawLine(rect.left + 1.5f * d, b.top.toFloat(), rect.left + 1.5f * d, rect.top + 6f * d, cord)
            dst.set(rect.left - s / 2f, rect.top + 3f * d, rect.left + s / 2f, rect.top + 3f * d + s)
            canvas.drawBitmap(coin, null, dst, bmpPaint)
        }
        bmp(ctx, com.vietkey.keyboard.R.drawable.tet27_mai)?.let { mai ->
            val w = 34f * d; val h = w * mai.height / mai.width
            dst.set(rect.right - w * 0.45f, b.top.toFloat(), rect.right + w * 0.55f, b.top + h)
            canvas.drawBitmap(mai, null, dst, bmpPaint)
        }
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        private val CACHE = java.util.concurrent.ConcurrentHashMap<Int, android.graphics.Bitmap>()
        fun bmp(ctx: Context, res: Int): android.graphics.Bitmap? = CACHE[res] ?: runCatching {
            android.graphics.BitmapFactory.decodeResource(ctx.resources, res)
        }.getOrNull()?.also { CACHE[res] = it }
        /** Lề trái/phải (dp) TextView cần chừa cho đồng xu & cành mai. */
        const val PAD_LEFT_DP = 22f
        const val PAD_RIGHT_DP = 30f
    }
}

/**
 * Nền app Tết 2027: ảnh nền Tết (đào, mai, đèn lồng, dê, mây vàng…) phủ kín màn hình, đứng yên khi cuộn.
 * Ảnh được giải nén một lần rồi nhớ lại (mở lại trang không phải giải nén lại).
 */
class TetBackgroundDrawable(private val ctx: Context) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val matrix = android.graphics.Matrix()
    private val bmp: android.graphics.Bitmap? = photo(ctx)

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        val b = bmp ?: return
        val s = max(bounds.width() / b.width.toFloat(), bounds.height() / b.height.toFloat())
        matrix.setScale(s, s)
        matrix.postTranslate(bounds.left + (bounds.width() - b.width * s) / 2f, bounds.top + (bounds.height() - b.height * s) / 2f)
    }

    override fun draw(canvas: Canvas) {
        canvas.drawColor(0xFF8C1418.toInt())
        bmp?.let { canvas.drawBitmap(it, matrix, paint) }
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE

    companion object {
        @Volatile private var cached: android.graphics.Bitmap? = null
        fun photo(ctx: Context): android.graphics.Bitmap? = cached ?: runCatching {
            android.graphics.BitmapFactory.decodeResource(ctx.resources, com.vietkey.keyboard.R.drawable.tet27_bg)
        }.getOrNull()?.also { cached = it }
    }
}
