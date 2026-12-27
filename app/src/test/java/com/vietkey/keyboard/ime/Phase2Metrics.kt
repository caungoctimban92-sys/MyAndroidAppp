package com.vietkey.keyboard.ime

import java.text.Normalizer
import java.util.Random

/** Số đo diện rộng trên từ điển thật. Tất định: cùng mã nguồn + cùng dữ liệu → cùng con số. */
object Phase2Metrics {
    enum class Typo { NEIGHBOUR, SWAPPED, EXTRA, MISSING }
    class TypoResult(val total: Int, val fixed: Int, val wrong: Int)

    private const val VOWELS = "aăâeêioôơuưy"

    /** Chữ → phím Telex; [early]: dấu thanh ngay sau nguyên âm cuối, ngược lại đặt cuối chữ. */
    fun keysOf(word: String, early: Boolean): String {
        var tone = ""
        val plain = StringBuilder()
        for (c in Normalizer.normalize(word, Normalizer.Form.NFD)) when (c) {
            '\u0301' -> tone = "s"; '\u0300' -> tone = "f"; '\u0309' -> tone = "r"; '\u0303' -> tone = "x"; '\u0323' -> tone = "j"
            else -> plain.append(c)
        }
        val out = StringBuilder()
        var afterVowel = -1
        for (c in Normalizer.normalize(plain, Normalizer.Form.NFC)) {
            out.append(when (c) {
                'đ' -> "dd"; 'ă' -> "aw"; 'â' -> "aa"; 'ê' -> "ee"; 'ô' -> "oo"; 'ơ' -> "ow"; 'ư' -> "uw"; else -> c.toString()
            })
            if (c in VOWELS) afterVowel = out.length
        }
        return if (early && afterVowel > 0) out.substring(0, afterVowel) + tone + out.substring(afterVowel) else out.toString() + tone
    }

    private fun telex(keys: String) = keys.fold("") { w, c -> VietnameseTelexEngine.process(w, c) }
    private fun onSpace(keys: String, prev: String?): String { val w = telex(keys); return SpellChecker.correct(w, keys, true, true, prev) ?: w }
    private fun same(a: String, b: String) = a == b || ToneStyle.alt(a) == b

    private val syllables by lazy {
        TestAssets.ensureLoaded()
        TestAssets.lines("vi_syllables.txt").map { Normalizer.normalize(it.substringBefore(' '), Normalizer.Form.NFC) }
            .filter { VietnameseTelexEngine.isValidSyllable(it) }
    }

    /** Âm tiết đúng cấu tạo nhưng không có trong từ điển: mọi phụ âm đầu × mọi vần (kèm dấu) có trong từ điển. */
    private val unlisted by lazy {
        val split = syllables.map { w -> w.indexOfFirst { Dictionary.removeDiacritics(it.toString())[0] in "aeiouy" }.let { w.take(it) to w.drop(it) } }
        val onsets = split.map { it.first }.toSortedSet()
        split.map { it.second }.toSortedSet().flatMap { rime -> onsets.map { it + rime } }
            .filter { VietnameseTelexEngine.isValidSyllable(it) && !Lexicon.isReal(it) && !Lexicon.isReal(ToneStyle.alt(it) ?: it) }.distinct()
    }

    fun typo(kind: Typo): TypoResult {
        val rnd = Random(2026)
        var total = 0; var fixed = 0; var wrong = 0
        for (w in syllables.filter { it.length >= 2 }.take(600)) repeat(4) {
            val k = keysOf(w, early = false)
            val i = rnd.nextInt(k.length)
            val near = Lexicon.neighbours(k[i]).let { it[rnd.nextInt(it.length)] }
            if (k.length < 3) return@repeat
            val typed = when (kind) {
                Typo.NEIGHBOUR -> k.substring(0, i) + near + k.substring(i + 1)
                Typo.SWAPPED -> if (i + 1 < k.length) k.substring(0, i) + k[i + 1] + k[i] + k.substring(i + 2) else return@repeat
                Typo.EXTRA -> k.substring(0, i + 1) + near + k.substring(i + 1)
                Typo.MISSING -> k.removeRange(i, i + 1)
            }
            val shown = telex(typed)
            if (Lexicon.isReal(shown)) return@repeat // ra chữ có thật → không thể biết là gõ nhầm
            total++
            val r = onSpace(typed, null)
            if (same(r, w)) fixed++ else if (r != shown) wrong++
        }
        return TypoResult(total, fixed, wrong)
    }

    fun all(): Map<String, Int> {
        VietnameseTelexEngine.modernToneStyle = true
        val out = LinkedHashMap<String, Int>()
        out["am_tiet.tong"] = syllables.size
        for (early in listOf(false, true)) {
            val t = if (early) "dau_som" else "dau_muon"
            out["telex.$t.go_khong_ra_dung"] = syllables.count { !same(telex(keysOf(it, early)), it) }
            out["space.$t.chu_viet_co_that_bi_doi"] = syllables.count { w -> keysOf(w, early).let { k -> same(telex(k), w) && !same(onSpace(k, null), w) } }
        }
        val pairs = TestAssets.lines("vi_pairs.txt").map { it.trim().split(' ') }
            .filter { p -> p.size == 2 && p.all { VietnameseTelexEngine.isValidSyllable(it) && Lexicon.isReal(it) } }
        out["cap_tu.tong"] = pairs.size
        for (early in listOf(false, true)) out["cap_tu.${if (early) "dau_som" else "dau_muon"}.chu_sau_bi_doi"] =
            pairs.count { (a, b) -> keysOf(b, early).let { k -> same(telex(k), b) && !same(onSpace(k, a), b) } }
        val english = TestAssets.lines("en_words.txt").filter { w -> w.length >= 2 && w.all { it in 'a'..'z' } }
        val changed = english.filter { onSpace(it, "cái") != it }
        fun doubled(w: String) = w.zipWithNext().any { (a, b) -> a == b && a in "sfrxjz" }
        out["tieng_anh.tong"] = english.size
        out["tieng_anh.bi_doi"] = changed.size
        out["tieng_anh.co_phim_dau_dup.tong"] = english.count(::doubled)
        out["tieng_anh.co_phim_dau_dup.bi_doi"] = changed.count(::doubled)
        // Viết hoa chữ đầu, GIỮA câu. C1 nằm ở âm tiết đúng cấu tạo nhưng KHÔNG có trong từ điển (Huế, Quỳnh, Nhơn),
        // nên phải đo riêng nhóm đó; từ tiếng Anh / thương hiệu thì phải giữ nguyên.
        fun cap(w: String) = w.replaceFirstChar { it.uppercaseChar() }
        out["viet_hoa_giua_cau.ngoai_tu_dien.tong"] = unlisted.size
        for ((name, words) in listOf("trong_tu_dien" to syllables, "ngoai_tu_dien" to unlisted)) for (early in listOf(false, true))
            out["viet_hoa_giua_cau.$name.${if (early) "dau_som" else "dau_muon"}.sai"] = words.count { w ->
                cap(keysOf(w, early)).let { k -> same(telex(k), cap(w)) && !same(onSpace(k, "cái"), cap(w)) }
            }
        out["viet_hoa_giua_cau.tieng_anh_bi_doi"] = english.count { onSpace(cap(it), "cái") != cap(it) }
        for (k in Typo.entries) typo(k).let { r ->
            val n = "go_nham.${k.name.lowercase()}"
            out["$n.tong"] = r.total; out["$n.sua_dung"] = r.fixed; out["$n.sua_sai"] = r.wrong
        }
        return out
    }
}
