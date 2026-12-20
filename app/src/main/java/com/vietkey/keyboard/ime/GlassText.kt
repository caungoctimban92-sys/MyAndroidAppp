package com.vietkey.keyboard.ime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Chữ thủy tinh trong suốt (chữ ở đệm dưới của bộ Thủy Tinh), theo ảnh mẫu:
 *  - lòng chữ gần như trong suốt (thấy nền phía sau), sáng nhẹ như ánh sáng hội tụ qua kính;
 *  - viền ngoài xanh ngọc đậm mảnh (đậm hơn ở dưới-phải), đường sáng trắng ngay bên trong viền;
 *  - vệt bóng sắc ở mép trên-trái, bóng tối nhẹ trong lòng nét phía dưới-phải (độ dày kính);
 *  - bóng đổ mềm xanh ngọc + đốm sáng hội tụ, chấm sáng li ti như giọt nước, giọt nước hai bên chữ.
 * Tính trên mặt nạ chữ (từng điểm ảnh) một lần, trả về ảnh ARGB để vẽ lại nhanh.
 */
object GlassText {

    fun render(text: String, tf: Typeface, w: Int, h: Int, rangeL: Float, rangeR: Float, density: Float): Bitmap? {
        if (w <= 0 || h <= 0) return null
        // ---- 1. mặt nạ chữ + giọt nước
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; color = Color.WHITE }
        val b = Rect()
        val availW = rangeR - rangeL
        var size = h * 0.74f
        var unit: Float
        var tw: Float
        while (true) {
            paint.textSize = size
            tw = paint.measureText(text)
            paint.getTextBounds(text, 0, text.length, b)
            unit = size / 100f
            if ((tw + 150f * unit <= availW && b.height() <= h * 0.84f) || size <= 8f * density) break
            size *= 0.94f
        }
        val cx = (rangeL + rangeR) / 2f
        val x = cx - tw / 2f
        val cy = h / 2f
        val baseline = cy - (b.top + b.bottom) / 2f
        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val mc = Canvas(mask)
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.strokeWidth = size * 0.022f // nét dày hơn chút như ảnh mẫu
        paint.strokeJoin = Paint.Join.ROUND
        mc.drawText(text, x, baseline, paint)
        paint.style = Paint.Style.FILL
        val l = x; val r = x + tw
        val drops = arrayOf(
            floatArrayOf(l - 38f * unit, cy - 15f * unit, 9f * unit, -55f), floatArrayOf(l - 58f * unit, cy + 19f * unit, 6.5f * unit, -80f),
            floatArrayOf(l - 20f * unit, cy + 27f * unit, 3.5f * unit, 0f), floatArrayOf(r + 22f * unit, cy - 25f * unit, 8f * unit, 40f),
            floatArrayOf(r + 34f * unit, cy + 11f * unit, 5.5f * unit, 70f), floatArrayOf(r + 14f * unit, cy + 35f * unit, 3.5f * unit, 0f),
        )
        for (d in drops) mc.drawPath(tear(d[0], d[1], d[2], d[3]), paint)
        val n = w * h
        val bytes = java.nio.ByteBuffer.allocate(mask.rowBytes * h)
        mask.copyPixelsToBuffer(bytes)
        val row = mask.rowBytes
        val m = FloatArray(n)
        for (y in 0 until h) for (xx in 0 until w) m[y * w + xx] = (bytes.get(y * row + xx).toInt() and 0xFF) / 255f
        mask.recycle()

        // ---- 2. các lớp (cùng thuật toán bản phác thảo đã duyệt)
        val inner = boxBlur(erode(m, w, h, 2), w, h, 1, 1)
        val inner2 = boxBlur(erode(m, w, h, 3), w, h, 1, 1)
        val inner4 = boxBlur(erode(m, w, h, 4), w, h, 1, 1)
        val up = FloatArray(n); val dn = FloatArray(n)
        val mUp = shift(m, w, h, 2, 3); val mDn = shift(m, w, h, -2, -3)
        for (i in 0 until n) { up[i] = clamp(m[i] - mUp[i]); dn[i] = clamp(m[i] - mDn[i]) }
        val upS = shift(up, w, h, 1, 2)
        val sh = boxBlur(shift(m, w, h, 3, 5), w, h, 3, 3)
        val ca = boxBlur(shift(inner2, w, h, 3, 6), w, h, 2, 2)
        // chấm sáng li ti (vị trí cố định theo chữ)
        val dots = FloatArray(n)
        val rnd = java.util.Random(text.hashCode().toLong())
        var placed = 0; var tries = 0
        while (placed < 22 && tries < 4000) {
            tries++
            val px = rnd.nextInt(w); val py = rnd.nextInt(h); val i = py * w + px
            if (inner2[i] > 0.9f) {
                placed++
                for (dy in -1..1) for (dx in -1..1) {
                    val qx = px + dx; val qy = py + dy
                    if (qx in 0 until w && qy in 0 until h) dots[qy * w + qx] = max(dots[qy * w + qx], if (dx == 0 && dy == 0) 1f else 0.45f)
                }
            }
        }

        // ---- 3. ghép các lớp thành ảnh trong suốt (phủ lên nền bàn phím)
        val out = IntArray(n)
        for (i in 0 until n) {
            val mi = m[i]
            var a = 0f; var cr = 0f; var cg = 0f; var cb = 0f
            fun over(r0: Float, g0: Float, b0: Float, al: Float) {
                if (al <= 0f) return
                val k = min(1f, al)
                cr = r0 * k + cr * (1 - k); cg = g0 * k + cg * (1 - k); cb = b0 * k + cb * (1 - k); a = k + a * (1 - k)
            }
            val outside = 1f - mi
            over(60f, 96f, 102f, sh[i] * 0.30f * outside)               // bóng đổ
            over(255f, 255f, 255f, ca[i] * 0.22f * outside)             // đốm sáng hội tụ trong bóng
            over(236f, 248f, 250f, 0.15f * mi)                          // lòng kính sáng nhẹ, ánh xanh nước
            over(0f, 0f, 0f, 0.30f * dn[i] * inner[i])                  // độ dày kính phía dưới-phải
            over(0f, 0f, 0f, 0.16f * clamp(inner[i] - inner4[i]))       // dải tối mảnh trong viền
            val outer = clamp(mi - inner[i])
            over(58f, 96f, 104f, outer * (0.52f + 0.30f * dn[i]))       // viền ngoài xanh ngọc đậm
            val rim = clamp(inner[i] - inner2[i])
            val spec = clamp(up[i] - upS[i]) * inner[i]
            over(255f, 255f, 255f, clamp(rim * (0.22f + 0.7f * up[i]) + spec))  // đường sáng & vệt bóng
            over(255f, 255f, 255f, dots[i] * 0.85f * mi)                // giọt nước đọng
            if (a <= 0.003f) { out[i] = 0; continue }
            val ai = (a * 255f).toInt().coerceIn(0, 255)
            out[i] = (ai shl 24) or ((cr / a).toInt().coerceIn(0, 255) shl 16) or ((cg / a).toInt().coerceIn(0, 255) shl 8) or (cb / a).toInt().coerceIn(0, 255)
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(out, 0, w, 0, 0, w, h)
        return bmp
    }

    private fun clamp(v: Float) = if (v < 0f) 0f else if (v > 1f) 1f else v

    /** Giọt nước hình giọt lệ, đầu nhọn quay theo [deg]. */
    private fun tear(cx: Float, cy: Float, r: Float, deg: Float): Path {
        val p = Path()
        p.moveTo(0f, -r * 1.9f)
        p.cubicTo(r * 0.35f, -r * 1.2f, r, -r * 0.55f, r, 0f)
        p.arcTo(-r, -r, r, r, 0f, 180f, false)
        p.cubicTo(-r, -r * 0.55f, -r * 0.35f, -r * 1.2f, 0f, -r * 1.9f)
        p.close()
        val mx = android.graphics.Matrix()
        mx.setRotate(deg); mx.postTranslate(cx, cy)
        p.transform(mx)
        return p
    }

    /** Dời ảnh: giá trị tại (x, y) lấy từ (x - dx, y - dy). */
    private fun shift(src: FloatArray, w: Int, h: Int, dx: Int, dy: Int): FloatArray {
        val out = FloatArray(src.size)
        for (y in 0 until h) {
            val sy = y - dy; if (sy < 0 || sy >= h) continue
            for (x in 0 until w) {
                val sx = x - dx; if (sx < 0 || sx >= w) continue
                out[y * w + x] = src[sy * w + sx]
            }
        }
        return out
    }

    /** Co nét theo hình vuông bán kính [r] (lọc min tách 2 chiều). */
    private fun erode(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(src.size); val out = FloatArray(src.size)
        for (y in 0 until h) for (x in 0 until w) {
            var v = 1f
            for (k in -r..r) { val xx = x + k; v = min(v, if (xx in 0 until w) src[y * w + xx] else 0f) }
            tmp[y * w + x] = v
        }
        for (y in 0 until h) for (x in 0 until w) {
            var v = 1f
            for (k in -r..r) { val yy = y + k; v = min(v, if (yy in 0 until h) tmp[yy * w + x] else 0f) }
            out[y * w + x] = v
        }
        return out
    }

    /** Làm mờ hộp bán kính [r], lặp [passes] lần (≈ mờ Gauss). */
    private fun boxBlur(src: FloatArray, w: Int, h: Int, r: Int, passes: Int): FloatArray {
        var a = src.copyOf(); val b = FloatArray(src.size)
        val d = 2 * r + 1
        repeat(passes) {
            for (y in 0 until h) {
                var sum = 0f
                for (k in -r..r) sum += a[y * w + k.coerceIn(0, w - 1)]
                for (x in 0 until w) {
                    b[y * w + x] = sum / d
                    sum += a[y * w + (x + r + 1).coerceAtMost(w - 1)] - a[y * w + (x - r).coerceAtLeast(0)]
                }
            }
            for (x in 0 until w) {
                var sum = 0f
                for (k in -r..r) sum += b[k.coerceIn(0, h - 1) * w + x]
                for (y in 0 until h) {
                    a[y * w + x] = sum / d
                    sum += b[(y + r + 1).coerceAtMost(h - 1) * w + x] - b[(y - r).coerceAtLeast(0) * w + x]
                }
            }
        }
        return a
    }
}
