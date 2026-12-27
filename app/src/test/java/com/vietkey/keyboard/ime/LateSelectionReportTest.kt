package com.vietkey.keyboard.ime

import android.os.SystemClock
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * N1: mất chữ đã gõ phía trước con trỏ khi ứng dụng báo vị trí con trỏ / vùng soạn TRỄ.
 *
 * Báo cáo của lần bấm Space ("không có vùng soạn") tới sau khi người dùng đã gõ chữ đầu của từ mới. Bàn phím hiểu nhầm là
 * ứng dụng không giữ vùng soạn (VietKeyIME.onUpdateSelection → directMode) rồi xoá nhầm chữ đứng TRƯỚC vùng soạn.
 *
 * Mọi phím đi qua VietKeyIME thật. Ô nhập giả lập ([FakeEditor]) xoá như BaseInputConnection của Android: bỏ qua vùng soạn.
 * Kết quả mong đợi ghi cứng trong từng ca. FAIL = N1 chưa được sửa. Độ trễ là giả định, không phải số đo trên máy thật.
 */
@RunWith(Parameterized::class)
class LateSelectionReportTest(private val case: LateCase) {

    @Test fun khongMatChuPhiaTruoc() {
        val app = LateApp(case.lateMs, case.reportsRegion, case.existing)
        case.steps(app)
        app.settle()
        val problems = app.deleteProblems + describe(case.expected, app.text)
        if (problems.isNotEmpty()) {
            fail("mong đợi '${case.expected}', thực tế '${app.text}': ${problems.joinToString("; ")}")
        }
    }

    /** Nói rõ hỏng kiểu gì, để không lẫn "xoá đúng 1 ký tự" với "xoá nhầm chữ phía trước". */
    private fun describe(expected: String, actual: String): List<String> {
        if (expected == actual) return emptyList()
        val out = ArrayList<String>()
        val spaces = expected.count { it == ' ' } - actual.count { it == ' ' }
        if (spaces > 0) out += "mất $spaces dấu cách"
        val letters = expected.count { it != ' ' } - actual.count { it != ' ' }
        if (letters > 0) out += "mất $letters chữ cái ngoài ý muốn"
        if (letters < 0) out += "thừa ${-letters} chữ cái"
        if (out.isEmpty()) out += "sai nội dung"
        return out
    }

    companion object {
        /** Nhịp gõ: thời gian giữa hai phím liên tiếp. */
        private val RHYTHMS = listOf("nhanh 60ms" to 60L, "thường 150ms" to 150L)
        private val DELAYS = listOf(0L, 50L, 80L, 120L, 200L)

        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases(): List<LateCase> = buildList {
            for ((rhythm, gap) in RHYTHMS) for (late in DELAYS) {
                fun add(id: String, title: String, expected: String, steps: (LateApp) -> Unit) =
                    add(LateCase("$id | $rhythm | trễ ${late}ms | $title", expected, late, steps = steps))

                add("A1", "từ mới sau Space", "Anh yeu") { it.type("anh yeu", gap) }
                add("A2", "nhiều từ liền nhau", "Xin chào các bạn") { it.type("xin chaof cacs banj", gap) }
                add("B1", "Xoá 1 lần sau chữ đầu của từ mới", "Anh ") { it.type("anh y<", gap) }
                add("B2", "Xoá 1 lần giữa từ mới", "Anh ye") { it.type("anh yeu<", gap) }
                add("B3", "Xoá 1 lần, chữ có dấu", "Hạnh phú") { it.type("hanhj phucs<", gap) }
                // câu nền gõ thật chậm (1 giây/phím) và chờ báo cáo xong → nhóm C chỉ đo phần sau khi dời con trỏ
                add("C1", "dời con trỏ vào giữa câu, Xoá 1 lần", "Anh mu em") {
                    it.type("anh mua em", 1000); it.settle(); it.tapAt(7); it.type("<", gap)
                }
                add("C2", "dời con trỏ, chèn chữ, Xoá 1 lần", "Anh ramua em") {
                    it.type("anh mua em", 1000); it.settle(); it.tapAt(4); it.type("rat<", gap)
                }
                add("C3", "dời con trỏ, chèn Space + từ mới, Xoá 1 lần", "Anh ra mua em") {
                    it.type("anh mua em", 1000); it.settle(); it.tapAt(3); it.type(" rat<", gap)
                }
            }
            // Đúng thứ tự gây lỗi, không phụ thuộc mili giây: báo cáo của Space tới sau khi gõ trọn từ mới, ngay trước lần Xoá
            add(LateCase("D1 | báo cáo của Space tới ngay trước lần Xoá | hạnh phúc", "Hạnh phú", LateApp.HOLD) {
                it.type("hanhj ", 100); it.type("phucs", 100); it.deliverOldestAfterSpace(); it.type("<", 100)
            })
            // Ứng dụng thật sự KHÔNG báo vùng soạn (lý do directMode tồn tại): bản sửa N1 không được làm hỏng
            for (late in listOf(0L, 200L)) {
                add(LateCase("E1 | nhanh 60ms | trễ ${late}ms | ứng dụng không báo vùng soạn, nhiều từ", "Xin chào các bạn", late, reportsRegion = false) {
                    it.type("xin chaof cacs banj", 60)
                })
                add(LateCase("E2 | nhanh 60ms | trễ ${late}ms | ứng dụng không báo vùng soạn, Xoá 1 lần", "Hạnh phú", late, reportsRegion = false) {
                    it.type("hanhj phucs<", 60)
                })
                add(LateCase("E3 | nhanh 60ms | trễ ${late}ms | ứng dụng không báo vùng soạn, ô có sẵn chữ", "Xin chào bạn", late, "Xin chào ", false) {
                    it.type("banj", 60)
                })
            }
        }
    }
}

class LateCase(
    val name: String,
    /** Nội dung ĐÚNG mong muốn của ô nhập. */
    val expected: String,
    /** Ứng dụng báo lại con trỏ / vùng soạn sau bao nhiêu mili giây. */
    val lateMs: Long,
    /** Chữ đã có sẵn trong ô trước khi mở bàn phím. */
    val existing: String = "",
    val reportsRegion: Boolean = true,
    val steps: (LateApp) -> Unit,
) {
    override fun toString() = name
}

/**
 * Ứng dụng giả lập: nhận chữ ngay, nhưng báo [VietKeyIME.onUpdateSelection] trễ [lateMs], đúng thứ tự.
 * Mỗi báo cáo chụp trạng thái ô nhập tại lúc phím được xử lý, nên khi tới nơi có thể đã CŨ so với chữ đang gõ.
 */
class LateApp(private val lateMs: Long, private val reportsRegion: Boolean, existing: String) {
    private class Report(val at: Long, val cursor: Int, val start: Int, val end: Int, val afterSpace: Boolean)

    private val editor = FakeEditor(reportsRegion).also { if (existing.isNotEmpty()) it.connection.commitText(existing, 1) }
    private val ime = Typist::class.java.getDeclaredField("ime").apply { isAccessible = true }.get(Typist(editor)) as VietKeyIME
    private val queue = ArrayDeque<Report>()
    private var reported: List<Int> = emptyList()

    val text: String get() = editor.text
    /** Lần Xoá nào lấy đi khác đúng 1 ký tự ngay trước con trỏ. */
    val deleteProblems = ArrayList<String>()

    init { changed(false); settle() }

    fun type(keys: String, gapMs: Long) {
        for (c in keys) {
            pass(gapMs)
            when (c) {
                ' ' -> ime.onKey(Key(KeyCodes.SPACE, "", KeyType.SPACE))
                '<' -> {
                    val before = editor.text
                    val at = editor.cursor
                    ime.onKey(Key(KeyCodes.DELETE, "", KeyType.DELETE))
                    val want = before.removeRange(at - 1, at)
                    if (editor.text != want) deleteProblems += "một lần Xoá đổi '$before' thành '${editor.text}', đúng phải là '$want'"
                }
                else -> ime.onKey(Key.char(c.toString()))
            }
            changed(c == ' ')
        }
    }

    /** Bấm gợi ý / bấm ⇧ bằng đúng đường của bàn phím thật. */
    fun tapSuggestion(word: String, gapMs: Long) { pass(gapMs); ime.onSuggestionClicked(word); changed(false) }
    fun press(key: Key, gapMs: Long) { pass(gapMs); ime.onKey(key); changed(false) }
    fun shift(gapMs: Long) { pass(gapMs); ime.onKey(Key(KeyCodes.SHIFT, "", KeyType.SHIFT)) }

    /** Người dùng chạm để dời con trỏ, rồi mới gõ tiếp (nửa giây, chậm hơn mọi độ trễ trong bộ test). */
    fun tapAt(pos: Int) {
        pass(500)
        editor.cursor = pos
        changed(false)
        pass(500)
    }

    /** Chờ tới khi ứng dụng báo hết. */
    fun settle() { if (lateMs == HOLD) deliver(Long.MAX_VALUE) else repeat(5) { pass(lateMs + 1) } }

    /** Chỉ chuyển các báo cáo tới hết lần Space gần nhất; báo cáo của các phím sau đó vẫn chưa tới. */
    fun deliverOldestAfterSpace() {
        val last = queue.indexOfLast { it.afterSpace }
        repeat(last + 1) { send(queue.removeFirst()) }
    }

    private fun pass(ms: Long) {
        val until = SystemClock.now + ms
        if (lateMs != HOLD) deliver(until)
        SystemClock.now = until
    }

    private fun deliver(until: Long) {
        while (queue.isNotEmpty() && queue.first().at <= until) {
            val r = queue.removeFirst()
            if (r.at > SystemClock.now && r.at != Long.MAX_VALUE) SystemClock.now = r.at
            send(r)
            changed(false) // bàn phím phản ứng (vd. kết thúc vùng soạn) → ứng dụng lại phải báo
        }
    }

    private fun send(r: Report) = ime.onUpdateSelection(0, 0, r.cursor, r.cursor, r.start, r.end)

    private fun changed(afterSpace: Boolean) {
        val now = listOf(editor.cursor, if (reportsRegion) editor.regionStart else -1, if (reportsRegion) editor.regionEnd else -1)
        if (now == reported) return
        reported = now
        queue.addLast(Report(if (lateMs == HOLD) Long.MAX_VALUE else SystemClock.now + lateMs, now[0], now[1], now[2], afterSpace))
        if (lateMs == 0L) deliver(SystemClock.now)
    }

    companion object {
        /** Giữ mọi báo cáo lại tới khi test cho phép. */
        const val HOLD = -1L
    }
}
