package com.vietkey.keyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Đợt B (Mục III.2, III.3): VNI, sửa chữ ở giữa từ, hoàn tác không học lại.
 *  - VNI: bộ gõ (VietnameseVniEngine) và gõ thật qua VietKeyIME.
 *  - Hai nhóm còn lại chạy trên VietKeyIME thật.
 */
class BatchBCase(val group: String, val name: String, val expected: String, val run: () -> String) {
    override fun toString() = "$group: $name"
}

object BatchBCases {
    private fun typeVni(keys: String): String {
        VietnameseTelexEngine.modernToneStyle = true
        return keys.fold("") { w, c -> VietnameseVniEngine.process(w, c) }
    }

    /** Con trỏ đặt ở dấu '|' trong [text], gõ [keys] tại đó. */
    private fun midWord(text: String, keys: String, region: Boolean, vni: Boolean = false): String {
        val e = FakeEditor(reportsRegion = region)
        e.connection.commitText(text.replace("|", ""), 1)
        return Typist(e, vni = vni).moveCursorTo(text.indexOf('|')).exact(keys).text
    }

    val all: List<BatchBCase> = buildList {
        for ((k, w) in listOf(
            "a1" to "á", "a2" to "à", "a3" to "ả", "a4" to "ã", "a5" to "ạ", "a6" to "â", "a8" to "ă", "e6" to "ê", "o6" to "ô", "o7" to "ơ", "u7" to "ư", "d9" to "đ",
            "tie6ng1" to "tiếng", "tieng61" to "tiếng", "vie6t5" to "việt", "viet65" to "việt", "d9u7o7c5" to "được", "duoc975" to "được", "ngu7o7i2" to "người",
            "nguoi72" to "người", "kho6ng" to "không", "khong6" to "không", "tru7o7ng2" to "trường", "hoa2" to "hoà", "quy1" to "quý", "nghie6ng" to "nghiêng",
            "a11" to "a1", "a66" to "a6", "D9a2" to "Đà", "VIE6T5" to "VIỆT", "toan1" to "toán", "gi2" to "gì", "a10" to "a", "xoong" to "xoong",
            "tuan61" to "tuấn", "nguyen64" to "nguyễn", "thuo73" to "thuở", "ruou75" to "rượu", "mua7" to "mưa", "huu7" to "hưu", "oan8" to "oăn", "di9" to "đi",
            "khuyu3" to "khuỷu", "ngoeo2" to "ngoèo", "hoa1n" to "hoán", "d99" to "d9", "a88" to "a8", "o77" to "o7", "a1f" to "áf", "aa" to "aa", "tieengs" to "tieengs",
            // số không phải dấu
            "covid19" to "covid19", "wifi6" to "wifi6", "ios17" to "ios17", "sony7" to "sony7", "win11" to "win11", "vlog1" to "vlog1", "mp3" to "mp3", "k8" to "k8", "b2" to "b2",
        )) add(BatchBCase("VNI", "$k thành $w", w) { typeVni(k) })

        for (region in listOf(true, false)) {
            val mode = if (region) "composing" else "sửa trực tiếp"
            fun mid(text: String, keys: String, expected: String) =
                add(BatchBCase("GIỮA TỪ", "$text gõ $keys | $mode", expected) { midWord(text, keys, region) })
            mid("thi|ch", "s", "thích"); mid("ho|c", "j", "học"); mid("toa|n", "f", "toàn"); mid("chuye|n", "e", "chuyên"); mid("nguo|i", "w", "ngươi")
            mid("tie|ng", "es", "tiếng"); mid("Tôi thi|ch em", "s", "Tôi thích em"); mid("khong| ăn", "o", "không ăn"); mid("d|i", "d", "đi"); mid("d|uong", "d", "đuong"); mid("a|dd", "d", "addd")
            mid("khô|g", "n", "không"); mid("khôn|gg", "<n", "khôngg"); mid("thíc|ch", "<", "thích"); mid("xin|chao", " ", "xin chao")
            mid("Tôi khô|ng biết", "<<<n", "Tôi nng biết"); mid("tiế|ng", "z", "tiêng"); mid("tiế|ng", "f", "tiềng")
            // dấu đặt theo cả từ, không chỉ phần trước con trỏ
            mid("ho|ang", "f", "hoàng"); mid("ngu|oi", "w", "ngươi"); mid("thu|y", "r", "thuỷ"); mid("Tôi ho|c bài", "j", "Tôi học bài"); mid("tié|ng", "s", "tiesng")
            // gõ tiếp ngay sau khi đặt dấu: con trỏ vẫn ở giữa từ
            mid("to|n", "af", "toàn"); mid("h|ng", "oangf", "hoangfng"); mid("thu|ng", "wowf", "thường")
            // chèn chữ thường, từ Anh
            mid("ca|d", "r", "card"); mid("t|uong", "r", "truong"); mid("co|e", "d", "code"); mid("me|age", "ss", "message")
            // chữ sau con trỏ là từ khác
            mid("hoc| bai", "j", "học bai"); mid("|ban", "s", "sban")
            // sửa ở giữa từ rồi Space: không tự sửa nửa từ, không học nửa từ
            mid("kh|gn", "oo ", "khô gn")
            add(BatchBCase("GIỮA TỪ", "không học nửa từ | $mode", "0") { midWord("ngh|ng", "ie ", region); "${UserDict.count("nghie")}" })
            fun midVni(text: String, keys: String, expected: String) =
                add(BatchBCase("GIỮA TỪ VNI", "$text gõ $keys | $mode", expected) { midWord(text, keys, region, vni = true) })
            midVni("thi|ch", "1", "thích"); midVni("ho|ang", "2", "hoàng"); midVni("d|i", "9", "đi"); midVni("tie|ng", "61", "tiếng"); midVni("covi|d", "1", "covi1d"); midVni("|ban", "2", "2ban")

            fun vni(name: String, keys: String, expected: String, run: (Typist) -> Typist = { it.type(keys) }) =
                add(BatchBCase("GÕ VNI", "$name | $mode", expected) { run(Typist(FakeEditor(reportsRegion = region), vni = true)).text })
            fun v(keys: String, expected: String) = vni(keys, keys, expected)
            v("xin chao2 cac1 ban5, ho6m nay tro7i2 d9e5p qua1 ", "Xin chào các bạn, hôm nay trời đẹp quá ")
            v("to6i d9u7o7c5 ngu7o7i2 thu7o7ng ", "Tôi được người thương "); v("tieng61 viet65 ", "Tiếng việt ")
            v("a11 ", "A1 "); v("covid19 wifi6 ios17 ", "Covid19 wifi6 ios17 "); v("nha2 5 ta6ng2 ", "Nhà 5 tầng "); v("2026 ", "2026 "); v("d9i 24h ", "Đi 24h ")
            // từ Anh, tên riêng, phím chữ của Telex không bị hiểu là dấu
            v("tooi test ", "Tôi test "); v("to6i miss message this is off ", "Tôi miss message this is off "); v("mua sony asus visa laos ", "Mua sony asus visa laos ")
            v("ban2 chair ", "Bàn chair "); v("con bu1 ", "Con bú "); v("nu7o7c1 che2 ", "Nước chè "); v("tiktok ", "TikTok "); v("shop off ", "Shop off ")
            vni("tên viết hoa", "", "Tôi thích Huế Quỳnh Oppo ") { it.type("to6i thich1 ").exact("Hue61 Quynh2 Oppo ") }
            // tự sửa và hoàn tác
            v("kho6gn ", "Không "); v("to6i kho6gn <", "Tôi khôgn"); v("nhu7n4g ", "Những "); v("nghanh2 ", "Ngành "); v("lu7o7n2 ", "Lườn ")
            // Xoá: bỏ dấu trước, rồi mới bỏ chữ; gõ lại được
            v("kho62<", "Khô"); v("chao2<o ", "Chào "); v("toan1<n ", "Toán ")
            vni("bấm gợi ý", "", "Tôi không ") { it.type("to6i kho6gn").tapSuggestion("không") }
            vni("ô mật khẩu", "", "a1b2") { Typist(FakeEditor(reportsRegion = region, inputType = 0x81), vni = true).exact("a1b2") }
            vni("ô email", "", "an1@x.vn") { Typist(FakeEditor(reportsRegion = region, inputType = 0x21), vni = true).exact("an1@x.vn") }
            vni("tắt tiếng Việt", "", "a1 ") { Typist(FakeEditor(reportsRegion = region), telexOn = false, vni = true).exact("a1 ") }

            // gõ sót âm cuối: chỉ viết tiếp, không bỏ mũ
            for ((k, w) in listOf("laaf" to "lần", "nhaas" to "nhất", "tieef" to "tiền", "muoos" to "muốn"))
                add(BatchBCase("SÓT PHÍM", "$k | $mode", "Là $w ") { Typist(FakeEditor(reportsRegion = region)).type("laf $k ").text })

            // tên được bảo vệ, thêm ở Đợt B
            for (w in listOf("vivo", "originos", "funtouch", "audition", "Vivo", "OriginOS", "Funtouch", "Audition")) for (useVni in listOf(false, true))
                add(BatchBCase("TÊN", "$w ${if (useVni) "VNI" else "Telex"} | $mode", "Là $w ") { Typist(FakeEditor(reportsRegion = region), vni = useVni).type(if (useVni) "la2 " else "laf ").exact("$w ").text })

            // xoá rồi nhập lại
            fun re(keys: String, expected: String) = add(BatchBCase("XOÁ NHẬP LẠI", "$keys | $mode", expected) { Typist(FakeEditor(reportsRegion = region)).type("tooi ").exact(keys).text.removePrefix("Tôi ") })
            re("Samsumg<<ng ", "Samsung "); re("Messo<i ", "Messi "); re("Toyots<a ", "Toyota "); re("Netflic<x ", "Netflix "); re("messab<ge ", "message ")
            re("khoong<<ng ", "không "); re("tieengs<<<eengs ", "tiếng "); re("banhj<< ", "bạ "); re("Huees<s ", "Huế "); re("trafg<fic ", "traffic ")

            fun undo(name: String, expected: String, run: () -> String) = add(BatchBCase("HOÀN TÁC", "$name | $mode", expected, run))
            fun t(keep: Boolean = false) = Typist(FakeEditor(reportsRegion = region), keepUserDict = keep)
            undo("khoogn: không học 'không' lẫn 'khôgn'", "không=0 khôgn=0") { t().type("tooi khoogn <"); "không=${UserDict.count("không")} khôgn=${UserDict.count("khôgn")}" }
            undo("sau dấu phẩy: không học 'không'", "không=0") { t().type("tooi khoogn,<"); "không=${UserDict.count("không")}" }
            undo("không gợi ý tiếp chữ đã hoàn tác", "[]") { val e = t(); repeat(3) { e.type("tooi khoogn <. ") }; UserDict.next("tôi", 3).toString() }
            undo("hoàn tác 2 lần nguwoif: lần 3 giữ nguyên", "true") {
                val e = t(); repeat(2) { e.type("laf nghanhf < ") }; "${UserDict.isKnown("nghành")}"
            }
            undo("nhớ qua lần mở lại bàn phím", "true") {
                val e = t(); repeat(2) { e.type("laf nghanhf < ") }
                val w = java.io.StringWriter(); UserDict.save(w); UserDict.clear(); UserDict.load(w.toString().reader()); "${UserDict.isKnown("nghành")}"
            }
            undo("tiktok: hoàn tác không làm mất kiểu TikTok đã nhớ", "TikTok") {
                t().type("mua ").exact("TikTok TikTok "); t(true).type("mua tiktok <"); UserDict.suggest("tikto", 1).joinToString()
            }
            undo("hoàn tác 5 lần: 'không' không bị học", "không=0 khôgn=0") {
                val e = t(); repeat(5) { e.type("tooi khoogn <. ") }; "không=${UserDict.count("không")} khôgn=${UserDict.count("khôgn")}"
            }
            undo("chữ đã hoàn tác không vào gợi ý", "false") { val e = t(); repeat(3) { e.type("laf nhuwxgn <. ") }; "${UserDict.suggest("nh", 5).contains("nhữgn")}" }
            undo("xoá chữ trước rồi gõ chữ khác: không học cặp sai", "[]") {
                val e = t(); repeat(2) { e.type("anh yeeu <<<<thichs em. ") }; UserDict.next("yêu", 3).toString()
            }
            undo("dời con trỏ: không học cặp không liền nhau", "[]") {
                val e = t(); repeat(2) { e.type("tooi ").moveCursorTo(0).type("banj ").moveCursorTo(e.text.length).type(". ") }; UserDict.next("tôi", 3).toString()
            }
            undo("hoàn tác rồi gõ lại đúng chữ: học 1 lần", "không=1") { t().type("tooi khoogn <<<<<khoong "); "không=${UserDict.count("không")}" }
        }
    }
}

@RunWith(Parameterized::class)
class BatchBTest(private val case: BatchBCase) {
    @Test fun dungMongDoi() {
        assertEquals(case.expected, case.run())
    }

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}") fun cases() = BatchBCases.all
    }
}
