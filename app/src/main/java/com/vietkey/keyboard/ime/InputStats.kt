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
        dirty = true
    }

    /** Bấm Xoá: ngay sau một chữ cái (< 1,5 giây) → có thể là chạm nhầm. */
    fun delete(now: Long) {
        if (lastLetterAt > 0L && now - lastLetterAt < 1500L) quickDeletes++
        lastLetterAt = 0L
        dirty = true
    }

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
        append("Chữ cái: $letters · xoá ngay sau chữ (có thể chạm nhầm): $quickDeletes (${pct(quickDeletes, letters)}%)\n")
        append("Chạm sát ranh giới: $borderTaps (${pct(borderTaps, letters)}%) · ngón lăn được giữ đúng phím: $rollKept\n")
        append("Tự sửa: $autocorrects · bị hoàn tác: $undos")
    }

    fun reset() {
        keyHist.fill(0); spaceHist.fill(0)
        keyCount = 0; keySum = 0; keyMax = 0; spaceCount = 0; spaceSum = 0; spaceMax = 0
        letters = 0; quickDeletes = 0; borderTaps = 0; rollKept = 0; autocorrects = 0; undos = 0
        lastLetterAt = 0; dirty = true
    }

    fun load(sp: SharedPreferences) {
        sp.getString("h", null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.let { v ->
            if (v.size == keyHist.size * 2) { for (i in keyHist.indices) { keyHist[i] = v[i]; spaceHist[i] = v[i + keyHist.size] } }
        }
        keyCount = sp.getLong("kc", 0); keySum = sp.getLong("ks", 0); keyMax = sp.getLong("km", 0)
        spaceCount = sp.getLong("sc", 0); spaceSum = sp.getLong("ss", 0); spaceMax = sp.getLong("sm", 0)
        letters = sp.getLong("l", 0); quickDeletes = sp.getLong("qd", 0); borderTaps = sp.getLong("bt", 0)
        rollKept = sp.getLong("rk", 0); autocorrects = sp.getLong("ac", 0); undos = sp.getLong("un", 0)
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
            .apply()
    }
}
