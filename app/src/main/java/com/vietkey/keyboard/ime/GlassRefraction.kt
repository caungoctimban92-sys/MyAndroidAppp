package com.vietkey.keyboard.ime

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Kính lỏng kiểu WebGL cho phím, tính trên CPU một lần mỗi khi bố cục / hình nền đổi
 * (không chạy mỗi khung hình → không tốn pin khi gõ).
 *
 * Mỗi phím là một thấu kính bo góc:
 *  - mép kính bẻ cong hình nền phía sau (khúc xạ theo pháp tuyến của mép, mạnh dần ra mép);
 *  - tách màu nhẹ ở mép (R lệch nhiều hơn B) như ánh sáng qua kính thật;
 *  - giữa kính: hình nền đã làm nhòe + phủ trắng mỏng (kính mờ);
 *  - viền 2,5D: sáng ở mép trên (Fresnel), sẫm nhẹ ở mép dưới.
 *
 * Thuần Kotlin trên mảng ARGB → test được bằng kotlinc, không phụ thuộc Android.
 */
object GlassRefraction {

    class Params(
        /** Bán kính bo góc phím (px). */
        val radius: Float,
        /** Bề rộng vùng mép có khúc xạ (px). */
        val edge: Float,
        /** Độ dời tối đa ở sát mép (px). */
        val magnitude: Float,
        /** Bề rộng viền sáng / tối 2,5D (px). */
        val rim: Float,
        /** Tách màu: R dời ×(1+c), B dời ×(1−c). */
        val chroma: Float = 0.12f,
        /** Độ phủ màu mặt kính 0..1. */
        val tint: Float = 0.16f,
        /** Màu phủ mặt kính: true = trắng (giao diện Sáng), false = đen (giao diện Tối). */
        val tintWhite: Boolean = true,
        /** Độ sáng viền trên 0..1. */
        val rimLight: Float = 0.9f,
        /** Độ sẫm viền dưới 0..1. */
        val rimDark: Float = 0.3f,
        /** Bóng đổ mềm dưới phím (px, 0 = không). */
        val shadow: Float = 0f,
        /** Độ đậm bóng đổ 0..1. */
        val shadowAlpha: Float = 0.3f,
    )

    /**
     * @param src ảnh nền đã làm nhòe (ARGB, w×h) – nguồn để khúc xạ
     * @param keys mảng [l, t, r, b] liên tiếp của từng phím (toạ độ trong ảnh)
     * @return ảnh ARGB w×h: trong phím là mặt kính, ngoài phím trong suốt (alpha 0)
     */
    fun render(src: IntArray, w: Int, h: Int, keys: FloatArray, p: Params): IntArray {
        val out = IntArray(w * h)
        var k = 0
        while (k + 3 < keys.size) {
            renderKey(src, out, w, h, keys[k], keys[k + 1], keys[k + 2], keys[k + 3], p)
            k += 4
        }
        return out
    }

    private fun renderKey(src: IntArray, out: IntArray, w: Int, h: Int,
                          l: Float, t: Float, r: Float, b: Float, p: Params) {
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f
        val hw = (r - l) / 2f
        val hh = (b - t) / 2f
        val rad = min(p.radius, min(hw, hh))
        val sh = p.shadow.toInt()
        val x0 = max(0, l.toInt() - sh); val x1 = min(w - 1, r.toInt() + 1 + sh)
        val y0 = max(0, t.toInt()); val y1 = min(h - 1, b.toInt() + 1 + sh)
        for (y in y0..y1) {
            val py = y + 0.5f
            val dy = py - cy
            val qy = abs(dy) - (hh - rad)
            for (x in x0..x1) {
                val px = x + 0.5f
                val dx = px - cx
                val qx = abs(dx) - (hw - rad)
                // khoảng cách có dấu tới mép hình chữ nhật bo góc (âm = bên trong)
                val ox = max(qx, 0f); val oy = max(qy, 0f)
                val outside = sqrt(ox * ox + oy * oy)
                val sd = outside + min(max(qx, qy), 0f) - rad
                if (sd >= 0f) {
                    // bóng đổ mềm phía dưới phím (chỉ nửa dưới, không đè lên phím khác)
                    if (sh > 0 && dy > 0f && sd < p.shadow && out[y * w + x] == 0) {
                        val f = 1f - sd / p.shadow
                        // mạnh dần về phía đáy phím → không có vệt gãy ở giữa cạnh bên
                        val v = (dy / hh).coerceIn(0f, 1f)
                        val a = (f * f * v * v * p.shadowAlpha * 255f).toInt().coerceIn(0, 255)
                        if (a > 0) out[y * w + x] = a shl 24
                    }
                    continue
                }
                val d = -sd
                // pháp tuyến hướng ra ngoài
                var nx: Float; var ny: Float
                if (qx > 0f && qy > 0f) {
                    nx = ox / outside * sign(dx); ny = oy / outside * sign(dy)
                } else if (qx > qy) { nx = sign(dx); ny = 0f } else { nx = 0f; ny = sign(dy) }
                // khúc xạ: mạnh dần ra mép (bậc 2), lấy mẫu dời ra phía ngoài → thấu kính nén hình ở viền
                val f = (1f - d / p.edge).coerceIn(0f, 1f)
                val m = f * f * p.magnitude
                val sr = sample(src, w, h, px + nx * m * (1f + p.chroma), py + ny * m * (1f + p.chroma))
                val sg = sample(src, w, h, px + nx * m, py + ny * m)
                val sb = sample(src, w, h, px + nx * m * (1f - p.chroma), py + ny * m * (1f - p.chroma))
                var cr = ((sr shr 16) and 0xFF) / 255f
                var cg = ((sg shr 8) and 0xFF) / 255f
                var cb = (sb and 0xFF) / 255f
                // phủ màu mỏng (kính mờ): trắng cho Sáng, đen cho Tối
                if (p.tintWhite) { cr += (1f - cr) * p.tint; cg += (1f - cg) * p.tint; cb += (1f - cb) * p.tint }
                else { cr *= 1f - p.tint; cg *= 1f - p.tint; cb *= 1f - p.tint }
                // viền 2,5D: Fresnel sáng ở mép trên, sẫm ở mép dưới
                val rf = (1f - d / p.rim).coerceIn(0f, 1f)
                if (rf > 0f) {
                    val e = rf * sqrt(rf)  // ≈ rf^1.5
                    val light = (max(-ny, 0f) + 0.25f) * p.rimLight * e
                    cr += (1f - cr) * light; cg += (1f - cg) * light; cb += (1f - cb) * light
                    val dark = max(ny, 0f) * p.rimDark * e
                    cr *= 1f - dark; cg *= 1f - dark; cb *= 1f - dark
                }
                // khử răng cưa ở mép
                val a = (d * 1.5f).coerceIn(0f, 1f)
                out[y * w + x] = ((a * 255f).toInt() shl 24) or (to255(cr) shl 16) or (to255(cg) shl 8) or to255(cb)
            }
        }
    }

    private fun sign(v: Float) = if (v < 0f) -1f else 1f
    private fun to255(v: Float) = (v * 255f + 0.5f).toInt().coerceIn(0, 255)

    /** Lấy mẫu song tuyến (bilinear), kẹp trong ảnh. */
    private fun sample(src: IntArray, w: Int, h: Int, fx: Float, fy: Float): Int {
        val x = (fx - 0.5f).coerceIn(0f, (w - 1).toFloat())
        val y = (fy - 0.5f).coerceIn(0f, (h - 1).toFloat())
        val xi = x.toInt(); val yi = y.toInt()
        val xj = min(xi + 1, w - 1); val yj = min(yi + 1, h - 1)
        val tx = x - xi; val ty = y - yi
        val c00 = src[yi * w + xi]; val c10 = src[yi * w + xj]
        val c01 = src[yj * w + xi]; val c11 = src[yj * w + xj]
        fun ch(sh: Int): Int {
            val a = ((c00 shr sh) and 0xFF) * (1 - tx) + ((c10 shr sh) and 0xFF) * tx
            val b = ((c01 shr sh) and 0xFF) * (1 - tx) + ((c11 shr sh) and 0xFF) * tx
            return (a * (1 - ty) + b * ty).toInt()
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** Độ sáng trung bình 0..1 của ảnh ARGB (lấy mẫu thưa). */
    fun meanLuminance(px: IntArray, step: Int = 7): Float {
        var sum = 0.0; var n = 0
        var i = 0
        while (i < px.size) {
            val c = px[i]
            sum += 0.2126 * ((c shr 16) and 0xFF) + 0.7152 * ((c shr 8) and 0xFF) + 0.0722 * (c and 0xFF)
            n++; i += step
        }
        return if (n == 0) 0f else (sum / n / 255.0).toFloat()
    }

    /**
     * Mức làm tối để chữ trắng trên phím luôn đọc được: kéo độ sáng trung bình về [target].
     * Ảnh tối sẵn → chỉ làm tối tối thiểu [minDim].
     */
    fun dimFor(mean: Float, target: Float, minDim: Float): Float =
        if (mean <= 0f) minDim else (1f - target / mean).coerceIn(minDim, 0.75f)

    /** Làm nhòe hộp tách 2 chiều, [passes] lần (3 lần ≈ Gauss). Dùng cho ảnh đã thu nhỏ. */
    fun boxBlur(src: IntArray, w: Int, h: Int, radius: Int, passes: Int = 3): IntArray {
        if (radius <= 0) return src.copyOf()
        var a = src.copyOf()
        var b = IntArray(w * h)
        repeat(passes) {
            blurLine(a, b, w, h, radius, horizontal = true)
            blurLine(b, a, w, h, radius, horizontal = false)
        }
        return a
    }

    private fun blurLine(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val len = if (horizontal) w else h
        val lines = if (horizontal) h else w
        val div = 2 * r + 1
        for (line in 0 until lines) {
            var sr = 0; var sg = 0; var sb = 0
            fun idx(i: Int): Int {
                val c = i.coerceIn(0, len - 1)
                return if (horizontal) line * w + c else c * w + line
            }
            for (i in -r..r) { val c = src[idx(i)]; sr += (c shr 16) and 0xFF; sg += (c shr 8) and 0xFF; sb += c and 0xFF }
            for (i in 0 until len) {
                dst[idx(i)] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val cOut = src[idx(i - r)]; val cIn = src[idx(i + r + 1)]
                sr += ((cIn shr 16) and 0xFF) - ((cOut shr 16) and 0xFF)
                sg += ((cIn shr 8) and 0xFF) - ((cOut shr 8) and 0xFF)
                sb += (cIn and 0xFF) - (cOut and 0xFF)
            }
        }
    }
}
