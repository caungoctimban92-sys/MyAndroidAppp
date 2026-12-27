package com.vietkey.keyboard.ime

import android.text.InputType
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Bản 1.0.50: (1) không học lỗi gõ rõ ràng "khôgn"; (2) Space tự viết "TikTok", "iPhone"; (3) "Oppo" hiện đúng ngay khi gõ đủ chữ.
 * Phím đi qua VietKeyIME thật với ô nhập giả lập. '<' = Xoá.
 */
@RunWith(Parameterized::class)
class LearnedTypoAndBrandTest(private val case: DeleteCase) {
    @Test fun dungMongDoi() = assertEquals(case.expected, case.run())

    companion object {
        /** Dữ liệu đã học nhầm từ bản cũ, đúng định dạng file trên máy. */
        private fun oldData(word: String) = UserDict.load("W\t$word\t9\nR\t$word\nW\tkhông\t5\nB\ttôi\t$word\t6\nB\ttôi\tkhông\t3\n".reader())

        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<DeleteCase> = buildList {
            for (region in listOf(true, false)) {
                val mode = if (region) "composing" else "sửa trực tiếp"
                fun t(keep: Boolean = false, type: Int = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) =
                    Typist(FakeEditor(reportsRegion = region, inputType = InputType.TYPE_CLASS_TEXT or type), keepUserDict = keep)
                fun c(name: String, expected: String, run: () -> String) { add(DeleteCase("$name | $mode", expected, run)) }
                /** Máy đã học nhầm "khôgn" từ trước. */
                fun learned(): Typist { t(); oldData("khôgn"); return t(true) }

                // ---- 1. học nhầm
                c("1 máy đã học nhầm: Space vẫn sửa", "Tôi không ") { learned().type("tooi khoogn ").text }
                c("1 máy đã học nhầm: Xoá ngay thì trả lại", "Tôi khôgn") { learned().type("tooi khoogn <").text }
                c("1 máy đã học nhầm: đầu câu", "Không ") { learned().type("khoogn ").text }
                c("1 máy đã học nhầm: 'khô' không gợi ý 'khôgn'", "false") { "${"khôgn" in learned().type("tooi khoo").bar()}" }
                c("1 máy đã học nhầm: gõ đủ thì ô giữa là 'không' in đậm", "*không") { learned().type("tooi khoogn").bar().split(" | ")[1] }
                c("1 máy đã học nhầm: sau 'tôi' chỉ gợi ý 'không'", "[không]") { learned(); UserDict.next("tôi", 3).toString() }
                c("1 hoàn tác 6 lần vẫn không học", "Không |0") {
                    val e = t(); repeat(6) { e.type("khoogn <") ; e.type(" ") }
                    t(true).type("khoogn ").text + "|" + UserDict.count("khôgn")
                }
                c("1 bấm ô 'khôgn' trong ngoặc kép 4 lần: chèn đúng, không học", "Khôgn khôgn khôgn khôgn |0") {
                    val e = t(); e.type("khoogn").tapSuggestion("Khôgn"); repeat(3) { e.type("khoogn").tapSuggestion("khôgn") }
                    e.text + "|" + UserDict.count("khôgn")
                }
                for ((k, w) in listOf("nhuwxgn" to "những", "cuxgn" to "cũng"))
                    c("1 đảo phím đã học nhầm: $k", "Là $w ") {
                        val bad = k.fold("") { a, ch -> VietnameseTelexEngine.process(a, ch) }
                        t(); oldData(bad); t(true).type("laf $k ").text
                    }
                // vẫn học được từ riêng
                for ((k, w) in listOf("yeeuu" to "yêuu", "khoog" to "khôg"))
                    c("1 chữ kéo dài / thiếu phím vẫn học: $w", "true") { t(); repeat(2) { UserDict.reject(w) }; "${UserDict.isKnown(w)}" }
                for (w in listOf("đc", "zoey", "đắk", "kohng", "iphone", "huế", "lườn")) c("1 vẫn học '$w'", "true") {
                    t(); repeat(4) { UserDict.learn(w, null) }; "${UserDict.isKnown(w)}"
                }

                // ---- 2. TikTok, iPhone
                for ((k, w) in listOf("tiktok" to "TikTok", "iphone" to "iPhone")) {
                    val cap = k.replaceFirstChar { it.uppercaseChar() }
                    c("2 $k đầu ô (Shift tự bật)", "$w ") { t().type("$k ").text }
                    c("2 $k giữa câu", "Mua $w ") { t().type("mua $k ").text }
                    c("2 $cap giữa câu", "Mua $w ") { t().type("mua ").exact("$cap ").text }
                    c("2 $k rồi dấu phẩy", "Mua $w,") { t().type("mua $k,").text }
                    c("2 $w gõ đúng sẵn", "Mua $w ") { t().type("mua ").exact("$w ").text }
                    c("2 ${k.uppercase()} viết hoa cả chữ thì giữ", "Mua ${k.uppercase()} ") { t().type("mua ").exact("${k.uppercase()} ").text }
                    c("2 $k: Xoá ngay thì trả lại", "Mua $k") { t().type("mua $k <").text }
                    c("2 $k: hoàn tác 2 lần thì thôi", "Mua $k mua $k mua $k ") { t().type("mua $k < mua $k < mua $k ").text }
                    c("2 $k đã gõ thường nhiều lần từ bản cũ", "Mua $w ") { t(); repeat(9) { UserDict.learn(k, null) }; t(true).type("mua $k ").text }
                    c("2 $k gõ 6 lần", "Mua " + "$w ".repeat(6)) { t().type("mua " + "$k ".repeat(6)).text }
                    c("2 $k: ô giữa in đậm", "*$w") { t().type("mua $k").bar().split(" | ")[1] }
                    c("2 $k trong ô web", k) { t(type = InputType.TYPE_TEXT_VARIATION_URI).exact(k).text }
                    c("2 $k ô không gợi ý", "$k ") { t(type = InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS).exact("$k ").text }
                    c("2 $k ô mật khẩu", "$k ") { t(type = InputType.TYPE_TEXT_VARIATION_PASSWORD).exact("$k ").text }
                }
                c("2 chữ dài hơn không đổi", "Mua iphones tiktoker ") { t().type("mua iphones tiktoker ").text }

                // ---- 3. hiện ngay
                c("3 Oppo đầu ô, chưa Space", "Oppo") { t().type("oppo").text }
                c("3 oppo giữa câu, chưa Space", "Mua oppo") { t().type("mua oppo").text }
                c("3 Oppo giữa câu, chưa Space", "Mua Oppo") { t().type("mua ").exact("Oppo").text }
                c("3 OPPO, chưa Space", "Mua OPPO") { t().type("mua ").exact("OPPO").text }
                c("3 meme, chưa Space", "Mua meme") { t().type("mua meme").text }
                c("3 Oppo: ô giữa không in đậm", "false") { "${"*" in t().type("mua ").exact("Oppo").bar()}" }
                c("3 Oppo + Space", "Mua Oppo ") { t().type("mua ").exact("Oppo ").text }
                c("3 Oppo + Space + Xoá", "Mua Oppo") { t().type("mua ").exact("Oppo <").text }
                c("3 Oppo + dấu phẩy", "Mua Oppo,") { t().type("mua ").exact("Oppo,").text }
                c("3 Oppo + Xoá trước Space", "Mua Opp") { t().type("mua ").exact("Oppo<").text }
                c("3 Oppo + Xoá + gõ lại", "Mua Oppo ") { t().type("mua ").exact("Oppo<o ").text }
                c("3 Oppo + Xoá hết", "Mua ") { t().type("mua ").exact("Oppo<<<<").text }
                c("3 Oppo + bấm gợi ý", "Mua không ") { t().type("mua ").exact("Oppo").tapSuggestion("không").text }
                c("3 Oppo rồi ẩn bàn phím: học đúng chữ", "Mua Oppo|oppo=1 ôpp=0") {
                    val e = t().type("mua ").exact("Oppo").hideKeyboard(); "${e.text}|oppo=${UserDict.count("oppo")} ôpp=${UserDict.count("ôpp")}"
                }
                c("3 Oppoo: o thứ hai là phím bỏ mũ", "Mua Oppo ") { t().type("mua ").exact("Oppoo ").text }
                // chữ Việt gõ mũ / dấu muộn không bị ảnh hưởng, kể cả khi giữa chừng trông như tên lạ
                for ((k, w) in listOf(
                    "khongo" to "không", "khogno" to "khôgn", "betes" to "bết", "tienegs" to "tiếng", "bietes" to "biết", "nene" to "nên",
                    "tienges" to "tiếng", "vietej" to "việt", "motoj" to "một", "nhatas" to "nhất", "datas" to "dất", "hetes" to "hết", "copoj" to "cộp",
                )) c("3 mũ muộn, chưa Space: $k", w) { t().type("laf ").exact(k).text.removePrefix("Là ") }
                c("3 mũ muộn, đảo phím: khogno + Space", "Là không ") { t().type("laf khogno ").text }
            }
        }
    }
}
