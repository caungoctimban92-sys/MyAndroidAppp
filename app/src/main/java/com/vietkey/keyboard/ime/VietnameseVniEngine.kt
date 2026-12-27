package com.vietkey.keyboard.ime

/** Kiểu gõ VNI (tie6ng1 → tiếng). Dùng chung cách tách âm tiết và đặt dấu với [VietnameseTelexEngine]. */
object VietnameseVniEngine {
    fun process(word: String, key: Char): String = VietnameseTelexEngine.processVni(word, key)
}
