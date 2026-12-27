package com.vietkey.keyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Ứng dụng phản hồi chậm (kiểu Messenger, Zalo, ô chat trên trang web): bấm gợi ý phải THAY chữ đang gõ, không lặp từ;
 * ⇧ người dùng bấm không bị báo cáo trễ tắt mất; hoàn tác không đổi. Độ trễ là giả định, không phải số đo trên máy thật.
 */
@RunWith(Parameterized::class)
class SlowAppTest(private val case: TapCase) {
    @Test fun dungMongDoi() = assertEquals(case.expected, case.run())

    companion object {
        private val DELAYS = listOf(0L, 30L, 80L, 150L, 300L, 600L)

        private fun LateApp.keys(s: String, gap: Long) { for (c in s) if (c.isUpperCase()) { shift(gap); type(c.lowercase(), gap) } else type("$c", gap) }

        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<TapCase> = buildList {
            for (region in listOf(true, false)) for (late in DELAYS) for (gap in listOf(60L, 150L)) {
                val id = "${if (region) "báo vùng soạn" else "không báo vùng soạn"}, trễ $late ms, nhịp $gap ms"
                fun c(name: String, expected: String, steps: LateApp.() -> Unit) =
                    add(TapCase("$name | $id", expected) { LateApp(late, region, "").run { steps(); settle(); text } })
                c("H5 tooi khoogn + 'không'", "Tôi không ") { type("tooi khoogn", gap); tapSuggestion("không", gap) }
                c("H5 bấm xong gõ tiếp", "Tôi không biết ") { type("tooi khoogn", gap); tapSuggestion("không", gap); type("bieets ", gap) }
                c("H5 ba từ đều bấm gợi ý", "Tôi không biết ") {
                    type("too", gap); tapSuggestion("Tôi", gap); type("khoogn", gap); tapSuggestion("không", gap); type("bieet", gap); tapSuggestion("biết", gap)
                }
                c("H5 Xoá rồi bấm", "Tôi không ") { type("tooi khoogn<<", gap); tapSuggestion("không", gap) }
                c("gõ thường không đổi", "Tôi không biết ") { type("tooi khoong bieets ", gap) }
                c("TikTok bằng phím ⇧", "Mua TikTok nha ") { type("mua ", gap); keys("TikTok nha ", gap) }
                c("iPhone đầu ô", "iPhone ") { type("i", gap); keys("Phone ", gap) }
                c("iPhone đầu ô, chưa bấm Space", "iPhone") { type("i", gap); keys("Phone", gap) }
                c("iPhones đầu ô", "iPhones ") { type("i", gap); keys("Phones ", gap) }
                c("Oppo giữa câu", "Mua Oppo ") { type("mua ", gap); keys("Oppo ", gap) }
                c("khoogn + Space + Xoá", "Tôi khôgn") { type("tooi khoogn ", gap); pressDelete(gap) }
                c("khoogn + Space + Xoá, gõ tiếp", "Tôi khôgn nha ") { type("tooi khoogn ", gap); pressDelete(gap); type(" nha ", gap) }
            }
            for (region in listOf(true, false)) {
                val mode = if (region) "composing" else "sửa trực tiếp"
                fun t(setup: FakeEditor.() -> Unit = {}) = Typist(FakeEditor(reportsRegion = region).apply(setup))
                for (lag in 1..4) add(TapCase("app trả lời vị trí chậm $lag ký tự | $mode", "Tôi không ") {
                    t { positionLag = lag }.type("tooi khoogn").tapSuggestion("không").text
                })
                add(TapCase("chữ có sẵn giống chữ đang gõ | $mode", "khôgn không ") { t { connection.commitText("khôgn ", 1) }.exact("khoogn").tapSuggestion("không").text })
                add(TapCase("bấm ô 'IPhone' đang gõ: vẫn iPhone, học đúng | $mode", "iPhone iPhone") {
                    val x = t().type("iPhone").tapSuggestion("iPhone").text; x + UserDict.formOf("iphone")
                })
            }
            // app tự chốt chữ, báo cáo chưa tới bàn phím
            fun lost(before: String) = Typist(FakeEditor().also { if (before.isNotEmpty()) it.connection.commitText(before, 1) })
            for (b in listOf("", "Tôi ", "khôgn ", "Tôi khôgn ")) add(TapCase("app tự chốt chữ ngay trước khi bấm | '$b'", b + "không ") {
                lost(b).exact("khoogn").also { it.editor.endComposingSilently() }.tapSuggestion("không").text
            })
        }

        /** Xoá ngay sau Space = hoàn tác (xoá nhiều hơn 1 ký tự), nên không đi qua phép kiểm "đúng 1 ký tự" của [LateApp.type]. */
        private fun LateApp.pressDelete(gap: Long) = press(Key(KeyCodes.DELETE, "", KeyType.DELETE), gap)
    }
}
