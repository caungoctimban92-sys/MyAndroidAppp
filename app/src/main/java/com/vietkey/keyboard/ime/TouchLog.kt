package com.vietkey.keyboard.ime

/**
 * Nhật ký 30 lần chạm gần nhất (gõ "vktouch" + Space để dán vào ô nhập), để chẩn đoán trên máy thật:
 * phím lúc chạm xuống, phím cuối, ký tự ra, độ dịch X/Y lớn nhất (dp), thời gian giữ, nhấn giữ kích hoạt hay bị huỷ,
 * và các lần chạm bị bỏ qua vì màn cảm ứng báo nhiễu (nhấc–chạm lại tức thì, tách thành ngón thứ hai).
 * Bộ đệm vòng cố định, chỉ ghi số → không ảnh hưởng tốc độ gõ. Chỉ dùng trên luồng giao diện.
 */
object TouchLog {
    private const val SIZE = 30

    private class Rec {
        var downKey = ""; var how = ""; var finalKey = ""; var out = ""
        var maxDx = 0f; var maxDy = 0f; var heldMs = 0L; var lp = ""
    }

    private val ring = Array(SIZE) { Rec() }
    private var next = 0
    private var count = 0
    private var chatterIgnored = 0L
    private var splitIgnored = 0L

    /**
     * Ghi một lần chạm. [how]: "chính xác" hoặc "ranh giới→x" (chọn phím bên cạnh theo từ điển).
     * Ô mật khẩu ([TouchDiag.sensitive]): KHÔNG ghi gì (nhật ký chứa nhãn phím và ký tự ra).
     */
    fun add(downKey: String, how: String, finalKey: String, out: String, maxDxDp: Float, maxDyDp: Float, heldMs: Long, lp: String) {
        if (TouchDiag.sensitive) return
        val r = ring[next]
        r.downKey = downKey; r.how = how; r.finalKey = finalKey; r.out = out
        r.maxDx = maxDxDp; r.maxDy = maxDyDp; r.heldMs = heldMs; r.lp = lp
        next = (next + 1) % SIZE
        if (count < SIZE) count++
    }

    // Bộ đếm bỏ qua luôn tăng (chỉ là số); dòng chi tiết có nhãn phím → add() tự bỏ qua ở ô mật khẩu.
    fun chatter(keyLabel: String, gapMs: Long, distDp: Float) {
        chatterIgnored++
        add(keyLabel, "bỏ qua: nhấc–chạm lại sau ${gapMs}ms", "", "", distDp, 0f, 0, "")
    }

    fun split(keyLabel: String, sinceDownMs: Long, distDp: Float) {
        splitIgnored++
        add(keyLabel, "bỏ qua: ngón thứ hai sát bên sau ${sinceDownMs}ms", "", "", distDp, 0f, 0, "")
    }

    fun report(): String = buildString {
        append("[Vie-KeyBoard nhật ký chạm – $count lần gần nhất]\n")
        append("Bỏ qua do màn hình báo nhiễu: nhấc–chạm lại $chatterIgnored · ngón thứ hai sát bên $splitIgnored\n")
        append("phím xuống → phím cuối | ra | dịch X/Y dp | giữ ms | nhấn giữ | cách chọn\n")
        for (i in 0 until count) {
            val r = ring[(next - count + i + SIZE) % SIZE]
            if (r.how.startsWith("bỏ qua")) { append("${r.downKey} | ${r.how} (cách ${"%.0f".format(r.maxDx)}dp)\n"); continue }
            append("${r.downKey}→${r.finalKey} | ${r.out.ifEmpty { "-" }} | ${"%.0f".format(r.maxDx)}/${"%.0f".format(r.maxDy)} | ${r.heldMs} | ${r.lp.ifEmpty { "-" }} | ${r.how}\n")
        }
    }.trimEnd()

    fun reset() {
        count = 0; next = 0; chatterIgnored = 0; splitIgnored = 0
    }
}
