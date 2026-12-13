package com.vietkey.keyboard.ime

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent

/**
 * Dự phòng cho gõ bằng giọng nói: mở hộp thoại "Hãy nói…" của Google (chạy được trên hầu hết máy,
 * kể cả khi dịch vụ nhận giọng nói mặc định của máy không hỗ trợ tiếng Việt).
 * Chữ nhận được gửi về bàn phím; bàn phím chèn vào ô đang gõ khi ô đó nhận lại bàn phím.
 */
class VoiceInputActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val lang = intent.getStringExtra(EXTRA_LANG) ?: "vi-VN"
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
            putExtra(RecognizerIntent.EXTRA_PROMPT, if (lang.startsWith("vi")) "Hãy nói…" else "Speak now…")
        }
        val ok = runCatching { startActivityForResult(i, REQ) }.isSuccess
        if (!ok) {
            VietKeyIME.pendingVoiceError = true
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ && resultCode == RESULT_OK) {
            val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) VietKeyIME.pendingVoiceText = text
        }
        finish()
        overridePendingTransition(0, 0)
    }

    companion object {
        const val EXTRA_LANG = "lang"
        private const val REQ = 41
    }
}
