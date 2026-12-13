package com.vietkey.keyboard.ime

import kotlin.math.abs
import kotlin.math.min

/**
 * Sửa lỗi chính tả & khôi phục từ tiếng Anh khi chốt từ (bấm Space / dấu câu / Enter).
 *
 * Thứ tự quyết định cho từ vừa gõ [word] (đã qua Telex) và chuỗi phím gốc [raw]:
 *  1. raw nằm trong danh sách từ tiếng Anh thông dụng → trả lại raw ("tét" → "test").
 *  2. word là âm tiết tiếng Việt hợp lệ → giữ nguyên.
 *  3. Tìm từ trong từ điển gần nhất (sai ≤ 1 ký tự, kể cả đảo 2 ký tự) → sửa ("khôgn" → "không").
 *  4. Telex đã biến đổi mà kết quả không hợp lệ → trả lại raw (từ nước ngoài, tên riêng...).
 *
 * Lớp thuần Kotlin, không phụ thuộc Android.
 */
object SpellChecker {

    /** Lỗi chính tả thường gặp nhưng vẫn là âm tiết "hợp lệ" về cấu trúc. */
    private val COMMON_MISTAKES = mapOf(
        "nghành" to "ngành", "củng" to "cũng", "vẩn" to "vẫn", "lổi" to "lỗi",
        "chử" to "chữ", "giử" to "giữ", "nhửng" to "những", "sẻ" to "sẽ", "mổi" to "mỗi",
        "nổi lực" to "nỗ lực",
    ).filterKeys { !it.contains(' ') }

    /** Từ tiếng Anh hay gõ lẫn trong tin nhắn tiếng Việt. */
    private val ENGLISH = setOf(
        "ok", "okay", "test", "facebook", "zalo", "google", "youtube", "tiktok", "instagram", "email",
        "gmail", "wifi", "file", "link", "share", "like", "video", "game", "online", "offline", "team",
        "meeting", "deadline", "sorry", "thanks", "thank", "hello", "hi", "love", "baby", "nice", "good",
        "cool", "fan", "page", "post", "check", "update", "app", "web", "website", "shop", "sale",
        "free", "vip", "pro", "max", "mini", "plus", "phone", "iphone", "samsung", "laptop", "camera",
        "selfie", "story", "status", "comment", "inbox", "chat", "call", "live", "stream", "download",
        "upload", "password", "account", "login", "logout", "server", "code", "bug", "fix", "data",
        "photo", "music", "song", "movie", "coffee", "menu", "order", "ship", "shipper", "size",
        "style", "fashion", "team", "work", "job", "boss", "office", "manager", "project", "report",
        "please", "yes", "no", "wow", "lol", "omg", "bye", "happy", "birthday", "weekend", "party",
        "teacher", "student", "class", "school", "test", "show", "event", "ticket", "hotel", "tour",
        "grab", "taxi", "bus", "ok", "the", "and", "you", "are", "for", "with", "this", "that",
        "what", "when", "where", "why", "how", "best", "new", "hot", "top", "fast", "food", "drink",
    )

    /** Viết tắt khi nhắn tin, tiếng lóng: không bao giờ tự sửa. */
    private val KEEP = setOf(
        "ko", "k", "kh", "hk", "hok", "dc", "đc", "j", "z", "ns", "mk", "nc", "bn", "vs", "nt", "ck",
        "vk", "ny", "cx", "ae", "mn", "ms", "ib", "rep", "oke", "okie", "okela", "hihi", "haha",
        "hehe", "hix", "huhu", "kk", "kkk", "uk", "uh", "um", "ukm", "ừm", "ờm", "nha", "nhe", "nka",
        "thui", "hum", "ak", "ah", "oh", "ơi", "dzậy", "dzô", "zậy", "zui", "lun", "bít", "hôk",
    )

    /**
     * Trả về từ thay thế, hoặc null nếu giữ nguyên.
     * @param autoCorrect bật sửa lỗi chính tả
     * @param restoreEnglish bật khôi phục từ tiếng Anh
     */
    fun correct(word: String, raw: String, autoCorrect: Boolean, restoreEnglish: Boolean): String? {
        if (word.isEmpty() || !word.all { it.isLetter() }) return null
        val lower = word.lowercase()

        val rawLower = raw.lowercase()
        if (lower in KEEP || rawLower in KEEP || lower in ENGLISH) return null
        if (restoreEnglish && raw.isNotEmpty() && raw != word && rawLower in ENGLISH) return raw

        if (autoCorrect) COMMON_MISTAKES[lower]?.let { return matchCase(word, it) }

        if (VietnameseTelexEngine.isValidSyllable(word)) return null

        if (autoCorrect && word.length >= 3) {
            closestWord(word)?.let { return matchCase(word, it) }
        }

        if (restoreEnglish && raw.isNotEmpty() && raw != word) return raw
        return null
    }

    /** Gợi ý sửa (để hiện trên thanh gợi ý khi đang gõ), không tính khôi phục tiếng Anh. */
    fun suggestion(word: String): String? {
        if (word.length < 3 || !word.all { it.isLetter() }) return null
        if (word.lowercase() in KEEP || word.lowercase() in ENGLISH) return null
        COMMON_MISTAKES[word.lowercase()]?.let { return matchCase(word, it) }
        if (VietnameseTelexEngine.isValidSyllable(word)) return null
        return closestWord(word)?.let { matchCase(word, it) }
    }

    private fun matchCase(original: String, fixed: String): String = when {
        original.length > 1 && original.all { !it.isLetter() || it.isUpperCase() } -> fixed.uppercase()
        original.first().isUpperCase() -> fixed.replaceFirstChar { it.uppercaseChar() }
        else -> fixed
    }

    /**
     * Từ trong từ điển gần nhất với [word]: so sánh dạng không dấu (khoảng cách ≤ 1),
     * ưu tiên từ có dấu giống với những gì người dùng đã gõ, rồi tới từ phổ biến hơn.
     */
    private fun closestWord(word: String): String? {
        val lower = word.lowercase()
        val norm = Dictionary.removeDiacritics(lower)
        var best: String? = null
        var bestScore = Int.MIN_VALUE
        Dictionary.forEachEntry { entryNorm, entryWord, rank ->
            if (abs(entryNorm.length - norm.length) > 1) return@forEachEntry
            val d = osaDistance(norm, entryNorm, 1)
            if (d > 1) return@forEachEntry
            if (!VietnameseTelexEngine.isValidSyllable(entryWord)) return@forEachEntry
            // điểm: khớp không dấu tuyệt đối được ưu tiên; rồi số ký tự có dấu trùng; rồi độ phổ biến
            val score = (1 - d) * 10_000 + accentOverlap(lower, entryWord) * 100 - min(rank, 99)
            if (score > bestScore) { bestScore = score; best = entryWord }
        }
        return best?.takeIf { it != lower }
    }

    private fun accentOverlap(a: String, b: String): Int {
        var n = 0
        for (c in a) if (c !in 'a'..'z' && b.contains(c)) n++
        return n
    }

    /** Khoảng cách Damerau–Levenshtein (bản OSA), dừng sớm khi vượt [limit]. */
    internal fun osaDistance(a: String, b: String, limit: Int): Int {
        val n = a.length
        val m = b.length
        if (abs(n - m) > limit) return limit + 1
        val prev2 = IntArray(m + 1)
        var prev = IntArray(m + 1) { it }
        var cur = IntArray(m + 1)
        for (i in 1..n) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..m) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = min(v, prev2[j - 2] + 1)
                cur[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > limit) return limit + 1
            System.arraycopy(prev, 0, prev2, 0, m + 1)
            val t = prev; prev = cur; cur = t
        }
        return prev[m]
    }
}
