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
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.rgb(255, 242, 196) }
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

    private var safeFrom = Float.NaN
    private var safeTo = Float.NaN

    /** Giới hạn bề ngang chữ trong [from, to] (toạ độ của view này), NaN = cả view. */
    fun setSafeRange(from: Float, to: Float) {
        val same = (from.isNaN() && safeFrom.isNaN() || kotlin.math.abs(from - safeFrom) < 0.5f) &&
            (to.isNaN() && safeTo.isNaN() || kotlin.math.abs(to - safeTo) < 0.5f)
        if (same) return
        safeFrom = from; safeTo = to
        invalidate()
    }

    private var hatCache: Bitmap? = null
    private fun hatBmp(): Bitmap? = hatCache ?: decode(R.drawable.xmas_hat)?.also { hatCache = it }
    private var hornCache: Bitmap? = null
    private fun hornBmp(): Bitmap? = hornCache ?: decode(R.drawable.devil_horn)?.also { hornCache = it }

    private fun decode(res: Int): Bitmap? = runCatching { BitmapFactory.decodeResource(resources, res) }.getOrNull()

    override fun onDraw(canvas: Canvas) {
        val s = current ?: return
        val text = s.text.trim()
        if (text.isEmpty() || width <= 0 || height <= 0) return
        if (s.color == "glass") { drawGlass(canvas, text); return }
        val padX = dp(4f)
        val rangeL = if (safeFrom.isNaN()) padX else maxOf(padX, safeFrom)
        val rangeR = if (safeTo.isNaN()) width - padX else minOf(width - padX, safeTo)
        if (rangeR - rangeL < dp(24f)) return
        val availW = rangeR - rangeL
        // chừa 4dp phía dưới để chữ/icon không chạm thanh vuốt Home
        val availH = height - dp(4f)
        val gap = dp(5f)
        val hasIcon = iconL != null && iconR != null
        val gold = s.color == "gold"
        val fire = s.color == "fire"
        val chrome = s.color == "chrome"
        val neon = s.color == "neon"
        val xmas = s.color == "xmas"
        val cute = s.color == "cute"
        val glass = s.color == "glass"
        // nhựa ruồi: thêm mũ ông già Noel trên chữ cái đầu & cuối
        val hats = s.icon == "holly"
        // icon cánh dơi lửa: thêm cặp sừng trên chữ cái đầu
        val horns = s.icon == "canh_ac_quy"
        // icon thiên thần: thêm vòng hào quang trên chữ cái đầu
        val halo = s.icon == "canh_thien_than"

        // cỡ chữ: chiếm ~92% chiều cao, co lại tới khi vừa bề ngang (kể cả icon)
        // bắt đầu ~80% chiều cao; sau đó co tới khi cả nét chữ thật (dấu ngã, đuôi g/y,
        // viền + bóng) nằm gọn trong 82% khung và vừa bề ngang
        // Neon (New Rocker bè) & Cute (Nunito tròn đậm): chữ trông to hơn các bộ khác → cỡ nhỏ lại
        var size = availH * (if (neon || cute) 0.45f else 0.80f)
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
                // cánh tốc độ dẹt & dài → thấp hơn chữ một chút cho cân
                iconH = if (s.icon == "canh_toc_do") minOf(availH * 0.6f, th * 0.9f) else minOf(availH * 0.86f, th * 1.6f)
                iconsW = iconH * iconL!!.width / iconL!!.height + iconH * iconR!!.width / iconR!!.height + gap * 2
            }
            val inkH = th + maxOf(dp(1.4f), size * 0.06f) * 2f + dp(2f) + (if (halo || horns || hats) size * 0.22f else 0f)
            if ((tw + iconsW <= availW && inkH <= availH * 0.82f) || size <= dp(8f)) break
            size *= 0.94f
        }
        val total = tw + iconsW
        var x = (rangeL + rangeR - total) / 2f
        val cy = availH / 2f
        val haloShift = if (halo || horns || hats) size * 0.11f else 0f // chữ lùi xuống nhường chỗ hào quang

        if (hasIcon) {
            val l = iconL!!
            val w = iconH * l.width / l.height
            dst.set(x, cy - iconH / 2f, x + w, cy + iconH / 2f)
            canvas.drawBitmap(l, null, dst, iconPaint)
            x += w + gap
        }

        val baseline = cy - (bounds.top + bounds.bottom) / 2f + haloShift
        val sw = maxOf(dp(1.4f), size * 0.06f)
        if (glass) {
            // thủy tinh trong (như ảnh mẫu Thủy Tinh): bóng đổ ấm mềm + viền xám tím mảnh
            outline.typeface = typeface; outline.textSize = size; outline.strokeWidth = sw * 1.15f
            outline.color = Color.argb(150, 150, 146, 172)
            outline.setShadowLayer(dp(2.4f), 0f, dp(1.6f), Color.argb(80, 120, 70, 60))
            canvas.drawText(text, x, baseline, outline)
            outline.color = Color.argb(215, 20, 16, 30)
        } else if (xmas || cute) {
            // chữ tròn bóng đỏ → xanh lá (như ảnh mẫu): viền trắng mảnh + bóng đổ nhẹ
            outline.color = Color.WHITE
            outline.typeface = typeface; outline.textSize = size; outline.strokeWidth = sw * 1.1f
            outline.setShadowLayer(dp(2f), 0f, dp(1.2f), Color.argb(90, 120, 40, 30))
            canvas.drawText(text, x, baseline, outline)
            outline.color = Color.argb(215, 20, 16, 30)
        } else if (neon) {
            // tím neon kim loại (như ảnh mẫu): quầng tím, viền trắng mảnh
            glow.typeface = typeface; glow.textSize = size; glow.strokeWidth = sw * 1.4f
            glow.color = Color.argb(150, 180, 80, 255)
            glow.setShadowLayer(dp(8f), 0f, 0f, Color.argb(240, 170, 70, 255))
            canvas.drawText(text, x, baseline, glow)
            outline.color = Color.rgb(250, 240, 255)
            outline.typeface = typeface; outline.textSize = size; outline.strokeWidth = sw * 0.9f
            outline.setShadowLayer(dp(2f), 0f, dp(1f), Color.argb(200, 40, 0, 80))
            canvas.drawText(text, x, baseline, outline)
            outline.color = Color.argb(215, 20, 16, 30)
        } else if (chrome) {
            // vàng → bạc crôm (như chữ ảnh mẫu Siêu xe): viền đen, bóng đổ, ánh vàng nhẹ
            glow.typeface = typeface; glow.textSize = size; glow.strokeWidth = sw * 1.2f
            glow.color = Color.argb(90, 255, 200, 60)
            glow.setShadowLayer(dp(4f), 0f, 0f, Color.argb(150, 255, 190, 50))
            canvas.drawText(text, x, baseline, glow)
            outline.color = Color.rgb(18, 14, 8)
            outline.typeface = typeface; outline.textSize = size; outline.strokeWidth = sw * 1.3f
            outline.setShadowLayer(dp(2.5f), dp(1f), dp(1.8f), Color.argb(200, 0, 0, 0))
            canvas.drawText(text, x, baseline, outline)
            outline.color = Color.argb(215, 20, 16, 30)
        } else if (fire) {
            // lửa như ảnh mẫu Ác quỷ: quầng đỏ cam + viền nâu đen
            glow.typeface = typeface; glow.textSize = size; glow.strokeWidth = sw * 1.4f
            glow.color = Color.argb(170, 255, 70, 20)
            glow.setShadowLayer(dp(7f), 0f, 0f, Color.argb(230, 255, 60, 10))
            canvas.drawText(text, x, baseline, glow)
            outline.color = Color.rgb(70, 10, 4)
            outline.typeface = typeface; outline.textSize = size; outline.strokeWidth = sw * 1.3f
            outline.setShadowLayer(dp(2.5f), 0f, dp(1.5f), Color.argb(160, 0, 0, 0))
            canvas.drawText(text, x, baseline, outline)
            outline.color = Color.argb(215, 20, 16, 30)
        } else if (gold) {
            // vàng ánh kim (như ảnh mẫu): quầng sáng trắng ấm + viền nâu vàng mảnh + bóng nhẹ
            glow.typeface = typeface; glow.textSize = size; glow.strokeWidth = sw * 1.6f
            glow.color = Color.argb(150, 255, 250, 232)
            glow.setShadowLayer(dp(6f), 0f, 0f, Color.argb(230, 255, 248, 225))
            canvas.drawText(text, x, baseline, glow)
            outline.color = Color.rgb(165, 124, 62)
            outline.typeface = typeface; outline.textSize = size; outline.strokeWidth = sw * 0.9f
            outline.setShadowLayer(dp(2.5f), 0f, dp(1.6f), Color.argb(120, 110, 70, 20))
            canvas.drawText(text, x, baseline, outline)
            outline.color = Color.argb(215, 20, 16, 30)
        } else {
        // bóng đổ + viền tối
        outline.typeface = typeface
        outline.textSize = size
        outline.strokeWidth = sw * 2f
        outline.setShadowLayer(dp(3f), 0f, dp(1.2f), Color.argb(150, 0, 0, 0))
        canvas.drawText(text, x, baseline, outline)
        }
        // quầng sáng neon
        val glowColor = if (gold || fire || chrome || neon || xmas || cute || glass) null else glowOf(s.color)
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
        fill.shader = if (gold) LinearGradient(0f, baseline + bounds.top, 0f, baseline + bounds.bottom, GOLD, GOLD_POS, Shader.TileMode.CLAMP)
            else if (xmas) xmasShader(x, x + tw, baseline + bounds.top, baseline + bounds.bottom)
            else if (glass) LinearGradient(0f, baseline + bounds.top, 0f, baseline + bounds.bottom,
                intArrayOf(Color.argb(250, 255, 255, 255), Color.argb(225, 236, 240, 250), Color.argb(210, 206, 220, 242)),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            else if (cute) LinearGradient(0f, baseline + bounds.top, 0f, baseline + bounds.bottom,
                intArrayOf(Color.rgb(240, 122, 160), Color.rgb(236, 96, 140), Color.rgb(204, 78, 116)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            else if (neon) LinearGradient(0f, baseline + bounds.top, 0f, baseline + bounds.bottom, NEON, NEON_POS, Shader.TileMode.CLAMP)
            else if (chrome) chromeShader(x, x + tw, baseline + bounds.top, baseline + bounds.bottom)
            else if (fire) LinearGradient(0f, baseline + bounds.top, 0f, baseline + bounds.bottom, FIRE, FIRE_POS, Shader.TileMode.CLAMP)
            else shaderOf(s.color, x, x + tw)
        fill.color = solidOf(s.color)
        canvas.drawText(text, x, baseline, fill)
        fill.shader = null
        if (hats) hatBmp()?.let { hb ->
            // mũ Noel đội lệch trên chữ cái đầu và chữ cái cuối
            for (idx in listOf(0, text.length - 1).distinct()) {
                val ch = text[idx]
                if (ch.isWhitespace()) continue
                fill.getTextBounds(text, idx, idx + 1, bounds)
                val cx0 = x + fill.measureText(text, 0, idx)
                val cw = fill.measureText(text, idx, idx + 1)
                val hw = maxOf(cw * 1.25f, size * 0.5f)
                val hh = hw * hb.height / hb.width
                val top = baseline + bounds.top - hh * 0.62f
                dst.set(cx0 + cw * 0.5f - hw * 0.42f, top, cx0 + cw * 0.5f + hw * 0.58f, top + hh)
                canvas.drawBitmap(hb, null, dst, iconPaint)
            }
        }
        if (horns) hornBmp()?.let { hb ->
            fill.getTextBounds(text, 0, 1, bounds)
            val w1 = fill.measureText(text, 0, 1)
            val hh = size * 0.34f
            val hw = hh * hb.width / hb.height
            val top = baseline + bounds.top - hh * 0.7f
            // sừng trái (lật) và sừng phải ở 2 bên đỉnh chữ cái đầu
            canvas.save(); canvas.scale(-1f, 1f, x + w1 * 0.22f, 0f)
            dst.set(x + w1 * 0.22f - hw / 2f, top, x + w1 * 0.22f + hw / 2f, top + hh)
            canvas.drawBitmap(hb, null, dst, iconPaint); canvas.restore()
            dst.set(x + w1 * 0.78f - hw / 2f, top, x + w1 * 0.78f + hw / 2f, top + hh)
            canvas.drawBitmap(hb, null, dst, iconPaint)
        }
        if (halo) {
            fill.getTextBounds(text, 0, 1, bounds)
            val w1 = fill.measureText(text, 0, 1)
            val hw = maxOf(w1 * 0.95f, size * 0.42f)
            val hh = hw * 0.26f
            val hcx = x + w1 / 2f
            val hcy = baseline + bounds.top - hh * 0.9f
            dst.set(hcx - hw / 2f, hcy - hh / 2f, hcx + hw / 2f, hcy + hh / 2f)
            haloPaint.strokeWidth = maxOf(dp(1.2f), size * 0.045f)
            haloPaint.setShadowLayer(dp(3f), 0f, 0f, Color.argb(220, 255, 236, 170))
            canvas.drawOval(dst, haloPaint)
        }
        x += tw + gap

        if (hasIcon) {
            val r = iconR!!
            val w = iconH * r.width / r.height
            dst.set(x, cy - iconH / 2f, x + w, cy + iconH / 2f)
            canvas.drawBitmap(r, null, dst, iconPaint) // icon đơn (tim, vương miện) dùng 2 bên giống nhau
        }
    }

    // ============================================================ chữ thủy tinh trong suốt

    private var glassBmp: Bitmap? = null
    private var glassKey: String? = null

    /** Chữ thủy tinh (bộ Thủy Tinh): ảnh tính một lần rồi nhớ lại, chỉ tính lại khi đổi chữ / kích thước. */
    private fun drawGlass(canvas: Canvas, text: String) {
        val padX = dp(4f)
        val rangeL = if (safeFrom.isNaN()) padX else maxOf(padX, safeFrom)
        val rangeR = if (safeTo.isNaN()) width - padX else minOf(width - padX, safeTo)
        if (rangeR - rangeL < dp(24f)) return
        val key = "$text|$width|$height|${rangeL.toInt()}|${rangeR.toInt()}|${typeface.hashCode()}"
        if (key != glassKey || glassBmp == null) {
            glassBmp = runCatching { GlassText.render(text, typeface, width, height - dp(4f).toInt(), rangeL, rangeR, dens) }.getOrNull()
            glassKey = key
        }
        glassBmp?.let { canvas.drawBitmap(it, 0f, 0f, iconPaint) }
    }

    /** Giáng Sinh: ngang đỏ (≈ 2/3 đầu) → xanh lá; dọc bóng sáng ở trên. */
    private fun xmasShader(x0: Float, x1: Float, top: Float, bottom: Float): Shader {
        val vert = LinearGradient(0f, top, 0f, bottom,
            intArrayOf(Color.rgb(255, 255, 255), Color.rgb(228, 228, 228), Color.rgb(196, 196, 196)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        val horiz = LinearGradient(x0, 0f, x1, 0f,
            intArrayOf(Color.rgb(232, 58, 60), Color.rgb(232, 58, 60), Color.rgb(64, 160, 76), Color.rgb(64, 160, 76)),
            floatArrayOf(0f, 0.66f, 0.7f, 1f), Shader.TileMode.CLAMP)
        return android.graphics.ComposeShader(vert, horiz, android.graphics.PorterDuff.Mode.MULTIPLY)
    }

    /** Kim loại: dọc sáng-tối-sáng (ánh crôm), ngang vàng (trái) → bạc (phải). */
    private fun chromeShader(x0: Float, x1: Float, top: Float, bottom: Float): Shader {
        val vert = LinearGradient(0f, top, 0f, bottom,
            intArrayOf(Color.WHITE, Color.rgb(235, 235, 235), Color.rgb(120, 120, 120), Color.rgb(210, 210, 210), Color.rgb(255, 255, 255)),
            floatArrayOf(0f, 0.42f, 0.5f, 0.8f, 1f), Shader.TileMode.CLAMP)
        val horiz = LinearGradient(x0, 0f, x1, 0f,
            intArrayOf(Color.rgb(255, 196, 40), Color.rgb(255, 190, 40), Color.rgb(200, 205, 212)),
            floatArrayOf(0f, 0.6f, 0.78f), Shader.TileMode.CLAMP)
        return android.graphics.ComposeShader(vert, horiz, android.graphics.PorterDuff.Mode.MULTIPLY)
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
        // vàng ánh kim lấy mẫu từ ảnh "A Thưởng Pro"
        private val GOLD = intArrayOf(
            Color.rgb(255, 251, 222), Color.rgb(250, 239, 182), Color.rgb(240, 214, 144),
            Color.rgb(222, 186, 110), Color.rgb(214, 174, 96),
        )
        private val GOLD_POS = floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        // lửa: vàng sáng → cam → đỏ (như chữ ảnh mẫu Ác quỷ)
        private val FIRE = intArrayOf(Color.rgb(255, 236, 150), Color.rgb(255, 160, 50), Color.rgb(230, 80, 20), Color.rgb(170, 30, 10))
        private val FIRE_POS = floatArrayOf(0f, 0.35f, 0.7f, 1f)
        // hồng → tím → xanh ngọc, ánh kim (chữ ảnh mẫu Neon)
        private val NEON = intArrayOf(Color.rgb(255, 170, 240), Color.rgb(230, 90, 230), Color.rgb(150, 70, 240), Color.rgb(110, 200, 255))
        private val NEON_POS = floatArrayOf(0f, 0.35f, 0.65f, 1f)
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
            "lora" to "Lora (chữ có chân sang trọng)",
            "sport" to "Thể thao (đậm nghiêng)",
            "nunito" to "Nunito (tròn đậm)",
            "dancing_script" to "Dancing Script (viết tay)",
        )
        val COLORS = listOf(
            "gold" to "Vàng ánh kim", "fire" to "Lửa", "neon" to "Neon tím", "xmas" to "Giáng Sinh (đỏ - xanh)", "cute" to "Hồng dễ thương", "glass" to "Thủy tinh trong", "chrome" to "Vàng - bạc crôm", "rainbow" to "Cầu vồng 7 sắc", "pink" to "Neon hồng", "blue" to "Neon xanh dương",
            "green" to "Neon xanh lá", "red" to "Neon đỏ", "purple" to "Neon tím", "yellow" to "Neon vàng",
            "mix" to "Neon xanh - đỏ - tím - vàng", "white" to "Trắng",
        )
        val ICONS = listOf(
            "none" to "Không dùng", "canh_thien_than" to "Cánh thiên thần", "canh_ac_quy" to "Cánh dơi lửa & sừng", "canh_toc_do" to "Cánh tốc độ", "holly" to "Nhựa ruồi & mũ Noel", "giot_nuoc" to "Giọt nước", "canh_den" to "Cánh đen",
            "trai_tim" to "Trái tim", "vuong_mien" to "Vương miện",
        )

        fun icons(id: String): Pair<Int?, Int?> = when (id) {
            "canh_thien_than" -> R.drawable.angel_wing_l to R.drawable.angel_wing_r
            "canh_ac_quy" -> R.drawable.devil_wing_l to R.drawable.devil_wing_r
            "canh_toc_do" -> R.drawable.car_wing_l to R.drawable.car_wing_r
            "holly" -> R.drawable.xmas_holly_l to R.drawable.xmas_holly_r
            "giot_nuoc" -> R.drawable.glass_drop_l to R.drawable.glass_drop_r
            "canh_den" -> R.drawable.deco_canh_den_trai to R.drawable.deco_canh_den_phai
            "trai_tim" -> R.drawable.deco_trai_tim to R.drawable.deco_trai_tim
            "vuong_mien" -> R.drawable.deco_vuong_mien to R.drawable.deco_vuong_mien
            else -> null to null
        }

        private val fontCache = HashMap<String, Typeface>()
        fun loadFont(context: Context, id: String): Typeface = fontCache.getOrPut(id) {
            if (id == "sport") return@getOrPut Typeface.create(Typeface.create("sans-serif-black", Typeface.NORMAL), Typeface.BOLD_ITALIC)
            runCatching { Typeface.createFromAsset(context.assets, "fonts/$id.ttf") }.getOrDefault(Typeface.DEFAULT_BOLD)
        }
    }
}
