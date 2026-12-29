package com.vietkey.keyboard.ime

import android.text.InputType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** Khung chat gắn cờ "không gợi ý" nhưng xin viết hoa đầu câu (Gemini, video 30/12/2026): vẫn tự sửa, không học từ. */
class ChatFieldTest {
    @After fun end() = UserDict.clear()
    private val text = InputType.TYPE_CLASS_TEXT
    private val noSuggest = InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    private val chat = text or noSuggest or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES

    @Test fun khungChatVanTuSua() {
        for (region in listOf(true, false)) {
            val e = FakeEditor(reportsRegion = region, inputType = chat)
            assertEquals("Không tiếng ", Typist(e).type("khoogn tieesgn ").text)
            assertEquals("Tôi khogn", Typist(FakeEditor(reportsRegion = region, inputType = chat)).type("tooi khogn <").text)
        }
    }
    @Test fun thanhGoiYInDamBanSua() { assertEquals("\"tiếgn\"", "\"" + Typist(FakeEditor(inputType = chat)).type("tieesgn").bar().split(" | ")[0].lowercase() + "\""); assertEquals("*Tiếng", Typist(FakeEditor(inputType = chat)).type("tieesgn").bar().split(" | ")[1]) }
    @Test fun khungChatKhongHocTu() { Typist(FakeEditor(inputType = chat)).type("khoong tooi cungx "); assertEquals(0, UserDict.size) }

    /** Tên đăng nhập, mã, email, địa chỉ web: giữ nguyên như cũ, không tự sửa. */
    @Test fun oKhacGiuNguyen() {
        for (type in listOf(text or noSuggest, text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
            text or InputType.TYPE_TEXT_VARIATION_URI or noSuggest or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES))
            assertEquals("khogn ", Typist(FakeEditor(inputType = type)).exact("khogn ").text)
    }
}
