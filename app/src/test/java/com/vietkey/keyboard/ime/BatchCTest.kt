package com.vietkey.keyboard.ime

import java.io.File
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Khung test Đợt C (Mục III.1, III.4, III.5). Chạy trên máy tính, chỉ đo phần xử lý chữ và các quy tắc chạm thuần Kotlin.
 * KHÔNG thay được máy thật: vẽ phím, độ trễ màn hình, RAM, pin và giao diện từng hãng phải đo trên thiết bị (dot_c_ma_tran.tsv).
 */
class BatchCTest {
    private val matrix = javaClass.classLoader!!.getResource("dot_c_ma_tran.tsv")!!.readText().trim().lines().drop(1).map { it.split('\t') }

    @Test fun maTranDuNhomThietBi() {
        assertTrue(matrix.all { it.size == 9 })
        val groups = matrix.map { it[0] }.toSet()
        assertTrue("Thiếu nhóm thiết bị: $groups", groups.containsAll(listOf("man_nho", "man_thuong", "man_lon", "gap_ngoai", "gap_trong", "may_tinh_bang", "ngang")))
    }

    @Test fun moiHangPhimRongDung10DonVi() {
        val boards = listOf(true, false).flatMap { n -> listOf(true, false).map { ios -> KeyboardLayouts.alpha(n, "vi", ios) } } + KeyboardLayouts.symbols("vi") + KeyboardLayouts.symbols("vi", true)
        for (b in boards) for (r in b.rows) assertEquals("${b.mode}: ${r.map { it.label }}", 10.0, r.sumOf { it.width.toDouble() }, 0.01)
    }

    /** Ngưỡng huỷ nhấn giữ và ngưỡng lăn ngón phải nhỏ hơn nửa phím trên mọi màn, nếu không trượt sang phím bên vẫn tính là phím cũ. */
    @Test fun nguongChamHopVoiMoiManHinh() {
        for (m in matrix) {
            val density = m[4].toInt() / 160f
            val keyW = m[2].toInt() * density / 10f
            val slop = TouchRules.longPressSlop(8 * density, density)
            assertTrue("${m[1]}: ngưỡng nhấn giữ $slop, phím $keyW", slop < keyW / 2)
            assertTrue("${m[1]}: trượt hẳn 1 phím vẫn coi là lăn", !TouchRules.isRoll(keyW, 0f, keyW, keyW * 1.3f, slop))
            assertTrue("${m[1]}: rung nhẹ bị coi là trượt", TouchRules.isRoll(keyW * 0.2f, 0f, keyW, keyW * 1.3f, slop))
            assertTrue("${m[1]}: gõ nhanh hai phím sát nhau bị bỏ", !TouchRules.isChatter(20, keyW, keyW) && !TouchRules.isSplitPointer(20, keyW, keyW))
        }
    }

    @Test fun kichThuocPhimThat() = assumeTrue("Cần Android (máy ảo hoặc máy thật): KeyboardView.onMeasure / layoutKeys trên từng dòng ma trận", false)
    @Test fun ramPinTrenMay() = assumeTrue("Cần máy thật: đo RAM và pin sau 30 phút gõ, so với 1.0.53", false)
    @Test fun chuyenUngDung() = assumeTrue("Cần Android: vẽ lại giao diện khi xoay / gập / chuyển ứng dụng (phần chữ đã có xoayGapOMoiViTri)", false)

    private val text = "hoom nay tooi ddi lamf veef muoonj, khoogn bieets nhaf cos gif awn. mua iphone hay sony ddaay? message cho chij nhes "

    @Test fun doTreMoiPhim() {
        for (region in listOf(true, false)) {
            repeat(3) { Typist(FakeEditor(reportsRegion = region)).type(text) } // làm nóng
            val ns = ArrayList<Long>()
            repeat(20) { val t = Typist(FakeEditor(reportsRegion = region)); for (c in text) { val s = System.nanoTime(); t.type(c.toString()); ns += System.nanoTime() - s } }
            ns.sort()
            fun ms(q: Double) = ns[((ns.size - 1) * q).toInt()] / 1e6
            File("build/dot_c").apply { mkdirs() }.resolve("do_tre_${if (region) "composing" else "truc_tiep"}.tsv")
                .writeText("so_phim\t${ns.size}\ntrung_vi_ms\t%.3f\np95_ms\t%.3f\np99_ms\t%.3f\nmax_ms\t%.3f\n".format(ms(.5), ms(.95), ms(.99), ms(1.0)))
            assertTrue("p99 ${ms(.99)} ms", ms(.99) < 100) // ngưỡng rộng: chỉ bắt lỗi chậm hẳn, máy CI không phải điện thoại
        }
    }

    /** Xoay / gập ở MỌI vị trí trong câu, gõ tiếp như thường: chữ cuối cùng phải giống hệt khi không xoay. */
    @Test fun xoayGapOMoiViTri() {
        val sentences = listOf(
            "telex" to "hoom nay tooi ddi lamf, thuowngf muoonj. Tieesng Vieetj ",
            "vni" to "ho6m nay to6i d9i la2m, thu7o7ng2 muo6n5. Tie6ng1 Vie6t5 ",
            "telex" to "mua iphone hay sony ddaay? message cho chij nhes ",
            "telex" to "this is strong support from work, check email ddi ",
            "telex" to "Oppo tiktok facebook 5km 100k tphcm VN ",
            "telex" to "nghieen cuwus khoong dduwowcj quas nhieeuf vieecj ",
        )
        val rows = ArrayList<String>()
        for (region in listOf(true, false)) for ((name, keys) in sentences) {
            fun typist() = Typist(FakeEditor(reportsRegion = region), vni = name == "vni")
            val want = typist().type(keys).text
            for (i in 0..keys.length) {
                val got = typist().type(keys.take(i)).rotate().type(keys.drop(i)).text
                if (got != want) rows += "$name\t${if (region) "composing" else "truc_tiep"}\t$i\t${keys.take(i).takeLast(8)}|${keys.drop(i).take(6)}\t$want\t$got"
            }
            val t = typist(); for (c in keys) t.type(c.toString()).rotate()
            if (t.text != want) rows += "$name\t$region\tmoi phim\t\t$want\t${t.text}"
        }
        File("build/dot_c").apply { mkdirs() }.resolve("xoay_gap.tsv").writeText(rows.joinToString("\n"))
        assertTrue("${rows.size} vị trí khác:\n" + rows.take(15).joinToString("\n"), rows.isEmpty())
    }

    /** Xoay giữa từ không được làm từ điển cá nhân đếm hai lần hoặc học phần gõ dở. */
    @Test fun xoayGiuaTuKhongHocThua() {
        for ((a, b) in listOf("la" to "mf", "this" to "", "thi" to "s", "nhaf" to "")) {
            fun counts(rotate: Boolean): List<Int> {
                val t = Typist().type("anh ").type(a); if (rotate) t.rotate(); t.type("$b ")
                return listOf("la", "làm", "this", "thí", "thi", "nhà").map { UserDict.count(it) }
            }
            assertEquals("$a|$b", counts(false), counts(true))
        }
    }

    /** Phím nhớ lại chỉ dùng cho đúng từ gõ dở, trong đúng ứng dụng, và chỉ một lần. */
    @Test fun phimNhoLaiKhongLanSangCho() {
        val other = Typist().type("wo")
        val shownThere = other.text
        // ứng dụng khác có sẵn đúng chữ đó: xử lý như chữ có sẵn, không lấy phím đã gõ ở ứng dụng cũ
        val fresh = FakeEditor(); fresh.connection.commitText(shownThere, 1)
        assertEquals(Typist(fresh).type("rk ").text, other.rotate { other.editor.info.packageName = "ung.dung.khac" }.type("rk ").text)
        // xoay rồi xoá, gõ lại
        for (keys in listOf("wor<rk ", "Vie<eetj ", "mess<<ssage ", "dd<ddi "))
            for (i in 1 until keys.length) assertEquals("$keys @ $i", Typist().type(keys).text, Typist().type(keys.take(i)).rotate().type(keys.drop(i)).text)
    }

    /** Mỗi lần hỏi ứng dụng là một lần chờ, nguyên nhân chậm chính trên máy thật. Mốc: v1.0.53 hỏi 94 lần (composing) và 282 lần (sửa trực tiếp) cho đoạn này. */
    @Test fun soLanHoiUngDung() {
        for ((region, max) in listOf(true to 125, false to 320)) {
            val editor = FakeEditor(reportsRegion = region)
            var reads = 0
            val counting = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(android.view.inputmethod.InputConnection::class.java)) { _, m, args ->
                if (m.name.startsWith("get")) reads++
                m.invoke(editor.connection, *(args ?: arrayOf()))
            } as android.view.inputmethod.InputConnection
            val t = Typist(editor)
            val ime = Typist::class.java.getDeclaredField("ime").apply { isAccessible = true }.get(t) as android.inputmethodservice.InputMethodService
            ime.testConnection = counting
            t.type(text)
            File("build/dot_c").apply { mkdirs() }.resolve("so_lan_hoi_${if (region) "composing" else "truc_tiep"}.txt").writeText("$reads lần / ${text.length} phím\n")
            assertTrue("hỏi ứng dụng $reads lần cho ${text.length} phím", reads <= max)
        }
    }

    @Test fun goNgauNhienKhongLoiVaKhongPhinhBoNho() {
        val rnd = Random(20261228)
        val keys = "abcdeghiklmnopqrstuvxywfjz".toList() + listOf(' ', ' ', ' ', ' ', '<', '<', '\n') + ",.?!0123456789ANTHO".toList()
        fun used(): Long { repeat(3) { System.gc(); Thread.sleep(30) }; return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() } }
        fun round(n: Int) { val t = Typist(FakeEditor(reportsRegion = rnd.nextBoolean())); repeat(n) { i -> t.type(keys[rnd.nextInt(keys.size)].toString(), advanceMs = 80); if (i % 97 == 0) t.moveCursorTo(rnd.nextInt(t.text.length + 1)) } }
        repeat(20) { round(500) }
        val before = used()
        repeat(60) { round(500) }
        val grow = (used() - before) / 1024 / 1024
        File("build/dot_c").apply { mkdirs() }.resolve("bo_nho.txt").writeText("tăng sau 30.000 phím ngẫu nhiên: $grow MB\n")
        assertTrue("Bộ nhớ tăng $grow MB", grow < 20)
    }
}
