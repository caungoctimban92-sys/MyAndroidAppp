package com.vietkey.keyboard.ime

/**
 * Nhận diện lệnh kiểm thử "vkstat" / "vkreset" (gõ đúng cả chữ rồi bấm Space). Lớp thuần Kotlin để kiểm thử tự động.
 *
 * Lệnh phải nhận được trong mọi cách gõ:
 *  - gõ Telex: chuỗi phím gốc là "vkreset" (Telex sẽ biến thành "vkrết" nếu không chặn → xem [keepLiteral]);
 *  - gõ tiếng Anh (EN): không có chữ đang soạn, lệnh nằm ngay trước con trỏ;
 *  - ứng dụng tự chốt chữ giữa chừng (Zalo, Messenger…): một phần lệnh đã nằm trong ô nhập.
 * Chỉ nhận khi lệnh là trọn một chữ: "abcvkstat" hay "vkstats" không phải lệnh.
 */
object StatsCommand {
    const val STAT = "vkstat"
    const val RESET = "vkreset"
    const val TOUCH = "vktouch"
    const val DIAG = "vkdiag"
    private val COMMANDS = arrayOf(STAT, RESET, TOUCH, DIAG)

    /**
     * Chuỗi phím đang gõ là phần đầu của một lệnh ("vk", "vkre"…) → hiện nguyên phím, không cho Telex ghép dấu.
     * Không chữ tiếng Việt nào bắt đầu bằng "vk", nên không ảnh hưởng gõ tiếng Việt.
     */
    fun keepLiteral(raw: CharSequence): Boolean {
        if (raw.length < 2) return false
        val r = raw.toString().lowercase()
        return r.startsWith("vk") && COMMANDS.any { it.startsWith(r) }
    }

    /**
     * Lệnh được gõ, hoặc null.
     * @param raw chuỗi phím gốc của chữ đang soạn (rỗng khi gõ EN)
     * @param composing chữ đang soạn đang hiện
     * @param committedTail các chữ cái đã nằm trong ô ngay trước chữ đang soạn (liền nhau, không cách)
     */
    fun match(raw: String, composing: String, committedTail: String): String? {
        val candidates = listOf(
            committedTail + composing,
            committedTail + raw,
        )
        for (c in candidates) {
            val w = c.lowercase()
            if (w in COMMANDS) return w
        }
        return null
    }

    /** Các chữ cái liền nhau ngay trước chữ đang soạn, lấy từ [before] = chữ ngay trước con trỏ (có thể gồm cả chữ đang soạn). */
    fun committedTail(before: String?, composing: String): String {
        if (before == null) return ""
        val head = if (composing.isNotEmpty() && before.endsWith(composing)) before.dropLast(composing.length) else before
        return head.takeLastWhile { it.isLetter() }
    }
}
