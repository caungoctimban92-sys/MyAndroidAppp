package com.vietkey.keyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Khung test Đợt B (Mục III.2, III.3): VNI, sửa chữ ở giữa từ, hoàn tác không học lại.
 *  - VNI chưa có bộ gõ: các ca bị BỎ QUA (SKIP, không phải đạt) và tự chạy khi có lớp VietnameseVniEngine với hàm process(String, Char).
 *  - Hai nhóm còn lại chạy trên VietKeyIME thật. Ca nào [pending] là đang sai, chờ Đợt B, cũng bỏ qua, sửa xong thì bỏ cờ này.
 */
class BatchBCase(val group: String, val name: String, val expected: String, val pending: Boolean = false, val run: () -> String) {
    override fun toString() = "$group: $name"
}

object BatchBCases {
    private val vni: java.lang.reflect.Method? = runCatching {
        Class.forName("com.vietkey.keyboard.ime.VietnameseVniEngine").methods.first { it.name == "process" && it.parameterCount == 2 }
    }.getOrNull()
    val hasVni get() = vni != null
    private fun typeVni(keys: String): String {
        val m = vni!!
        val self = if (java.lang.reflect.Modifier.isStatic(m.modifiers)) null else m.declaringClass.getField("INSTANCE").get(null)
        return keys.fold("") { w, c -> m.invoke(self, w, c) as String }
    }

    /** Con trỏ đặt ở dấu '|' trong [text], gõ [keys] tại đó. */
    private fun midWord(text: String, keys: String, region: Boolean): String {
        val e = FakeEditor(reportsRegion = region)
        e.connection.commitText(text.replace("|", ""), 1)
        return Typist(e).moveCursorTo(text.indexOf('|')).exact(keys).text
    }

    val all: List<BatchBCase> = buildList {
        for ((k, w) in listOf(
            "a1" to "á", "a2" to "à", "a3" to "ả", "a4" to "ã", "a5" to "ạ", "a6" to "â", "a8" to "ă", "e6" to "ê", "o6" to "ô", "o7" to "ơ", "u7" to "ư", "d9" to "đ",
            "tie6ng1" to "tiếng", "tieng61" to "tiếng", "vie6t5" to "việt", "viet65" to "việt", "d9u7o7c5" to "được", "duoc975" to "được", "ngu7o7i2" to "người",
            "nguoi72" to "người", "kho6ng" to "không", "khong6" to "không", "tru7o7ng2" to "trường", "hoa2" to "hoà", "quy1" to "quý", "nghie6ng" to "nghiêng",
            "a11" to "a1", "a66" to "a6", "D9a2" to "Đà", "VIE6T5" to "VIỆT", "toan1" to "toán", "gi2" to "gì", "a10" to "a", "xoong" to "xoong",
        )) add(BatchBCase("VNI", "$k thành $w", w) { typeVni(k) })

        for (region in listOf(true, false)) {
            val mode = if (region) "composing" else "sửa trực tiếp"
            fun mid(text: String, keys: String, expected: String, pending: Boolean = false) =
                add(BatchBCase("GIỮA TỪ", "$text gõ $keys | $mode", expected, pending) { midWord(text, keys, region) })
            mid("thi|ch", "s", "thích"); mid("ho|c", "j", "học"); mid("toa|n", "f", "toàn"); mid("chuye|n", "e", "chuyên"); mid("nguo|i", "w", "ngươi")
            mid("tie|ng", "es", "tiếng"); mid("Tôi thi|ch em", "s", "Tôi thích em"); mid("khong| ăn", "o", "không ăn"); mid("d|i", "d", "đi", pending = true)
            mid("khô|g", "n", "không"); mid("khôn|gg", "<n", "khôngg"); mid("thíc|ch", "<", "thích"); mid("xin|chao", " ", "xin chao")
            mid("Tôi khô|ng biết", "<<<n", "Tôi nng biết"); mid("tiế|ng", "z", "tiêng"); mid("tiế|ng", "f", "tiềng"); mid("ba|n", "nj", "bạnn")

            fun undo(name: String, expected: String, pending: Boolean = false, run: () -> String) = add(BatchBCase("HOÀN TÁC", "$name | $mode", expected, pending, run))
            fun t(keep: Boolean = false) = Typist(FakeEditor(reportsRegion = region), keepUserDict = keep)
            undo("khoogn: không học 'không' lẫn 'khôgn'", "không=0 khôgn=0") { t().type("tooi khoogn <"); "không=${UserDict.count("không")} khôgn=${UserDict.count("khôgn")}" }
            undo("sau dấu phẩy: không học 'không'", "không=0") { t().type("tooi khoogn,<"); "không=${UserDict.count("không")}" }
            undo("không gợi ý tiếp chữ đã hoàn tác", "[]") { val e = t(); repeat(3) { e.type("tooi khoogn <. ") }; UserDict.next("tôi", 3).toString() }
            undo("hoàn tác 2 lần nguwoif: lần 3 giữ nguyên", "true") {
                val e = t(); repeat(2) { e.type("laf nghanhf < ") }; "${UserDict.isKnown("nghành")}"
            }
            undo("nhớ qua lần mở lại bàn phím", "true") {
                val e = t(); repeat(2) { e.type("laf nghanhf < ") }
                val w = java.io.StringWriter(); UserDict.save(w); UserDict.clear(); UserDict.load(w.toString().reader()); "${UserDict.isKnown("nghành")}"
            }
            undo("tiktok: hoàn tác không làm mất kiểu TikTok đã nhớ", "TikTok") {
                t().type("mua ").exact("TikTok TikTok "); t(true).type("mua tiktok <"); UserDict.suggest("tikto", 1).joinToString()
            }
            undo("hoàn tác rồi gõ lại đúng chữ: học 1 lần", "không=1") { t().type("tooi khoogn <<<<<khoong "); "không=${UserDict.count("không")}" }
        }
    }
}

@RunWith(Parameterized::class)
class BatchBTest(private val case: BatchBCase) {
    @Test fun dungMongDoi() {
        assumeTrue("Chưa có bộ gõ VNI", case.group != "VNI" || BatchBCases.hasVni)
        assumeTrue("Đang sai, chờ Đợt B", !case.pending)
        assertEquals(case.expected, case.run())
    }

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}") fun cases() = BatchBCases.all
    }
}
