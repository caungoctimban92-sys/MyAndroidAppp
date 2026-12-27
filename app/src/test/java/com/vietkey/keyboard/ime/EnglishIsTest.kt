package com.vietkey.keyboard.ime

import android.text.InputType
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** "is" sau từ Anh phải giữ "is"; "í" trong câu Việt ("anh í") phải giữ nguyên. '<' = Xoá. */
@RunWith(Parameterized::class)
class EnglishIsTest(private val case: DeleteCase) {
    @Test fun dungMongDoi() = assertEquals(case.expected, case.run())

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<DeleteCase> = buildList {
            for (region in listOf(true, false)) {
                val mode = if (region) "composing" else "sửa trực tiếp"
                fun t(keep: Boolean = false, flags: Int = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) =
                    Typist(FakeEditor(reportsRegion = region, inputType = InputType.TYPE_CLASS_TEXT or flags), keepUserDict = keep)
                fun c(name: String, expected: String, run: () -> String) { add(DeleteCase("$name | $mode", expected, run)) }
                fun s(keys: String, expected: String) = c(keys, expected) { t().type(keys).text }
                // ---- tiếng Anh
                for (w in listOf("this", "that", "it", "he", "she", "what", "who", "where", "when", "why", "how", "which", "here",
                    "everything", "something", "everyone", "someone", "nothing", "name", "life", "today", "tomorrow", "one"))
                    s("$w is ", w.replaceFirstChar { it.uppercaseChar() } + " is ")
                s("this is the best ", "This is the best "); s("what is this ", "What is this "); s("it is, ", "It is, "); s("this is <", "This is")
                c("THIS IS", "THIS IS ") { t().exact("THIS IS ").text }
                c("máy đã học 'í' vẫn ra 'this is'", "This is ") { t(); repeat(9) { UserDict.learn("í", "anh") }; t(true).type("this is ").text }
                c("this is: không học 'í'", "0") { t().type("this is "); "${UserDict.count("í")}" }
                // ---- tiếng Việt: giữ "í"
                s("anh is ", "Anh í "); s("cais is ", "Cái í "); s("banj is ", "Bạn í "); s("chij is ddaau ", "Chị í đâu "); s("shop is ", "Shop í ")
                s("is owis ", "Í ới "); s("hoom is ", "Hôm í ")
                c("ô email: đúng phím", "this is") { t(flags = InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS).exact("this is").text }
            }
        }
    }
}
