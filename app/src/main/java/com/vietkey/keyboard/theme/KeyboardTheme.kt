package com.vietkey.keyboard.theme

import android.graphics.Color

/**
 * Bộ màu & hiệu ứng của một chủ đề bàn phím.
 * Màu dạng ARGB (Int). Độ trong suốt mặt phím của người dùng được nhân thêm khi vẽ.
 */
data class KeyboardTheme(
    val id: String,
    val name: String,
    /** Nền: gradient từ trên xuống dưới. */
    val backgroundTop: Int,
    val backgroundBottom: Int,
    /** Phím ký tự thường & phím Space. */
    val keyColor: Int,
    /** Phím chức năng (Shift, Xóa, ?123...). */
    val specialKeyColor: Int,
    /** Phím Enter (nhấn mạnh). */
    val accentKeyColor: Int,
    /** Màu phím khi đang nhấn. */
    val pressedKeyColor: Int,
    val textColor: Int,
    val specialTextColor: Int,
    val accentTextColor: Int,
    /** Ký tự phụ nhỏ ở góc phím. */
    val hintColor: Int,
    /** Viền phím thường trực (null = không viền). */
    val borderColor: Int?,
    val borderWidthDp: Float,
    /** Màu phát sáng khi chạm phím. */
    val glowColor: Int,
    /** Vệt sáng mặt kính ở nửa trên phím. */
    val glassHighlight: Boolean,
    /** Bóng đổ phía dưới phím (null = không bóng). */
    val keyShadowColor: Int?,
    /** Màu biểu tượng & chữ trên thanh công cụ. */
    val toolbarColor: Int,
    /** Bong bóng phóng to ký tự. */
    val previewBackground: Int,
    val previewTextColor: Int,
    val previewBorderColor: Int?,
    /** Nền mặc định có tối hay không (ảnh hưởng ripple, divider). */
    val isDark: Boolean,
)

object ThemePresets {

    val NEON = KeyboardTheme(
        id = "neon",
        name = "Liquid Glass Neon",
        backgroundTop = Color.parseColor("#0B1020"),
        backgroundBottom = Color.parseColor("#141C38"),
        keyColor = Color.parseColor("#26FFFFFF"),
        specialKeyColor = Color.parseColor("#3DFFFFFF"),
        accentKeyColor = Color.parseColor("#6600E5FF"),
        pressedKeyColor = Color.parseColor("#7300E5FF"),
        textColor = Color.parseColor("#EFFFFF"),
        specialTextColor = Color.parseColor("#BDF8FF"),
        accentTextColor = Color.parseColor("#FFFFFF"),
        hintColor = Color.parseColor("#7FEFFF"),
        borderColor = Color.parseColor("#7300E5FF"),
        borderWidthDp = 1f,
        glowColor = Color.parseColor("#00E5FF"),
        glassHighlight = true,
        keyShadowColor = null,
        toolbarColor = Color.parseColor("#9FF6FF"),
        previewBackground = Color.parseColor("#F2101A33"),
        previewTextColor = Color.parseColor("#FFFFFF"),
        previewBorderColor = Color.parseColor("#00E5FF"),
        isDark = true,
    )

    val OBSIDIAN = KeyboardTheme(
        id = "obsidian",
        name = "Obsidian Matte",
        backgroundTop = Color.parseColor("#000000"),
        backgroundBottom = Color.parseColor("#000000"),
        keyColor = Color.parseColor("#161616"),
        specialKeyColor = Color.parseColor("#262626"),
        accentKeyColor = Color.parseColor("#FFB300"),
        pressedKeyColor = Color.parseColor("#3A3A3A"),
        textColor = Color.parseColor("#FFFFFF"),
        specialTextColor = Color.parseColor("#E0E0E0"),
        accentTextColor = Color.parseColor("#000000"),
        hintColor = Color.parseColor("#FFB300"),
        borderColor = null,
        borderWidthDp = 0f,
        glowColor = Color.parseColor("#FFB300"),
        glassHighlight = false,
        keyShadowColor = null,
        toolbarColor = Color.parseColor("#FFB300"),
        previewBackground = Color.parseColor("#FF1E1E1E"),
        previewTextColor = Color.parseColor("#FFFFFF"),
        previewBorderColor = Color.parseColor("#80FFB300"),
        isDark = true,
    )

    val LIGHT = KeyboardTheme(
        id = "light",
        name = "Light Minimal",
        backgroundTop = Color.parseColor("#EEF1F5"),
        backgroundBottom = Color.parseColor("#E4E8EE"),
        keyColor = Color.parseColor("#FFFFFF"),
        specialKeyColor = Color.parseColor("#D3D9E1"),
        accentKeyColor = Color.parseColor("#2F6BFF"),
        pressedKeyColor = Color.parseColor("#C5D3EC"),
        textColor = Color.parseColor("#1C1F24"),
        specialTextColor = Color.parseColor("#3A414C"),
        accentTextColor = Color.parseColor("#FFFFFF"),
        hintColor = Color.parseColor("#8A93A0"),
        borderColor = null,
        borderWidthDp = 0f,
        glowColor = Color.parseColor("#2F6BFF"),
        glassHighlight = false,
        keyShadowColor = Color.parseColor("#33000000"),
        toolbarColor = Color.parseColor("#4A5260"),
        previewBackground = Color.parseColor("#FFFFFFFF"),
        previewTextColor = Color.parseColor("#1C1F24"),
        previewBorderColor = Color.parseColor("#22000000"),
        isDark = false,
    )

    val ALL = listOf(NEON, OBSIDIAN, LIGHT)

    fun byId(id: String?): KeyboardTheme = ALL.firstOrNull { it.id == id } ?: NEON
}
