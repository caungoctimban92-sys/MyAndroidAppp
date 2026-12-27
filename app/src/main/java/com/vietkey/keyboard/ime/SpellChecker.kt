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
        // k nằm sát m (chéo phía trên) → "mình" hay thành "kình"; muốn giữ "kình" thì bấm xoá 1 lần để hoàn tác
        "kình" to "mình",
    ).filterKeys { !it.contains(' ') }

    /** Từ tiếng Anh hay gõ lẫn trong tin nhắn tiếng Việt. */
    private val ENGLISH = setOf(
        "reset", "restart", "setting", "settings", "setup", "save", "delete", "remove", "install", "build",
        "router", "modem", "admin", "user", "username", "pass", "pin", "sim", "otp", "bank", "card", "tester",
        "ok", "okay", "test", "facebook", "zalo", "google", "youtube", "tiktok", "instagram", "email",
        "gmail", "wifi", "file", "link", "share", "like", "video", "game", "online", "offline", "team",
        "meeting", "deadline", "sorry", "thanks", "thank", "hello", "hi", "love", "baby", "nice", "good",
        "cool", "fan", "page", "post", "check", "update", "app", "web", "website", "shop", "sale",
        "free", "vip", "pro", "mini", "plus", "phone", "iphone", "samsung", "laptop", "camera",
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
        // thán từ 1 âm: không bao giờ đổi thành từ Anh
        "ồ", "ớ", "ờ", "ừ", "ơ", "ô", "ạ", "à", "á", "ằ", "ủa", "ừa", "ơi", "mã",
        "ko", "k", "kh", "hk", "hok", "dc", "đc", "j", "z", "ns", "mk", "nc", "bn", "vs", "nt", "ck",
        "vk", "ny", "cx", "ae", "mn", "ms", "ib", "rep", "oke", "okie", "okela", "hihi", "haha",
        "hehe", "hix", "huhu", "kk", "kkk", "uk", "uh", "um", "ukm", "ừm", "ờm", "nha", "nhe", "nka",
        "thui", "hum", "ak", "ah", "oh", "ơi", "dzậy", "dzô", "zậy", "zui", "lun", "bít", "hôk",
        "bik", "nma", "khum", "hong", "hông", "hem", "iu", "ik", "ikk", "nhaa", "nhoa", "oki", "okii",
        "kaka", "keke", "hjhj", "hjx", "huhu", "hic", "zô", "dô", "lém", "nhiu", "bùn", "khom", "hok",
        "ạ", "ig", "fb", "yt", "tt", "ins", "momo", "shopee", "lazada", "tiki", "vnpay", "vietcombank", "techcombank", "mbbank",
    )

    /**
     * Trả về từ thay thế, hoặc null nếu giữ nguyên.
     * @param autoCorrect bật sửa lỗi chính tả
     * @param restoreEnglish bật khôi phục từ tiếng Anh
     */
    /** Kết quả sửa gần nhất (tính sẵn ở luồng nền lúc đang gõ → bấm Space lấy ngay, không khựng). */
    private val correctMemo = object : LinkedHashMap<String, Any>(96, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Any>?) = size > 64
    }

    /** (đo đạc) Kết quả [correct] với đúng các tham số này đã có sẵn trong bộ nhớ chưa – không tính gì thêm. */
    fun isPrecomputed(word: String, raw: String, autoCorrect: Boolean, restoreEnglish: Boolean, prev: String? = null): Boolean {
        val key = "$word\u0000$raw\u0000$prev\u0000$autoCorrect$restoreEnglish${Lexicon.loaded}${VietnameseTelexEngine.modernToneStyle}"
        return synchronized(correctMemo) { correctMemo.containsKey(key) }
    }

    fun correct(word: String, raw: String, autoCorrect: Boolean, restoreEnglish: Boolean, prev: String? = null): String? {
        if (word.isEmpty() || !word.all { it.isLetter() }) return null
        val key = "$word\u0000$raw\u0000$prev\u0000$autoCorrect$restoreEnglish${Lexicon.loaded}${VietnameseTelexEngine.modernToneStyle}"
        synchronized(correctMemo) { correctMemo[key]?.let { return it as? String } }
        val res = correctFull(word, raw, autoCorrect, restoreEnglish, prev)
        synchronized(correctMemo) { correctMemo[key] = res ?: NONE }
        return res
    }

    private fun correctFull(word: String, raw: String, autoCorrect: Boolean, restoreEnglish: Boolean, prev: String?): String? {
        val res = correctInner(word, raw, autoCorrect, restoreEnglish, prev)
        if (!Lexicon.loaded) return res
        val lower = word.lowercase()
        val rawLower = raw.lowercase()
        // Phím gốc chỉ đáng tin khi toàn chữ cái không dấu. App chốt chữ giữa chừng / bấm Xoá giữa chữ → bàn phím
        // lấy CHỮ ĐANG HIỆN làm phím gốc ("Ôpp" + o) → không được "trả lại" chuỗi đó (ra "Ôppo").
        val rawReliable = raw.isNotEmpty() && raw.all { it in 'a'..'z' || it in 'A'..'Z' }
        // gõ lặp phím dấu ở cuối (Maxx → Max) là cố ý bỏ dấu → giữ như cũ
        val dupToneEnd = rawLower.length >= 2 && rawLower.last() == rawLower[rawLower.length - 2] && rawLower.last() in "sfrxj"
        // tên riêng có phím dấu gõ lặp ở giữa (Messi, Jessica: "ss" bị hiểu là bỏ dấu)
        val dupToneMid = (0 until rawLower.length - 2).any { rawLower[it] == rawLower[it + 1] && rawLower[it] in "sfrxj" }
        // Tên có chữ hoa ở giữa (iOS, eBay, GoPro, TikTok, iPhone), không phải viết hoa toàn bộ, không phải chữ Việt
        // có thật → giữ đúng các phím đã gõ, kể cả khi chữ đầu viết thường.
        if (isMixedCaseName(raw) && !Lexicon.isReal(lower)) return if (raw != word) raw else null
        if (!word[0].isUpperCase()) return res
        // Chỉ "trả lại phím đã gõ" khi Telex đã tự ghép dấu lên chữ (Oppo → "Ôpp") hoặc nuốt phím dấu gõ lặp ở giữa
        // (Messi → "Mesi"). Chữ đang hiện không dấu mà phím gốc dài hơn (Oppoo → "Oppo": "o" thứ hai là phím
        // BỎ MŨ) thì chữ đang hiện chính là chữ người dùng muốn → không chèn lại phím bỏ mũ.
        val shownHasMarks = Dictionary.removeDiacritics(lower) != lower
        val restore = if (rawReliable && raw != word && !dupToneEnd && (shownHasMarks || dupToneMid)) raw else null
        if (Lexicon.isReal(lower)) return res
        // viết tắt không nguyên âm (SĐT, ĐH, TP) → giữ đúng chữ đã ghép
        if (Dictionary.removeDiacritics(lower).none { it in "aeiouy" }) return res
        if (res == null && dupToneMid && restore != null && !Lexicon.isReal(lower)) return restore
        // (C1) Viết hoa GIỮA câu, không có trong từ điển nhưng gõ đúng kiểu Telex ra âm tiết Việt (Huees → Huế, Thuyf → Thuỳ,
        // Nhown → Nhơn): tên người / địa danh Việt → giữ chữ đang hiện. Phím gốc là từ tiếng Anh (res == raw) thì vẫn trả lại phím gốc.
        if (prev != null && rawReliable && (res == null || !res.equals(raw, ignoreCase = true)) && isVietnameseName(word, raw, lower)) return null
        // VIẾT HOA cả chữ, gõ rõ kiểu Telex, chỉ đảo hoặc thừa phím so với một từ rất phổ biến (KHOOGN → KHÔNG) → vẫn sửa
        if (prev != null && isAllCaps(word)) {
            // thừa một phụ âm lặp: THUOWNGG → THƯƠNG
            for (i in 1 until rawLower.length) if (rawLower[i] == rawLower[i - 1] && rawLower[i] !in "aeodsfrxj") {
                val fix = rawLower.removeRange(i, i + 1).fold("") { w, c -> VietnameseTelexEngine.process(w, c) }
                if (isCapsTypo(rawLower, lower, fix)) return fix.uppercase()
            }
            if (res != null && toneOf(lower).let { it == null || it == toneOf(res.lowercase()) } && isCapsTypo(rawLower, lower, res.lowercase())) return res
        }
        // Viết hoa GIỮA câu mà không phải chữ Việt có thật → tên riêng / thương hiệu (Oppo, Gojek, Messi):
        // giữ đúng các phím đã gõ, không "sửa" thành chữ Việt
        if (prev != null) return restore ?: res?.takeIf { it.equals(raw, ignoreCase = true) }
        // Đầu câu: chỉ nhận bản sửa rất gần chữ đã gõ (Khogn → Không); xa quá thì coi là tên riêng
        if (res != null && !res.equals(raw, ignoreCase = true) && Lexicon.isReal(res.lowercase())) {
            // Tên nước ngoài: Telex ghép ra chữ sai cấu tạo (Oppo → "Ôpp", Canva → "Cânv", Vietjet → "Việtt")
            // và muốn thành chữ Việt phải BỎ BỚT chữ cái. Khác gõ nhầm chữ Việt ở chỗ:
            //  - dấu xuất hiện dù không gõ phím Telex rõ ràng (aa, oo, dd, uw…, phím dấu ở cuối): "o" cuối Oppo
            //    biến "o" đầu thành "ô"; còn "Conb" (chạm thừa b) không có dấu nào;
            //  - hoặc chữ có 2 cụm nguyên âm tách rời ("Opo") → không phải một âm tiết Việt gõ nhầm.
            val normTyped = Dictionary.removeDiacritics(lower)
            val hasMarks = normTyped != lower
            val rawMarked = listOf("aa", "ee", "oo", "dd", "aw", "ow", "uw").any { rawLower.contains(it) } ||
                rawLower.last() in "sfrxj"
            val vowelGroups = Regex("[aeiouy]+").findAll(normTyped).count()
            val dropsLetters = normTyped.length != Dictionary.removeDiacritics(res.lowercase()).length
            val foreign = (hasMarks && !rawMarked) || vowelGroups >= 2
            //  - và phải sửa ≥ 2 phím mới ra chữ Việt (gõ nhầm thật chỉ lệch 1 phím: Acis → cais, Chire → chir)
            val keyEdits = osaDistance(rawLower, toTelexKeys(res.lowercase()), 2)
            if (foreign && dropsLetters && keyEdits >= 2 && !VietnameseTelexEngine.isValidSyllable(lower)) return restore
            val n1 = osaDistance(Dictionary.removeDiacritics(lower), Dictionary.removeDiacritics(res.lowercase()), 2)
            val n2 = osaDistance(rawLower, toTelexKeys(res.lowercase()), 2)
            if (n1 > 1 && n2 > 1) return restore
        }
        return res
    }

    private fun isCapsTypo(raw: String, shown: String, fix: String): Boolean =
        listOf("aa", "ee", "oo", "dd", "aw", "ow", "uw").any { it in raw } && !VietnameseTelexEngine.isValidSyllable(shown) &&
            Lexicon.count(fix) >= CLEAR_TYPO_MIN && Dictionary.removeDiacritics(shown).toSet() == Dictionary.removeDiacritics(fix).toSet()

    /** Địa danh Việt viết khác quy tắc âm tiết thông thường (k đứng trước a, k cuối chữ). */
    private val ODD_VIETNAMESE_NAMES = setOf("kạn", "đắk", "lắk")

    /**
     * Âm tiết không có trong từ điển nhưng có trong tên đơn vị hành chính hoặc tên người Việt, mà cách gõ Telex lại trông giống
     * tên nước ngoài ("Thuys", "Ngaix", "Nhown" ~ "Sims", "Nix", "Lown"). Chỉ thêm khi: có trong nguồn tên Việt VÀ phím gốc
     * không trùng tên nước ngoài thường gặp. Chữ có bằng chứng tiếng Việt rõ (Quynhf, Huwowngf, Ddoaif) không cần ghi ở đây.
     */
    private val AMBIGUOUS_VIETNAMESE_NAMES = (
        "bính bẩu bống bủng cháng chéng chũ chơn chếu cơi doãn dõng dăng dĩnh dơng dẩn dậu giát giói gấm huế hẩu " +
        "khơng khủa lũm lơng lản lếch lếu lống mão mươn ngoã ngãi ngảo ngối ngổ nhơn nánh núa nưa nẫm nếnh phổng pác " +
        "pán púch púng păm păng pơng pấc pếch quơn rí rĩnh sính sốp thuý thín thíp toản tría trảng trấp tó " +
        "tũm tũn tơi tủa tủng vưu xím xín xú ơm ảng ỷ "
    ).trim().split(' ').toSet()

    /**
     * (C1) Chữ đang hiện [lower] là âm tiết Việt và phím gốc [raw] cho thấy người dùng chủ ý gõ tiếng Việt.
     * Gõ đúng kiểu Telex là điều kiện CẦN, chưa đủ: "Mens", "Nix", "Lees" cũng đúng kiểu Telex. Vì vậy:
     *  - bằng chứng rõ (dấu huyền / nặng, có đ, ơ/ư/ă kèm dấu thanh, iê/uô…): giữ chữ Việt;
     *  - bằng chứng yếu (dấu s/r/x cuối chữ, chỉ có w, dấu nằm giữa hai nguyên âm): chỉ giữ khi là tên Việt đã biết,
     *    còn lại trả về phím đã gõ. Nhờ vậy tên nước ngoài chưa từng gặp cũng được bảo vệ, không cần liệt kê.
     */
    private fun isVietnameseName(word: String, raw: String, lower: String): Boolean {
        if (raw.isEmpty()) return false
        if (lower in ODD_VIETNAMESE_NAMES) return true
        if (!rareButValid(word, raw, lower)) return false
        val r = raw.lowercase()
        if (r[0] == 'w' || Lexicon.englishRank(r) in 0 until 12000) return false // Wix; Or, Ex, Toes
        val nfd = java.text.Normalizer.normalize(lower, java.text.Normalizer.Form.NFD)
        val toneAt = nfd.indexOfFirst { it in TONE_MARKS }
        val bare = java.text.Normalizer.normalize(nfd.filter { it !in TONE_MARKS }, java.text.Normalizer.Form.NFC)
        val marks = bare.count { it in "ăâêôơưđ" }
        val key = if (toneAt < 0) null else "sfrxj"[TONE_MARKS.indexOf(nfd[toneAt])]
        val i = if (key == null) -1 else r.lastIndexOf(key)
        if (key != null && i < 0) return false // phím gốc không khớp chữ đang hiện
        val rest = if (key == null) r else r.removeRange(i, i + 1)
        // bỏ phím dấu thanh ra, phần còn lại phải là đúng các chữ cái + phím mũ/móc, không có phím nào bị nuốt; mũ và đ phải gõ liền nhau
        if (rest.fold("") { w, c -> VietnameseTelexEngine.process(w, c) } != bare || rest.length > bare.length + marks) return false
        val split = listOf('â' to "aa", 'ê' to "ee", 'ô' to "oo", 'đ' to "dd").any { (c, keys) -> c in bare && keys !in rest }
        if (split) return false

        val known = lower in AMBIGUOUS_VIETNAMESE_NAMES || ToneStyle.alt(lower) in AMBIGUOUS_VIETNAMESE_NAMES // Ngoã = Ngõa
        if ("dd" in rest || Regex("[iuy](aa|ee|oo)").containsMatchIn(r)) return true // Đoài, Uông, Thuột
        if (key == null) return known // Nhơn; còn Hwa, Lown, Boon thì không
        val hooked = Regex("[aou]w").containsMatchIn(r.substring(0, i)) // ă/ơ/ư gõ trước dấu thanh: Hường, Hợi
        val after = r.substring(i + 1)
        return when {
            // hai nguyên âm giống nhau bị dấu chen giữa (Huese): phải có i/u/y đứng trước; "Gasam", "Nasa" thì không
            i >= 1 && after.isNotEmpty() && r[i - 1] == after[0] -> i >= 2 && r[i - 2] in "iuy" && known
            after.any { it in "aeiouy" } -> hooked || known // dấu giữa hai nguyên âm: Howji, Huese, Ngaxi; còn Doji, Mora thì không
            hooked || key in "fj" -> true // Thuyf, Quyfnh, Thanhj
            after.isEmpty() -> known // Thuys, Doanx; còn Mens, Nix, Lees, Peer thì không
            key == 'x' || after == "ng" || after == "nh" -> true // Doaxn, Boosng
            key == 's' && (after == "n" || marks > 0 && after != "t" && after != "ch") -> true // Xisn, Gaasm; còn Bost, Gaasch thì không
            else -> known
        }
    }

    /**
     * Phím gốc là tên có chữ hoa ở giữa (iOS, eBay, GoPro, TikTok, iPhone): chỉ chữ cái không dấu (phím gốc đáng tin),
     * có chữ hoa sau ký tự đầu, có chữ thường (không phải viết hoa toàn bộ như CCCD, OPPO).
     * Chữ hoa đầu gõ đúp kiểu Telex (DDuwowcj → "Được", AAn → "Ân") là một chữ, không tính là hoa ở giữa.
     */
    private fun isMixedCaseName(raw: String): Boolean {
        if (raw.isEmpty() || !raw.all { it in 'a'..'z' || it in 'A'..'Z' }) return false
        val r = if (raw.length >= 2 && raw[0].isUpperCase() && raw[1] == raw[0]) raw.substring(1) else raw
        return r.drop(1).any { it.isUpperCase() } && r.any { it.isLowerCase() }
    }

    /**
     * (F1) Có nên "trả lại đúng các phím đã gõ" thay cho chữ Telex đang hiện không:
     *  - phím gốc phải đáng tin: toàn chữ cái không dấu (app chốt chữ giữa chừng / Xoá giữa chữ làm phím gốc
     *    thành chữ đang hiện, vd "Ôpp" + o → "Ôppo" → không trả lại);
     *  - và một trong các trường hợp:
     *    · Telex đã tự ghép dấu lên chữ ("Ôpp" ← Oppo);
     *    · Telex nuốt phím dấu gõ lặp ở giữa ("Mesi" ← Messi);
     *    · (P1) phím gốc là từ tiếng Anh có hạng dưới 12.000 ("remmber" ← remember);
     *    · (P2) chữ đang hiện ngắn hơn phím gốc và phím gốc không có "aa"/"ee"/"oo" liền nhau, tức Telex tự nuốt
     *      mất chữ chứ người dùng không chủ ý gỡ dấu ("Yamha" ← Yamaha);
     *    · (P1) viết tắt lặp một cụm 2–3 chữ (kakaka, hihihi).
     *    Ngược lại, phím gốc có "oo" liền nhau là chủ ý bỏ mũ ("Oppo" ← Oppoo, "Opo" ← Opoo) → giữ chữ đang hiện.
     */
    private fun restorableRaw(word: String, raw: String): Boolean {
        if (raw.isEmpty() || !raw.all { it in 'a'..'z' || it in 'A'..'Z' }) return false
        val lower = word.lowercase()
        if (Dictionary.removeDiacritics(lower) != lower) return true
        val r = raw.lowercase()
        if ((0 until r.length - 2).any { r[it] == r[it + 1] && r[it] in "sfrxjz" }) return true
        // Telex bỏ mũ nhưng phím gốc là từ tiếng Anh có trong từ điển ("remember" → "remmber", "needed" → "neded")
        // → trả lại; dùng đúng ngưỡng hạng 12.000 sẵn có. "oppoo" / "opoo" không phải từ tiếng Anh → giữ chữ đang hiện.
        if (Lexicon.englishRank(r) in 0 until 12000) return true
        // Telex tự nuốt mất chữ khi hai nguyên âm cách nhau ("yamaha" → "yamha"); không có "aa/ee/oo" liền nhau = không chủ ý gỡ dấu
        // → trả lại phím gốc. "oppoo" / "opoo" có "oo" liền nhau → giữ chữ đang hiện.
        if (word.length < raw.length && (0 until r.length - 1).none { r[it] == r[it + 1] && r[it] in "aeo" }) return true
        // viết tắt lặp (kakaka, hihihi, hahaha): một cụm 2–3 chữ lặp lại liền nhau
        return (2..3).any { k -> r.length >= 2 * k && r.length % k == 0 && r == r.take(k).repeat(r.length / k) }
    }

    /** Chữ bị ghép mũ "từ xa" chỉ được sửa thành từ Việt có tần suất từ mức này; thấp hơn thì trả lại phím đã gõ. */
    private const val LOOSE_HAT_MIN = 1500

    /**
     * Mũ do hai nguyên âm giống nhau KHÔNG liền nhau (oppo → "ôpp", meme → "mêm") và ra chữ không có trong từ điển:
     * nhiều khả năng người dùng không định gõ mũ. "khoogn" có "oo" liền nhau là cố ý → false.
     * Chữ đúng cấu tạo mà có dấu thanh gõ rõ thì vẫn coi là tiếng Việt → false.
     */
    fun isLooseHat(word: String, raw: String): Boolean {
        val r = raw.lowercase()
        val w = word.lowercase()
        if (r.isEmpty() || r.any { it !in 'a'..'z' } || r == w) return false
        val bare = java.text.Normalizer.normalize(w, java.text.Normalizer.Form.NFD).filter { it !in TONE_MARKS }
        val hat = java.text.Normalizer.normalize(bare, java.text.Normalizer.Form.NFC)
        val loose = listOf('â' to 'a', 'ê' to 'e', 'ô' to 'o').any { (c, k) -> c in hat && "$k$k" !in r }
        if (!loose || Lexicon.isReal(w)) return false
        return !VietnameseTelexEngine.isValidSyllable(w) || toneOf(w) == null
    }

    /** Tên viết thường chữ đầu, hoa chữ sau: Shift tự bật làm "iPhone" thành "IPhone". */
    private val LOWER_FIRST = listOf("iPhone", "iPad", "iPod", "iOS", "iPadOS", "iMac", "iCloud", "iMessage", "iTunes", "eBay")
        .associateBy { it.lowercase() }

    /** "IPhone" → "iPhone" khi tên có trong [LOWER_FIRST] hoặc đúng kiểu người dùng đã gõ trước đó ([learned]); còn lại null. */
    fun lowerFirstForm(raw: String, learned: String?): String? =
        listOfNotNull(learned, LOWER_FIRST[raw.lowercase()]).firstOrNull {
            it[0].isLowerCase() && it != raw && it.replaceFirstChar(Char::uppercaseChar) == raw
        }

    /** Thương hiệu tự viết đúng kiểu hoa–thường khi gõ không bấm Shift giữa chữ. */
    private val BRANDS = listOf("TikTok", "iPhone").associateBy { it.lowercase() }

    /**
     * "tiktok" / "Tiktok" → "TikTok", "iphone" / "Iphone" → "iPhone". Chỉ khi chữ hoa (nếu có) nằm ở chữ đầu:
     * "TIKTOK" hay kiểu viết hoa khác là người dùng cố ý → null.
     */
    fun brandForm(raw: String): String? =
        BRANDS[raw.lowercase()]?.takeIf { it != raw && raw.drop(1).none(Char::isUpperCase) }

    /** Từ đúng phải phổ biến từ mức này thì mới coi chữ đảo phím là lỗi gõ rõ ràng. */
    private const val CLEAR_TYPO_MIN = 1500

    /**
     * Lỗi gõ RÕ RÀNG, không bao giờ được nhớ thành từ riêng: chữ có dấu tiếng Việt, sai cấu tạo, không có trong từ điển,
     * và chỉ cần đổi chỗ hai chữ cái liền nhau là ra từ rất phổ biến ("khôgn" → "không", "nhữgn" → "những").
     * Tên riêng, tiếng Anh, viết tắt (đc), chữ kéo dài (yêuu), chữ thiếu phím (khôg) KHÔNG thuộc loại này → vẫn học được.
     */
    fun isClearTypo(word: String): Boolean {
        if (!Lexicon.loaded || word.length !in 3..8) return false
        val w = word.lowercase()
        if (Dictionary.removeDiacritics(w) == w || w in KEEP || w in ODD_VIETNAMESE_NAMES) return false
        if (Lexicon.isReal(w) || VietnameseTelexEngine.isValidSyllable(w)) return false
        return (0 until w.length - 1).any { i ->
            w[i] != w[i + 1] && Lexicon.count(w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2)) >= CLEAR_TYPO_MIN
        }
    }

    /** Tên có chữ đôi hay gõ chữ thường, không có trong en_words.txt. */
    private val DOUBLED_NAMES = setOf("messi")

    /**
     * [raw] là từ Anh có phím dấu lặp (ss, ff, rr, xx, jj) mà Telex hiện thành [word] không phải một từ:
     * "miss" → "mis", "business" → "buíness". Nếu chữ đang hiện cũng là từ thật và phổ biến hơn thì là cố ý bỏ dấu → false
     * ("off" → "of", "ass" → "as").
     */
    fun isDoubledEnglish(word: String, raw: String, prev: String? = null): Boolean {
        val r = raw.lowercase()
        // "off" hay dùng một mình khi nhắn tin ("nay off", "shop off") → giữ "off"; sau "one", "some"… thì là cố ý gõ "of"
        if (r == "off") return prev?.lowercase() !in BEFORE_OF
        if (r == word.lowercase() || r.zipWithNext().none { (a, b) -> a == b && a in "sfrxj" }) return false
        if (r in DOUBLED_NAMES) return true
        if (!looksEnglish(r) || Lexicon.isReal(word)) return false
        val shown = Lexicon.englishRank(word)
        return shown < 0 || Lexicon.englishRank(r) < shown
    }

    /** Từ Anh chắc chắn đi với "of" chứ không phải "off". */
    private val BEFORE_OF = setOf(
        "one", "some", "most", "many", "each", "none", "any", "part", "kind", "sort", "type", "lot", "lots", "out", "because",
        "instead", "piece", "made", "think", "end",
    )

    /**
     * Viết tắt, thương hiệu, tên riêng hay gặp khi nhắn tin mà không có trong từ điển Việt lẫn en_words.txt, nên dễ bị "sửa" thành
     * chữ Việt (kpi → "kịp", sony → "sống") hoặc bị Telex nuốt phím (asus → "aus"). So không phân biệt hoa thường.
     */
    private val KNOWN_NAMES = (
        // viết tắt, từ mới
        "abc api cpu gpu kpi vat vlog vlogger hashtag usb ssd hdd ram rom led lcd oled gps nfc sms atm ceo cfo cto pr seo url html css pdf ios " +
        "livestream podcast voucher freeship unbox combo topup ielts toeic toefl gmail outlook icloud " +
        // công nghệ, bán lẻ
        "sony dell nike adidas asus acer lenovo xiaomi redmi huawei vivo realme nokia oppo lg hp canon nikon logitech anker baseus ugreen " +
        "toshiba panasonic sharp daikin philips electrolux casio seiko rolex gucci prada chanel dior zara uniqlo puma vans asics fila crocs " +
        "ikea lego coca pepsi fanta sprite redbull heineken nestle milo omo knorr maggi vinamilk vinfast vinhomes winmart coopmart " +
        "netflix spotify youtube instagram telegram viber whatsapp messenger discord zoom canva figma notion github chatgpt gemini shopee " +
        "honda yamaha suzuki isuzu toyota mazda hyundai kia lexus audi bmw porsche tesla ferrari visa mastercard paypal " +
        // mỹ phẩm, nghệ sĩ, cầu thủ, nơi chốn
        "cosrx merzy nars innisfree laneige maybelline loreal jisoo jennie lisa rose moon sana noor rust mars laos " +
        "messi ronaldo neymar haaland suarez mbappe"
    ).split(' ').filter { it.isNotEmpty() }.toSet()

    /**
     * [raw] là tên trong [KNOWN_NAMES] và phải giữ nguyên. Trùng đúng cách gõ của một chữ Việt có thật ("visa" = vía, "laos" = láo) thì chỉ
     * giữ khi viết hoa giữa câu (Visa, LAOS), còn viết thường vẫn là chữ Việt.
     */
    fun isKnownName(word: String, raw: String, prev: String?): Boolean {
        if (raw.lowercase() !in KNOWN_NAMES) return false
        val lower = word.lowercase()
        if (!Lexicon.isReal(lower) || raw.length != toTelexKeys(lower).length) return true
        if (prev == null || !raw[0].isUpperCase()) return false
        if (isAllCaps(raw) && isAllCaps(prev)) return false
        // gõ mũ / dấu đúng kiểu thường dùng ra một chữ Việt phổ biến ("Moon" = Môn, "Rust" = Rút trong "Cách Rút Tiền") → là chữ Việt;
        // "Sana", "Omo", "Mars" (mũ gõ rời, hai phím dấu) thì không phải cách gõ thường dùng → là tên
        return !typedPlainly(raw.lowercase()) || Lexicon.count(lower) < COMMON_VIETNAMESE
    }

    /** Mũ gõ liền nhau và không quá một phím dấu thanh: cách gõ Telex thường dùng. */
    private fun typedPlainly(r: String): Boolean =
        r.count { it in "sfrxj" } <= 1 + (if (r[0] in "sxr") 1 else 0) &&
            "aeo".none { c -> r.count { it == c } == 2 && "$c$c" !in r }

    private const val COMMON_VIETNAMESE = 300

    fun isAllCaps(w: String) = w.length > 1 && w.all { it.isUpperCase() }

    /** Phím đã gõ chắc chắn đúng ý hơn chữ đã học: lỗi cũ từng làm bàn phím học nhầm "mis", "Aus", "í". */
    fun overridesLearned(word: String, raw: String, prev: String?): Boolean =
        isEnglishIs(raw, prev) || isDoubledEnglish(word, raw, prev) || (raw != word && isKnownName(word, raw, prev))

    /** Từ Anh chắc chắn đi với "is"; không gồm từ mượn hay dùng trong câu Việt ("shop í", "team í"). */
    private val BEFORE_IS = setOf(
        "this", "that", "it", "he", "she", "what", "who", "where", "when", "why", "how", "which", "here",
        "everything", "something", "everyone", "someone", "nothing", "name", "life", "today", "tomorrow", "one",
    )

    /**
     * "is" gõ Telex ra "í", mà "í" là chữ Việt hay dùng khi nhắn tin ("anh í", "cái í") → chỉ trả lại "is" khi chữ trước
     * [prev] chắc chắn là tiếng Anh ("this is", "he is").
     */
    fun isEnglishIs(raw: String, prev: String?): Boolean = raw.lowercase() == "is" && prev?.lowercase() in BEFORE_IS

    /** Cụm hay gặp chưa có trong vi_pairs.txt; chỉ dùng để chọn giữa chữ Việt và từ Anh gõ trùng phím. */
    private val EXTRA_PHRASES = (
        "con bú,cho bú,bé bú,đang bú,đòi bú,ăn cháo,nấu cháo,húp cháo,bán cháo,tô cháo,bát cháo,nồi cháo,ăn chè,uống chè,nấu chè,pha chè,ly chè," +
        "lược chải,con sên,trời rét,gió rét,chống rét,thay tã,mặc tã,đóng tã,bỉm tã,gói tét"
    ).split(',').toSet()

    /** Cụm có trong vi_pairs.txt nhưng khi nhắn tin thì từ Anh hay gặp hơn: bắt bus, cho box, làm air, be best. */
    private val ENGLISH_PHRASES = setOf("bắt bú", "cho bõ", "làm ải", "be bét")

    /**
     * [lower] là chữ Việt có thật, đi với chữ trước [prev] thành cụm quen thuộc, và [raw] đúng là cách gõ Telex của nó
     * ("chair" = chải; còn "texts" không phải cách gõ "tét"). Viết hoa chữ đầu giữa câu có thể là tên riêng → không tính.
     */
    private fun isVietnamesePhrase(prev: String?, lower: String, raw: String): Boolean {
        if (prev == null || !Lexicon.isReal(lower) || raw.length != toTelexKeys(lower).length) return false
        if (raw.any { it.isUpperCase() } && raw.any { it.isLowerCase() }) return false
        val phrase = "${prev.lowercase()} $lower"
        return phrase in EXTRA_PHRASES || (phrase !in ENGLISH_PHRASES && WordPairs.has(prev, lower))
    }

    /** Chữ → chuỗi phím Telex ("người" → "nguwowif"), để so độ gần với phím đã gõ. */
    private fun toTelexKeys(w: String): String {
        val nfd = java.text.Normalizer.normalize(w, java.text.Normalizer.Form.NFD)
        var tone = ""
        val sb = StringBuilder()
        for (ch in nfd) when (ch) {
            '\u0301' -> tone = "s"; '\u0300' -> tone = "f"; '\u0309' -> tone = "r"; '\u0303' -> tone = "x"; '\u0323' -> tone = "j"
            else -> sb.append(ch)
        }
        val base = java.text.Normalizer.normalize(sb, java.text.Normalizer.Form.NFC)
        val o = StringBuilder()
        for (ch in base) o.append(when (ch) {
            'đ' -> "dd"; 'ă' -> "aw"; 'â' -> "aa"; 'ê' -> "ee"; 'ô' -> "oo"; 'ơ' -> "ow"; 'ư' -> "uw"; else -> ch.toString()
        })
        return o.toString() + tone
    }

    private fun correctInner(word: String, raw: String, autoCorrect: Boolean, restoreEnglish: Boolean, prev: String?): String? {
        val lower = word.lowercase()
        // đặt dấu kiểu mới/cũ đều đúng: "thuý" = "thúy", "hoà" = "hòa" → giữ nguyên như đã gõ
        if (Lexicon.loaded && !Lexicon.isReal(lower) && ToneStyle.alt(lower)?.let { Lexicon.isReal(it) } == true) return null
        // chữ có thật, đi với chữ trước thành cặp quen thuộc ("kình địch", "cá kình") → giữ nguyên
        val pairedWithPrev = WordPairs.has(prev, lower)

        val rawLower = raw.lowercase()
        // viết tắt / teencode: giữ đúng như đã gõ (kể cả khi Telex đã biến "hehe" → "hêh")
        if (rawLower in KEEP && raw != word && raw.all { it.isLetter() }) return raw
        if (lower in KEEP || rawLower in KEEP || lower in ENGLISH) return null
        // viết tắt, thương hiệu, tên quen thuộc (kpi, sony, asus): giữ đúng phím đã gõ
        if (isKnownName(word, raw, prev)) return raw.takeIf { it != word }
        // không có nguyên âm → thường là viết tắt (ntn, cmt, sdt, hcm...), trừ khi chỉ trượt 1 phím
        // nguyên âm sang phím bên cạnh ("mjnhf" → "mình": j nằm sát i)
        if (Dictionary.removeDiacritics(lower).none { it in "aeiouy" }) {
            return if (autoCorrect && raw.length >= 4) fixMissedVowel(raw)?.let { matchCase(word, it) } else null
        }
        // chữ Việt đi với chữ trước thành cụm quen thuộc ("bàn chải", "nước chè") → không đổi thành từ Anh ("chair", "chef")
        val vietnamesePhrase = isVietnamesePhrase(prev, lower, raw)
        if (restoreEnglish && raw.isNotEmpty() && raw != word && rawLower in ENGLISH && !vietnamesePhrase) return raw
        if (restoreEnglish && isEnglishIs(raw, prev)) return raw
        // từ Anh có chữ đôi (miss, message, traffic): Telex coi phím lặp là bỏ dấu và nuốt mất một chữ → trả lại phím đã gõ
        if (restoreEnglish && isDoubledEnglish(word, raw, prev)) return raw
        // gõ lặp phím dấu để bỏ dấu (maxx → max, như Laban Key) là cố ý → giữ nguyên, không tự sửa
        if (rawLower.zipWithNext().any { (a, b) -> a == b && a in "sfrxjz" } && raw.length == word.length + 1) return null

        if (autoCorrect && !pairedWithPrev) COMMON_MISTAKES[lower]?.let { return matchCase(word, it) }

        if (Lexicon.loaded) {
            // Telex biến đổi một từ tiếng Anh thông dụng ("user" → "ủe", "box" → "bõ") → trả lại
            // từ Việt có thật mà hiếm chỉ nhường cho từ Anh THÔNG DỤNG ("bõ" ← "box"),
            // không nhường cho từ Anh hiếm ("ồ" ← "oof" là sai)
            // (F1) chỉ trả lại khi phím gốc đáng tin và Telex đã ghép dấu / nuốt phím dấu gõ lặp giữa chữ:
            // "oppoo" → "oppo" (o thứ hai là phím bỏ mũ) giữ chữ đang hiện, không chèn lại phím bỏ mũ
            if (restoreEnglish && !vietnamesePhrase && raw.isNotEmpty() && raw != word && restorableRaw(word, raw) && looksEnglish(rawLower) &&
                (!Lexicon.isReal(lower) || (Lexicon.count(lower) < 300 && Lexicon.englishRank(rawLower) < 5000) ||
                    (Lexicon.count(lower) < 60 && Lexicon.englishRank(rawLower) < 12000))) return raw
            if (Lexicon.isReal(lower)) return null
            // mũ ghép từ xa ra chữ đúng cấu tạo nhưng không có trong từ điển (meme → "mêm") → trả lại phím đã gõ
            if (restoreEnglish && isLooseHat(word, raw) && VietnameseTelexEngine.isValidSyllable(lower)) return raw
            // âm tiết tiếng Việt đúng cấu tạo nhưng hiếm, không có trong từ điển ("lườn", "nhoẻn") → giữ nguyên,
            // trừ khi chỉ lệch 1 chút so với một từ rất phổ biến ("nhữnh" → "những")
            if (rareButValid(word, raw, lower)) {
                // chữ đúng cấu tạo, có dấu rõ (thuý, lườn…): bỏ/thêm 1 phím đoán mò quá → không dùng
                val f = if (autoCorrect) bestFix(lower, raw, prev, allowFat = false) else null
                // đã gõ dấu thanh rõ ràng mà bản sửa đổi/bỏ dấu đó ("thuý" → "thủy", "lườn" → "lương")
                // → người dùng cố ý, giữ nguyên
                if (f != null && keepsTypedTone(lower, f).not()) return null
                return if (f != null && (Lexicon.count(f) >= 1500 || WordPairs.has(prev, f))) matchCase(word, f) else null
            }
            // từ Anh ít gặp mà chỉ là trượt 1 phím của một từ Việt rất phổ biến ("nod" ← "nos" = "nó")
            if (raw == word && looksEnglish(lower)) {
                if (autoCorrect && lower.length <= 4 && Lexicon.englishRank(lower) > 4000) {
                    // chỉ khi phím CUỐI trượt khỏi phím dấu (s/f/r/x/j): "nod" = "nos" trượt s→d
                    val r = raw.lowercase()
                    var best: String? = null
                    var bestN = 19_999
                    for (c in Lexicon.neighbours(r.last())) {
                        if (c !in "sfrxj") continue
                        val cand = (r.dropLast(1) + c).fold("") { w, ch -> VietnameseTelexEngine.process(w, ch) }
                        val n = Lexicon.count(cand)
                        if (n > bestN) { best = cand; bestN = n }
                    }
                    if (best != null) return matchCase(word, best)
                }
                return null
            }
            // trượt 1 phím ở chuỗi phím gốc ("ohair" → "phải": o nằm sát p) — bắt được cả khi
            // phím trượt làm Telex không bỏ dấu được nữa
            if (autoCorrect) bestFix(lower, raw, prev)?.let {
                if (restoreEnglish && isLooseHat(word, raw) && Lexicon.count(it) < LOOSE_HAT_MIN) return raw
                return matchCase(word, it)
            }
            if (restoreEnglish && raw.isNotEmpty() && raw != word && restorableRaw(word, raw)) return raw
            return null
        }

        if (VietnameseTelexEngine.isValidSyllable(word)) return null

        if (autoCorrect && word.length >= 3) {
            closestWord(word)?.let { return matchCase(word, it) }
        }

        if (restoreEnglish && raw.isNotEmpty() && raw != word && restorableRaw(word, raw)) return raw
        return null
    }

    /** Gợi ý sửa (để hiện trên thanh gợi ý khi đang gõ), không tính khôi phục tiếng Anh. */
    /** Nhớ ~64 kết quả gần nhất: bấm cách sau khi gõ dùng lại ngay kết quả đã tính lúc hiện gợi ý. */
    private val memo = object : LinkedHashMap<String, Any>(96, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Any>?) = size > 64
    }
    private val NONE = Any()

    fun suggestion(word: String, raw: String = word): String? {
        val key = "$word\u0000$raw\u0000${Lexicon.loaded}${VietnameseTelexEngine.modernToneStyle}"
        synchronized(memo) { memo[key]?.let { return it as? String } }
        val res = compute(word, raw)
        synchronized(memo) { memo[key] = res ?: NONE }
        return res
    }

    private fun compute(word: String, raw: String): String? {
        if (word.length < 2 || !word.all { it.isLetter() }) return null
        val lower = word.lowercase()
        if (lower in KEEP || lower in ENGLISH || raw.lowercase() in KEEP || isKnownName(word, raw, null)) return null
        // tên có chữ hoa ở giữa (iOS, eBay, GoPro, TikTok) → không gợi ý "sửa" thành chữ Việt (đồng bộ với [correct])
        if (Lexicon.loaded && isMixedCaseName(raw) && !Lexicon.isReal(lower)) return null
        // gõ lặp phím dấu để bỏ dấu (maxx → max) là cố ý → không gợi ý sửa
        if (raw.lowercase().zipWithNext().any { (a, b) -> a == b && a in "sfrxjz" } && raw.length == word.length + 1) return null
        if (Lexicon.loaded && !Lexicon.isReal(lower) && ToneStyle.alt(lower)?.let { Lexicon.isReal(it) } == true) return null
        if (Dictionary.removeDiacritics(lower).none { it in "aeiouy" }) return null
        COMMON_MISTAKES[lower]?.let { return matchCase(word, it) }
        if (Lexicon.loaded) {
            if (Lexicon.isReal(lower)) return null
            if (rareButValid(word, raw, lower)) {
                val f = bestFix(lower, raw, allowFat = false)
                if (f != null && keepsTypedTone(lower, f).not()) return null
                return if (f != null && Lexicon.count(f) >= 1500) matchCase(word, f) else null
            }
            if (looksEnglish(raw.lowercase()) || (raw == word && looksEnglish(lower))) return null
            return bestFix(lower, raw)?.let { matchCase(word, it) }
        }
        if (word.length < 3) return null
        if (VietnameseTelexEngine.isValidSyllable(word)) return null
        return closestWord(word)?.let { matchCase(word, it) }
    }

    /** Từ tiếng Anh thông dụng (≥ 3 chữ, nằm trong ~12.000 từ phổ biến nhất). */
    /** Thử đổi 1 phím trong chuỗi phím đã gõ sang phím kề bên; chọn từ Việt phổ biến nhất (≥ 30 lần). */
    private const val TONE_MARKS = "\u0301\u0300\u0309\u0303\u0323" // sắc huyền hỏi ngã nặng, theo thứ tự phím s f r x j
    private val TONE_SAC = "áắấéếíóốớúứý"
    private val TONE_NANG = "ạặậẹệịọộợụựỵ"

    /** Có dấu, đúng cấu tạo âm tiết Việt (vần tắc c/ch/p/t chỉ đi với sắc/nặng) nhưng không có trong từ điển. */
    private fun rareButValid(word: String, raw: String, lower: String): Boolean {
        if (raw == word || Dictionary.removeDiacritics(lower) == lower) return false
        if (!VietnameseTelexEngine.isValidSyllable(lower)) return false
        val base = Dictionary.removeDiacritics(lower)
        val stop = base.endsWith("c") || base.endsWith("ch") || base.endsWith("p") || base.endsWith("t")
        if (stop && lower.none { it in TONE_SAC || it in TONE_NANG }) return false
        return true
    }

    /** Sửa theo chữ đã ghép; nếu không được (hoặc kém xa) thì thử sửa 1 phím trượt ở chuỗi phím gốc. */
    private fun bestFix(lower: String, raw: String, prev: String? = null, allowRaw: Boolean = true, allowFat: Boolean = true): String? {
        // ngữ cảnh: ứng viên đi với chữ trước thành cặp quen thuộc được cộng điểm (≈ phổ biến hơn ~500 lần)
        val bonus: ((String) -> Double)? = if (prev == null) null else { w -> if (WordPairs.has(prev, w)) 25.0 else 0.0 }
        val lc = Lexicon.correct(lower, bonus)
        val slip = if (allowRaw && raw.length >= 3) fixMissedVowel(raw, vowelsOnly = false, minCount = 100) else null
        val swap = if (allowRaw) fixSwapped(raw, minCount = 100) else null
        // ngón tay to / gõ nhanh: chạm thừa phím sát bên, hoặc sót 1 phím
        val fat = if (allowRaw && allowFat) fixFatFinger(raw, prev) else null
        // Chỉ gõ một phím dấu thanh: đảo 2 phím mà giữ đúng dấu đó ("tieesgn" → "tiếng") hợp lý hơn trượt phím làm đổi dấu
        // (g → f ra "tiền"), dù từ sau phổ biến hơn. Gõ từ hai phím dấu trở lên thì chính phím dấu có thể bị trượt → không áp dụng.
        val typedTone = toneOf(lower)
        val keepsTone = swap != null && slip != null && typedTone != null && raw.lowercase().count { it in "sfrxj" } == 1 &&
            toneOf(swap) == typedTone && toneOf(slip) != typedTone
        val rf0 = if (keepsTone) swap
            else listOfNotNull(slip, swap).maxByOrNull { Lexicon.count(it) + (if (WordPairs.has(prev, it)) 1_000_000 else 0) }
        // trượt/đảo phím là lời giải thích tự nhiên hơn → chỉ nhường cho thừa/sót phím khi kém xa
        val rf = when {
            fat == null -> rf0
            rf0 == null -> fat
            WordPairs.has(prev, fat) && !WordPairs.has(prev, rf0) -> fat
            Lexicon.count(fat) > Lexicon.count(rf0) * 3 -> fat
            else -> rf0
        }
        if (prev != null && lc != null && rf != null && lc != rf) {
            val a = WordPairs.has(prev, lc)
            val b = WordPairs.has(prev, rf)
            if (a != b) return if (a) lc else rf
        }
        return when {
            lc == null -> rf
            // trượt đúng 1 phím ở chuỗi phím gốc là lời giải thích mạnh nhất (ohism → phím, ohair → phải)
            rf != null && Lexicon.count(rf) * 4 >= Lexicon.count(lc) -> rf
            else -> lc
        }
    }

    /**
     * Lỗi ngón tay to khi gõ nhanh, xét trên chuỗi phím gốc:
     *  - thừa 1 phím: chạm cùng lúc phím sát bên ("banjj", "ngayfr", "roopif") hoặc bấm đúp;
     *  - sót 1 phím ("moons" → "muốn", "thaas" → "thấy").
     * Chấm điểm = độ phổ biến (log) − giá phép sửa; thừa phím sát bên rẻ nhất, sót phím đắt hơn.
     * Chỉ nhận từ thông dụng; ứng viên đi với chữ trước thành cặp quen thuộc được cộng điểm.
     */
    private fun fixFatFinger(raw: String, prev: String?): String? {
        if (!Lexicon.loaded || raw.length < 3) return null
        val r = raw.lowercase()
        if (r.any { it !in 'a'..'z' }) return null
        val typed = r.fold("") { w, ch -> VietnameseTelexEngine.process(w, ch) }
        var best: String? = null
        var bestSc = Double.NEGATIVE_INFINITY
        fun consider(keys: String, cost: Double, minCount: Int) {
            val cand = keys.fold("") { w, ch -> VietnameseTelexEngine.process(w, ch) }
            if (cand == typed) return
            val n = Lexicon.count(cand)
            if (n < minCount) return
            val sc = 9 * kotlin.math.log10(n.toDouble()) - 40 * cost + (if (WordPairs.has(prev, cand)) 25.0 else 0.0)
            if (sc > bestSc) { bestSc = sc; best = cand }
        }
        for (i in r.indices) {
            val c = r[i]
            val dup = (i > 0 && r[i - 1] == c) || (i + 1 < r.length && r[i + 1] == c)
            val adj = (i > 0 && c in Lexicon.neighbours(r[i - 1])) || (i + 1 < r.length && c in Lexicon.neighbours(r[i + 1]))
            if (dup || adj) consider(r.removeRange(i, i + 1), if (dup) 0.6 else 0.7, 150)
            else consider(r.removeRange(i, i + 1), 1.2, 1500)
        }
        // sót phím: chỉ cho chuỗi đủ dài (chữ 2–3 phím sót 1 thì đoán mò)
        if (r.length >= 4) for (i in 0..r.length) for (c in 'a'..'z') {
            consider(r.substring(0, i) + c + r.substring(i), 1.0, 1000)
        }
        return best
    }

    /** Gõ đảo thứ tự 2 phím liền nhau ("cugnx" → "cũng", "kohng" → "không"). */
    private fun fixSwapped(raw: String, minCount: Int): String? {
        if (!Lexicon.loaded || raw.length < 3) return null
        val r = raw.lowercase()
        var best: String? = null
        var bestN = minCount - 1
        for (i in 0 until r.length - 1) {
            if (r[i] == r[i + 1]) continue
            val sw = StringBuilder(r).apply { setCharAt(i, r[i + 1]); setCharAt(i + 1, r[i]) }.toString()
            val cand = sw.fold("") { w, ch -> VietnameseTelexEngine.process(w, ch) }
            val n = Lexicon.count(cand)
            if (n > bestN) { best = cand; bestN = n }
        }
        return best
    }

    private fun fixMissedVowel(raw: String, vowelsOnly: Boolean = true, minCount: Int = 30): String? {
        if (!Lexicon.loaded) return null
        val r = raw.lowercase()
        var best: String? = null
        var bestN = minCount - 1
        for (i in r.indices) {
            for (c in Lexicon.neighbours(r[i])) {
                if (vowelsOnly && c !in "aeiouy") continue // chỉ sửa phím nguyên âm bị trượt
                val cand = (r.substring(0, i) + c + r.substring(i + 1))
                    .fold("") { w, ch -> VietnameseTelexEngine.process(w, ch) }
                val n = Lexicon.count(cand)
                if (n > bestN) { best = cand; bestN = n }
            }
        }
        return best
    }

    private fun toneOf(w: String): Char? =
        java.text.Normalizer.normalize(w, java.text.Normalizer.Form.NFD).firstOrNull { it in "\u0301\u0300\u0309\u0303\u0323" }

    private fun stripTone(w: String): String = java.text.Normalizer.normalize(
        java.text.Normalizer.normalize(w, java.text.Normalizer.Form.NFD).filter { it !in "\u0301\u0300\u0309\u0303\u0323" },
        java.text.Normalizer.Form.NFC)

    /** Chữ đã gõ không có dấu thanh, hoặc bản sửa giữ đúng dấu thanh đó. */
    private fun keepsTypedTone(typed: String, fix: String): Boolean {
        val t = toneOf(typed) ?: return true
        return toneOf(fix) == t
    }

    /** Hai chữ chỉ khác nhau ở dấu thanh, và cả hai đều có dấu thanh. */
    private fun onlyToneDiffers(a: String, b: String): Boolean {
        val ta = toneOf(a) ?: return false
        val tb = toneOf(b) ?: return false
        return ta != tb && stripTone(a) == stripTone(b)
    }

    private fun looksEnglish(w: String): Boolean = w.length >= 3 && Lexicon.englishRank(w) in 0 until 12000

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
