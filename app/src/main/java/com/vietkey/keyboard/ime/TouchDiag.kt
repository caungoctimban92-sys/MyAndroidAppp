package com.vietkey.keyboard.ime

import android.content.SharedPreferences

/**
 * Chẩn đoán cảm ứng Giai đoạn 1 (gõ "vkdiag" + Space để dán báo cáo, "vkreset" xoá cùng vkstat/vktouch).
 *
 * CHỈ ĐẾM SỐ: không lưu chữ người dùng gõ, không lưu thứ tự phím. Ngoài bộ đếm, chỉ lưu
 *  - cặp "phím chạm xuống → phím cuối" (chỉ chữ cái đã chốt, gộp thành số lần, tối đa [MAX_PAIRS] cặp);
 *  - nhãn màn hình (độ phân giải gốc của tấm màn đang bật + dọc/ngang).
 * Ô mật khẩu ([sensitive]): chỉ tăng bộ đếm số, không ghi cặp phím; TouchLog và ký tự phụ của vkstat cũng không ghi.
 *
 * Mỗi lần chạm được chấp nhận kết thúc bằng ĐÚNG MỘT kết quả cuối (xem [TERMINAL]), nên
 * "Sự kiện chạm xuống" = tổng các kết quả cuối (+ tối đa 1 lần chạm đang diễn ra) → tự kiểm tra đếm trùng / bỏ sót.
 * Chỉ dùng trên luồng giao diện. Không đổi hành vi bàn phím.
 */
object TouchDiag {
    enum class M(val key: String) {
        // ---- sự kiện chạm xuống (ACTION_DOWN + ACTION_POINTER_DOWN, kể cả lần bị lọc)
        TOUCH_DOWN("td"),
        // ---- kết quả cuối của mỗi lần chạm (loại trừ nhau)
        FILTER_CHATTER("fc"), FILTER_SPLIT("fs"), NO_KEY("nk"),
        TAP_LETTER("tl"), TAP_OTHER_CHAR("to"), TAP_SPACE("ts"), TAP_ENTER("te"), TAP_OTHER("tx"),
        BS_DOWN("bd"), SLID_TO_BS("sb"),
        HINT_LP("hl"), EMOJI_LP("el"), SPACE_LP("sl"),
        ACCENT_PICK_DEFAULT("ad"), ACCENT_PICK_MOVED("am"), ACCENT_CANCEL("ac"),
        SPACE_SWIPE("sw"), CANCELED("ca"), INTERRUPTED("in"), UNCLASSIFIED("uc"),
        // ---- số liệu phụ (không phải kết quả cuối)
        ACCENT_OPEN("ao"),
        KEY_SWITCHED("ks"), MISSED_UP("mu"),
        BORDER_DOWN("bo"), BORDER_LETTER_TAP("bt"), BORDER_ALT_CHOSEN("ba"),
        BS_REPEAT("br"),
        // thời gian giữ Xoá: CHỈ các lần nhấc tay thật (ACTION_UP / POINTER_UP)
        BS_HOLD_LT420("h0"), BS_HOLD_420_1000("h1"), BS_HOLD_1000_2000("h2"), BS_HOLD_GE2000("h3"), BS_HOLD_MS("hm"),
        // các lần giữ Xoá kết thúc KHÔNG phải do nhấc tay → đếm riêng, không đưa vào thời gian giữ
        BS_END_OTHER("eo"), BS_END_MISSED("em"), BS_END_CANCEL("ec"), BS_END_HIDDEN("bi"),
        DEL_AFTER_ACCENT("da"),
    }

    /** Lần chạm kết thúc vì đâu. Do KeyboardView đặt ngay trước khi gọi releaseActive / cancelAllTouches. */
    enum class End {
        UP,           // ACTION_UP / ACTION_POINTER_UP của đúng ngón đang theo dõi
        OTHER_FINGER, // ACTION_POINTER_DOWN: ngón khác chạm, ngón cũ được chốt
        MISSED_UP,    // ACTION_DOWN mới trong khi lần chạm cũ chưa nhận UP
        CANCEL,       // ACTION_CANCEL
        HIDDEN,       // bàn phím bị ẩn / view rời cửa sổ (cancelAllTouches)
    }

    /** Kết quả cuối: mỗi lần chạm xuống được tính vào đúng một mục này. */
    private val TERMINAL: Set<M> = java.util.EnumSet.of(
        M.FILTER_CHATTER, M.FILTER_SPLIT, M.NO_KEY,
        M.TAP_LETTER, M.TAP_OTHER_CHAR, M.TAP_SPACE, M.TAP_ENTER, M.TAP_OTHER,
        M.BS_DOWN, M.SLID_TO_BS, M.HINT_LP, M.EMOJI_LP, M.SPACE_LP,
        M.ACCENT_PICK_DEFAULT, M.ACCENT_PICK_MOVED, M.ACCENT_CANCEL,
        M.SPACE_SWIPE, M.CANCELED, M.INTERRUPTED, M.UNCLASSIFIED,
    )

    /** Tổng số nhóm màn hình, GỒM nhóm [OTHER_SCREEN] luôn được chừa sẵn. */
    private const val MAX_SCREENS = 6
    private const val MAX_PAIRS = 60
    private const val SAVE_EVERY = 200
    private const val OTHER_SCREEN = "khác"
    private const val UNKNOWN_SCREEN = "chưa rõ"
    /** Bấm Xoá trong khoảng này sau khi chọn từ bảng dấu → có thể là chọn dấu ngoài ý muốn. */
    private const val DELETE_AFTER_MS = 1500L

    private val total = LongArray(M.entries.size)
    private val byScreen = LinkedHashMap<String, LongArray>()
    private val pairs = HashMap<String, Long>()
    private var screen = UNKNOWN_SCREEN
    private var lastAccentPickAt = 0L
    private var sinceSave = 0
    private var dirty = false

    /** Ô nhập hiện tại là ô mật khẩu → chỉ đếm số. IME đặt ở onStartInputView, xoá ở onFinishInputView. */
    var sensitive = false

    /** IME đăng ký: ghi bền vkstat + vkdiag. Bàn phím gọi định kỳ (sau [SAVE_EVERY] lần chạm), ngoài sự kiện chạm. */
    var saver: (() -> Unit)? = null

    fun setScreen(tag: String) { screen = tag }

    /** Nhóm của màn hình hiện tại: tối đa [MAX_SCREENS] − 1 nhóm riêng, phần còn lại vào [OTHER_SCREEN]. */
    private fun bucket(): LongArray {
        byScreen[screen]?.let { return it }
        val named = byScreen.keys.count { it != OTHER_SCREEN }
        val name = if (screen == OTHER_SCREEN || named >= MAX_SCREENS - 1) OTHER_SCREEN else screen
        return byScreen.getOrPut(name) { LongArray(M.entries.size) }
    }

    fun add(m: M, n: Long = 1L) {
        total[m.ordinal] += n
        bucket()[m.ordinal] += n
        dirty = true
        if (m in TERMINAL) sinceSave++
    }

    /** Đến lúc ghi định kỳ? (đặt lại bộ đếm). */
    fun takeSaveDue(): Boolean {
        if (sinceSave < SAVE_EVERY) return false
        sinceSave = 0
        return true
    }

    // ---- sự kiện có thời gian
    fun accentPicked(moved: Boolean, now: Long) {
        add(if (moved) M.ACCENT_PICK_MOVED else M.ACCENT_PICK_DEFAULT)
        lastAccentPickAt = now
    }

    fun backspaceDown(now: Long) {
        add(M.BS_DOWN)
        if (lastAccentPickAt > 0L && now - lastAccentPickAt < DELETE_AFTER_MS) add(M.DEL_AFTER_ACCENT)
        lastAccentPickAt = 0L
    }

    /**
     * Kết thúc một lần giữ Xoá (đã chạm xuống ĐÚNG phím Xoá). [heldMs] = thời điểm sự kiện kết thúc − thời điểm chạm xuống.
     * Chỉ lần nhấc tay thật ([End.UP]) mới vào biểu đồ thời gian giữ; các kiểu kết thúc khác đếm riêng.
     */
    fun backspaceUp(heldMs: Long, repeats: Int, end: End) {
        if (repeats > 0) add(M.BS_REPEAT, repeats.toLong())
        when (end) {
            End.UP -> {
                val h = heldMs.coerceAtLeast(0L)
                add(when { h < 420L -> M.BS_HOLD_LT420; h < 1000L -> M.BS_HOLD_420_1000; h < 2000L -> M.BS_HOLD_1000_2000; else -> M.BS_HOLD_GE2000 })
                add(M.BS_HOLD_MS, h)
            }
            End.OTHER_FINGER -> add(M.BS_END_OTHER)
            End.MISSED_UP -> add(M.BS_END_MISSED)
            End.CANCEL -> add(M.BS_END_CANCEL)
            End.HIDDEN -> add(M.BS_END_HIDDEN)
        }
    }

    /** Chạm chữ cái đã chốt nhưng phím cuối khác phím lúc chạm xuống. Không ghi ở ô mật khẩu. */
    fun keyPair(downLabel: String, finalLabel: String) {
        if (sensitive) return
        val k = "${downLabel.lowercase()}→${finalLabel.lowercase()}"
        val cur = pairs[k]
        if (cur == null && pairs.size >= MAX_PAIRS) return
        pairs[k] = (cur ?: 0L) + 1L
        dirty = true
    }

    // ---- báo cáo
    private fun pct(a: Long, b: Long) = if (b <= 0) "0" else String.format("%.1f", 100.0 * a / b)

    private fun section(v: LongArray, full: Boolean): String = buildString {
        fun g(m: M) = v[m.ordinal]
        val taps = g(M.TAP_LETTER) + g(M.TAP_OTHER_CHAR) + g(M.TAP_SPACE) + g(M.TAP_ENTER) + g(M.TAP_OTHER)
        val presses = taps + g(M.BS_DOWN) + g(M.HINT_LP) + g(M.EMOJI_LP) + g(M.SPACE_LP) + g(M.ACCENT_PICK_DEFAULT) + g(M.ACCENT_PICK_MOVED)
        val terminal = TERMINAL.sumOf { g(it) }
        append("Sự kiện chạm xuống: ${g(M.TOUCH_DOWN)} · lần nhấn có kết quả: $presses\n")
        append("Chạm thường: chữ cái ${g(M.TAP_LETTER)} · số/dấu ${g(M.TAP_OTHER_CHAR)} · Space ${g(M.TAP_SPACE)} · Enter ${g(M.TAP_ENTER)} · phím khác ${g(M.TAP_OTHER)}\n")
        append("Ranh giới (chữ cái đã chốt, cùng mẫu số): ${g(M.BORDER_LETTER_TAP)}/${g(M.TAP_LETTER)} (${pct(g(M.BORDER_LETTER_TAP), g(M.TAP_LETTER))}%) · từ điển đổi sang phím bên cạnh ${g(M.BORDER_ALT_CHOSEN)}\n")
        append("Đổi phím so với lúc chạm xuống: ${g(M.KEY_SWITCHED)} · trượt sang Xoá (không có tác dụng) ${g(M.SLID_TO_BS)}\n")
        append("Huỷ (CANCEL) ${g(M.CANCELED)} · ngắt do ẩn hoặc dựng lại bàn phím ${g(M.INTERRUPTED)} · không trúng phím ${g(M.NO_KEY)} · thiếu ACTION_UP ${g(M.MISSED_UP)} · chưa phân loại ${g(M.UNCLASSIFIED)}\n")
        append("Lọc nhiễu: nhấc–chạm lại ${g(M.FILTER_CHATTER)} · ngón thứ hai sát bên ${g(M.FILTER_SPLIT)}\n")
        val holds = g(M.BS_HOLD_LT420) + g(M.BS_HOLD_420_1000) + g(M.BS_HOLD_1000_2000) + g(M.BS_HOLD_GE2000)
        append("Xoá: chạm ${g(M.BS_DOWN)} · xoá lặp ${g(M.BS_REPEAT)}\n")
        append("Xoá – nhấc tay: $holds · giữ <420/420–1000/1000–2000/≥2000ms: ${g(M.BS_HOLD_LT420)}/${g(M.BS_HOLD_420_1000)}/${g(M.BS_HOLD_1000_2000)}/${g(M.BS_HOLD_GE2000)}")
        append(" · giữ TB ${if (holds > 0) g(M.BS_HOLD_MS) / holds else 0}ms\n")
        append("Xoá – kết thúc không do nhấc tay: ngón khác chạm ${g(M.BS_END_OTHER)} · thiếu ACTION_UP ${g(M.BS_END_MISSED)} · CANCEL ${g(M.BS_END_CANCEL)} · ẩn hoặc dựng lại bàn phím ${g(M.BS_END_HIDDEN)}\n")
        append("Nhấn giữ: ký tự phụ ${g(M.HINT_LP)} · Space (bảng chọn bàn phím) ${g(M.SPACE_LP)} · Emoji ${g(M.EMOJI_LP)}\n")
        append("Bảng dấu: mở ${g(M.ACCENT_OPEN)} · chọn mục mặc định ${g(M.ACCENT_PICK_DEFAULT)} · chọn mục khác ${g(M.ACCENT_PICK_MOVED)} · huỷ ${g(M.ACCENT_CANCEL)} · xoá ngay sau khi chọn ${g(M.DEL_AFTER_ACCENT)}\n")
        append("Vuốt Space: ${g(M.SPACE_SWIPE)}")
        if (full) {
            val diff = g(M.TOUCH_DOWN) - terminal
            append("\nKiểm tra đếm: chạm xuống − tổng kết quả = $diff (bình thường 0, hoặc 1 nếu đang chạm)")
        }
    }

    fun report(): String = buildString {
        append("[Vie-KeyBoard chẩn đoán cảm ứng]\n")
        append("Màn hình hiện tại: $screen\n")
        append(section(total, full = true))
        if (pairs.isNotEmpty()) {
            append("\nPhím chạm xuống → phím cuối (chữ cái, nhiều nhất): ")
            append(pairs.entries.sortedByDescending { it.value }.take(12).joinToString(", ") { "${it.key}×${it.value}" })
        }
        for ((name, v) in byScreen) {
            append("\n\n— Màn hình $name —\n")
            append(section(v, full = false))
        }
    }.trimEnd()

    fun reset() {
        total.fill(0L); byScreen.clear(); pairs.clear()
        lastAccentPickAt = 0L; sinceSave = 0; dirty = true
    }

    // ---- lưu bền: theo tên chỉ số → thêm/bớt chỉ số về sau không làm hỏng dữ liệu cũ
    private fun encode(v: LongArray) = M.entries.filter { v[it.ordinal] != 0L }.joinToString(",") { "${it.key}=${v[it.ordinal]}" }

    private fun decode(s: String?, into: LongArray) {
        if (s.isNullOrEmpty()) return
        val byKey = M.entries.associateBy { it.key }
        for (part in s.split(',')) {
            val i = part.indexOf('=')
            if (i <= 0) continue
            val m = byKey[part.substring(0, i)] ?: continue
            part.substring(i + 1).toLongOrNull()?.let { into[m.ordinal] = it }
        }
    }

    /** Nạp dữ liệu cũ. Nhóm màn hình vượt giới hạn (hoặc nhóm "khác" cũ) được CỘNG DỒN vào [OTHER_SCREEN]. */
    fun load(sp: SharedPreferences) {
        runCatching {
            total.fill(0L); byScreen.clear(); pairs.clear()
            decode(sp.getString("t", null), total)
            val other = LongArray(M.entries.size)
            var hasOther = false
            sp.getString("s", null)?.split('\u0001')?.forEach { e ->
                val i = e.indexOf('\u0002')
                if (i <= 0) return@forEach
                val name = e.substring(0, i)
                val v = LongArray(M.entries.size).also { decode(e.substring(i + 1), it) }
                if (name == OTHER_SCREEN || byScreen.size >= MAX_SCREENS - 1 || byScreen.containsKey(name)) {
                    for (k in v.indices) other[k] += v[k]
                    hasOther = true
                } else byScreen[name] = v
            }
            if (hasOther) byScreen[OTHER_SCREEN] = other
            sp.getString("p", null)?.split('\u0001')?.forEach { e ->
                val i = e.lastIndexOf('\u0002')
                if (i > 0 && pairs.size < MAX_PAIRS) e.substring(i + 1).toLongOrNull()?.let { pairs[e.substring(0, i)] = it }
            }
        }.onFailure { total.fill(0L); byScreen.clear(); pairs.clear() }
        dirty = false
    }

    fun save(sp: SharedPreferences) {
        if (!dirty) return
        dirty = false
        sp.edit()
            .putString("t", encode(total))
            .putString("s", byScreen.entries.joinToString("\u0001") { "${it.key}\u0002${encode(it.value)}" })
            .putString("p", pairs.entries.joinToString("\u0001") { "${it.key}\u0002${it.value}" })
            .apply()
    }
}
