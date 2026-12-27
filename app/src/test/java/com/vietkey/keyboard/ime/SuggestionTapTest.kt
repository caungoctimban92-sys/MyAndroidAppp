package com.vietkey.keyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * H5: bấm từ gợi ý phải THAY chữ đang gõ, kể cả khi bàn phím đang "sửa trực tiếp" (directMode).
 * Phím và gợi ý đi qua VietKeyIME thật. Kết quả mong đợi ghi cứng; bàn phím tự thêm một dấu cách sau từ gợi ý.
 */
@RunWith(Parameterized::class)
class SuggestionTapTest(private val case: TapCase) {
    @Test fun goiYThayChuDangGo() = assertEquals(case.expected, case.run())

    companion object {
        private fun hidden(existing: String = "") = Typist(FakeEditor(reportsRegion = false).also { if (existing.isNotEmpty()) it.connection.commitText(existing, 1) })

        /** Bấm gợi ý trên ứng dụng báo trễ. */
        private fun LateApp.tap(word: String) = tapSuggestion(word, 0)

        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<TapCase> = listOf(
            // ---- H: ứng dụng KHÔNG báo vùng soạn
            TapCase("H01 khoogn + 'không'", "không ") { hidden().exact("khoogn").tapSuggestion("không").text },
            TapCase("H02 từ thứ hai", "Tôi không ") { hidden().type("tooi khoogn").tapSuggestion("không").text },
            TapCase("H03 ô có sẵn chữ", "Xin chào không ") { hidden("Xin chào ").exact("khoogn").tapSuggestion("không").text },
            TapCase("H04 mới gõ một chữ cái", "không ") { hidden().exact("k").tapSuggestion("không").text },
            TapCase("H05 bấm đúng chữ đang gõ", "khôgn ") { hidden().exact("khoogn").tapSuggestion("khôgn").text },
            TapCase("H06 Xoá một ký tự rồi bấm", "không ") { hidden().exact("khoogn<").tapSuggestion("không").text },
            TapCase("H07 bấm xong gõ tiếp", "không biết ") { hidden().exact("khoogn").tapSuggestion("không").exact("bieets ").text },
            TapCase("H08 bấm xong Xoá một lần", "không") { hidden().exact("khoogn").tapSuggestion("không").exact("<").text },
            TapCase("H09 bấm liên tiếp hai gợi ý", "không biết ") { hidden().exact("khoogn").tapSuggestion("không").tapSuggestion("biết").text },
            TapCase("H10 chèn từ giữa câu", "Tôi không  biết") { hidden("Tôi  biết").moveCursorTo(4).exact("khoogn").tapSuggestion("không").text },
            TapCase("H11 gợi ý từ tiếp theo, chưa gõ gì", "Tôi không ") { hidden().type("tooi ").tapSuggestion("không").text },
            // ---- N: ứng dụng bình thường, báo ngay
            TapCase("N01 khoogn + 'không'", "không ") { Typist().exact("khoogn").tapSuggestion("không").text },
            TapCase("N02 từ thứ hai", "Tôi không ") { Typist().type("tooi khoogn").tapSuggestion("không").text },
            TapCase("N03 gợi ý từ tiếp theo, chưa gõ gì", "Tôi không ") { Typist().type("tooi ").tapSuggestion("không").text },
            TapCase("N04 dời con trỏ rồi bấm gợi ý", "Tôi không ăn") { Typist().type("tooi awn").moveCursorTo(4).tapSuggestion("không").text },
            // ---- L: ứng dụng bình thường nhưng báo TRỄ; báo cáo của Space tới khi đang gõ từ mới
            TapCase("L01 báo cáo Space tới SAU phím cuối, rồi bấm", "Tôi không ") {
                LateApp(LateApp.HOLD, true, "").run { type("tooi khoogn", 100); deliverOldestAfterSpace(); tap("không"); text }
            },
            TapCase("L02 báo cáo Space tới GIỮA từ, gõ tiếp rồi bấm", "Tôi không ") {
                LateApp(LateApp.HOLD, true, "").run { type("tooi kho", 100); deliverOldestAfterSpace(); type("ogn", 100); tap("không"); text }
            },
            TapCase("L03 báo cáo Space chưa tới, bấm", "Tôi không ") {
                LateApp(LateApp.HOLD, true, "").run { type("tooi khoogn", 100); tap("không"); text }
            },
            TapCase("L04 không báo vùng soạn, chưa báo cáo nào tới", "Tôi không ") {
                LateApp(LateApp.HOLD, false, "").run { type("tooi khoogn", 100); tap("không"); text }
            },
            // ---- M: hai chỗ có CÙNG một từ, con trỏ dời sang chỗ kia (ứng dụng không báo vùng soạn).
            //      Chữ có sẵn không được mất; kết quả giống hệt ứng dụng bình thường (nhóm MN).
            *moves("M", false), *moves("MN", true),
            TapCase("M20 dời xong bấm ngay, ứng dụng CHƯA kịp báo", "và helloTikTok  và hello") {
                LateApp(200, false, "và hello ").run { type("vaf hello", 100); settle(); jump(8); tap("TikTok"); text }
            },
            TapCase("M21 như M20, ứng dụng bình thường đã báo trễ trước đó", "và helloTikTok  và hello") {
                LateApp(200, true, "và hello ").run { type("vaf hello", 100); settle(); jump(8); tap("TikTok"); text }
            },
            TapCase("M22 hai đoạn dài giống hệt nhau", LONG + "TikTok " + LONG) {
                LateApp(200, false, LONG + LONG.dropLast(5)).run { type("hello", 100); settle(); jump(LONG.length); tap("TikTok"); text }
            },
            TapCase("M23 ứng dụng không cho biết vị trí: dời xong bấm, không xoá chữ cũ", "helloTikTok  và hello") {
                Typist(FakeEditor(reportsRegion = false, tellsPosition = false)).exact("hello vaf hello").moveCursorTo(5).tapSuggestion("TikTok").text
            },
            *listOf(0, 3).map { wrong ->
                TapCase("M24 ứng dụng luôn trả vị trí sai ($wrong): gõ vẫn như cũ", "Xin chào các bạn ") {
                    Typist(FakeEditor(reportsRegion = false, wrongPosition = wrong)).type("xin chaof cacs banj ").text
                }
            }.toTypedArray(),
            // ---- U: KHÔNG biết vị trí ban đầu của từ đang gõ (app không trả lời lúc cần), con trỏ dời sang chữ giống hệt
            *unknown("U1 không trả lời lần đầu, sau đó trả lời", 1, "k"),
            *unknown("U5 không trả lời suốt từ đang gõ, dời xong mới trả lời", 5, "hello"),
            *unknown("UX không bao giờ trả lời", Int.MAX_VALUE, "hello"),
        )

        /** Ô có sẵn "[w] và ", gõ tiếp [w] ở cuối. [mute]: 1 = im lặng đúng lần hỏi đầu; 5 = im lặng suốt lúc gõ [w]; MAX = luôn im lặng. */
        private fun unknown(id: String, mute: Int, w: String): Array<TapCase> {
            fun app(before: String = "$w và ") = FakeEditor(reportsRegion = false).let { e ->
                var typing = true
                e.connection.commitText(before, 1); e.answersPosition = { answers(mute, it, typing) }; Typist(e).exact(w).also { typing = false }
            }
            fun late() = LateApp(200, false, "$w và ").also { a ->
                var typing = true
                a.editor().answersPosition = { answers(mute, it, typing) }; a.type(w, 100); a.settle(); typing = false; a.jump(w.length)
            }
            val cut = w.dropLast(1)
            val at = w.length
            return arrayOf(
                TapCase("$id | dời, gõ tiếp", "${w}b và $w") { app().moveCursorTo(at).exact("b").text },
                TapCase("$id | dời, Delete", "$cut và $w") { app().moveCursorTo(at).exact("<").text },
                TapCase("$id | dời, bấm gợi ý", "${w}TikTok  và $w") { app().moveCursorTo(at).tapSuggestion("TikTok").text },
                TapCase("$id | dời, gõ tiếp, bấm gợi ý", "${w}bTikTok  và $w") { app().moveCursorTo(at).exact("b").tapSuggestion("TikTok").text },
                TapCase("$id | dời, Delete, bấm gợi ý", "${cut}TikTok  và $w") { app().moveCursorTo(at).exact("<").tapSuggestion("TikTok").text },
                TapCase("$id | dời, gõ tiếp, Delete, bấm gợi ý", "${w}TikTok  và $w") { app().moveCursorTo(at).exact("b<").tapSuggestion("TikTok").text },
                TapCase("$id | hai đoạn dài giống nhau: dời, Delete, bấm gợi ý", "$PARA${cut}TikTok $PARA$w") {
                    app("$PARA$w$PARA").moveCursorTo(PARA.length + at).exact("<").tapSuggestion("TikTok").text
                },
                TapCase("$id | hai đoạn dài giống nhau: dời, gõ tiếp, bấm gợi ý", "$PARA${w}bTikTok $PARA$w") {
                    app("$PARA$w$PARA").moveCursorTo(PARA.length + at).exact("b").tapSuggestion("TikTok").text
                },
                // app im lặng HOÀN TOÀN (không báo, không trả lời): bàn phím không thể biết đã dời → thay chữ giống hệt ngay tại con trỏ
                TapCase("$id | dời, app CHƯA kịp báo, bấm gợi ý", if (mute == Int.MAX_VALUE) "TikTok  và $w" else "${w}TikTok  và $w") { late().run { tap("TikTok"); text } },
                TapCase("$id | dời, app CHƯA kịp báo, Delete, bấm gợi ý", if (mute == Int.MAX_VALUE) "TikTok  và $w" else "${cut}TikTok  và $w") { late().run { type("<", 50); tap("TikTok"); text } },
                TapCase("$id | dời, app CHƯA kịp báo, gõ tiếp, bấm gợi ý", if (mute == Int.MAX_VALUE) "TikTok  và $w" else "${w}bTikTok  và $w") { late().run { type("b", 50); tap("TikTok"); text } },
                // không có bằng chứng là đã dời → vẫn là từ đang gõ
                TapCase("$id | không dời, bấm gợi ý: thay đúng", "$w và TikTok ") { app().tapSuggestion("TikTok").text },
                if (mute == Int.MAX_VALUE) TapCase("$id | gõ nhiều từ vẫn như cũ", "$w và $w không biết ") { app().exact(" khoong bieets ").text }
                else TapCase("$id | từ kế tiếp có lại mốc: thay đúng", "$w và $w không ") { app().exact(" khoogn").tapSuggestion("không").text },
            )
        }

        private fun answers(mute: Int, n: Int, typing: Boolean) = when (mute) { 1 -> n >= 1; 5 -> !typing; else -> false }

        private val PARA = " xin chào các bạn thân mến".repeat(8) + " "
        private fun LateApp.editor() = LateApp::class.java.getDeclaredField("editor").apply { isAccessible = true }.get(this) as FakeEditor

        private val LONG = "xin chào các bạn thân mến ".repeat(8) + "hello"

        /** Dời con trỏ mà ứng dụng chưa kịp báo cho bàn phím. */
        private fun LateApp.jump(pos: Int) {
            (LateApp::class.java.getDeclaredField("editor").apply { isAccessible = true }.get(this) as FakeEditor).cursor = pos
        }

        private fun moves(id: String, region: Boolean): Array<TapCase> {
            fun app(existing: String = "") = Typist(FakeEditor(reportsRegion = region).also { if (existing.isNotEmpty()) it.connection.commitText(existing, 1) })
            fun two() = app().exact("hello vaf hello")
            return arrayOf(
                TapCase("${id}01 dời về từ giống ở phía trước, bấm", "helloTikTok  và hello") { two().moveCursorTo(5).tapSuggestion("TikTok").text },
                TapCase("${id}02 dời tới từ giống ở phía sau, bấm", "hello helloTikTok ") { app(" hello").moveCursorTo(0).exact("hello").moveCursorTo(11).tapSuggestion("TikTok").text },
                TapCase("${id}03 hai từ giống dính liền", "hellohelloTikTok ") { app("hello").moveCursorTo(0).exact("hello").moveCursorTo(10).tapSuggestion("TikTok").text },
                TapCase("${id}04 dời đi rồi về chỗ cũ, bấm", if (region) "hello và helloTikTok " else "hello và TikTok ") { two().moveCursorTo(5).moveCursorTo(14).tapSuggestion("TikTok").text },
                TapCase("${id}05 dời, gõ tiếp một chữ, bấm", if (region) "TikTok  và hello" else "hellobTikTok  và hello") { two().moveCursorTo(5).exact("b").tapSuggestion("TikTok").text },
                TapCase("${id}06 dời, Xoá một lần, bấm", "hellTikTok  và hello") { two().moveCursorTo(5).exact("<").tapSuggestion("TikTok").text },
                TapCase("${id}07 dời, bấm liên tiếp hai gợi ý", "helloTikTok không  và hello") { two().moveCursorTo(5).tapSuggestion("TikTok").tapSuggestion("không").text },
                TapCase("${id}08 dời, Space, bấm", "hello TikTok  và hello") { two().moveCursorTo(5).exact(" ").tapSuggestion("TikTok").text },
                TapCase("${id}09 dời sang chỗ khác chữ, bấm", "hello TikTok và hello") { two().moveCursorTo(6).tapSuggestion("TikTok").text },
                TapCase("${id}10 bấm gợi ý, dời con trỏ, bấm tiếp", "hello TikTok và không ") {
                    two().tapSuggestion("không").moveCursorTo(6).tapSuggestion("TikTok").text
                },
            )
        }
    }
}

class TapCase(val name: String, val expected: String, val run: () -> String) {
    override fun toString() = name
}
