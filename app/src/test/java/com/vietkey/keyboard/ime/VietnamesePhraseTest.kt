package com.vietkey.keyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** H1: chữ Việt trùng phím với từ Anh (chải = chair) phải giữ tiếng Việt khi đi thành cụm, và từ Anh vẫn phải giữ ở chỗ khác. */
@RunWith(Parameterized::class)
class VietnamesePhraseTest(private val case: DeleteCase) {
    @Test fun dungMongDoi() = assertEquals(case.expected, case.run())

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<DeleteCase> = buildList {
            for (region in listOf(true, false)) {
                val mode = if (region) "composing" else "sửa trực tiếp"
                fun t() = Typist(FakeEditor(reportsRegion = region))
                fun c(keys: String, expected: String) { add(DeleteCase("$keys | $mode", expected) { t().type(keys).text }) }
                // ---- giữ tiếng Việt
                c("banf chair ", "Bàn chải "); c("banf chair,", "Bàn chải,"); c("banf chair ddanhs rawng ", "Bàn chải đánh răng ")
                c("BANF CHAIR ", "BÀN CHẢI "); c("nuwowcs chef ", "Nước chè "); c("anh awn chaos ", "Anh ăn cháo "); c("naaus chaos ", "Nấu cháo ")
                c("cho con bus ", "Cho con bú "); c("cho bus ", "Cho bú "); c("banhs test ", "Bánh tét "); c("trowif rest ", "Trời rét ")
                c("soots rest ", "Sốt rét "); c("thay tax ", "Thay tã "); c("oocs seen ", "Ốc sên "); c("cas tree ", "Cá trê ")
                c("banf chair <", "Bàn chải")
                // ---- giữ từ Anh
                c("tooi thichs test ", "Tôi thích test "); c("lamf baif test ", "Làm bài test "); c("ddi bus ", "Đi bus "); c("bawts bus ", "Bắt bus ")
                c("cho box ", "Cho box "); c("mua box ", "Mua box "); c("xem list ", "Xem list "); c("be best ", "Be best "); c("lamf air ", "Làm air ")
                c("chef gioir ", "Chef giỏi "); c("bij reset ", "Bị reset "); c("tieenf tax ", "Tiền tax "); c("ddax seen ", "Đã seen ")
                c("banhs texts ", "Bánh texts ") // không phải cách gõ "tét"
                add(DeleteCase("tên riêng viết hoa giữa câu: Bàn Chair | $mode", "Bàn Chair ") { t().type("banf ").exact("Chair ").text })
                // sau dấu chấm là câu mới, không ghép cụm với chữ trước
                c("tooi cos banf. chair ", "Tôi có bàn. Chair ")
            }
        }
    }
}
