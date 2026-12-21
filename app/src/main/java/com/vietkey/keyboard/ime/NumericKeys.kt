package com.vietkey.keyboard.ime

/**
 * Ô nhập số / điện thoại (OTP, mã PIN…): chữ số 0–9 được gửi bằng PHÍM THẬT (KEYCODE_0…9, qua
 * InputMethodService.sendKeyChar) thay cho commitText – giống bàn phím gốc Android. Một số ô OTP
 * (View tự vẽ, ô web lọc theo keydown) chỉ nhận sự kiện phím, bỏ qua commitText.
 * Ô chữ và mọi trường hợp khác: giữ nguyên commitText.
 *
 * Hằng số trùng với android.text.InputType (API ổn định từ API 3) – viết lại ở đây để kiểm thử
 * được ngoài Android.
 */
object NumericKeys {
    const val TYPE_MASK_CLASS = 0x0000000f
    const val TYPE_CLASS_NUMBER = 0x00000002
    const val TYPE_CLASS_PHONE = 0x00000003

    /** Ô thuộc lớp NUMBER hoặc PHONE (kể cả NUMBER_PASSWORD, vì đó là biến thể của lớp NUMBER). */
    fun isNumericField(inputType: Int): Boolean {
        val cls = inputType and TYPE_MASK_CLASS
        return cls == TYPE_CLASS_NUMBER || cls == TYPE_CLASS_PHONE
    }

    /** Gửi [text] bằng phím thật? Chỉ khi là MỘT chữ số ASCII 0–9 và ô là NUMBER / PHONE. */
    fun sendAsKey(inputType: Int, text: String): Boolean =
        text.length == 1 && text[0] in '0'..'9' && isNumericField(inputType)

    /** Gửi đúng MỘT lần: hoặc phím thật, hoặc commitText – không bao giờ cả hai. */
    inline fun deliver(inputType: Int, text: String, sendKey: (Char) -> Unit, commit: (String) -> Unit) {
        if (sendAsKey(inputType, text)) sendKey(text[0]) else commit(text)
    }
}
