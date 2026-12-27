package com.vietkey.keyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Xoá sau khi gõ dấu thanh Telex. Khi chữ cuối đang mang đúng dấu vừa gõ, Xoá bỏ DẤU trước ("khồ" → "khô");
 * dấu gõ đúng không mất khi xoá phụ âm cuối ("tiếng" → "tiến"); dấu có sẵn trong ô nhập được xoá như thường.
 * Mỗi ca chạy ở chế độ composing, chế độ sửa trực tiếp, và ứng dụng báo trễ. '<' = Xoá. Kỳ vọng ghi cứng.
 */
@RunWith(Parameterized::class)
class TelexDeleteTest(private val case: DeleteCase) {
    @Test fun xoaSauDauThanh() = assertEquals(case.expected, case.run())

    companion object {
        private fun typed(region: Boolean, before: String, keys: String): String {
            val e = FakeEditor(reportsRegion = region)
            if (before.isNotEmpty()) e.connection.commitText(before, 1)
            return Typist(e).exact(keys).text
        }

        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<DeleteCase> = buildList {
            fun c(id: String, keys: String, expected: String) {
                add(DeleteCase("$id | $keys | composing", expected) { typed(true, "", keys) })
                add(DeleteCase("$id | $keys | sửa trực tiếp", expected) { typed(false, "", keys) })
                add(DeleteCase("$id | $keys | sửa trực tiếp, có chữ trước", "anh $expected") { typed(false, "anh ", keys) })
                add(DeleteCase("$id | $keys | ứng dụng báo trễ", "anh $expected") {
                    LateApp(120, true, "anh ").run { type(keys, 70); settle(); text }
                })
            }
            // ---- A. Gõ nhầm phím dấu
            c("A1 nhầm F rồi N, Xoá một lần: mới bỏ N", "khoofn<", "khồ")
            c("A2 Xoá hai lần: bỏ N rồi bỏ dấu", "khoofn<<", "khô")
            c("A3 rồi gõ lại đúng", "khoofn<<ng", "không")
            c("A4 rồi gõ khoogn, Space tự sửa", "khoofn<<gn ", "không ")
            c("A5 nhầm F, Xoá ngay", "khoof<", "khô")
            c("A6 nhầm F, Xoá ngay, gõ tiếp", "khoof<ng", "không")
            c("A7 nhầm F sau N", "khoonf<<", "khô")
            c("A8 nhầm thành dấu khác: trả lại dấu trước đó", "khoosf<", "khố")
            c("A9 nhầm F, Xoá, gõ dấu đúng", "maf<s", "má")
            c("A10 nhầm dấu ở chữ hoa", "KHOOF<NG", "KHÔNG")
            c("A11 thương gõ nhầm R", "thuowr<ng", "thương")
            c("A13 từ tiếng Anh gõ dở", "tes<t", "tet")
            c("A12 bỏ dấu rồi Xoá tiếp: bỏ chữ", "khoof<<", "kh")
            // ---- B. Dấu gõ đúng, xoá chữ cuối: dấu còn nguyên
            c("B1 dấu gõ cuối từ", "tieengs<", "tiến")
            c("B2 dấu gõ giữa từ", "tieesng<", "tiến")
            c("B3 xoá hai phụ âm cuối", "tieengs<<", "tiế")
            c("B4 xoá rồi gõ lại", "tieengs<g", "tiếng")
            c("B5 bạnh → bạn", "banhj<", "bạn")
            c("B6 xoá nguyên âm cuối không mang dấu", "tooif<", "tồ")
            c("B7 mùa → mù", "muaf<", "mù")
            c("B8 đặt lại dấu khi thêm chữ", "hoasn<", "hoá")
            c("B9 đường → đườn", "dduwowngf<", "đườn")
            // ---- C. Xoá thông thường không đổi
            c("C1 không có dấu thanh", "khoong<", "khôn")
            c("C2 dấu mũ không phải dấu thanh", "khoo<", "kh")
            c("C3 xoá hết từ không dấu", "ban<<<", "")
            c("C4 bấm lặp phím dấu rồi Xoá", "khooff<", "khô")
            c("C5 z bỏ dấu rồi Xoá", "khoofz<", "kh")
            c("C6 xoá dấu cách rồi Xoá chữ đã chốt", "khoong <<", "khôn")
            // ---- F. Cái giá đã biết: xoá hết từ có dấu vừa gõ tốn thêm MỘT lần Xoá (trước đây "banj<<<" là hết)
            c("F1 ba lần Xoá còn một chữ", "banj<<<", "b")
            c("F2 bốn lần Xoá thì hết", "banj<<<<", "")
        }.let { list ->
            fun word(id: String, before: String, keys: String, expected: String) = listOf(true, false).map { region ->
                DeleteCase("$id | '$before' + $keys | ${if (region) "composing" else "sửa trực tiếp"}", expected) { typed(region, before, keys) }
            }
            // ---- D. Dấu CÓ SẴN trong ô nhập (không phải phím vừa gõ)
            list + word("D1 Xoá chữ có sẵn", "khồ", "<", "kh") +
                word("D2 gõ thêm N vào chữ có sẵn rồi Xoá hai lần", "khồ", "n<<", "kh") +
                word("D3 thêm dấu vào chữ có sẵn rồi Xoá: trả lại chữ cũ", "khô", "f<", "khô") +
                // ---- E. Hoàn tác tự sửa không đổi
                word("E1 Space tự sửa, Xoá = hoàn tác", "", "khoogn <", "khôgn") +
                word("E2 chốt từ có dấu, Xoá chỉ bỏ dấu cách", "", "khoof <", "khồ")
        }
    }
}

class DeleteCase(val name: String, val expected: String, val run: () -> String) {
    override fun toString() = name
}
