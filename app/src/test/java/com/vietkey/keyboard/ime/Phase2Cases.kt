package com.vietkey.keyboard.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * Bộ ca kiểm thử hồi quy Giai đoạn 2 (Thông minh tiếng Việt).
 *
 * [Case.expected] LUÔN là kết quả ĐÚNG mong muốn, không phải kết quả hiện tại.
 *  - [Kind.WORKING]: hiện đã đúng → phải luôn PASS (WorkingBehaviorTest).
 *  - [Kind.KNOWN_BUG]: lỗi đã xác minh, chưa sửa → đang FAIL (KnownBugTest). Sửa xong lỗi nào thì chuyển ca đó sang WORKING.
 * Kết quả thực tế hiện tại của mọi ca được ghi trong resources/phase2_baseline.tsv.
 */
enum class Kind { WORKING, KNOWN_BUG }

class Case(val id: String, val kind: Kind, val title: String, val expected: String, val run: () -> String) {
    override fun toString() = "$id $title"
}

object Phase2Cases {
    val all: List<Case> by lazy { build() }

    private const val MID = "tooi thichs " // "Tôi thích " → chữ sau nằm GIỮA câu
    private const val TEXT = InputType.TYPE_CLASS_TEXT

    /** Gõ [keys] + Space giữa câu / đầu câu, đúng hoa-thường như viết; trả về phần vừa gõ. */
    fun mid(keys: String): String {
        val t = Typist().type(MID)
        val n = t.text.length
        return t.exact("$keys ").text.substring(n).trimEnd()
    }
    fun start(keys: String): String = Typist().exact("$keys ").text.trimEnd()
    private fun sentence(keys: String): String = Typist().type(keys).text
    private fun telex(keys: String): String = keys.fold("") { w, c -> VietnameseTelexEngine.process(w, c) }

    private fun build(): List<Case> {
        val out = ArrayList<Case>()
        val seq = HashMap<String, Int>()
        fun add(group: String, kind: Kind, title: String, expected: String, run: () -> String) {
            val n = (seq[group] ?: 0) + 1
            seq[group] = n
            out += Case("$group-%02d".format(n), kind, title, expected, run)
        }
        fun ok(group: String, title: String, expected: String, run: () -> String) = add(group, Kind.WORKING, title, expected, run)
        fun bug(group: String, title: String, expected: String, run: () -> String) = add(group, Kind.KNOWN_BUG, title, expected, run)

        // ============================================================ ĐANG ĐÚNG
        // Telex: dấu thanh gõ muộn (cuối chữ) và sớm (ngay sau nguyên âm) phải ra cùng một chữ
        for ((late, early, word) in listOf(
            Triple("tieengs", "tieesng", "tiếng"), Triple("vieetj", "vieejt", "việt"), Triple("dduwowcj", "dduwowjc", "được"),
            Triple("nguwowif", "nguwowfi", "người"), Triple("truwowngf", "truwowfng", "trường"), Triple("quoocs", "quoosc", "quốc"),
            Triple("ngoaif", "ngoafi", "ngoài"), Triple("chuyeenj", "chuyeejn", "chuyện"), Triple("nguyeenx", "nguyeexn", "nguyễn"),
            Triple("khoongr", "khoorng", "khổng"), Triple("giuwongf", "giuwofng", "giường"), Triple("toans", "toasn", "toán"),
            Triple("quynhf", "quyfnh", "quỳnh"), Triple("huees", "huese", "huế"), Triple("ddawngj", "ddawjng", "đặng"),
            Triple("ruwouj", "ruwowju", "rượu"), Triple("khuyur", "khuyru", "khuỷu"), Triple("ngoeof", "ngoefo", "ngoèo"),
            Triple("banhr", "barnh", "bảnh"), Triple("muoons", "muoosn", "muốn"),
        )) {
            ok("TELEX", "dấu muộn $late", word) { telex(late) }
            ok("TELEX", "dấu sớm $early", word) { telex(early) }
        }
        for ((k, w) in listOf(
            "gif" to "gì", "giowf" to "giờ", "thuowr" to "thuở", "hoaf" to "hoà", "quys" to "quý", "nguoiwf" to "người",
            "dduowcj" to "được", "dduocwj" to "được", "ddaay" to "đây", "tiengse" to "tiếng", "ass" to "as", "aaa" to "aa",
            "ddd" to "dd", "asz" to "a", "xooong" to "xoong", "cuwar" to "cửa", "huwu" to "hưu", "nghieeng" to "nghiêng",
            "DDaf" to "Đà", "VIEETJ" to "VIỆT", "QUOOCS" to "QUỐC",
        )) ok("TELEX", "phím $k", w) { telex(k) }

        ok("CAU", "câu thường có dấu phẩy", "Xin chào các bạn, hôm nay trời đẹp quá ") { sentence("xin chaof cacs banj, hoom nay trowif ddepj quas ") }
        ok("CAU", "nhấn đúp Space thành dấu chấm", "Xin chào. ") { Typist().type("xin chaof").type("  ", advanceMs = 100).text }
        ok("CAU", "bỏ dấu cách thừa trước dấu phẩy", "Chào,") { sentence("chaof ,") }
        ok("CAU", "tự viết hoa sau dấu chấm", "Đi. Về ") { sentence("ddi. veef ") }
        ok("CAU", "app không báo vùng soạn, gõ thường", "Tôi được người thương ") {
            Typist(FakeEditor(reportsRegion = false)).type("tooi dduwowcj nguwowif thuwowng ").text
        }
        ok("CAU", "chế độ EN giữ nguyên phím", "banf vieet") { Typist(telexOn = false).exact("banf vieet").text }

        // Tên riêng / thương hiệu gõ đúng hoa-thường
        for (n in listOf(
            "Oppo", "OPPO", "TikTok", "Tiktok", "tiktok", "iPhone", "iphone", "iOS", "eBay", "Sony", "Samsung", "Messi", "Vietjet",
            "Vietcombank", "YouTube", "Facebook", "GitHub", "Shopee", "Lazada", "Canva", "Netflix", "Yamaha", "Xiaomi", "Jessica",
            "PayPal", "ChatGPT", "Excel", "Coca", "Nike", "Zalo",
        )) ok("TEN", "$n giữa câu", n) { mid(n) }
        for (n in listOf("Oppo", "TikTok", "iPhone", "Samsung", "Messi", "Canva", "Netflix", "Facebook", "Vietjet"))
            ok("TEN", "$n đầu câu", n) { start(n) }
        ok("TEN", "Oppoo: o thứ hai là phím bỏ mũ", "Oppo") { mid("Oppoo") }
        for ((k, n) in listOf(
            "Nguyeenx" to "Nguyễn", "Traanf" to "Trần", "Phamj" to "Phạm", "Huynhf" to "Huỳnh", "Huwowng" to "Hương", "Ngocj" to "Ngọc",
            "Tuaans" to "Tuấn", "Hueej" to "Huệ", "DDaf Nawngx" to "Đà Nẵng", "Haf Nooij" to "Hà Nội", "Quangr Nam" to "Quảng Nam",
        )) ok("TEN", "$n giữa câu", n) { mid(k) }
        for ((k, n) in listOf("Huees" to "Huế", "Quynhf" to "Quỳnh", "Thuyf" to "Thuỳ", "Nhown" to "Nhơn")) {
            ok("TEN", "$n đầu câu", n) { start(k) }
            ok("TEN", "${n.lowercase()} chữ thường giữa câu", n.lowercase()) { mid(k.lowercase()) }
        }

        // Tự sửa đúng
        for ((k, w) in listOf("khoogn" to "không", "nhuwnhx" to "những", "nguwoif" to "người", "ohair" to "phải", "cugnx" to "cũng", "nghanhf" to "ngành"))
            ok("SUA", "$k thành $w", w) { mid(k) }
        for ((k, w) in listOf(
            "kinhf ddichj" to "Kình địch", "cungr coos" to "Củng cố", "chim ser" to "Chim sẻ", "banj kinhf" to "Bạn mình",
        )) ok("SUA", "ngữ cảnh: $w", w) { sentence("$k ").trimEnd() }
        for ((k, w) in listOf("maxx" to "max", "hehe" to "hehe", "ko" to "ko", "ddc" to "đc", "ntn" to "ntn", "user" to "user", "file" to "file", "test" to "test", "box" to "box"))
            ok("SUA", "$k giữ thành $w", w) { mid(k) }

        // Hoàn tác, Xoá, gợi ý, học từ
        ok("HOANTAC", "Xoá ngay sau khi Space tự sửa", "Tôi khôgn") { sentence("tooi khoogn <") }
        ok("HOANTAC", "hoàn tác thì gỡ chữ đã học", "không=0") { sentence("tooi khoogn <"); "không=${UserDict.count("không")}" }
        ok("HOANTAC", "hoàn tác 2 lần thì không sửa nữa", "Khôgn khôgn khôgn ") { sentence("khoogn < khoogn < khoogn ") }
        ok("XOA", "Xoá trong chữ Việt rồi gõ tiếp", "Bạn ") { sentence("banhj< ") }
        for ((k, n) in listOf("Oppp<o" to "Oppo", "Canvs<a" to "Canva", "Sonu<y" to "Sony", "Facebool<k" to "Facebook"))
            ok("XOA", "gõ nhầm rồi Xoá giữa tên: $k", n) { mid(k) }
        ok("GOIY", "bấm gợi ý ở app thường", "Tôi không ") { Typist().type("tooi khoogn").tapSuggestion("không").text }
        ok("GOIY", "gõ 2 chữ 'kh' có 'không'", "có") { if ("không" in Dictionary.suggest("kh", 4)) "có" else "không có" }
        ok("HOC", "cảm → ơn sau 2 lần", "[ơn]") { sentence("camr own. camr own. "); UserDict.next("cảm", 3).toString() }
        ok("HOC", "nhớ kiểu viết TikTok", "TikTok") { sentence("a TikTok TikTok "); UserDict.suggest("tik", 1).joinToString() }
        ok("HOC", "ô mật khẩu: không sửa, không học", "khoogn|0") {
            val t = Typist(FakeEditor(inputType = TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)).exact("khoogn ")
            "${t.text.trim()}|${UserDict.size}"
        }
        ok("HOC", "ô cấm học cá nhân (ẩn danh): không học", "0") {
            Typist(FakeEditor(imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)).type("xin chaof "); "${UserDict.size}"
        }
        ok("GOTAT", "dc thành được", "Tôi được ") { sentence("tooi dc ") }
        for (w in listOf("covid19", "wifi6", "don't", "it's")) ok("SO", w, w) { mid(w) }

        // ============================================================ LỖI ĐÃ XÁC MINH, CHƯA SỬA
        // C1. Chữ Việt viết hoa giữa câu, không có trong từ điển → phím Telex thô
        for ((k, n) in listOf(
            "Huees" to "Huế", "Huese" to "Huế", "Quynhf" to "Quỳnh", "Quyfnh" to "Quỳnh", "Thuyf" to "Thuỳ", "Quy Nhown" to "Quy Nhơn",
            "Thuys" to "Thuý", "Huwowngf" to "Hường", "Huwowfng" to "Hường", "Doanx" to "Doãn", "Quangr Ngaix" to "Quảng Ngãi",
            "Baf Riaj" to "Bà Rịa", "Bacws Kanj" to "Bắc Kạn",
        )) bug("C1", "$k thành $n giữa câu", n) { mid(k) }
        bug("C1", "không học chữ thô 'huees'", "huees=0") { sentence("owr Huees "); "huees=${UserDict.count("huees")}" }

        // H1. Chữ Việt có thật bị đổi thành từ Anh, không hoàn tác được
        for ((k, w) in listOf(
            "anh awn chaos" to "Anh ăn cháo", "banf chair" to "Bàn chải", "nuwowcs chef" to "Nước chè", "banhs test" to "Bánh tét",
            "con bus" to "Con bú", "duwj this" to "Dự thí", "oocs seen" to "Ốc sên", "taamf tax" to "Tầm tã",
            "muaf rest" to "Mùa rét",
        )) bug("H1", "'$k' thành '$w'", w) { sentence("$k ").trimEnd() }
        bug("H1", "Xoá ngay sau đó phải trả lại chữ Việt", "Con bú") { sentence("con bus <") }

        // H2. Hoàn tác trả về chữ Telex ghép dở; 2 lần thì hỏng cả tên viết hoa
        bug("H2", "oppo tự sửa rồi Xoá phải về phím đã gõ", "Mua oppo") { sentence("mua oppo <") }
        bug("H2", "meme tự sửa rồi Xoá phải về phím đã gõ", "Mua meme") { sentence("mua meme <") }
        bug("H2", "sau 2 lần hoàn tác oppo, gõ Oppo vẫn đúng", "Oppo") {
            val t = Typist().type("mua oppo < mua oppo < mua "); val n = t.text.length
            t.exact("Oppo ").text.substring(n).trim()
        }

        // H3. Từ Anh có ss / ff / rr
        for (w in listOf("business", "possible", "missing", "kiss", "passport", "different", "officer", "staff", "worry", "married", "messi")) bug("H3", w, w) { mid(w) }

        // H4. Tự sửa và học trong ô email / web / không gợi ý
        fun inField(variation: Int, s: String) = Typist(FakeEditor(inputType = TEXT or variation)).exact(s).text
        for (m in listOf("hoang.nguyen@fpt.com", "linh.pham@gmail.com", "khanh.le@abc.com.vn"))
            bug("H4", "ô email: $m", m) { inField(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, m) }
        bug("H4", "ô email của trang web", "hoang.nguyen@fpt.com") { inField(InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, "hoang.nguyen@fpt.com") }
        bug("H4", "ô địa chỉ web: oppo.com", "oppo.com") { inField(InputType.TYPE_TEXT_VARIATION_URI, "oppo.com") }
        bug("H4", "ô yêu cầu không gợi ý: không tự sửa", "khôgn ") { inField(InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, "khoogn ") }
        bug("H4", "không học từ ô email", "0") { inField(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, "trungdeptrai@gmail.com "); "${UserDict.count("trungdeptrai")}" }

        // H5. Bấm gợi ý khi app không báo vùng soạn
        bug("H5", "gợi ý phải THAY chữ đang gõ", "Tôi không ") { Typist(FakeEditor(reportsRegion = false)).type("tooi khoogn").tapSuggestion("không").text }

        // H6. Xoá giữa tên làm mất phím gốc
        for ((k, n) in listOf("Vietjer<t" to "Vietjet", "Samsumg<<ng" to "Samsung", "Messo<i" to "Messi", "Yamahs<a" to "Yamaha", "Toyots<a" to "Toyota", "Netflic<x" to "Netflix"))
            bug("H6", "$k thành $n", n) { mid(k) }

        // H7. Nhớ kiểu VIẾT HOA cho chữ thường
        bug("H7", "gõ KHÔNG 2 lần, gợi ý 'kh' vẫn là chữ thường", "không") { sentence("gif KHOONG KHOONG "); UserDict.suggest("kh", 1).joinToString() }
        bug("H7", "ƠN hoa 2 lần, ơn thường 20 lần", "ơn") { sentence("a OWN OWN " + "own ".repeat(20)); UserDict.suggest("ơ", 1).joinToString() }
        bug("H7", "gợi ý từ tiếp theo không bị HOA", "[ơn]") { sentence("camr OWN. camr OWN. camr own. "); UserDict.next("cảm", 3).toString() }

        // M1. Gõ tắt
        bug("M1", "đã Xoá để từ chối cf thì Space không bung lại", "Uống cf ") { sentence("uoongs cf < ") }
        bug("M1", "Washington DC", "Washington DC") { start("Washington DC") }
        // M2. Viết tắt, từ mới gõ thường
        for (w in listOf("abc", "vat", "api", "cpu", "kpi", "vlog", "combo", "hashtag", "oppo", "sony", "dell", "nike")) bug("M2", w, w) { mid(w) }
        // M3. VIẾT HOA cả chữ, sai chính tả, giữa câu
        for ((k, w) in listOf("KHOOGN" to "KHÔNG", "THUOWNGG" to "THƯƠNG")) bug("M3", "$k thành $w", w) { mid(k) }
        // M4. Thương hiệu đầu câu / Asus / sau khi bấm gợi ý
        for (n in listOf("Sony", "Coca", "Excel", "Jisoo", "Asus")) bug("M4", "$n đầu câu", n) { start(n) }
        bug("M4", "Asus giữa câu", "Asus") { mid("Asus") }
        bug("M4", "bấm gợi ý 'Tôi' rồi gõ Sony", "Tôi Sony ") { Typist().type("tooi").tapSuggestion("Tôi").exact("Sony ").text }
        // M5. Hoàn tác khi tự sửa do dấu câu
        bug("M5", "tự sửa do dấu phẩy, Xoá phải lấy lại được chữ gốc", "có chữ gốc") {
            if ("khôgn" in sentence("tooi khoogn,<")) "có chữ gốc" else "mất chữ gốc"
        }
        // M6. Học nhầm
        bug("M6", "ẩn bàn phím giữa chữ thì không học chữ dở", "nghiê=0") { Typist().type("tooi nghiee").hideKeyboard(); "nghiê=${UserDict.count("nghiê")}" }
        bug("M6", "xoá 'yêu' đã chốt, gõ 'thích': không học yêu→thích", "[]") {
            val t = Typist(); repeat(2) { t.type("anh yeeu <<<<thichs em. ") }; UserDict.next("yêu", 3).toString()
        }
        bug("M6", "dời con trỏ đi chỗ khác: không học cặp không liền nhau", "[]") {
            val t = Typist(); repeat(2) { t.type("tooi ").moveCursorTo(0).type("banj ").moveCursorTo(t.text.length).type(". ") }
            UserDict.next("tôi", 3).toString()
        }
        // M7. Ô gợi ý in đậm phải khớp chữ sẽ ra khi bấm Space
        for (k in listOf("cod", "mjnhf", "bznj", "chaos")) bug("M7", "gợi ý khớp Space: $k", "khớp") {
            val w = telex(k)
            val bar = SpellChecker.suggestion(w, k) ?: w
            val space = SpellChecker.correct(w, k, true, true, null) ?: w
            if (bar == space) "khớp" else "gợi ý '$bar', Space '$space'"
        }
        // M8. Mới gõ 1 chữ: từ phổ biến nhất phải có trong gợi ý
        for ((p, w) in listOf("t" to "tôi", "d" to "đi")) bug("M8", "'$p' có '$w'", "có") { if (w in Dictionary.suggest(p, 4)) "có" else "không có" }
        // M9. iPhone đầu câu, tên hoa chữ đầu
        bug("M9", "iPhone đầu ô khi Shift tự bật", "iPhone ") { sentence("iPhone ") }
        bug("M9", "kiểu iPhone đã nhớ không bị ghi đè", "iPhone") { sentence("mua iPhone nha. mua iPhone nha. iPhone "); "${UserDict.formOf("iphone")}" }
        bug("M9", "nhớ 'Messi' viết hoa chữ đầu", "[Messi]") { sentence("gawpj Messi. gawpj Messi. "); UserDict.next("gặp", 3).toString() }
        // M10. Sót 1 phím: sửa sai không được nhiều hơn sửa đúng (tiêu chí đề xuất, xem Phase2Metrics)
        bug("M10", "sót 1 phím: tỷ lệ sửa sai ≤ sửa đúng", "đạt") {
            val r = Phase2Metrics.typo(Phase2Metrics.Typo.MISSING)
            if (r.wrong <= r.fixed) "đạt" else "đúng ${r.fixed}, sai ${r.wrong} trên ${r.total}"
        }
        // M11. Chữ dính số / # / @
        for (w in listOf("ios17", "sony7", "asus5", "#oppo", "@messi")) bug("M11", w, w) { mid(w) }
        return out
    }
}
