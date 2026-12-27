package com.vietkey.keyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Issue #3: gõ đảo hai phím cuối thì sửa về từ giữ đúng dấu thanh đã gõ ("tieesgn" → "tiếng", không phải "tiền"). '<' = Xoá. */
@RunWith(Parameterized::class)
class SwappedKeysTest(private val case: DeleteCase) {
    @Test fun dungMongDoi() = assertEquals(case.expected, case.run())

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<DeleteCase> = buildList {
            for (region in listOf(true, false)) {
                val mode = if (region) "composing" else "sửa trực tiếp"
                fun t() = Typist(FakeEditor(reportsRegion = region))
                fun c(name: String, expected: String, run: () -> String) { add(DeleteCase("$name | $mode", expected, run)) }
                c("tieesgn đầu câu", "Tiếng ") { t().type("tieesgn ").text }
                c("Tieesgn viết hoa đầu câu", "Tiếng ") { t().exact("Tieesgn ").text }
                // chữ trước hay đi với "tiền" cũng không được kéo sang "tiền"
                for ((k, w) in listOf("laf" to "Là", "hocj" to "Học", "nois" to "Nói", "trar" to "Trả", "cos" to "Có", "guwir" to "Gửi", "soos" to "Số"))
                    c("tieesgn sau '$w'", "$w tiếng ") { t().type("$k tieesgn ").text }
                c("tieesgn rồi dấu phẩy", "Là tiếng,") { t().type("laf tieesgn,").text }
                c("tieesgn: ô giữa in đậm", "*tiếng") { t().type("laf tieesgn").bar().split(" | ")[1] }
                c("tieesgn: Xoá ngay thì trả lại", "Là tiếgn") { t().type("laf tieesgn <").text }
                for ((k, w) in listOf("bashn" to "bánh", "toosgn" to "tống", "hoargn" to "hoảng", "ddargn" to "đảng", "goiri" to "giỏi"))
                    c("$k", "Là $w ") { t().type("laf $k ").text }
                // không đổi: gõ đúng, trượt phím thật, có hai phím dấu
                for ((k, w) in listOf(
                    "tieesng" to "tiếng", "tieefn" to "tiền", "tieenf" to "tiền", "tieengs" to "tiếng", "khoogn" to "không", "cugnx" to "cũng",
                    "ohair" to "phải", "chawsf" to "chắc", "bawsf" to "bắt", "maasr" to "mất", "luaajf" to "luật",
                )) c("không đổi: $k", "Là $w ") { t().type("laf $k ").text }
            }
        }
    }
}
