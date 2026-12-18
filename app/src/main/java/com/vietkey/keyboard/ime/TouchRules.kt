package com.vietkey.keyboard.ime

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Quy tắc phân biệt cử chỉ khi chạm phím (thuần Kotlin, dùng chung cho KeyboardView và kiểm thử tự động).
 *
 *  - Lăn ngón tay nhẹ lúc gõ nhanh: vẫn giữ đúng phím ban đầu (không ra chữ bên cạnh).
 *  - Ngón tay đã di chuyển rõ ràng (vượt ngưỡng chạm chuẩn của Android) trước khi đủ thời gian nhấn giữ:
 *    đó là lăn / trượt, KHÔNG phải giữ → huỷ nhấn giữ (không ra ký tự phụ "&" từ G).
 *  - Đứng yên đủ thời gian nhấn giữ → ký tự phụ / bảng chọn dấu như cũ.
 */
object TouchRules {
    /** Thời gian nhấn giữ (ms) để ra ký tự phụ / mở bảng chọn dấu. */
    const val LONG_PRESS_MS = 380L

    /** Ngưỡng huỷ nhấn giữ (dp): lăn đầu ngón tại chỗ thường dịch 4–8dp, giữ yên chỉ rung < 1–2dp. */
    const val LONG_PRESS_SLOP_DP = 4f

    /** Ngưỡng huỷ nhấn giữ (px) = nhỏ hơn giữa ngưỡng chạm chuẩn Android và 4dp. */
    fun longPressSlop(touchSlop: Float, density: Float): Float = min(touchSlop, LONG_PRESS_SLOP_DP * density)

    /**
     * Màn cảm ứng báo "nhấc tay rồi chạm lại" khi đầu ngón tay lăn / biến dạng tại chỗ: lần chạm mới đến quá sớm
     * (≤ 30ms sau lần nhấc) và quá gần (< 0,35 phím) — người không thể nhấc rồi gõ lại nhanh như vậy → bỏ qua.
     */
    fun isChatter(gapMs: Long, dist: Float, keyUnitW: Float): Boolean =
        gapMs in 0..30 && dist < keyUnitW * 0.35f

    /**
     * Màn cảm ứng tách một đầu ngón tay thành "ngón thứ hai" ngay sát bên (< 0,5 phím) trong 100ms đầu → bỏ qua,
     * không coi là gõ hai ngón. Gõ hai ngón thật vào phím bên cạnh cách nhau ≈ 1 phím, không bị ảnh hưởng.
     */
    fun isSplitPointer(sinceDownMs: Long, dist: Float, keyUnitW: Float): Boolean =
        sinceDownMs in 0..100 && dist < keyUnitW * 0.5f

    /** Ngón tay đã rời điểm neo quá [touchSlop] (px) theo chiều ngang hoặc dọc. */
    fun movedBeyondSlop(dx: Float, dy: Float, touchSlop: Float): Boolean =
        abs(dx) > touchSlop || abs(dy) > touchSlop

    /**
     * Ngón tay chỉ lăn nhẹ quanh điểm chạm xuống (chưa trượt hẳn) → vẫn giữ phím ban đầu.
     * Ngưỡng ≈ nửa bề ngang phím (tối thiểu [minSlop]), dọc ≈ 45% chiều cao hàng.
     */
    fun isRoll(dx: Float, dy: Float, keyUnitW: Float, rowHeight: Float, minSlop: Float): Boolean {
        val slop = max(minSlop, keyUnitW * 0.5f)
        return abs(dx) < slop && abs(dy) < max(slop, rowHeight * 0.45f)
    }
}
