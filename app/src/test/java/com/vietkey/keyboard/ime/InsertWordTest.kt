package com.vietkey.keyboard.ime

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chèn từ mới ngay sát trước một từ có sẵn ("này |nhé"). Lỗi của 1.0.59 và 1.0.60: từ có sẵn bị coi là phần đuôi của từ đang gõ,
 * nên phím dấu hiện thẳng ra ("đinhfnhé") và bấm cách không tự sửa. Mốc so sánh: gõ y như vậy khi phía sau không có gì.
 */
class InsertWordTest {
    @After fun end() = UserDict.clear()

    private fun insert(left: String, right: String, keys: String, region: Boolean, vni: Boolean = false): String {
        UserDict.clear()
        val e = FakeEditor(reportsRegion = region)
        if ((left + right).isNotEmpty()) e.connection.commitText(left + right, 1)
        val t = Typist(e, vni = vni); t.moveCursorTo(left.length)
        t.type(keys)
        return e.text
    }

    /** Đúng 4 lần gõ trong video 30/12/2026. */
    @Test fun dungNhuVideo() {
        for (region in listOf(true, false)) {
            assertEquals("Lỗi như này đìnhnhé", insert("Lỗi như này ", "nhé", "ddinhf", region))
            assertEquals("nếu sát còntừ", insert("nếu sát ", "từ", "conf", region))
            assertEquals("dấu nếu hoàsát", insert("dấu nếu ", "sát", "hoaf", region))
            assertEquals("điền dấu địnhnếu", insert("điền dấu ", "nếu", "ddinhj", region))
            assertEquals("tôi cũng đi", insert("tôi ", "đi", "cũnh ", region))
        }
    }

    @Test fun chenTuGiongNhuGoBinhThuong() {
        val telex = "ddinhf cungx cunhx nguoiwf nguwoif khogn khoong tieesgn ddungs hoom nay tooi lamf thif mootj ddaay truowcs vieecj nhuwng dduowcj thuwowngf " +
            "muoons quas raats nhieeuf bieets ddeens giuwax nhuwngx chuyeenj ngayf thangs iphone tiktok message work check hoaf thuyr cuar vaf"
        val vni = "d9inh2 cung4 nguoi72 kho6ng d9ung1 ho6m to6i lam2 thi2 mo6t5 d9a6y tru7o7c1 vie6c5 d9u7o7c5 mua61n qua1 ra6t1 nhie6u2 hoa2 cua3 va2"
        val rights = listOf("nhé", "từ", "sát", "nếu", "trước", "đi", "em", "anh", "là", "ạ", "Nam", "nghiêng", "iphone", "ok", "ko", "bạn ơi", "a")
        val bad = ArrayList<String>(); var n = 0
        for (region in listOf(true, false)) for ((isVni, list) in listOf(false to telex, true to vni)) for (w in list.split(' ')) {
            for (end in listOf("", " ", ", ")) {
                val alone = insert("tôi ", "", w + end, region, isVni)
                for (r in rights) { n++; val got = insert("tôi ", r, w + end, region, isVni); if (got != alone + r) bad += "${if (isVni) "vni" else "telex"} $region '$w$end' | $r → $got (chờ ${alone + r})" }
            }
        }
        File("build/dot_c").apply { mkdirs() }.resolve("chen_tu.txt").writeText("$n ca\n" + bad.joinToString("\n"))
        assertTrue("${bad.size}/$n ca khác:\n" + bad.take(25).joinToString("\n"), bad.isEmpty())
    }

    /** Cả đoạn dài chèn trước một từ: từ nào cũng phải có dấu và được tự sửa. */
    @Test fun chenCaCau() {
        val keys = "hoom nay tooi ddi lamf nhuwng khogn kipj, neen nguoiwf ta cunhx "
        for (region in listOf(true, false)) assertEquals("Hôm nay tôi đi làm nhưng không kịp, nên người ta cũng về", insert("", "về", keys, region).replaceFirstChar { it.uppercaseChar() })
    }

    /** Dời con trỏ đi rồi quay lại cuối phần vừa chèn: vẫn bỏ dấu được. */
    @Test fun quayLaiBoDau() {
        val e = FakeEditor(); e.connection.commitText("này đinhnhé", 1); val t = Typist(e); t.moveCursorTo(8); t.type("f")
        assertEquals("này đìnhnhé", e.text)
    }

    /** Sửa giữa MỘT từ (Đợt B) phải giữ nguyên như cũ. */
    @Test fun suaGiuaTuVanDung() {
        for ((left, right, key, want) in listOf(listOf("ho", "ang", "f", "hoàng"), listOf("ca", "d", "r", "card"), listOf("ti", "ên", "f", "tiền"), listOf("t", "uong", "r", "truong")))
            for (region in listOf(true, false)) assertEquals(want, insert(left, right, key, region))
    }

    /** Từ chèn xong rồi bấm cách thì được học; phần gõ dở bị bỏ ngang (chưa bấm cách) thì không. */
    @Test fun hocDungTu() {
        insert("tôi ", "nhé", "cungx ", true); assertEquals(1, UserDict.count("cũng"))
        val e = FakeEditor(); UserDict.clear(); e.connection.commitText("tôi nhé", 1); val t = Typist(e); t.moveCursorTo(4); t.type("cung"); t.moveCursorTo(0); t.type("a")
        assertEquals(0, UserDict.count("cung"))
    }

    /** Ô "Gõ thử" trong app báo con trỏ ngay giữa lúc chèn chữ: vẫn phải tự sửa, bỏ dấu, học và hoàn tác y như ô của ứng dụng khác. */
    @Test fun oTrongChinhUngDung() {
        val keys = listOf("khogn ", "tooi khogn ", "tooi khogn bieets ", "cunhx ", "nguoiwf ta khogn dduwowcj, vaf cunhx ", "khogn <", "mua iphone message ", "hoang<<af ", "Oppo tieesgn. khogn ")
        for (region in listOf(true, false)) for (k in keys) {
            val other = Typist(FakeEditor(reportsRegion = region)).type(k); val learned = listOf("không", "tôi", "cũng", "người").map { UserDict.count(it) }
            val own = Typist(FakeEditor(reportsRegion = region, sameApp = true)).type(k)
            assertEquals("'$k' region=$region", other.text, own.text)
            assertEquals("từ đã học sau '$k'", learned, listOf("không", "tôi", "cũng", "người").map { UserDict.count(it) })
        }
        val e = FakeEditor(sameApp = true); assertEquals("Không ", Typist(e).type("khogn").tapSuggestion("Không").text)
    }
}
