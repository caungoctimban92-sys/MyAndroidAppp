package com.vietkey.keyboard.ime

/**
 * Bộ gõ Telex xử lý tăng dần trên "từ đang soạn" (composing word).
 *
 *  - Dấu thanh: s (sắc) f (huyền) r (hỏi) x (ngã) j (nặng), z (xóa dấu)
 *  - Dấu mũ/móc/trăng: aa→â ee→ê oo→ô aw→ă ow→ơ uw→ư uow→ươ w→ư dd→đ
 *  - Gõ lặp phím dấu để hoàn tác: "ass" → "as", "aaa" → "aa"
 *  - Tự đặt lại vị trí dấu thanh khi từ thay đổi (hóa + n → hoán)
 *
 * Lớp thuần Kotlin, không phụ thuộc Android → dễ viết unit test.
 */
object VietnameseTelexEngine {

    /** Kiểu đặt dấu: true = kiểu mới (oà, uý — mặc định), false = kiểu cũ (òa, úy). */
    @JvmStatic
    @Volatile var modernToneStyle: Boolean = true // đọc cả ở luồng gợi ý / tự sửa

    private val ACCENT_VARIANTS = mapOf(
        'a' to "áàảãạâă",
        'e' to "éèẻẽẹê",
        'o' to "óòỏõọôơ",
        'u' to "úùủũụư",
        'i' to "íìỉĩị",
        'y' to "ýỳỷỹỵ",
        'd' to "đ",
    )

    /**
     * Các biến thể dấu cho menu nhấn giữ phím (a, e, o, u, i, y, d).
     * Trả về danh sách rỗng nếu phím không có biến thể. Giữ hoa/thường theo [upper].
     */
    fun accentVariants(base: Char, upper: Boolean): List<String> {
        val v = ACCENT_VARIANTS[base.lowercaseChar()] ?: return emptyList()
        return v.map { (if (upper) it.uppercaseChar() else it).toString() }
    }

    private const val MARK_NONE = 0
    private const val MARK_BREVE = 1 // ă
    private const val MARK_HAT = 2   // â ê ô
    private const val MARK_HORN = 3  // ơ ư
    private const val MARK_STROKE = 4 // đ

    private val FAMILIES = arrayOf(
        "aáàảãạ", "ăắằẳẵặ", "âấầẩẫậ",
        "eéèẻẽẹ", "êếềểễệ",
        "iíìỉĩị",
        "oóòỏõọ", "ôốồổỗộ", "ơớờởỡợ",
        "uúùủũụ", "ưứừửữự",
        "yýỳỷỹỵ",
    )

    private data class VInfo(val base: Char, val mark: Int, val tone: Int)

    private val infoMap = HashMap<Char, VInfo>()
    private val composeMap = HashMap<Int, Char>()

    private fun keyOf(base: Char, mark: Int, tone: Int) = base.code * 100 + mark * 10 + tone

    init {
        for (fam in FAMILIES) {
            val head = fam[0]
            val (base, mark) = when (head) {
                'ă' -> 'a' to MARK_BREVE
                'â' -> 'a' to MARK_HAT
                'ê' -> 'e' to MARK_HAT
                'ô' -> 'o' to MARK_HAT
                'ơ' -> 'o' to MARK_HORN
                'ư' -> 'u' to MARK_HORN
                else -> head to MARK_NONE
            }
            fam.forEachIndexed { tone, c ->
                infoMap[c] = VInfo(base, mark, tone)
                composeMap[keyOf(base, mark, tone)] = c
            }
        }
    }

    private class Ch(
        var base: Char,
        var mark: Int,
        var tone: Int,
        val upper: Boolean,
        val vowel: Boolean,
    )

    private val TONE_KEYS = mapOf('s' to 1, 'f' to 2, 'r' to 3, 'x' to 4, 'j' to 5)
    private val MODERN_PAIRS = setOf("oa", "oe", "uy")
    private val VALID_FINALS = setOf("", "c", "ch", "m", "n", "ng", "nh", "p", "t")

    fun isVowel(c: Char): Boolean = infoMap.containsKey(c.lowercaseChar())

    /**
     * Xử lý một phím chữ cái [key] trên từ [word], trả về từ mới.
     */
    fun process(word: String, key: Char): String {
        val chars = parse(word)
        val k = key.lowercaseChar()
        val handled = when {
            TONE_KEYS.containsKey(k) -> applyTone(chars, TONE_KEYS.getValue(k), key)
            k == 'z' -> removeTone(chars)
            k == 'd' -> applyStroke(chars, key)
            k == 'a' || k == 'e' || k == 'o' -> applyHat(chars, k, key)
            k == 'w' -> applyHorn(chars, key)
            else -> false
        }
        if (!handled) chars.add(toCh(key))
        fixUoHorn(chars)
        // "ưo" cuối chữ (không phụ âm cuối) không có trong tiếng Việt; khi đã đặt dấu thanh thì đó là "uơ"
        // (gõ "thuwor" → "thuở", "huwof" → "huờ"). Chỉ xét lúc bấm phím dấu: đang gõ dở "ngưo" + i vẫn ra "ươi".
        if (TONE_KEYS.containsKey(k) && handled) fixTrailingHornUo(chars)
        normalizeTone(chars)
        return render(chars)
    }

    /**
     * Một phím VNI trên từ [word]: 1–5 dấu thanh (sắc huyền hỏi ngã nặng), 0 xoá dấu thanh, 6 mũ (â ê ô), 7 móc (ơ ư), 8 trăng (ă), 9 đ.
     * Số không áp dụng được ("covid" + 1) thì chỉ nối vào sau. Gõ lặp số thì bỏ dấu và trả lại chữ số ("a11" → "a1").
     */
    internal fun processVni(word: String, key: Char): String {
        val chars = parse(word)
        val handled = key in '0'..'9' && canTakeMarks(chars) && when (key) {
            in '1'..'5' -> applyTone(chars, key - '0', key)
            '0' -> removeTone(chars)
            '6' -> applyVniHat(chars, key)
            '7' -> applyVniHorn(chars, key)
            '8' -> structure(chars)?.let { s -> (s[0] until s[1]).lastOrNull { chars[it].base == 'a' } }
                ?.let { toggleHorn(chars, chars[it], key) } ?: false
            else -> applyStroke(chars, key)
        }
        if (!handled) chars.add(toCh(key))
        if (key in '0'..'9' && !handled) return render(chars)
        fixUoHorn(chars)
        if (key in '1'..'5') fixTrailingHornUo(chars)
        normalizeTone(chars)
        return render(chars)
    }

    /** Phụ âm đầu đúng tiếng Việt ("vlog1", "win11" thì không) → số mới được hiểu là dấu. */
    private fun canTakeMarks(chars: List<Ch>): Boolean {
        val first = chars.indexOfFirst { it.vowel }
        if (first < 0) return chars.size == 1 && chars[0].base == 'd'
        val lead = chars.subList(0, first).joinToString("") { it.base.toString() }
        val s = structure(chars) ?: return false
        return (lead == "q" || lead in INITIALS) && finalOf(chars, s[1]).let { it in VALID_FINALS || it == "k" }
    }

    private fun applyVniHat(chars: MutableList<Ch>, key: Char): Boolean {
        val s = structure(chars) ?: return false
        val idx = (s[0] until s[1]).lastOrNull { chars[it].base in "aeo" } ?: return false
        // "oa", "oe", "ao", "eo": chữ sau không mang mũ được
        if (idx > s[0] && chars[idx - 1].base in "aeo") return false
        return applyHat(chars, chars[idx].base, key)
    }

    private fun applyVniHorn(chars: MutableList<Ch>, key: Char): Boolean {
        val s = structure(chars) ?: return false
        if ((s[0] until s[1]).none { chars[it].base == 'o' || chars[it].base == 'u' }) return false
        val last = (s[0] until s[1]).last { chars[it].base in "aou" }
        // applyHorn đặt trăng cho "a" đứng cuối ("oa"); số 7 chỉ là móc
        val horn = if (chars[last].base == 'a' && !(last > s[0] && chars[last - 1].base == 'u' && s[1] == chars.size)) return false else applyHorn(chars, key)
        return horn
    }

    // ------------------------------------------------------------- parsing

    private fun toCh(c: Char): Ch {
        val lc = c.lowercaseChar()
        val upper = c.isUpperCase()
        val info = infoMap[lc]
        return when {
            info != null -> Ch(info.base, info.mark, info.tone, upper, true)
            lc == 'đ' -> Ch('d', MARK_STROKE, 0, upper, false)
            else -> Ch(lc, MARK_NONE, 0, upper, false)
        }
    }

    private fun parse(word: String): MutableList<Ch> = word.map { toCh(it) }.toMutableList()

    private fun render(chars: List<Ch>): String {
        val sb = StringBuilder(chars.size)
        for (ch in chars) {
            val c = when {
                ch.vowel -> composeMap[keyOf(ch.base, ch.mark, ch.tone)] ?: ch.base
                ch.base == 'd' && ch.mark == MARK_STROKE -> 'đ'
                else -> ch.base
            }
            sb.append(if (ch.upper) c.uppercaseChar() else c)
        }
        return sb.toString()
    }

    /**
     * Tách âm tiết: trả về [vStart, vEnd) của cụm nguyên âm, hoặc null nếu không hợp lệ
     * (không có nguyên âm, hoặc có nguyên âm sau phụ âm cuối).
     * Xử lý đặc biệt "qu" và "gi" là phụ âm đầu.
     */
    private fun structure(chars: List<Ch>): IntArray? {
        val n = chars.size
        var i = 0
        while (i < n && !chars[i].vowel) i++
        if (i >= n) return null
        // "qu" + nguyên âm
        if (i > 0 && chars[i - 1].base == 'q' && chars[i].base == 'u' && i + 1 < n && chars[i + 1].vowel) i++
        // "gi" + nguyên âm (gia, giữ...)
        else if (i == 1 && chars[0].base == 'g' && chars[1].base == 'i' && i + 1 < n && chars[i + 1].vowel) i++
        val vStart = i
        while (i < n && chars[i].vowel) i++
        val vEnd = i
        for (j in vEnd until n) if (chars[j].vowel) return null
        return intArrayOf(vStart, vEnd)
    }

    private fun finalOf(chars: List<Ch>, vEnd: Int): String =
        chars.subList(vEnd, chars.size).joinToString("") { it.base.toString() }

    // ------------------------------------------------------------- rules

    private fun applyTone(chars: MutableList<Ch>, tone: Int, key: Char): Boolean {
        val s = structure(chars) ?: return false
        val final = finalOf(chars, s[1])
        // địa danh Đắk Lắk, Krông Pắk: k cuối chỉ đi với ă
        val breveK = final == "k" && s[1] - s[0] == 1 && chars[s[0]].mark == MARK_BREVE
        if (final !in VALID_FINALS && !breveK) return false
        // "ươ" không có phụ âm cuối mà bị gõ dấu (thươr) → "uơ" (thuở): "ươ" luôn cần âm cuối
        if (s[1] == chars.size && s[1] - s[0] == 2 &&
            chars[s[0]].base == 'u' && chars[s[0]].mark == MARK_HORN &&
            chars[s[0] + 1].base == 'o' && chars[s[0] + 1].mark == MARK_HORN) chars[s[0]].mark = MARK_NONE
        val existing = (s[0] until s[1]).map { chars[it].tone }.firstOrNull { it != 0 } ?: 0
        for (i in s[0] until s[1]) chars[i].tone = 0
        if (existing == tone) {
            // Gõ lặp phím dấu → hoàn tác và in ký tự gốc
            chars.add(toCh(key))
            return true
        }
        chars[tonePosition(chars, s[0], s[1])].tone = tone
        return true
    }

    private fun removeTone(chars: MutableList<Ch>): Boolean {
        var removed = false
        for (ch in chars) if (ch.vowel && ch.tone != 0) { ch.tone = 0; removed = true }
        return removed
    }

    private fun applyStroke(chars: MutableList<Ch>, key: Char): Boolean {
        val first = chars.firstOrNull() ?: return false
        if (first.vowel || first.base != 'd') return false
        return if (first.mark == MARK_STROKE) {
            first.mark = MARK_NONE
            chars.add(toCh(key))
            true
        } else {
            first.mark = MARK_STROKE
            true
        }
    }

    private fun applyHat(chars: MutableList<Ch>, base: Char, key: Char): Boolean {
        val s = structure(chars) ?: return false
        val idx = (s[0] until s[1]).lastOrNull { chars[it].base == base } ?: return false
        val ch = chars[idx]
        // nguyên âm có mũ chỉ đứng trước một số nguyên âm: âu ây · êu · ôi. "oe" + o = "oeo"
        // (ngoẹo, khoèo), không phải "ôe"; "ao" + a, "eo" + e cũng vậy → gõ thêm chữ, không đặt mũ
        if (ch.mark != MARK_HAT && idx + 1 < s[1]) {
            val next = chars[idx + 1].base
            val ok = when (base) { 'a' -> next == 'u' || next == 'y'; 'e' -> next == 'u'; else -> next == 'i' }
            if (!ok) return false
        }
        if (ch.mark == MARK_HAT) {
            ch.mark = MARK_NONE
            chars.add(toCh(key))
        } else {
            ch.mark = MARK_HAT
        }
        return true
    }

    private fun applyHorn(chars: MutableList<Ch>, key: Char): Boolean {
        // "ư" đứng một mình + w → "w"
        if (chars.size == 1 && chars[0].vowel && chars[0].base == 'u' && chars[0].mark == MARK_HORN) {
            chars.clear()
            chars.add(toCh(key))
            return true
        }
        val s = structure(chars)
        if (s == null) {
            // Chưa có nguyên âm nào → w = ư
            if (chars.none { it.vowel }) {
                chars.add(Ch('u', MARK_HORN, 0, key.isUpperCase(), true))
                return true
            }
            return false
        }
        val vs = s[0]
        val ve = s[1]
        val hasFinal = ve < chars.size

        // ươ
        for (i in vs until ve - 1) {
            if (chars[i].base == 'u' && chars[i + 1].base == 'o') {
                val u = chars[i]
                val o = chars[i + 1]
                if (u.mark == MARK_HORN && o.mark == MARK_HORN) {
                    u.mark = MARK_NONE; o.mark = MARK_NONE
                    chars.add(toCh(key))
                } else {
                    // "uow" → "ươ" ngay (cả 2 chữ); riêng thuở/huở: gõ dấu thanh khi chưa có
                    // phụ âm cuối sẽ tự trả về "uơ" (xem applyTone)
                    u.mark = MARK_HORN; o.mark = MARK_HORN
                }
                return true
            }
        }
        // ưa (mưa, cửa) — "ua" là cuối cụm và không có phụ âm cuối
        if (!hasFinal && ve - vs >= 2 && chars[ve - 2].base == 'u' && chars[ve - 1].base == 'a') {
            return toggleHorn(chars, chars[ve - 2], key)
        }
        // ưu (hưu, cứu)
        if (ve - vs >= 2 && chars[vs].base == 'u' && chars[vs + 1].base == 'u') {
            return toggleHorn(chars, chars[vs], key)
        }
        val idx = (vs until ve).lastOrNull { chars[it].base in "aou" } ?: return false
        return toggleHorn(chars, chars[idx], key)
    }

    private fun toggleHorn(chars: MutableList<Ch>, ch: Ch, key: Char): Boolean {
        val target = if (ch.base == 'a') MARK_BREVE else MARK_HORN
        if (ch.mark == target) {
            ch.mark = MARK_NONE
            chars.add(toCh(key))
        } else {
            ch.mark = target
        }
        return true
    }

    // ------------------------------------------------------------- tone placement

    private fun tonePosition(chars: List<Ch>, vs: Int, ve: Int): Int {
        val marked = (vs until ve).filter { chars[it].mark != MARK_NONE }
        if (marked.isNotEmpty()) return marked.last()
        val len = ve - vs
        val hasFinal = ve < chars.size
        return when {
            len == 1 -> vs
            hasFinal -> ve - 1
            len >= 3 -> vs + 1
            else -> {
                val pair = "${chars[vs].base}${chars[vs + 1].base}"
                if (modernToneStyle && pair in MODERN_PAIRS) vs + 1 else vs
            }
        }
    }

    /** "uơ" có ký tự phía sau (người, đường, rượu) → "ươ". */
    private fun fixTrailingHornUo(chars: MutableList<Ch>) {
        val s = structure(chars) ?: return
        if (s[1] != chars.size || s[1] - s[0] < 2) return // phải là nguyên âm cuối chữ
        val u = chars[s[1] - 2]
        val o = chars[s[1] - 1]
        if (u.base == 'u' && u.mark == MARK_HORN && o.base == 'o' && o.mark == MARK_NONE) {
            u.mark = MARK_NONE
            o.mark = MARK_HORN
        }
    }

    private fun fixUoHorn(chars: MutableList<Ch>) {
        val s = structure(chars) ?: return
        for (i in s[0] until s[1] - 1) {
            val u = chars[i]
            val o = chars[i + 1]
            val hasAfter = i + 1 < chars.size - 1
            if (u.base != 'u' || o.base != 'o' || !hasAfter) continue
            // "uơ" + ký tự sau → "ươ"; "ưo" + ký tự sau → "ươ" (lỗi gõ thường gặp: ngừoi → người)
            if (u.mark == MARK_NONE && o.mark == MARK_HORN) u.mark = MARK_HORN
            else if (u.mark == MARK_HORN && o.mark == MARK_NONE) o.mark = MARK_HORN
        }
    }

    // ================================================================ kiểm tra chính tả âm tiết

    private val INITIALS = setOf(
        "", "b", "c", "ch", "d", "đ", "g", "gh", "gi", "h", "k", "kh", "l", "m", "n", "ng", "ngh",
        "nh", "p", "ph", "qu", "r", "s", "t", "th", "tr", "v", "x",
    )

    /** Cụm nguyên âm hợp lệ (không dấu thanh). */
    private val VOWEL_CLUSTERS = setOf(
        "a", "ă", "â", "e", "ê", "i", "o", "ô", "ơ", "u", "ư", "y",
        "ai", "ao", "au", "ay", "âu", "ây", "eo", "êu", "ia", "iê", "iu", "oa", "oă", "oe", "oi",
        "ôi", "ơi", "oo", "ua", "uâ", "uê", "ui", "uô", "uơ", "uy", "ưa", "ưi", "ươ", "ưu", "yê",
        "iêu", "yêu", "oai", "oao", "oay", "oeo", "uây", "uôi", "uya", "uyê", "uyu", "ươi", "ươu", "ya",
    )
    /** Cụm bắt buộc có phụ âm cuối (tiên, muốn, ăn, ân...). */
    private val NEED_FINAL = setOf("ă", "â", "iê", "yê", "uô", "ươ", "oo", "uâ", "oă", "uyê")
    /** Cụm không được có phụ âm cuối. */
    private val NO_FINAL = setOf(
        "ai", "ao", "au", "ay", "âu", "ây", "eo", "êu", "ia", "iu", "oi", "ôi", "ơi", "ua", "ui",
        "ưa", "ưi", "ưu", "iêu", "yêu", "oai", "oao", "oay", "oeo", "uây", "uôi", "uya", "uyu",
        "ươi", "ươu", "uơ", "ya",
    )

    private fun baseNoTone(ch: Ch): Char =
        composeMap[keyOf(ch.base, ch.mark, 0)] ?: ch.base

    /**
     * Từ [word] có phải một âm tiết tiếng Việt hợp lệ không
     * (phụ âm đầu, cụm nguyên âm, phụ âm cuối, dấu thanh với c/ch/p/t, quy tắc k/gh/ngh).
     */
    fun isValidSyllable(word: String): Boolean {
        if (word.isEmpty()) return false
        val chars = parse(word)
        if (chars.any { !it.vowel && it.base !in "bcdghklmnpqrstvx" }) return false
        val s = structure(chars) ?: return false
        val initial = chars.subList(0, s[0]).joinToString("") {
            if (it.base == 'd' && it.mark == MARK_STROKE) "đ" else baseNoTone(it).toString()
        }
        val cluster = chars.subList(s[0], s[1]).joinToString("") { baseNoTone(it).toString() }
        val final = finalOf(chars, s[1])
        if (initial !in INITIALS || cluster !in VOWEL_CLUSTERS || final !in VALID_FINALS) return false
        if (final.isNotEmpty() && cluster in NO_FINAL) return false
        if (final.isEmpty() && cluster in NEED_FINAL) return false
        val tone = chars.firstOrNull { it.vowel && it.tone != 0 }?.tone ?: 0
        if (final in STOP_FINALS && tone != 0 && tone != 1 && tone != 5) return false
        val first = cluster[0]
        val front = first == 'i' || first == 'e' || first == 'ê' || first == 'y'
        when (initial) {
            "k", "gh", "ngh" -> if (!front) return false
            "c", "ng" -> if (front) return false
            "g" -> if (first == 'e' || first == 'ê') return false
        }
        return true
    }

    private val STOP_FINALS = setOf("c", "ch", "p", "t")

    /** Chữ chắc chắn còn thiếu âm cuối: ă, â, iê, uô, ươ… không bao giờ đứng cuối ("lầ", "tiế"). */
    fun lacksFinal(word: String): Boolean {
        val chars = parse(word)
        val s = structure(chars) ?: return false
        if (s[1] != chars.size || !canTakeMarks(chars)) return false
        val cluster = chars.subList(s[0], s[1]).joinToString("") { baseNoTone(it).toString() }
        return cluster in NEED_FINAL && cluster != "oo"
    }

    /** Cụm nguyên âm của [word] có trong tiếng Việt không ("Toýot", "Yamáha" thì không). Chưa có nguyên âm → coi như có. */
    fun hasVietnameseVowels(word: String): Boolean {
        val chars = parse(word)
        if (chars.none { it.vowel }) return true
        val s = structure(chars) ?: return false
        return chars.subList(s[0], s[1]).joinToString("") { baseNoTone(it).toString() } in VOWEL_CLUSTERS
    }

    /** Đặt lại dấu thanh về đúng vị trí sau khi từ thay đổi. */
    private fun normalizeTone(chars: MutableList<Ch>) {
        val s = structure(chars) ?: return
        val tone = chars.firstOrNull { it.vowel && it.tone != 0 }?.tone ?: return
        for (ch in chars) if (ch.vowel) ch.tone = 0
        chars[tonePosition(chars, s[0], s[1])].tone = tone
    }
}
