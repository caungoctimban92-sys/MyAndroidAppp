package com.vietkey.keyboard.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import com.vietkey.keyboard.R

/**
 * Dòng chữ trang trí ở chỗ đệm dưới bàn phím (giữa quả địa cầu và micro), có icon hai bên.
 * Cỡ chữ tự co theo chỗ trống — chỉ đổi cỡ, không kéo dãn → không bao giờ méo.
 * Viền tối + bóng đổ để nổi trên mọi nền; màu neon có quầng sáng.
 */
class DecoTextView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : View(context, attrs) {

    data class Style(val text: String, val font: String, val color: String, val icon: String)

    private var current: Style? = null
    private var typeface: Typeface = Typeface.DEFAULT_BOLD
    private var iconL: Bitmap? = null
    private var iconR: Bitmap? = null

    private val dens = resources.displayMetrics.density
    private fun dp(v: Float) = v * dens

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; color = Color.argb(215, 20, 16, 30)
    }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL_AND_STROKE }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bounds = Rect()
    private val dst = RectF()

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setStyle(s: Style?) {
        if (s == current) return
        current = s
        if (s != null) {
            typeface = loadFont(context, s.font)
            val (l, r) = icons(s.icon)
            iconL = l?.let { decode(it) }
            iconR = if (r == l) iconL else r?.let { decode(it) }
        } else { iconL = null; iconR = null }
        visibility = if (s == null || s.text.isBlank()) INVISIBLE else VISIBLE
        invalidate()
    }

    private fun decode(res: Int): Bitmap? = runCatching { BitmapFactory.decodeResource(resources, res) }.getOrNull()

    override fun onDraw(canvas: Canvas) {
        val s = current ?: return
        val text = s.text.trim()
        if (text.isEmpty() || width <= 0 || height <= 0) return
        val padX = dp(4f)
        val availW = width - padX * 2
        // chừa 4dp phía dưới để chữ/icon không chạm thanh vuốt Home
        val availH = height - dp(4f)
        val gap = dp(5f)
        val hasIcon = iconL != null && iconR != null

        // cỡ chữ: chiếm ~92% chiều cao, co lại tới khi vừa bề ngang (kể cả icon)
        // bắt đầu ~80% chiều cao; sau đó co tới khi cả nét chữ thật (dấu ngã, đuôi g/y,
        // viền + bóng) nằm gọn trong 82% khung và vừa bề ngang
        var size = availH * 0.80f
        var iconH = 0f
        var iconsW = 0f
        var tw: Float
        while (true) {
            fill.typeface = typeface
            fill.textSize = size
            tw = fill.measureText(text)
            fill.getTextBounds(text, 0, text.length, bounds)
            val th = bounds.height().toFloat()
            if (hasIcon) {
                iconH = minOf(availH * 0.86f, th * 1.6f) // gọn trong khung, cân với chữ
                iconsW = iconH * iconL!!.width / iconL!!.height + iconH * iconR!!.width / iconR!!.height + gap * 2
            }
            val inkH = th + maxOf(dp(1.4f), size * 0.06f) * 2f + dp(2f)
            if ((tw + iconsW <= availW && inkH <= availH * 0.82f) || size <= dp(8f)) break
            size *= 0.94f
        }
        val total = tw + iconsW
        var x = (width - total) / 2f
        val cy = availH / 2f

        if (hasIcon) {
            val l = iconL!!
            val w = iconH * l.width / l.height
            dst.set(x, cy - iconH / 2f, x + w, cy + iconH / 2f)
            canvas.drawBitmap(l, null, dst, iconPaint)
            x += w + gap
        }

        val baseline = cy - (bounds.top + bounds.bottom) / 2f
        val sw = maxOf(dp(1.4f), size * 0.06f)
        // bóng đổ + viền tối
        outline.typeface = typeface
        outline.textSize = size
        outline.strokeWidth = sw * 2f
        outline.setShadowLayer(dp(3f), 0f, dp(1.2f), Color.argb(150, 0, 0, 0))
        canvas.drawText(text, x, baseline, outline)
        // quầng sáng neon
        val glowColor = glowOf(s.color)
        if (glowColor != null) {
            glow.typeface = typeface
            glow.textSize = size
            glow.strokeWidth = sw
            glow.color = glowColor
            glow.setShadowLayer(dp(7f), 0f, 0f, glowColor)
            canvas.drawText(text, x, baseline, glow)
            glow.setShadowLayer(dp(3f), 0f, 0f, glowColor)
            canvas.drawText(text, x, baseline, glow)
        }
        // chữ
        fill.shader = shaderOf(s.color, x, x + tw)
        fill.color = solidOf(s.color)
        canvas.drawText(text, x, baseline, fill)
        fill.shader = null
        x += tw + gap

        if (hasIcon) {
            val r = iconR!!
            val w = iconH * r.width / r.height
            dst.set(x, cy - iconH / 2f, x + w, cy + iconH / 2f)
            canvas.drawBitmap(r, null, dst, iconPaint) // icon đơn (tim, vương miện) dùng 2 bên giống nhau
        }
    }

    private fun shaderOf(c: String, x0: Float, x1: Float): Shader? = when (c) {
        "rainbow" -> LinearGradient(x0, 0f, x1, 0f, RAINBOW, null, Shader.TileMode.CLAMP)
        "mix" -> LinearGradient(x0, 0f, x1, 0f, MIX, null, Shader.TileMode.CLAMP)
        else -> null
    }

    private fun solidOf(c: String): Int = when (c) {
        "pink" -> Color.rgb(255, 130, 225)
        "blue" -> Color.rgb(130, 205, 255)
        "green" -> Color.rgb(150, 255, 165)
        "red" -> Color.rgb(255, 120, 120)
        "purple" -> Color.rgb(205, 150, 255)
        "yellow" -> Color.rgb(255, 232, 115)
        "white" -> Color.WHITE
        else -> Color.WHITE
    }

    private fun glowOf(c: String): Int? = when (c) {
        "pink" -> Color.argb(200, 255, 50, 200)
        "blue" -> Color.argb(200, 30, 140, 255)
        "green" -> Color.argb(200, 40, 220, 90)
        "red" -> Color.argb(200, 255, 40, 40)
        "purple" -> Color.argb(200, 160, 60, 255)
        "yellow" -> Color.argb(200, 255, 190, 0)
        "mix" -> Color.argb(170, 140, 90, 255)
        else -> null
    }

    companion object {
        private val RAINBOW = intArrayOf(
            Color.rgb(255, 59, 48), Color.rgb(255, 149, 0), Color.rgb(255, 214, 10), Color.rgb(52, 199, 89),
            Color.rgb(0, 199, 255), Color.rgb(10, 132, 255), Color.rgb(191, 90, 242),
        )
        private val MIX = intArrayOf(
            Color.rgb(60, 220, 255), Color.rgb(255, 70, 90), Color.rgb(190, 100, 255), Color.rgb(255, 220, 60),
        )

        /** id → tên hiển thị (theo thứ tự trong danh sách chọn). */
        val FONTS = listOf(
            "fiolex_girls" to "SVN Fiolex Girls",
            "iciel_oldstyle" to "iCiel OldStyle",
            "new_rocker" to "SQT New Rocker",
            "han_zi" to "TP Hàn Zi",
        )
        val COLORS = listOf(
            "rainbow" to "Cầu vồng 7 sắc", "pink" to "Neon hồng", "blue" to "Neon xanh dương",
            "green" to "Neon xanh lá", "red" to "Neon đỏ", "purple" to "Neon tím", "yellow" to "Neon vàng",
            "mix" to "Neon xanh - đỏ - tím - vàng", "white" to "Trắng",
        )
        val ICONS = listOf(
            "none" to "Không dùng", "canh_trang" to "Cánh trắng", "canh_bac" to "Cánh bạc",
            "canh_vang" to "Cánh vàng", "canh_vang_bac" to "Cánh vàng bạc", "canh_den" to "Cánh đen",
"trai_tim" to "Trái tim", "vuong_mien" to "Vương miện",
        )

        fun icons(id: String): Pair<Int?, Int?> = when (id) {
            "canh_trang" -> R.drawable.deco_canh_trang_trai to R.drawable.deco_canh_trang_phai
            "canh_bac" -> R.drawable.deco_canh_bac_trai to R.drawable.deco_canh_bac_phai
            "canh_vang" -> R.drawable.deco_canh_vang_trai to R.drawable.deco_canh_vang_phai
            "canh_vang_bac" -> R.drawable.deco_canh_vang_bac_trai to R.drawable.deco_canh_vang_bac_phai
            "canh_den" -> R.drawable.deco_canh_den_trai to R.drawable.deco_canh_den_phai
            "trai_tim" -> R.drawable.deco_trai_tim to R.drawable.deco_trai_tim
            "vuong_mien" -> R.drawable.deco_vuong_mien to R.drawable.deco_vuong_mien
            else -> null to null
        }

        private val fontCache = HashMap<String, Typeface>()
        fun loadFont(context: Context, id: String): Typeface = fontCache.getOrPut(id) {
            runCatching { Typeface.createFromAsset(context.assets, "fonts/$id.ttf") }.getOrDefault(Typeface.DEFAULT_BOLD)
        }
    }
}
