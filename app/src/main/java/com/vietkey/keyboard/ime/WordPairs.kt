package com.vietkey.keyboard.ime

import java.io.BufferedReader
import java.io.Reader
import java.text.Normalizer

/**
 * Cặp chữ hay đi liền nhau (từ ghép 2 âm tiết + cụm hay gặp khi nhắn tin) để sửa lỗi theo ngữ cảnh:
 * "bạn kình" → "bạn mình", nhưng "kình địch" thì giữ nguyên.
 * Thuần Kotlin để test bằng kotlinc.
 */
object WordPairs {

    private val pairs = HashSet<String>(40_000)
    @Volatile var loaded = false
        private set

    fun load(input: Reader) {
        val tmp = HashSet<String>(40_000)
        BufferedReader(input).forEachLine { l -> val t = l.trim(); if (t.isNotEmpty()) tmp += t }
        synchronized(pairs) { pairs.addAll(tmp) }
        loaded = true
    }

    /** [a] [b] là cặp quen thuộc (chấp nhận cả kiểu bỏ dấu cũ/mới: hoà/hòa, thuý/thúy). */
    fun has(a: String?, b: String?): Boolean {
        if (!loaded || a.isNullOrEmpty() || b.isNullOrEmpty()) return false
        val x = a.lowercase()
        val y = b.lowercase()
        synchronized(pairs) {
            for (p in forms(x)) for (q in forms(y)) if ("$p $q" in pairs) return true
        }
        return false
    }

    private fun forms(w: String): List<String> = ToneStyle.alt(w)?.let { listOf(w, it) } ?: listOf(w)
}

/** Hai kiểu đặt dấu: mới "hoà, thuý, khoẻ" ↔ cũ "hòa, thúy, khỏe" (chỉ vần oa/oe/uy không có âm cuối). */
object ToneStyle {
    private const val TONES = "\u0301\u0300\u0309\u0303\u0323"

    fun alt(word: String): String? {
        val nfd = Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD)
        var tone: Char? = null
        val sb = StringBuilder()
        for (c in nfd) if (c in TONES) tone = c else sb.append(c)
        val t = tone ?: return null
        val base = sb.toString() // NFD, không dấu thanh (vẫn giữ mũ/móc dạng tổ hợp)
        val plain = Normalizer.normalize(base, Normalizer.Form.NFC)
        val m = Regex("(oa|oe|uy)$").find(plain) ?: return null
        if (plain.startsWith("qu") && m.value == "uy" && m.range.first == 1) return null // "quý" chỉ có 1 cách
        val i = m.range.first
        // vị trí dấu hiện tại (theo chữ NFC) → chuyển sang nguyên âm còn lại
        val nfc = Normalizer.normalize(word.lowercase(), Normalizer.Form.NFC)
        val onFirst = Normalizer.normalize(nfc[i].toString(), Normalizer.Form.NFD).any { it in TONES }
        val target = if (onFirst) i + 1 else i
        val out = StringBuilder()
        for ((k, ch) in plain.withIndex()) {
            out.append(ch)
            if (k == target) out.append(t)
        }
        return Normalizer.normalize(out, Normalizer.Form.NFC)
    }
}
