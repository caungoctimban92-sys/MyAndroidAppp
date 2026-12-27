package com.vietkey.keyboard.ime

import java.text.Normalizer
import org.junit.Assert.assertTrue
import org.junit.Test

/** VNI trên toàn bộ từ điển: mọi âm tiết Việt gõ ra đúng và Space không đổi; từ Anh gõ sao giữ vậy. */
class VniDictionaryTest {
    /** [order] 0: mũ rồi dấu ngay sau nguyên âm; 1: mũ ngay, dấu thanh cuối chữ; 2: tất cả số ở cuối chữ. */
    private fun keys(word: String, order: Int): String {
        val out = StringBuilder(); var tone = ""; var marks = ""
        for (c in word) {
            val nfd = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)
            var t = ""; var m = ""
            for (x in nfd.drop(1)) when (x) {
                '\u0301' -> t = "1"; '\u0300' -> t = "2"; '\u0309' -> t = "3"; '\u0303' -> t = "4"; '\u0323' -> t = "5"
                '\u0302' -> m = "6"; '\u031B' -> m = "7"; '\u0306' -> m = "8"
            }
            if (c == 'đ') { out.append('d'); m = "9" } else out.append(nfd[0])
            if (order == 2) { if (m !in marks) marks += m } else out.append(m)
            if (order == 0) out.append(t) else tone += t
        }
        return out.toString() + marks + tone
    }

    private fun report(name: String, bad: List<String>, max: Int) {
        java.io.File("build/dot_b").apply { mkdirs() }.resolve("$name.txt").writeText("${bad.size}\n${bad.joinToString("\n")}\n")
        assertTrue("$name: ${bad.size} sai, ví dụ ${bad.take(12)}", bad.size <= max)
    }

    private val syllables = TestAssets.run { ensureLoaded(); lines("vi_syllables.txt") }.map { Normalizer.normalize(it.substringBefore(' '), Normalizer.Form.NFC) }
        .filter { w -> w.all { it.isLetter() } && VietnameseTelexEngine.isValidSyllable(w) }.distinct()
        // dữ liệu có lẫn vài chữ mang hai dấu thanh ("tĩến")
        .filter { w -> Normalizer.normalize(w, Normalizer.Form.NFD).count { it in "\u0301\u0300\u0309\u0303\u0323" } <= 1 }

    /** Dữ liệu có lẫn chữ đặt dấu sai chỗ ("ngòai", "đựơc"): bộ gõ đặt lại cho đúng ("ngoài", "được") thì vẫn là gõ đúng. */
    private fun same(a: String, b: String) = Normalizer.normalize(a, Normalizer.Form.NFD).toList().sorted() == Normalizer.normalize(b, Normalizer.Form.NFD).toList().sorted()

    /** Lỗi chính tả thường gặp, Space sửa có chủ ý; gõ tắt mặc định. */
    private val fixedOnPurpose = setOf("vẩn", "sẻ", "củng", "kình", "lổi", "giử", "chử", "nhửng", "mổi")
    private val shortcuts = setOf("dc", "ng", "cf", "nch")

    @Test fun moiAmTietGoRaDung() = report("vni_go", (0..2).flatMap { o ->
        syllables.mapNotNull { w -> keys(w, o).let { k -> k.fold("") { a, c -> VietnameseVniEngine.process(a, c) }.let { r -> if (same(r, w)) null else "$k: $r, đúng là $w" } } }
    }, 0)

    @Test fun spaceKhongDoiChuVietCoThat() = report("vni_space", syllables.filter { it !in fixedOnPurpose }.mapNotNull { w ->
        val r = Typist(vni = true).type("la2 ").exact("${keys(w, 1)} ").text.removePrefix("Là ").trimEnd()
        if (same(r, w)) null else "$w: $r"
    }, 0)

    @Test fun tuAnhGiuNguyen() = report("vni_tieng_anh", TestAssets.lines("en_words.txt").map { it.trim() }.filter { w -> w.length >= 2 && w !in shortcuts && w.all { it in 'a'..'z' } }.mapNotNull { w ->
        val r = Typist(vni = true).type("la2 ").exact("$w ").text.removePrefix("Là ").trimEnd()
        if (r.equals(w, ignoreCase = true)) null else "$w: $r"
    }, 0)
}
