package com.vietkey.keyboard.ime

import android.text.InputType
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Đợt 1: hoàn tác trả về phím đã gõ; tên riêng giữ đúng hoa–thường; ô email / web / không gợi ý không tự sửa, không học. '<' = Xoá. */
@RunWith(Parameterized::class)
class UndoAndNamesTest(private val case: DeleteCase) {
    @Test fun dungMongDoi() = assertEquals(case.expected, case.run())

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<DeleteCase> = buildList {
            for (region in listOf(true, false)) {
                val mode = if (region) "composing" else "sửa trực tiếp"
                fun t(keep: Boolean = false) = Typist(FakeEditor(reportsRegion = region), keepUserDict = keep)
                fun c(name: String, expected: String, run: () -> String) { add(DeleteCase("$name | $mode", expected, run)) }
                // đầu ô: chữ đầu do Shift tự bật
                for (n in listOf("Oppo", "TikTok", "iPhone", "iPad", "iOS", "eBay")) {
                    c("$n đầu ô", "$n ") { t().type("$n ").text }
                    c("$n giữa câu", "Mua $n ") { t().type("mua ").exact("$n ").text }
                    c("$n sau dấu chấm", "Đi. $n ") { t().type("ddi. ").type("$n ").text }
                }
                c("iPhone rồi Xoá: chỉ bỏ dấu cách", "iPhone") { t().type("iPhone <").text }
                c("iPhone gõ 6 lần vẫn đúng", "iPhone ") { t().type("iPhone ".repeat(6)); t(true).type("iPhone ").text }
                c("tên tự học viết thường chữ đầu", "xAi ") { t().type("mua ").exact("xAi xAi "); t(true).type("xAi ").text }
                // hoàn tác
                c("oppo", "Mua oppo ") { t().type("mua oppo ").text }
                c("meme", "Mua meme ") { t().type("mua meme ").text }
                c("meme rồi Xoá", "Mua meme") { t().type("mua meme <").text }
                c("không học chữ ghép dở", "mêm=0 meme=2 ôpp=0 oppo=2") {
                    t().type("mua meme mua meme mua oppo mua oppo ")
                    listOf("mêm", "meme", "ôpp", "oppo").joinToString(" ") { "$it=${UserDict.count(it)}" }
                }
                c("dữ liệu cũ đã ghi 'ôpp' thì Oppo vẫn đúng", "Mua Oppo ") {
                    t(); repeat(2) { UserDict.reject("ôpp") }; t(true).type("mua ").exact("Oppo ").text
                }
                c("khoogn hoàn tác như cũ", "Tôi khôgn") { t().type("tooi khoogn <").text }
                c("khoogn gỡ chữ học nhầm", "không=0") { t().type("tooi khoogn <"); "không=${UserDict.count("không")}" }
                // ô email / web / không gợi ý
                fun f(type: Int) = Typist(FakeEditor(reportsRegion = region, inputType = InputType.TYPE_CLASS_TEXT or type))
                val email = InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS; val uri = InputType.TYPE_TEXT_VARIATION_URI
                val noSug = InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                for (m in listOf("test.box@gmail.com", "minh.tuan99@yahoo.com", "oppo_vn@abc.com.vn", "mars-visa@x.org")) c("email $m", m) { f(email).exact(m).text }
                for (m in listOf("oppo.com/test", "news.vn/box-user", "https://visa.com")) c("web $m", m) { f(uri).exact(m).text }
                c("web: tìm bằng tiếng Việt vẫn gõ được", "trà sữa ngon ") { f(uri).exact("traf suwax ngon ").text }
                c("web: địa chỉ rồi cách ra gõ tiếng Việt", "abc.com trà ") { f(uri).exact("abc.com traf ").text }
                c("email: xoá rồi gõ tiếp phần đuôi", "a@visa.com") { f(email).exact("a@visaa<.com").text }
                c("web + không gợi ý", "oppo.com") { f(uri or noSug).exact("oppo.com").text }
                c("không gợi ý: Telex vẫn chạy, không sửa", "tôi khôgn ") { f(noSug).exact("tooi khoogn ").text }
                for ((n, ty) in listOf("email" to email, "web" to uri, "không gợi ý" to noSug)) c("không học ở ô $n", "0") {
                    f(ty).exact("tooi thichs meme banj. thichs "); "${UserDict.size}"
                }
                // mũ gõ muộn của chữ Việt không bị ảnh hưởng
                c("mũ gõ muộn", "Tôi không biết nên ") { t().type("tooi khongo bietse nene ").text }
                c("mũ gõ muộn, đảo phím", "Tôi không ") { t().type("tooi khogno ").text }
            }
        }
    }
}
