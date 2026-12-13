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

    fun apply(simpleStyle: Boolean, dark: Boolean) {
        simple = simpleStyle
        simpleDark = dark
        if (!simpleStyle) {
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
