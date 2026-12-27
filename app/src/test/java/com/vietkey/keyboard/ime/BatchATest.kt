package com.vietkey.keyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Đợt A: "off", viết tắt và thương hiệu, VIẾT HOA, hoàn tác sau dấu câu, gõ tắt, nhớ kiểu viết hoa. '<' = Xoá. */
@RunWith(Parameterized::class)
class BatchATest(private val case: DeleteCase) {
    @Test fun dungMongDoi() = assertEquals(case.expected, case.run())

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<DeleteCase> = buildList {
            for (region in listOf(true, false)) {
                val mode = if (region) "composing" else "sửa trực tiếp"
                fun t(keep: Boolean = false) = Typist(FakeEditor(reportsRegion = region), keepUserDict = keep)
                fun c(name: String, expected: String, run: () -> String) { add(DeleteCase("$name | $mode", expected, run)) }
                fun s(keys: String, expected: String) = c(keys, expected) { t().type(keys).text }
                /** Đúng hoa thường như viết, sau "Tôi ". */
                fun m(keys: String, expected: String) = c("giữa câu $keys", "Tôi $expected") { t().type("tooi ").exact(keys).text }

                // ---- off
                s("tooi off ", "Tôi off "); s("nay shop off nhes ", "Nay shop off nhé "); s("off ", "Off "); s("turn off ", "Turn off "); s("tooi off, ", "Tôi off, ")
                m("OFF ", "OFF ")
                c("máy đã học 'of' vẫn ra off", "Tôi off ") { t(); repeat(9) { UserDict.learn("of", "tôi") }; t(true).type("tooi off ").text }
                s("one off ", "One of "); s("because off ", "Because of ")
                // bỏ dấu bằng cách gõ lặp phím: như cũ
                for ((k, w) in listOf("ass" to "as", "maxx" to "max", "boxx" to "box", "taxx" to "tax", "losses" to "loses"))
                    s("tooi $k ", "Tôi $w ")

                // ---- viết tắt, thương hiệu
                for (w in listOf("kpi", "sony", "hashtag", "abc", "vat", "api", "cpu", "vlog", "dell", "nike", "asus", "coca", "vinfast", "spotify", "usb", "pdf", "voucher", "freeship")) {
                    s("tooi $w ", "Tôi $w ")
                    val cap = w.replaceFirstChar { it.uppercaseChar() }
                    s("$w ", "$cap "); m("$cap ", "$cap "); m("${w.uppercase()} ", "${w.uppercase()} ")
                }
                for (w in listOf("ios17", "sony7", "asus5", "kpi2")) s("tooi $w ", "Tôi $w ")
                c("asus: học đúng chữ", "asus=1 aus=0") { t().type("tooi asus "); "asus=${UserDict.count("asus")} aus=${UserDict.count("aus")}" }
                c("kpi: ô giữa không in đậm", "false") { "${"*" in t().type("tooi kpi").bar()}" }
                // tên trùng cách gõ chữ Việt: viết thường là chữ Việt, viết hoa giữa câu là tên nếu chữ Việt đó ít gặp hoặc gõ khác thường
                for ((k, w) in listOf("visa" to "vía", "laos" to "láo", "moon" to "môn", "vans" to "ván", "rust" to "rút")) s("tooi $k ", "Tôi $w ")
                m("Visa ", "Visa "); m("Sana ", "Sana "); m("Omo ", "Omo "); m("Mars ", "Mars ")
                c("Cách Rút Tiền", "Cách Rút Tiền ") { t().exact("Cachs Rust Tieenf ").text }
                c("Bài Môn Toán", "Bài Môn Toán ") { t().exact("Baif Moon Toans ").text }
                c("CÁCH RÚT TIỀN", "CÁCH RÚT TIỀN ") { t().exact("CACHS RUTS TIEENF ").text }
                c("RẤT LÁO", "RẤT LÁO ") { t().exact("RAATS LAOS ").text }

                s("tooi cod ", "Tôi có ") // trượt phím s: không được coi là "COD"
                // ---- VIẾT HOA cả chữ, gõ đảo / thừa phím
                m("KHOOGN ", "KHÔNG "); m("THUOWNGG ", "THƯƠNG "); m("NHUWNXG ", "NHỮNG ")
                for (w in listOf("BIDV", "COOP", "ZOOM", "VNPT", "TPBANK", "GOOGLE", "FPT")) m("$w ", "$w ")

                // ---- hoàn tác sau dấu câu
                for (p in listOf(",", ".", "?", "!")) s("tooi khoogn$p<", "Tôi khôgn")
                s("tooi khoogn, ", "Tôi không, "); s("tooi khoogn,<<", "Tôi khôg"); s("tooi khoong,<", "Tôi không")
                s("tooi khoogn , <", "Tôi không,"); s("tooi khoogn,<, awn ", "Tôi khôgn, ăn ")

                // ---- gõ tắt
                s("uoongs cf ", "Uống cafe "); s("uoongs cf < ", "Uống cf "); s("uoongs cf < cf ", "Uống cf cafe ")
                s("tooi dc ", "Tôi được "); s("dc ", "Được ")
                c("Washington DC", "Washington DC ") { t().exact("Washington DC ").text }
                c("TÔI DC", "TÔI Được ") { t().exact("TOOI DC ").text }

                // ---- nhớ kiểu viết hoa
                c("KHÔNG viết hoa không bị nhớ", "không") { t().exact("KHOONG KHOONG KHOONG "); UserDict.suggest("kh", 1).joinToString() }
                c("CCCD vẫn nhớ kiểu viết hoa", "CCCD") { t().exact("soos CCCD CCCD "); UserDict.suggest("ccc", 1).joinToString() }
                c("dữ liệu cũ đã nhớ 'KHÔNG'", "không") { t(); UserDict.load("W\tkhông\t9\nC\tkhông\tKHÔNG\n".reader()); UserDict.suggest("kh", 1).joinToString() }
            }
        }
    }
}
