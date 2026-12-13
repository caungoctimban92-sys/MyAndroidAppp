package com.vietkey.keyboard.util

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Từ targetSdk 35, Activity luôn tràn viền (edge-to-edge).
 * Hàm này đệm view theo thanh trạng thái / điều hướng / tai thỏ và cả bàn phím (IME),
 * để nội dung không bị che.
 */
fun View.applySystemBarsPadding(includeIme: Boolean = true) {
    val baseLeft = paddingLeft
    val baseTop = paddingTop
    val baseRight = paddingRight
    val baseBottom = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        var types = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        if (includeIme) types = types or WindowInsetsCompat.Type.ime()
        val i = insets.getInsets(types)
        v.setPadding(baseLeft + i.left, baseTop + i.top, baseRight + i.right, baseBottom + i.bottom)
        WindowInsetsCompat.CONSUMED
    }
}
