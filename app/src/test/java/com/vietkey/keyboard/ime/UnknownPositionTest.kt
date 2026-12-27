package com.vietkey.keyboard.ime

import android.os.Build
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * H5: bàn phím KHÔNG biết vị trí ban đầu của từ đang gõ (cursorNow() = -1) → không được nhận vị trí hiện tại làm
 * vị trí ban đầu, không xoá chữ ở chỗ khác chỉ vì giống mặt chữ. Ứng dụng không báo vùng soạn; ô có sẵn "[từ] và ".
 * Mỗi ca chạy trên hai nhánh: Android 17 (getSurroundingText) và Android 11 (getExtractedText). Kỳ vọng ghi cứng.
 */
@RunWith(Parameterized::class)
class UnknownPositionTest(private val case: PositionCase) {
    @Test fun khongXoaNham() {
        Build.VERSION.SDK_INT = case.sdk
        assertEquals(case.expected, case.run())
    }

    @After fun traLaiPhienBan() { Build.VERSION.SDK_INT = 0 }

    companion object {
        /** Ô nhập + người gõ; [silent] quyết định app có im lặng ở lần hỏi vị trí thứ n không. */
        private class Field(before: String, silent: Field.(Int) -> Boolean) {
            /** Bật khi app "bắt đầu trả lời". */
            var awake = false
            val editor = FakeEditor(reportsRegion = false).also { it.connection.commitText(before, 1); it.answersPosition = { n -> !silent(n) } }
            private val typist = Typist(editor)
            private val ime = Typist::class.java.getDeclaredField("ime").apply { isAccessible = true }.get(typist) as VietKeyIME
            val text get() = editor.text
            fun type(keys: String) = apply { typist.exact(keys) }
            fun tap(word: String) = apply { typist.tapSuggestion(word) }
            fun move(pos: Int) = apply { typist.moveCursorTo(pos) }
            /** Dời con trỏ nhưng app chưa kịp báo cho bàn phím. */
            fun moveUnreported(pos: Int) = apply { editor.cursor = pos }
            fun wake() = apply { awake = true }
        }

        private fun first(before: String) = Field(before) { n -> n == 0 }
        private fun never(before: String) = Field(before) { true }
        private fun later(before: String) = Field(before) { !awake }

        private val PARA = "xin chào các bạn thân mến ".repeat(8)

        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<PositionCase> = buildList {
            for ((os, sdk) in listOf("Android 17" to 37, "Android 11" to 30)) {
                fun c(name: String, expected: String, run: () -> String) = add(PositionCase("$name | $os", expected, sdk, run))

                // ---- 1. Lần đầu -1, lần sau hợp lệ: dời sang từ giống rồi gõ tiếp
                c("1.1 dời, gõ tiếp một chữ", "hellob và hello") { first("hello và ").type("hello").move(5).type("b").text }
                c("1.2 dời, gõ tiếp nhiều chữ", "hellobcd và hello") { first("hello và ").type("hello").move(5).type("bcd").text }
                c("1.3 từ một chữ cái: dời, gõ tiếp", "kb và k") { first("k và ").type("k").move(1).type("b").text }
                c("1.4 dời, gõ tiếp phím dấu Telex", "học và hoc") { first("hoc và ").type("hoc").move(3).type("j").text }
                c("1.5 dời khi app chưa kịp báo, gõ tiếp", "hellob và hello") { first("hello và ").type("hello").moveUnreported(5).type("b").text }
                c("1.6 hai đoạn dài giống nhau: dời, gõ tiếp", PARA + "hellob " + PARA + "hello") {
                    first(PARA + "hello " + PARA).type("hello").move(PARA.length + 5).type("b").text
                }
                c("1.7 dời, gõ tiếp, rồi về cuối gõ tiếp: cả hai chỗ còn đủ chữ", "hellob và helloc") {
                    first("hello và ").type("hello").move(5).type("b").move(15).type("c").text
                }

                c("1.8 chưa biết mốc, chưa dời: bấm gợi ý thì thay", "hello và TikTok ") { first("hello và ").type("hello").tap("TikTok").text }

                // ---- 2. Luôn -1: gõ từ, dời sang từ giống, gõ tiếp / Delete / chọn gợi ý
                c("2.1 gõ tiếp", "hellob và hello") { never("hello và ").type("hello").move(5).type("b").text }
                c("2.2 Delete", "hell và hello") { never("hello và ").type("hello").move(5).type("<").text }
                c("2.3 Delete hai lần", "hel và hello") { never("hello và ").type("hello").move(5).type("<<").text }
                c("2.4 chọn gợi ý", "helloTikTok  và hello") { never("hello và ").type("hello").move(5).tap("TikTok").text }
                c("2.5 gõ tiếp, chọn gợi ý", "hellobTikTok  và hello") { never("hello và ").type("hello").move(5).type("b").tap("TikTok").text }
                c("2.6 Delete, chọn gợi ý", "hellTikTok  và hello") { never("hello và ").type("hello").move(5).type("<").tap("TikTok").text }
                c("2.7 gõ tiếp, Delete, chọn gợi ý", "helloTikTok  và hello") { never("hello và ").type("hello").move(5).type("b<").tap("TikTok").text }
                c("2.8 chọn hai gợi ý liên tiếp", "helloTikTok không  và hello") { never("hello và ").type("hello").move(5).tap("TikTok").tap("không").text }
                c("2.9 app chưa kịp báo: Delete, chọn gợi ý", "hellTikTok  và hello") { never("hello và ").type("hello").moveUnreported(5).type("<").tap("TikTok").text }
                c("2.10 app chưa kịp báo: gõ tiếp, chọn gợi ý", "hellobTikTok  và hello") { never("hello và ").type("hello").moveUnreported(5).type("b").tap("TikTok").text }

                // ---- 3. Đang -1 thì app bắt đầu trả lời. 3A: CHƯA dời (không có bằng chứng đã dời → thay). 3B: ĐÃ dời
                c("3A.1 chưa dời: chọn gợi ý", "hello và TikTok ") { later("hello và ").type("hello").wake().tap("TikTok").text }
                c("3A.2 chưa dời: gõ tiếp, chọn gợi ý", "hello và TikTok ") { later("hello và ").type("hello").wake().type("b").tap("TikTok").text }
                c("3A.3 chưa dời: Delete, chọn gợi ý", "hello và TikTok ") { later("hello và ").type("hello").wake().type("<").tap("TikTok").text }
                c("3A.4 chưa dời: gõ tiếp và Delete vẫn bình thường", "hello và hellob") { later("hello và ").type("hello").wake().type("bc<").text }
                c("3A.5 chưa dời: từ KẾ TIẾP có mốc mới, thay đúng", "hello và hello không ") { later("hello và ").type("hello").wake().type(" khoogn").tap("không").text }
                c("3B.1 đã dời: chọn gợi ý", "helloTikTok  và hello") { later("hello và ").type("hello").move(5).wake().tap("TikTok").text }
                c("3B.2 đã dời: gõ tiếp, chọn gợi ý", "hellobTikTok  và hello") { later("hello và ").type("hello").move(5).wake().type("b").tap("TikTok").text }
                c("3B.3 đã dời: Delete, chọn gợi ý", "hellTikTok  và hello") { later("hello và ").type("hello").move(5).wake().type("<").tap("TikTok").text }
                c("3B.4 trả lời trước, dời sau: Delete, chọn gợi ý", "hellTikTok  và hello") { later("hello và ").type("hello").wake().move(5).type("<").tap("TikTok").text }
                c("3B.5 app chưa kịp báo đã dời: Delete, chọn gợi ý", "hellTikTok  và hello") { later("hello và ").type("hello").wake().moveUnreported(5).type("<").tap("TikTok").text }
                c("3B.6 dời đi rồi về chỗ cũ: chọn gợi ý", "hello và helloTikTok ") { later("hello và ").type("hello").wake().move(5).move(14).tap("TikTok").text }
                c("3B.7 đã dời: từ KẾ TIẾP tại chỗ mới, thay đúng", "hello không  và hello") { later("hello và ").type("hello").move(5).wake().type(" khoogn").tap("không").text }
            }

            // ---- S. Bộ giả lập có đi đúng nhánh của từng phiên bản Android không
            fun asked(sdk: Int, setup: FakeEditor.() -> Unit): String {
                val e = FakeEditor(reportsRegion = false).apply(setup)
                val text = Typist(e).exact("khoogn").tapSuggestion("không").text
                return "'$text' getSurroundingText=${e.surroundingAsked > 0} getExtractedText=${e.extractedAsked > 0}"
            }
            add(PositionCase("S.1 Android 17 chỉ dùng getSurroundingText", "'không ' getSurroundingText=true getExtractedText=false", 37) { asked(37) {} })
            add(PositionCase("S.2 Android 11 chỉ dùng getExtractedText", "'không ' getSurroundingText=false getExtractedText=true", 30) { asked(30) {} })
            add(PositionCase("S.3 Android 17, app trả offset = -1: chuyển sang getExtractedText", "'không ' getSurroundingText=true getExtractedText=true", 37) {
                asked(37) { surroundingHasOffset = false }
            })
        }
    }
}

class PositionCase(val name: String, val expected: String, val sdk: Int, val run: () -> String) {
    override fun toString() = name
}
