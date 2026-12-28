package com.vietkey.thietbi

import com.vietkey.keyboard.ime.KeyType
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Mục III.1, III.5: cỡ phím và vùng chạm trên từng màn hình. Android mô phỏng, không phải máy thật. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class ScreenMatrixTest(private val d: Device) {
    @Before fun screen() = RuntimeEnvironment.setQualifiers(d.qualifiers)

    @Test fun coPhimVaChieuCao() {
        for (number in listOf(true, false)) {
            val r = Rig(number)
            val q = r.key("q").bounds; val a = r.key("a").bounds
            val wDp = q.width() / r.density; val hDp = q.height() / r.density
            val mm = 25.4f / 160
            val panel = (r.root.measuredHeight - r.root.keyboardTop) / r.screenH.toFloat()
            File("build/dot_c").apply { mkdirs() }.resolve("co_phim.tsv").appendText(
                "%s\t%s\t%d\t%.1f\t%.1f\t%.1f\t%.1f\t%.0f%%\n".format(d.name, "${d.w}x${d.h}", d.dpi, wDp, hDp, wDp * mm, hDp * mm, panel * 100) .let { "${if (number) "co hang so" else "khong"}\t$it" })
            for (k in r.keys) {
                val b = k.bounds
                assertTrue("${k.label}: ra ngoài bàn phím $b", b.left >= -0.5f && b.right <= r.kv.width + 0.5f && b.top >= 0 && b.bottom <= r.kv.height + 0.5f)
                assertTrue("${k.label}: phím rỗng", b.width() > 1 && b.height() > 1)
            }
            val ks = r.keys
            for (i in ks.indices) for (j in i + 1 until ks.size) {
                val x = ks[i].bounds; val y = ks[j].bounds
                val ox = minOf(x.right, y.right) - maxOf(x.left, y.left); val oy = minOf(x.bottom, y.bottom) - maxOf(x.top, y.top)
                assertTrue("${ks[i].label} đè lên ${ks[j].label}", ox <= 0.5f || oy <= 0.5f)
            }
            assertTrue("Phím chữ hẹp $wDp dp", wDp >= 28f)
            assertTrue("Phím chữ thấp $hDp dp", hDp >= 34f)
            assertEquals("Phím hàng a khác bề ngang phím hàng q (px)", q.width(), a.width(), 0.5f)
        }
    }

    private fun heightShare(name: String, number: Boolean, search: Boolean): Float {
        val r = Rig(number, search = search)
        val total = (r.root.measuredHeight - r.root.keyboardTop) / r.density
        File("build/dot_c").apply { mkdirs() }.resolve("chieu_cao.tsv").appendText("CAO\t%s\t%s\t%dx%d\t%.0f dp\t%.0f%%\triêng phím %.0f dp\n".format(name, d.name, d.w, d.h, total, total / d.h * 100, r.kv.height / r.density))
        return total / d.h
    }
    /** Ngưỡng do Claude đặt, không phải chuẩn của Android: dọc tối đa 55%, ngang tối đa 80% chiều cao màn. */
    private val limit get() = if (d.landscape) 0.80f else 0.55f

    /** Thanh tìm kiếm chỉ ẩn ở 7 cấu hình đã đo vượt ngưỡng (lần chạy 52213881531); mọi cấu hình khác phải giữ nguyên. */
    @Test fun thanhTimKiemChiAnKhiCan() {
        val hide = mapOf(false to setOf("Nho 320dp", "Xoay ngang nho"),
            true to setOf("Nho 320dp", "Nho 360dp 320dpi", "X Fold3 man trong", "Xoay ngang nho", "Xoay ngang 851dp"))
        for ((number, names) in hide) {
            val r = Rig(number)
            val shown = r.root.findViewById<android.view.View>(com.vietkey.keyboard.R.id.search_bar).visibility == android.view.View.VISIBLE
            assertEquals("thanh tìm kiếm, hàng số = $number", d.name !in names, shown)
            assertEquals("cài đặt không được tự đổi", true, com.vietkey.keyboard.prefs.KeyboardPrefs(r.ctx).load().searchBar)
        }
    }

    @Test fun chieuCaoMacDinh() { // không hàng số, có thanh tìm kiếm
        val p = heightShare("mac dinh", number = false, search = true)
        heightShare("mac dinh, tat tim kiem", number = false, search = false)
        assertTrue("Bàn phím chiếm ${(p * 100).toInt()}% chiều cao màn", p <= limit)
    }

    @Test fun chieuCaoCoHangSo() { // bật hàng số, hoặc dùng VNI (hàng số tự bật)
        val p = heightShare("co hang so", number = true, search = true)
        heightShare("co hang so, tat tim kiem", number = true, search = false)
        assertTrue("Bàn phím chiếm ${(p * 100).toInt()}% chiều cao màn", p <= limit)
    }

    @Test fun chamDungTamPhim() {
        val r = Rig()
        for (k in r.keys.filter { it.type == KeyType.CHAR }) { r.tap(k); assertEquals("chạm giữa ${k.label}", listOf(k.output), r.take()) }
        for (t in listOf(KeyType.SPACE, KeyType.ENTER, KeyType.DELETE, KeyType.SHIFT)) { r.tap(r.key(t)); assertEquals(listOf(t.name), r.take()) }
    }

    /** Chạm lệch 30% bề ngang, 25% chiều cao vẫn phải ra đúng phím, không cần từ điển. */
    @Test fun chamLechVanDung() {
        val r = Rig(); val bad = ArrayList<String>()
        for (k in r.keys.filter { it.isLetter }) for ((fx, fy) in listOf(0.3f to 0f, -0.3f to 0f, 0f to 0.25f, 0f to -0.25f, 0.25f to 0.2f, -0.25f to -0.2f)) {
            r.tap(k, fx, fy); val o = r.take(); if (o != listOf(k.output)) bad += "${k.label} ($fx, $fy) ra $o"
        }
        assertEquals("", bad.joinToString("; "))
    }

    /** Ngón lăn nhẹ (20% phím) lúc nhấc vẫn ra đúng một ký tự. */
    @Test fun lanNgonKhongSinhKyTuLa() {
        val r = Rig()
        for (k in r.keys.filter { it.isLetter }) for (s in listOf(-1, 1)) {
            val x = k.bounds.centerX(); val y = k.bounds.centerY()
            r.down(x, y)
            for (i in 1..6) { r.idle(12); r.move(x + s * k.bounds.width() * 0.2f * i / 6, y + k.bounds.height() * 0.1f * i / 6) }
            r.up(x + s * k.bounds.width() * 0.2f, y + k.bounds.height() * 0.1f); r.idle(60)
            assertEquals("lăn trên ${k.label}", listOf(k.output), r.take())
        }
    }

    @Test fun goHaiNgonChongNhau() {
        val r = Rig()
        for (w in listOf("th", "ng", "oi", "ka", "qp", "ty")) { r.overlap(r.key("${w[0]}"), r.key("${w[1]}")); assertEquals(w.map { "$it" }, r.take()) }
    }

    @Test fun nhanGiu() {
        val r = Rig()
        r.tap(r.key(KeyType.DELETE), holdMs = 900)
        assertTrue("giữ Xoá phải lặp: ${r.out}", r.take().count { it == "DELETE" } >= 3)
        r.tap(r.key("k"), holdMs = 150); assertEquals(listOf("k"), r.take()) // chạm hơi lâu không thành nhấn giữ
        r.tap(r.key("a"), holdMs = 600); assertEquals("giữ a chỉ ra một ký tự", 1, r.take().size)
        r.tap(r.key(KeyType.SPACE), holdMs = 100); assertEquals(listOf("SPACE"), r.take())
    }

    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0}") fun devices() = Device.ALL.map { arrayOf<Any>(it) }
    }
}
