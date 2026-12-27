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
            "Oppo", "OPPO", "TikTok", "iPhone", "iOS", "eBay", "Sony", "Samsung", "Messi", "Vietjet",
            "Vietcombank", "YouTube", "Facebook", "GitHub", "Shopee", "Lazada", "Canva", "Netflix", "Yamaha", "Xiaomi", "Jessica",
            "PayPal", "ChatGPT", "Excel", "Coca", "Nike", "Zalo",
        )) {
            ok("TEN", "$n giữa câu", n) { mid(n) }
            // ĐỔI KỲ VỌNG ở bản 1.0.50 (TEN-04, TEN-05, TEN-07), chủ dự án duyệt 27/12/2026: trước đây gõ sao giữ vậy ("tiktok" → "tiktok");
            // thử trên máy thật thấy người dùng không bấm Shift giữa chữ nhưng vẫn muốn đúng tên → Space tự viết "TikTok", "iPhone".
            if (n == "TikTok") for (k in listOf("Tiktok", "tiktok")) ok("TEN", "$k giữa câu", "TikTok") { mid(k) }
            if (n == "iPhone") ok("TEN", "iphone giữa câu", "iPhone") { mid("iphone") }
        }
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
        // ĐỔI KỲ VỌNG ở bản 1.0.50 (HOANTAC-03), chủ dự án duyệt 27/12/2026: trước đây lần thứ ba giữ "khôgn"; thử trên máy thật thấy
        // bàn phím học nhầm lỗi gõ này thành từ riêng, mất luôn gợi ý "không". Hoàn tác vẫn trả lại chữ cũ của lần đó, nhưng lần sau vẫn sửa.
        ok("HOANTAC", "hoàn tác 2 lần 'khôgn' thì lần sau vẫn sửa", "Khôgn khôgn không ") { sentence("khoogn < khoogn < khoogn ") }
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

        // H1. Chữ Việt có thật bị đổi thành từ Anh. ĐÃ SỬA (nhánh fix-issue-3) → chuyển sang WORKING, kỳ vọng giữ nguyên.
        for ((k, w) in listOf(
            "anh awn chaos" to "Anh ăn cháo", "banf chair" to "Bàn chải", "nuwowcs chef" to "Nước chè", "banhs test" to "Bánh tét",
            "con bus" to "Con bú", "duwj this" to "Dự thí", "oocs seen" to "Ốc sên", "taamf tax" to "Tầm tã",
            "muaf rest" to "Mùa rét",
        )) ok("H1", "'$k' thành '$w'", w) { sentence("$k ").trimEnd() }
        ok("H1", "Xoá ngay sau đó phải trả lại chữ Việt", "Con bú") { sentence("con bus <") }

        // H2. Hoàn tác trả về chữ Telex ghép dở; 2 lần thì hỏng cả tên viết hoa
        bug("H2", "oppo tự sửa rồi Xoá phải về phím đã gõ", "Mua oppo") { sentence("mua oppo <") }
        bug("H2", "meme tự sửa rồi Xoá phải về phím đã gõ", "Mua meme") { sentence("mua meme <") }
        bug("H2", "sau 2 lần hoàn tác oppo, gõ Oppo vẫn đúng", "Oppo") {
            val t = Typist().type("mua oppo < mua oppo < mua "); val n = t.text.length
            t.exact("Oppo ").text.substring(n).trim()
        }

        // H3. Từ Anh có ss / ff / rr. ĐÃ SỬA (nhánh fix-h3-double-letters) → chuyển sang WORKING, kỳ vọng giữ nguyên.
        for (w in listOf("business", "possible", "missing", "kiss", "passport", "different", "officer", "staff", "worry", "married", "messi")) ok("H3", w, w) { mid(w) }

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

        // ============================================================ BƯỚC 1 (thêm khi sửa C1)
        // C1B. Tên Việt viết hoa giữa câu, dấu muộn và dấu sớm
        for ((late, early, n) in listOf(
            Triple("Thuyf", "Thuyf", "Thuỳ"), Triple("Quynhf", "Quyfnh", "Quỳnh"), Triple("Doanx", "Doaxn", "Doãn"),
            Triple("Thanhj", "Thajnh", "Thạnh"), Triple("Thuootj", "Thuoojt", "Thuột"), Triple("Thinf", "Thifn", "Thìn"),
            Triple("Naamj", "Naajm", "Nậm"), Triple("Boongs", "Boosng", "Bống"), Triple("Tuaats", "Tuaast", "Tuất"),
            Triple("Howij", "Howji", "Hợi"), Triple("Ngaix", "Ngaxi", "Ngãi"), Triple("Maox", "Maxo", "Mão"), Triple("Kanj", "Kajn", "Kạn"),
        )) for (k in listOf(late, early).distinct()) ok("C1B", "$k thành $n giữa câu", n) { mid(k) }
        for ((k, n) in listOf(
            "Uoong" to "Uông", "Vuwu" to "Vưu", "Chuwr" to "Chử", "Yr" to "Ỷ", "Hoef" to "Hoè", "Huowngf" to "Hường",
            "HUEES" to "HUẾ", "QUYNHF" to "QUỲNH", "THUYF" to "THUỲ", "Quy Nhown" to "Quy Nhơn", "Buoon Ma Thuootj" to "Buôn Ma Thuột",
            "Nguyeenx Thij Thuyf" to "Nguyễn Thị Thuỳ", "Thuwaf Thieen Huees" to "Thừa Thiên Huế",
        )) ok("C1B", "$k thành $n giữa câu", n) { mid(k) }
        ok("C1B", "dấu sớm DDawsk Lawsk (dấu muộn: xem L6)", "Đắk Lắk") { mid("DDawsk Lawsk") }
        for ((k, n) in listOf("Thuyf" to "Thùy", "Huees" to "Huế", "Quynhf" to "Quỳnh", "Hoef" to "Hòe")) ok("C1B", "đặt dấu kiểu cũ: $k thành $n", n) {
            TestAssets.ensureLoaded()
            VietnameseTelexEngine.modernToneStyle = false
            try { telex(k).let { SpellChecker.correct(it, k, true, true, "chị") ?: it } } finally { VietnameseTelexEngine.modernToneStyle = true }
        }
        ok("C1B", "chốt bằng dấu phẩy", "Tôi thích Huế,") { Typist().type(MID).exact("Huees,").text }
        ok("C1B", "Xoá sau khi Space chỉ xoá dấu cách", "Tôi thích Huế") { Typist().type(MID).exact("Huees <").text }
        ok("C1B", "app không báo vùng soạn", "Tôi thích Huế ") { Typist(FakeEditor(reportsRegion = false)).type(MID).exact("Huees ").text }
        ok("C1B", "học đúng chữ 'huế'", "huế=1") { Typist().type(MID).exact("Huees "); "huế=${UserDict.count("huế")}" }

        // NGOAI. Tên nước ngoài / thương hiệu mà Telex tình cờ ghép ra âm tiết Việt: phải giữ nguyên giữa câu
        for (n in listOf(
            "Lisa", "Rosa", "Nora", "Luis", "Mora", "Bern", "Kern", "Dorn", "Bosch", "Bose", "Choco", "Momo", "Doji", "Muji", "Dior", "Hermes",
            "Musk", "Wix", "Kors", "Boon", "Quora", "Sonos", "Pixar", "Oreo", "Vern", "Loren", "Sacha", "Soto", "Rojas", "Bono",
            "Toes", "Or", "Ex", "MUJI", "BOSCH",
        )) ok("NGOAI", "$n giữa câu", n) { mid(n) }
        // C1R. Cái giá của việc sửa C1: phím gõ trùng khít kiểu Telex Việt (Mens ≡ Xins → Xín) nên không phân biệt được
        for (n in listOf("Mens", "Sims", "Nix", "Sax", "Lees")) bug("C1R", "$n giữa câu", n) { mid(n) }

        // L6. Dấu thanh gõ cuối chữ có k cuối: chỉ ghi nhận, chưa sửa
        for ((k, n) in listOf("ddawks" to "đắk", "lawks" to "lắk", "DDawks Lawks" to "Đắk Lắk")) bug("L6", "$k thành $n", n) { mid(k) }

        // ============================================================ RÀ SOÁT BƯỚC 1: toàn bộ tên đã phát hiện
        // TENC1: đổi từ đúng thành sai do sửa C1 (viết hoa chữ đầu và VIẾT HOA cả chữ)
        val brokenByC1 = listOf(
            "Mens", "Chas", "Hwa", "Bair", "Baur", "Bays", "Bias", "Boer", "Boes", "Byas", "Coons", "Deems", "Dias", "Dyar",
            "Gies", "Giese", "Giesen", "Hawn", "Hoops", "Laux", "Lees", "Loar", "Lor", "Lown", "Mans", "Mims", "Moats", "Moos",
            "Nair", "Nees", "Nims", "Nix", "Ochs", "Peer", "Peets", "Pons", "Raasch", "Rees", "Roos", "Ros", "Ruf", "Ruis", "Sax",
            "Sias", "Sims", "Teems", "Thoms", "Truax",
        )
        for (n in brokenByC1) for (w in listOf(n, n.uppercase())) bug("TENC1", "$w giữa câu", w) { mid(w) }
        // TENCU: đã sai từ trước C1
        val brokenBefore = listOf(
            "Asus", "Asics", "Baseus", "Cosrx", "Haaland", "Isuzu", "Knorr", "Laos", "Mars", "Merzy", "Moon", "Nars", "Noor",
            "Omo", "Ross", "Rust", "Sana", "Suarez", "Tess", "Vans", "Visa",
        )
        for (n in brokenBefore) for (w in listOf(n, n.uppercase())) bug("TENCU", "$w giữa câu", w) { mid(w) }
        // Viết thường: C1 không can thiệp. Bỏ qua tên mà chữ Telex là chữ Việt có thật (laos → "láo", visa → "vía"): không có
        // đáp án đúng duy nhất nếu chỉ nhìn một chữ, xem danh sách "chưa phân loại chắc chắn" trong báo cáo.
        val realWord = setOf("Cosrx", "Laos", "Mars", "Moon", "Nars", "Noor", "Omo", "Rust", "Sana", "Vans", "Visa")
        for (n in brokenByC1 + (brokenBefore - realWord)) bug("TENTHUONG", "${n.lowercase()} giữa câu", n.lowercase()) { mid(n.lowercase()) }

        // DIEUKIEN. Từng nhánh điều kiện nhận diện tên Việt (giữa câu)
        for ((k, n) in listOf(
            "Quynhf" to "Quỳnh", "Quyfnh" to "Quỳnh", "Huese" to "Huế", "Howji" to "Hợi", "Huongwf" to "Hường", "Huwongf" to "Hường",
            "Dduwowmj" to "Đượm", "Dduwowjm" to "Đượm", "Thuootj" to "Thuột", "Uoong" to "Uông", "Nhonw" to "Nhơn",
        )) ok("DIEUKIEN", "gõ đúng kiểu Telex: $k", n) { mid(k) }
        for (k in listOf(
            "Gasam", "Gamas", "Gasma", // mũ gõ rời
            "Rija", "Doji", "Mora", "Lisa", // dấu giữa hai nguyên âm, không có mũ/móc
            "Thuotoj", "Huwowgnf", "Thuwajn", "Hwuowngf", // phím đảo lung tung
            "Bern", "Bost", "Bosch", // dấu trước cụm phụ âm kiểu nước ngoài
        )) ok("DIEUKIEN", "không đủ bằng chứng thì giữ phím gốc: $k", k) { mid(k) }
        for ((k, n) in listOf("Thuysf" to "Thuỳ", "Thuyfs" to "Thuý", "Quysnhf" to "Quỳnh"))
            bug("DIEUKIEN2", "gõ nhầm dấu rồi gõ lại dấu khác: $k", n) { mid(k) }
        // phím gốc rỗng / đã có dấu / lẫn ký tự lạ (app chốt chữ giữa chừng): không đáng tin → giữ chữ đang hiện
        for ((w, raw) in listOf("Huế" to "", "Huế" to "Huế", "Huế" to "Huê", "Huế" to "Huee1s", "Kạn" to ""))
            ok("DIEUKIEN", "phím gốc không đáng tin: '$raw'", w) { TestAssets.ensureLoaded(); SpellChecker.correct(w, raw, true, true, "cái") ?: w }
        ok("DIEUKIEN", "đặt dấu kiểu cũ: Ngoax thành Ngõa", "Ngõa") {
            TestAssets.ensureLoaded()
            VietnameseTelexEngine.modernToneStyle = false
            try { telex("Ngoax").let { SpellChecker.correct(it, "Ngoax", true, true, "cái") ?: it } } finally { VietnameseTelexEngine.modernToneStyle = true }
        }
        // VIETTAT. Từ viết tắt VIẾT HOA giữa câu mà Telex tình cờ ghép ra âm tiết Việt (só, ủ, sả, pú): phải giữ nguyên
        for (w in listOf("SOS", "UR", "SAR", "PUS")) ok("VIETTAT", "$w giữa câu", w) { mid(w) }
        return out
    }
}
