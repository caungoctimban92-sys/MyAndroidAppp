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

    /** Chế độ xem nhật ký chẩn đoán (mở từ thông báo) – không ghi thêm vào nhật ký, không mở hộp thoại nói. */
    private var viewer = false
    /** Mã phiên chẩn đoán của lần bấm micro đã mở hộp thoại này. */
    private var sid = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.getStringExtra(EXTRA_SHOW_TRACE)?.let { showTrace(it); return }
        sid = intent.getIntExtra(EXTRA_SID, 0)
        VietKeyIME.diag.markDialogStarted(sid)
        VietKeyIME.diag.step(sid, "HT onCreate (khôi phục=${savedInstanceState != null})")
        if (savedInstanceState != null) return
        val lang = intent.getStringExtra(EXTRA_LANG) ?: "vi-VN"
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
            putExtra(RecognizerIntent.EXTRA_PROMPT, if (lang.startsWith("vi")) "Hãy nói…" else "Speak now…")
        }
        val target = runCatching { i.resolveActivity(packageManager) }.getOrNull()
        VietKeyIME.diag.step(sid, "HT ứng dụng xử lý RECOGNIZE_SPEECH: ${target?.flattenToShortString() ?: "không có"}")
        val r = runCatching { startActivityForResult(i, REQ) }
        r.exceptionOrNull()?.let {
            VietKeyIME.diag.step(sid, "VoiceInputActivity: không có ứng dụng nhận giọng nói (${it.javaClass.simpleName})")
            // ghi vào dữ liệu RIÊNG của phiên này
            VietKeyIME.voicePending.addReason(sid, "máy không có hộp thoại nói (cần app Google)")
            VietKeyIME.voicePending.setError(sid)
            finish()
        } ?: VietKeyIME.diag.step(sid, "VoiceInputActivity: đã mở hộp thoại nói")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ && resultCode == RESULT_OK) {
            val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            // chỉ ghi có/không có chữ – KHÔNG ghi nội dung người dùng nói
            VietKeyIME.diag.step(sid, "VoiceInputActivity: kết quả OK, có chữ=${!text.isNullOrBlank()}")
            if (!text.isNullOrBlank()) VietKeyIME.voicePending.setText(sid, text)
        } else if (requestCode == REQ) {
            VietKeyIME.diag.step(sid, "VoiceInputActivity: kết thúc, resultCode=$resultCode (0 = huỷ)")
        }
        finish()
        overridePendingTransition(0, 0)
    }

    override fun onStart() { super.onStart(); if (!viewer) VietKeyIME.diag.step(sid, "HT onStart") }
    override fun onResume() { super.onResume(); if (!viewer) VietKeyIME.diag.step(sid, "HT onResume") }
    override fun onPause() { if (!viewer) VietKeyIME.diag.step(sid, "HT onPause"); super.onPause() }
    override fun onStop() { if (!viewer) VietKeyIME.diag.step(sid, "HT onStop"); super.onStop() }
    override fun onDestroy() {
        if (!viewer && isFinishing) {
            VietKeyIME.diag.step(sid, "HT onDestroy")
            // vòng đời hộp thoại đã xong → chờ bàn phím chèn chữ; chưa chèn được thì gửi nhật ký
            VietKeyIME.scheduleVoiceReport(this, sid)
        } else if (!viewer) VietKeyIME.diag.step(sid, "HT onDestroy (hệ thống tạo lại)")
        super.onDestroy()
    }

    /** Hộp thoại cuộn được, hiện toàn bộ nhật ký chẩn đoán; có nút sao chép để gửi đi. */
    private fun showTrace(trace: String) {
        viewer = true
        val dp = resources.displayMetrics.density
        val tv = android.widget.TextView(this).apply {
            text = trace
            textSize = 13f
            setTextIsSelectable(true)
            setPadding((20 * dp).toInt(), (12 * dp).toInt(), (20 * dp).toInt(), (12 * dp).toInt())
        }
        val scroll = android.widget.ScrollView(this).apply { addView(tv) }
        android.app.AlertDialog.Builder(this)
            .setTitle("Chẩn đoán giọng nói")
            .setView(scroll)
            .setPositiveButton("Sao chép") { _, _ ->
                runCatching {
                    getSystemService(android.content.ClipboardManager::class.java)
                        ?.setPrimaryClip(android.content.ClipData.newPlainText("Chẩn đoán giọng nói", trace))
                }
                finish()
            }
            .setNegativeButton("Đóng") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    companion object {
        const val EXTRA_LANG = "lang"
        /** Mở ở chế độ xem nhật ký (từ thông báo chẩn đoán). */
        const val EXTRA_SHOW_TRACE = "show_voice_trace"
        /** Mã phiên chẩn đoán (để callback của hộp thoại chỉ ghi vào đúng phiên đã mở nó). */
        const val EXTRA_SID = "voice_sid"
        private const val REQ = 41
    }
}
