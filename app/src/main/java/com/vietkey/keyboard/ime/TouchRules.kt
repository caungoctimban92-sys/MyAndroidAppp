package com.vietkey.keyboard.ime

import kotlin.math.abs
import kotlin.math.max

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
