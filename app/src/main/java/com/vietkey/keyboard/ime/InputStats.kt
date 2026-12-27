package com.vietkey.keyboard.ime

import android.content.SharedPreferences

/**
 * Thống kê nhập liệu để kiểm thử trên máy thật (không đổi giao diện, gần như không tốn tài nguyên):
 *  - độ trễ xử lý: từ lúc ngón tay nhấc khỏi phím (thời điểm sự kiện chạm) tới khi bàn phím đã gửi
 *    xong ký tự cho ứng dụng. Phần ứng dụng vẽ chữ lên màn hình nằm ngoài bàn phím, không đo được ở đây;
 *  - số lần chạm có thể nhầm: gõ một chữ cái rồi bấm Xoá ngay (< 1,5 giây);
 *  - số lần chạm sát ranh giới hai phím, số lần ngón tay lăn nhẹ được giữ đúng phím;
 *  - số lần tự sửa và số lần người dùng hoàn tác.
 * Gõ "vkstat" + Space để dán bảng thống kê vào ô nhập, "vkreset" + Space để đo lại từ đầu.
 * Chỉ dùng trên luồng giao diện.
 */
object InputStats {
    /** Mốc chia độ trễ (ms): <2, <4, <8, <16, <32, <64, <128, ≥128. */
    private val EDGES = intArrayOf(2, 4, 8, 16, 32, 64, 128)
    private val keyHist = IntArray(EDGES.size + 1)
    private val spaceHist = IntArray(EDGES.size + 1)
    private var keyCount = 0L; private var keySum = 0L; private var keyMax = 0L
    private var spaceCount = 0L; private var spaceSum = 0L; private var spaceMax = 0L
    private var letters = 0L
    private var quickDeletes = 0L
    private var borderTaps = 0L
    private var rollKept = 0L
    private var autocorrects = 0L
    private var undos = 0L
    private var lastLetterAt = 0L
    private var dirty = false

    // ---- cử chỉ: chạm thường / nhấn giữ / di chuyển
    /** Thời gian giữ ngón tay của lần chạm thường (ms): <100, 100–200, 200–300, 300–380, ≥380. */
    private val TAP_EDGES = longArrayOf(100, 200, 300, 380)
    private val tapHist = IntArray(TAP_EDGES.size + 1)
    private var taps = 0L
    private var hintLong = 0L
    private val hintChars = HashMap<String, Int>()
    /** Khoá cũ của [hintChars]: có thể chứa ký tự gõ trong ô mật khẩu → không bao giờ đọc, luôn xoá khi [load]. */
    private const val LEGACY_HINT_CHARS_KEY = "hc"
    /** Khoá mới: chỉ chứa ký tự ghi khi recordChar = true (ngoài ô mật khẩu). */
    private const val HINT_CHARS_KEY = "hc2"
    private var lpCanceled = 0L
    private var accentOpen = 0L
    private var accentPick = 0L
    private var slides = 0L
    private var deleteAfterHint = 0L
    private var lastHintAt = 0L

    // ---- 5 lần chậm nhất: tách chờ hàng đợi / xử lý / gọi sang app / tính sẵn (chỉ đo, không đổi hành vi)
    private class Slow(val type: KeyType, val total: Long, val queue: Long, val proc: Long, val ipcMs: Float, val precomputed: Int)
    private val slowest = ArrayList<Slow>(6)
    /** Lúc luồng giao diện bắt đầu xử lý sự kiện chạm hiện tại (uptimeMillis). */
    private var handlerStart = 0L
    /** Tổng thời gian gọi sang app (đọc chữ, phải chờ app trả lời) trong sự kiện hiện tại. */
    private var ipcNanos = 0L
    /** Space: kết quả tự sửa đã được tính sẵn ở luồng nền? 1 có · 0 không · -1 không áp dụng. */
    private var precomputed = -1

    /** Gọi ở đầu mỗi sự kiện chạm, trên luồng giao diện. */
    fun beginEvent(now: Long) { handlerStart = now; ipcNanos = 0L; precomputed = -1 }
    fun addIpc(nanos: Long) { ipcNanos += nanos }
    fun precompute(hit: Boolean) { precomputed = if (hit) 1 else 0 }

    private fun bucket(ms: Long): Int { for (i in EDGES.indices) if (ms < EDGES[i]) return i; return EDGES.size }

    /** Ngón tay nhấc lên lúc [upTime] (SystemClock.uptimeMillis), bàn phím xử lý xong lúc [doneTime]. */
    fun keyDone(type: KeyType, upTime: Long, doneTime: Long) {
        if (upTime <= 0L) return
        val ms = (doneTime - upTime).coerceAtLeast(0L)
        if (type == KeyType.SPACE) {
            spaceCount++; spaceSum += ms; if (ms > spaceMax) spaceMax = ms; spaceHist[bucket(ms)]++
        } else {
            keyCount++; keySum += ms; if (ms > keyMax) keyMax = ms; keyHist[bucket(ms)]++
        }
        if (type == KeyType.CHAR) { letters++; lastLetterAt = doneTime }
        if (handlerStart in upTime..doneTime && (slowest.size < 5 || ms > slowest.last().total)) {
            slowest += Slow(type, ms, handlerStart - upTime, doneTime - handlerStart, ipcNanos / 1_000_000f, precomputed)
            slowest.sortByDescending { it.total }
            while (slowest.size > 5) slowest.removeAt(slowest.size - 1)
        }
        dirty = true
    }

    /** Bấm Xoá: ngay sau một chữ cái (< 1,5 giây) → có thể là chạm nhầm; ngay sau ký tự phụ → có thể nhấn giữ nhầm. */
    fun delete(now: Long) {
        if (lastLetterAt > 0L && now - lastLetterAt < 1500L) quickDeletes++
        if (lastHintAt > 0L && now - lastHintAt < 1500L) deleteAfterHint++
        lastLetterAt = 0L
        lastHintAt = 0L
        dirty = true
    }

    /** Lần chạm thường (nhấc tay ra ký tự), giữ ngón tay [heldMs]. */
    fun tap(heldMs: Long) {
        if (heldMs < 0) return
        taps++
        var i = 0
        while (i < TAP_EDGES.size && heldMs >= TAP_EDGES[i]) i++
        tapHist[i]++
        dirty = true
    }
    /** [recordChar] = false (ô mật khẩu): chỉ đếm số lần, không ghi ký tự phụ nào đã được nhập. */
    fun longPressHint(hint: String, now: Long, recordChar: Boolean = true) {
        hintLong++
        if (recordChar) hintChars[hint] = (hintChars[hint] ?: 0) + 1
        lastHintAt = now; lastLetterAt = 0L; dirty = true
    }
    fun longPressCanceled() { lpCanceled++; dirty = true }
    fun accentOpened() { accentOpen++; dirty = true }
    fun accentChosen() { accentPick++; dirty = true }
    fun slideSwitch() { slides++; dirty = true }

    fun borderTap() { borderTaps++; dirty = true }
    fun rollKept() { rollKept++; dirty = true }
    fun autocorrect() { autocorrects++; dirty = true }
    fun undo() { undos++; dirty = true }

    private fun pct(a: Long, b: Long) = if (b <= 0) "0" else String.format("%.1f", 100.0 * a / b)

    private fun percentile(h: IntArray, total: Long, p: Double): String {
        if (total <= 0) return "-"
        val target = total * p
        var acc = 0L
        for (i in h.indices) { acc += h[i]; if (acc >= target) return if (i < EDGES.size) "<${EDGES[i]}ms" else "≥128ms" }
        return "≥128ms"
    }

    fun report(): String = buildString {
        append("[Vie-KeyBoard đo nhập liệu]\n")
        append("Phím: $keyCount lần · TB ${if (keyCount > 0) keySum / keyCount else 0}ms · 95% ${percentile(keyHist, keyCount, 0.95)} · chậm nhất ${keyMax}ms\n")
        append("Space: $spaceCount lần · TB ${if (spaceCount > 0) spaceSum / spaceCount else 0}ms · 95% ${percentile(spaceHist, spaceCount, 0.95)} · chậm nhất ${spaceMax}ms\n")
        append("Phím ký tự (chữ + số + dấu): $letters · xoá ngay sau ký tự (có thể chạm nhầm): $quickDeletes (${pct(quickDeletes, letters)}%)\n")
        append("Chạm sát ranh giới (đếm lúc chạm xuống, xem vkdiag để có tỷ lệ cùng mẫu số): $borderTaps · ngón lăn được giữ đúng phím: $rollKept\n")
        append("Tự sửa: $autocorrects · bị hoàn tác: $undos\n")
        append("Chạm thường: $taps · giữ <100/100–200/200–300/300–380/≥380ms: ${tapHist.joinToString("/")}\n")
        val top = hintChars.entries.sortedByDescending { it.value }.take(3).joinToString(", ") { "${it.key}×${it.value}" }
        append("Nhấn giữ ra ký tự phụ: $hintLong${if (top.isNotEmpty()) " ($top)" else ""} · xoá ngay sau đó: $deleteAfterHint\n")
        append("Nhấn giữ bị huỷ do ngón di chuyển: $lpCanceled\n")
        append("Bảng chọn dấu: mở $accentOpen · chọn $accentPick\n")
        append("Trượt hẳn sang phím khác: $slides")
        if (slowest.isNotEmpty()) {
            append("\n5 lần chậm nhất (tổng = chờ hàng đợi + xử lý; trong xử lý: gọi sang app):")
            for (x in slowest) {
                val name = when (x.type) { KeyType.SPACE -> "Space"; KeyType.DELETE -> "Xoá"; KeyType.CHAR -> "Chữ"; KeyType.ENTER -> "Enter"; else -> x.type.name }
                val pre = when (x.precomputed) { 1 -> " · tính sẵn: có"; 0 -> " · tính sẵn: KHÔNG"; else -> "" }
                append("\n  $name ${x.total}ms = chờ ${x.queue} + xử lý ${x.proc} (gọi app ${String.format("%.1f", x.ipcMs)}ms$pre)")
            }
        }
    }

    fun reset() {
        keyHist.fill(0); spaceHist.fill(0)
        keyCount = 0; keySum = 0; keyMax = 0; spaceCount = 0; spaceSum = 0; spaceMax = 0
        letters = 0; quickDeletes = 0; borderTaps = 0; rollKept = 0; autocorrects = 0; undos = 0
        lastLetterAt = 0; dirty = true
        tapHist.fill(0); taps = 0; hintLong = 0; hintChars.clear(); lpCanceled = 0
        accentOpen = 0; accentPick = 0; slides = 0; deleteAfterHint = 0; lastHintAt = 0
        slowest.clear()
    }

    fun load(sp: SharedPreferences) {
        sp.getString("h", null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.let { v ->
            if (v.size == keyHist.size * 2) { for (i in keyHist.indices) { keyHist[i] = v[i]; spaceHist[i] = v[i + keyHist.size] } }
        }
        keyCount = sp.getLong("kc", 0); keySum = sp.getLong("ks", 0); keyMax = sp.getLong("km", 0)
        spaceCount = sp.getLong("sc", 0); spaceSum = sp.getLong("ss", 0); spaceMax = sp.getLong("sm", 0)
        letters = sp.getLong("l", 0); quickDeletes = sp.getLong("qd", 0); borderTaps = sp.getLong("bt", 0)
        rollKept = sp.getLong("rk", 0); autocorrects = sp.getLong("ac", 0); undos = sp.getLong("un", 0)
        sp.getString("th", null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.let { v ->
            if (v.size == tapHist.size) for (i in tapHist.indices) tapHist[i] = v[i]
        }
        taps = sp.getLong("tp", 0); hintLong = sp.getLong("hl", 0); lpCanceled = sp.getLong("lc", 0)
        accentOpen = sp.getLong("ao", 0); accentPick = sp.getLong("ap", 0); slides = sp.getLong("sw", 0)
        deleteAfterHint = sp.getLong("dh", 0)
        hintChars.clear()
        // Chỉ xoá riêng danh sách ký tự phụ của bản cũ (cả trên bộ nhớ máy); mọi bộ đếm khác giữ nguyên
        if (sp.contains(LEGACY_HINT_CHARS_KEY)) sp.edit().remove(LEGACY_HINT_CHARS_KEY).apply()
        sp.getString(HINT_CHARS_KEY, null)?.split('\u0001')?.forEach { e ->
            val i = e.lastIndexOf('\u0002'); if (i > 0) e.substring(i + 1).toIntOrNull()?.let { hintChars[e.substring(0, i)] = it }
        }
    }

    fun save(sp: SharedPreferences) {
        if (!dirty) return
        dirty = false
        sp.edit()
            .putString("h", (keyHist + spaceHist).joinToString(","))
            .putLong("kc", keyCount).putLong("ks", keySum).putLong("km", keyMax)
            .putLong("sc", spaceCount).putLong("ss", spaceSum).putLong("sm", spaceMax)
            .putLong("l", letters).putLong("qd", quickDeletes).putLong("bt", borderTaps)
            .putLong("rk", rollKept).putLong("ac", autocorrects).putLong("un", undos)
            .putString("th", tapHist.joinToString(","))
            .putLong("tp", taps).putLong("hl", hintLong).putLong("lc", lpCanceled)
            .putLong("ao", accentOpen).putLong("ap", accentPick).putLong("sw", slides).putLong("dh", deleteAfterHint)
            .putString(HINT_CHARS_KEY, hintChars.entries.joinToString("\u0001") { "${it.key}\u0002${it.value}" })
            .apply()
    }
}
