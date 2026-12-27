package com.vietkey.keyboard.ime

import android.text.InputType
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** H3: từ Anh có chữ đôi (miss, message, traffic) không bị Telex nuốt mất một chữ; gõ lặp phím để bỏ dấu vẫn chạy. '<' = Xoá. */
@RunWith(Parameterized::class)
class DoubledLettersTest(private val case: DeleteCase) {
    @Test fun dungMongDoi() = assertEquals(case.expected, case.run())

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<DeleteCase> = buildList {
            for (region in listOf(true, false)) {
                val mode = if (region) "composing" else "sửa trực tiếp"
                fun t(keep: Boolean = false, flags: Int = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) =
                    Typist(FakeEditor(reportsRegion = region, inputType = InputType.TYPE_CLASS_TEXT or flags), keepUserDict = keep)
                fun c(name: String, expected: String, run: () -> String) { add(DeleteCase("$name | $mode", expected, run)) }
                for (w in listOf("miss", "message", "traffic", "issue", "mission", "guess", "stuff", "hurry", "difficult", "terrible", "correct", "discuss",
                    "darkness", "assistant", "permission", "arrive", "mirror", "glass", "dress", "across", "less", "loss", "carry", "business", "worry", "messi")) {
                    c("$w giữa câu", "Tôi $w ") { t().type("tooi $w ").text }
                    val cap = w.replaceFirstChar { it.uppercaseChar() }
                    c("$cap đầu ô", "$cap ") { t().type("$w ").text }
                    c("$cap giữa câu", "Tôi $cap ") { t().type("tooi ").exact("$cap ").text }
                }
                c("MISS viết hoa cả chữ", "Tôi MISS ") { t().type("tooi ").exact("MISS ").text }
                c("dấu phẩy", "Tôi miss,") { t().type("tooi miss,").text }
                c("Xoá sau Space chỉ bỏ dấu cách", "Tôi miss") { t().type("tooi miss <").text }
                c("máy đã học nhầm 'mis'", "Tôi miss ") { t(); repeat(9) { UserDict.learn("mis", "tôi") }; t(true).type("tooi miss ").text }
                c("học đúng chữ 'miss'", "miss=1 mis=0") { t().type("tooi miss "); "miss=${UserDict.count("miss")} mis=${UserDict.count("mis")}" }
                // ---- gõ lặp phím dấu là cố ý bỏ dấu: như cũ
                // ĐỔI KỲ VỌNG (Đợt A), chủ dự án yêu cầu 28/12/2026 sau khi thử 1.0.56: "off" bỏ khỏi danh sách này, xem BatchATest.
                for ((k, w) in listOf("ass" to "as", "maxx" to "max", "boxx" to "box", "losses" to "loses", "taxx" to "tax"))
                    c("bỏ dấu: $k", "Tôi $w ") { t().type("tooi $k ").text }
                // ---- tiếng Việt không đổi
                for ((k, w) in listOf("tieengs" to "tiếng", "khoogn" to "không", "cuxng" to "cũng", "sair" to "sải", "dduowngf" to "đường", "xaaus" to "xấu"))
                    c("không đổi: $k", "Là $w ") { t().type("laf $k ").text }
            }
        }
    }
}
