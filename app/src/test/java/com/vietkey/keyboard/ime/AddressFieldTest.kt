package com.vietkey.keyboard.ime

import android.inputmethodservice.InputMethodService
import android.text.InputType
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Đợt 2: ô email / địa chỉ web chỉ gõ đúng phím bấm. Ô thường, ô chữ của trang web, ô không gợi ý không đổi. '<' = Xoá. */
@RunWith(Parameterized::class)
class AddressFieldTest(private val case: DeleteCase) {
    @Test fun dungMongDoi() = assertEquals(case.expected, case.run())

    companion object {
        private fun ime(t: Typist): VietKeyIME =
            Typist::class.java.getDeclaredField("ime").apply { isAccessible = true }.get(t) as VietKeyIME
        private fun composing(t: Typist) =
            VietKeyIME::class.java.getDeclaredField("composing").apply { isAccessible = true }.get(ime(t)).toString()
        private fun suggestionsOff(t: Typist) =
            VietKeyIME::class.java.getDeclaredMethod("suggestionsOff").apply { isAccessible = true }.invoke(ime(t)) as Boolean

        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<DeleteCase> = buildList {
            val address = listOf(
                "email" to InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                "email trên trang web" to InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                "địa chỉ web" to InputType.TYPE_TEXT_VARIATION_URI,
                "địa chỉ web + không gợi ý" to (InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS),
            )
            for (region in listOf(true, false)) {
                val mode = if (region) "composing" else "sửa trực tiếp"
                fun f(type: Int) = Typist(FakeEditor(reportsRegion = region, inputType = InputType.TYPE_CLASS_TEXT or type))
                fun c(name: String, expected: String, run: () -> String) { add(DeleteCase("$name | $mode", expected, run)) }
                for ((n, type) in address) {
                    for (k in listOf("test", "traf suwax ", "user.box@visa.com", "nguyeenx", "aa ee oo dd aw ow uw "))
                        c("$n: giữ đúng phím '$k'", k) { f(type).exact(k).text }
                    c("$n: gõ tắt không bung", "dc cf ") { f(type).exact("dc cf ").text }
                    c("$n: Xoá từng chữ", "te") { f(type).exact("test<<").text }
                    c("$n: Xoá rồi gõ tiếp", "a@visa.com") { f(type).exact("a@visaa<.com").text }
                    c("$n: chữ có sẵn trong ô không bị kéo vào ghép dấu", "minhs") {
                        val t = f(type); t.editor.connection.commitText("minh", 1); t.exact("s").text
                    }
                    c("$n: không có chữ đang soạn, không gợi ý, không học", "[] true 0") {
                        val t = f(type).exact("thichs"); "[${composing(t)}] ${suggestionsOff(t)} ${UserDict.size}"
                    }
                }
                // các ô KHÔNG được đổi
                for ((n, type) in listOf("ô thường" to 0, "ô chữ của trang web" to InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT)) {
                    c("$n: Telex, tự sửa, gõ tắt vẫn chạy", "tôi không được ") { f(type).exact("tooi khoogn dc ").text }
                    c("$n: còn gợi ý", "false") { suggestionsOff(f(type).exact("tooi")).toString() }
                }
                c("ô không gợi ý: vẫn như đợt 1", "tôi khôgn ") { f(InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS).exact("tooi khoogn ").text }
                c("rời ô email sang ô thường: Telex chạy lại", "trà ") {
                    // cùng một bàn phím, chuyển sang ô khác như trên máy
                    val t = f(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS).exact("test@a.vn")
                    val next = FakeEditor(reportsRegion = region, inputType = InputType.TYPE_CLASS_TEXT)
                    val service: InputMethodService = ime(t)
                    service.testConnection = next.connection; service.testEditorInfo = next.info
                    ime(t).onStartInput(next.info, false); ime(t).onStartInputView(next.info, false)
                    for (k in "traf") ime(t).onKey(Key.char(k.toString()))
                    ime(t).onKey(Key(KeyCodes.SPACE, "", KeyType.SPACE)); next.text
                }
            }
        }
    }
}
