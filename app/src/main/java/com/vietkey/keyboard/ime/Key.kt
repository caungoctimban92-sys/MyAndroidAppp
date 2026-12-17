package com.vietkey.keyboard.ime

import android.graphics.RectF

enum class KeyType { CHAR, SHIFT, DELETE, ENTER, SPACE, MODE, EMOJI_NAV, EMOJI, SPACER }

enum class KeyboardMode { ALPHA, SYMBOLS, SYMBOLS2, EMOJI }

enum class ShiftState { OFF, SHIFT, CAPS }

object KeyCodes {
    const val SPACER = 0
    const val SHIFT = -1
    const val MODE_SYMBOLS = -2
    const val MODE_SYMBOLS2 = -3
    const val ENTER = -4
    const val DELETE = -5
    const val MODE_ALPHA = -6
    const val EMOJI_PREV = -8
    const val EMOJI_NEXT = -9
    const val EMOJI = -10
    const val SPACE = 32
}

/**
 * Một phím trên bàn phím.
 * @param label  chữ hiển thị
 * @param text   chuỗi sẽ được gõ ra (mặc định = label)
 * @param hint   ký tự phụ (hiện ở góc, nhấn giữ để gõ)
 * @param width  độ rộng tương đối (1 = 1 phím chữ, tổng mỗi hàng = 10)
 */
class Key(
    val code: Int,
    val label: String,
    val type: KeyType = KeyType.CHAR,
    val width: Float = 1f,
    val hint: String? = null,
    val text: String? = null,
) {
    /** Vùng chạm (đã tính trong KeyboardView.layoutKeys). */
    val bounds = RectF()
    /** Thứ tự phím trong hàng (bỏ ô trống) — để tô màu xen kẽ (giao diện Tết). */
    var col: Int = 0
    /** Hàng của phím (0 = hàng trên cùng) — để tô màu neon theo vị trí. */
    var row: Int = 0

    val output: String get() = text ?: label
    val isRepeatable: Boolean get() = type == KeyType.DELETE
    val isLetter: Boolean get() = type == KeyType.CHAR && label.length == 1 && label[0].isLetter()

    companion object {
        fun char(c: String, hint: String? = null, width: Float = 1f) =
            Key(c.codePointAt(0), c, KeyType.CHAR, width, hint)

        fun spacer(width: Float) = Key(KeyCodes.SPACER, "", KeyType.SPACER, width)
    }
}

class Keyboard(val mode: KeyboardMode, val rows: List<List<Key>>, val shortFirstRow: Boolean = false) {
    val maxRowWeight: Float = rows.maxOf { row -> row.sumOf { it.width.toDouble() } }.toFloat()
}
