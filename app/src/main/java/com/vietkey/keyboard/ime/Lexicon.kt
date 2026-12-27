package com.vietkey.keyboard.ime

import java.io.BufferedReader
import java.io.Reader
import java.text.Normalizer
import kotlin.math.log10

/**
 * Từ vựng lớn cho sửa lỗi & gợi ý: ~5.000 âm tiết tiếng Việt có thật (kèm tần suất)
 * và ~12.000 từ tiếng Anh thông dụng. Nạp một lần từ assets ở luồng nền.
 *
 * Sửa lỗi theo âm tiết:
 *  - so sánh dạng không dấu bằng các phép sửa 1–2 bước (xoá / chèn / thay / đảo),
 *    thay bằng phím kề nhau trên bàn phím QWERTY được tính rẻ hơn;
 *  - ưu tiên ứng viên giữ đúng dấu thanh & dấu mũ/móc người dùng đã gõ;
 *  - cuối cùng xét độ phổ biến của từ.
 *
 * Lớp thuần Kotlin (không phụ thuộc Android) để chạy test bằng kotlinc.
 */
object Lexicon {

    @Volatile var loaded = false
        private set

    @Volatile private var counts: HashMap<String, Int> = HashMap()
    @Volatile private var byNorm: HashMap<String, Array<String>> = HashMap()
    @Volatile private var english: HashMap<String, Int> = HashMap()
    /** Mọi tiền tố (bỏ dấu) của âm tiết Việt & từ Anh → biết chuỗi đang gõ có thể thành từ thật không. */
    @Volatile private var prefixes: HashSet<String> = HashSet()

    private class Entry(val norm: String, val word: String, val count: Int)
    @Volatile private var sorted: Array<Entry> = emptyArray()

    /** Nạp dữ liệu: [vi] mỗi dòng "từ số_lần", [en] mỗi dòng một từ theo thứ tự phổ biến. */
    fun load(vi: Reader, en: Reader) {
        val c = HashMap<String, Int>(8192)
        BufferedReader(vi).useLines { lines ->
            for (line in lines) {
                val sp = line.indexOf(' ')
                if (sp <= 0) continue
                val w = Normalizer.normalize(line.substring(0, sp), Normalizer.Form.NFC)
                c[w] = (c[w] ?: 0) + (line.substring(sp + 1).trim().toIntOrNull() ?: 1)
            }
        }
        val groups = HashMap<String, MutableList<String>>(8192)
        for (w in c.keys) groups.getOrPut(Dictionary.removeDiacritics(w)) { ArrayList(2) }.add(w)
        val bn = HashMap<String, Array<String>>(groups.size * 2)
        for ((k, v) in groups) bn[k] = v.sortedByDescending { c[it] }.toTypedArray()
        val e = HashMap<String, Int>(16384)
        BufferedReader(en).useLines { lines -> for (l in lines) { val w = l.trim(); if (w.isNotEmpty() && w !in e) e[w] = e.size } }
        val s = c.entries.map { Entry(Dictionary.removeDiacritics(it.key), it.key, it.value) }
            .sortedBy { it.norm }.toTypedArray()
        val px = HashSet<String>(65536)
        fun addPrefixes(w: String) { for (i in 1..w.length) px.add(w.substring(0, i)) }
        for (k in bn.keys) addPrefixes(k)
        for (w in e.keys) addPrefixes(w.lowercase())
        counts = c; byNorm = bn; english = e; sorted = s; prefixes = px
        loaded = true
    }

    /** [word] (có dấu hoặc không) có thể là phần đầu của một từ thật? Chưa nạp xong → coi như có. */
    fun isPrefix(word: String): Boolean =
        !loaded || word.isEmpty() || prefixes.contains(Dictionary.removeDiacritics(word.lowercase()))

    fun isReal(word: String): Boolean = counts.containsKey(word.lowercase())
    fun count(word: String): Int = counts[word.lowercase()] ?: 0

    /** Thứ hạng trong danh sách tiếng Anh (0 = phổ biến nhất), -1 nếu không có. */
    fun englishRank(word: String): Int = english[word.lowercase()] ?: -1

    // ------------------------------------------------------------------ gợi ý theo tiền tố

    /** Các âm tiết bắt đầu bằng [prefix] (không phân biệt dấu), từ có dấu khớp & phổ biến lên trước. */
    /** Âm tiết đúng cấu tạo tiếng Việt; vần tắc (c, ch, p, t) phải mang dấu sắc hoặc nặng. */
    private fun wellFormed(w: String): Boolean {
        if (!VietnameseTelexEngine.isValidSyllable(w)) return false
        val base = Dictionary.removeDiacritics(w)
        val stop = base.endsWith("c") || base.endsWith("ch") || base.endsWith("p") || base.endsWith("t")
        return !stop || w.any { it in "áắấéếíóốớúứýạặậẹệịọộợụựỵ" }
    }

    /** Các từ bắt đầu đúng bằng [word] (kể cả dấu), dài hơn 1–2 chữ, phổ biến trước. */
    fun completions(word: String): List<String> {
        val w = word.lowercase()
        val key = Dictionary.removeDiacritics(w)
        var i = 0
        var hi = sorted.size
        while (i < hi) { val mid = (i + hi) ushr 1; if (sorted[mid].norm < key) i = mid + 1 else hi = mid }
        val out = ArrayList<Entry>()
        while (i < sorted.size && sorted[i].norm.startsWith(key)) {
            val e = sorted[i++]
            if (e.word.length in w.length + 1..w.length + 2 && e.word.startsWith(w)) out += e
        }
        return out.sortedByDescending { it.count }.map { it.word }
    }

    /** Mới gõ một chữ cái: từ hay nhắn tin nhất, vì tần suất trong dữ liệu thiên về văn viết. Chữ không có ở đây thì xếp theo tần suất. */
    private val FIRST_LETTER = mapOf(
        "t" to "tôi thì tối trời", "d" to "đi được đang đã", "đ" to "đi được đang đã",
    )

    fun suggest(prefix: String, limit: Int): List<String> {
        val key = Dictionary.removeDiacritics(prefix)
        val lowerPrefix = prefix.lowercase()
        FIRST_LETTER[lowerPrefix]?.let { return it.split(' ').take(limit) }
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid].norm < key) lo = mid + 1 else hi = mid
        }
        val cand = ArrayList<Entry>()
        var i = lo
        while (i < sorted.size && sorted[i].norm.startsWith(key) && cand.size < 400) {
            val w = sorted[i].word
            // không gợi ý chữ vô nghĩa / sai cấu tạo có lẫn trong dữ liệu ("ăc", vần c/ch/p/t thiếu sắc-nặng)
            if (w != lowerPrefix && sorted[i].count >= 3 && wellFormed(w)) cand += sorted[i]
            i++
        }
        val typed = marks(lowerPrefix)
        cand.sortByDescending { e ->
            val m = marks(e.word)
            var sc = log10(e.count.toDouble() + 1) * 10
            if (e.word.startsWith(lowerPrefix)) sc += 40
            if (typed.tone != 0 && m.tone == typed.tone) sc += 15
            sc
        }
        return cand.take(limit).map { it.word }
    }

    // ------------------------------------------------------------------ sửa lỗi

    /** Bản sửa tốt nhất cho âm tiết [word] (chữ thường, không có thật), hoặc null. */
    fun correct(word: String, bonus: ((String) -> Double)? = null): String? {
        val lower = word.lowercase()
        val norm = Dictionary.removeDiacritics(lower)
        if (norm.length < 2 || norm.any { it !in 'a'..'z' }) return null
        val typed = marks(lower)

        var best: String? = null
        var bestScore = Double.NEGATIVE_INFINITY
        fun consider(candNorm: String, cost: Double, minCount: Int) {
            val list = byNorm[candNorm] ?: return
            for (w in list) {
                if (w == lower) continue
                val n = counts[w] ?: continue
                if (n < minCount) continue
                val sc = -100 * cost + markScore(typed, marks(w)) + 9 * log10(n.toDouble()) + (bonus?.invoke(w) ?: 0.0)
                if (sc > bestScore) { bestScore = sc; best = w }
            }
        }

        // 0 bước: chỉ thiếu/sai dấu ("khong" → "không", "nguòi" → "người")
        if (norm.length >= 3 || typed.tone != 0 || typed.mods.isNotEmpty()) consider(norm, 0.0, 1)
        if (best != null && bestScore > -20) return best

        if (norm.length < 3) return best
        // 1 bước
        val e1 = edits(norm)
        for ((cand, cost) in e1) consider(cand, cost, 3)
        if (best != null && bestScore > -100 * 1.0 - 40) return best

        // 2 bước, chỉ cho từ đủ dài và chỉ nhận từ thông dụng
        if (norm.length >= 4) {
            for ((c1, k1) in e1) {
                if (k1 > 0.85) continue
                for ((c2, k2) in edits(c1)) if (k1 + k2 <= 1.5) consider(c2, k1 + k2, 150)
            }
        }
        return best?.takeIf { bestScore > -100 * 1.5 - 30 }
    }

    private class Marks(val tone: Int, val mods: String)

    private const val TONE_CHARS = "̣̀́̃̉"

    /** Tách dấu thanh (1..5) và các chữ có mũ/móc/trăng/gạch (â ê ô ơ ư ă đ). */
    private fun marks(w: String): Marks {
        val nfd = Normalizer.normalize(w, Normalizer.Form.NFD)
        var tone = 0
        val sb = StringBuilder()
        for (ch in nfd) {
            val t = TONE_CHARS.indexOf(ch)
            if (t >= 0) tone = t + 1 else sb.append(ch)
        }
        val base = Normalizer.normalize(sb, Normalizer.Form.NFC)
        val mods = StringBuilder()
        for (ch in base) if (ch in "âêôơưăđ") mods.append(ch)
        return Marks(tone, mods.toString())
    }

    private fun markScore(typed: Marks, cand: Marks): Double {
        var s = 0.0
        if (typed.tone != 0) s += if (cand.tone == typed.tone) 35.0 else -30.0
        else if (cand.tone != 0) s -= 4.0
        val rest = StringBuilder(cand.mods)
        for (m in typed.mods) {
            val i = rest.indexOf(m.toString())
            if (i >= 0) { s += 30; rest.deleteCharAt(i) } else s -= 35
        }
        s -= 4.0 * rest.length
        return s
    }

    // ------------------------------------------------------------------ phép sửa

    private val ROWS = arrayOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    /** Phím kề nhau theo toạ độ thật (hàng dưới lệch nửa phím / một phím rưỡi). */
    private val ADJ: Array<String> = Array(26) { i ->
        val offs = floatArrayOf(0f, 0.5f, 1.5f)
        fun pos(ch: Char): Pair<Int, Float> {
            val r = ROWS.indexOfFirst { ch in it }
            return r to ROWS[r].indexOf(ch) + offs[r]
        }
        val (r, x) = pos('a' + i)
        buildString {
            for (c in 'a'..'z') {
                if (c == 'a' + i) continue
                val (r2, x2) = pos(c)
                val dy = kotlin.math.abs(r2 - r)
                val dx = kotlin.math.abs(x2 - x)
                if ((dy == 0 && dx <= 1f) || (dy == 1 && dx <= 1f)) append(c)
            }
        }
    }

    /** Các phím nằm cạnh [c] trên bàn phím QWERTY. */
    fun neighbours(c: Char): String = if (c in 'a'..'z') ADJ[c - 'a'] else ""

    private fun adjacent(a: Char, b: Char): Boolean =
        a in 'a'..'z' && b in 'a'..'z' && ADJ[a - 'a'].indexOf(b) >= 0

    /** Mọi chuỗi cách [s] một phép sửa, kèm chi phí (rẻ hơn với lỗi gõ thường gặp). */
    private fun edits(s: String): Map<String, Double> {
        val out = HashMap<String, Double>(s.length * 60)
        fun put(k: String, v: Double) { val o = out[k]; if (o == null || v < o) out[k] = v }
        val n = s.length
        for (i in 0 until n) {
            // xoá (thừa chữ do bấm 2 lần → rẻ)
            val dup = (i > 0 && s[i - 1] == s[i]) || (i + 1 < n && s[i + 1] == s[i])
            val adjExtra = (i > 0 && adjacent(s[i - 1], s[i])) || (i + 1 < n && adjacent(s[i + 1], s[i]))
            put(s.removeRange(i, i + 1), if (dup) 0.6 else if (adjExtra) 0.8 else 1.0)
            // thay
            for (c in 'a'..'z') if (c != s[i]) {
                put(s.substring(0, i) + c + s.substring(i + 1), if (adjacent(s[i], c)) 0.7 else 1.0)
            }
            // đảo
            if (i + 1 < n && s[i] != s[i + 1]) put(s.substring(0, i) + s[i + 1] + s[i] + s.substring(i + 2), 0.75)
        }
        // chèn (thiếu chữ)
        for (i in 0..n) for (c in 'a'..'z') {
            val dup = (i > 0 && s[i - 1] == c) || (i < n && s[i] == c)
            put(s.substring(0, i) + c + s.substring(i), if (dup) 0.8 else 1.0)
        }
        out.remove(s)
        return out
    }
}
