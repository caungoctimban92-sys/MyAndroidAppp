package com.vietkey.keyboard.prefs

/**
 * Thay thế văn bản: lưu cặp "gõ tắt → cụm từ" thành một chuỗi (mỗi dòng "tắt<TAB>cụm từ",
 * ký tự \ , tab và xuống dòng được thoát). Lớp thuần Kotlin.
 */
object TextShortcuts {

    /** Mục mẫu nạp sẵn lần đầu (người dùng sửa / xoá thoải mái). */
    val DEFAULTS: Map<String, String> = linkedMapOf(
        "cf" to "cafe",
        "dc" to "được",
        "dtd" to "Đang trên đường!",
        "my3" to "mãi yêu <3",
        "nch" to "nói chuyện",
        "ng" to "người",
    )

    fun encode(map: Map<String, String>): String =
        map.entries.joinToString("\n") { (k, v) -> esc(k) + "\t" + esc(v) }

    fun decode(s: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        if (s.isEmpty()) return out
        for (line in s.split('\n')) {
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val k = unesc(line.substring(0, tab))
            val v = unesc(line.substring(tab + 1))
            if (k.isNotBlank() && v.isNotEmpty()) out[k] = v
        }
        return out
    }

    /** Gõ tắt hợp lệ: 1–20 ký tự, không có khoảng trắng. */
    fun validKey(k: String): Boolean = k.length in 1..20 && k.none { it.isWhitespace() }

    /** Cụm từ thay cho [word], giữ kiểu viết hoa chữ đầu ("Dc" → "Được"); null nếu không có. */
    fun expand(map: Map<String, String>, word: String): String? {
        if (word.isEmpty() || map.isEmpty()) return null
        map[word]?.let { return it }
        val v = map[word.lowercase()] ?: map.entries.firstOrNull { it.key.equals(word, ignoreCase = true) }?.value ?: return null
        return if (word.first().isUpperCase() && v.isNotEmpty()) v.replaceFirstChar { it.uppercaseChar() } else v
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")

    private fun unesc(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) { 't' -> sb.append('\t'); 'n' -> sb.append('\n'); else -> sb.append(s[i + 1]) }
                i += 2
            } else { sb.append(c); i++ }
        }
        return sb.toString()
    }
}
