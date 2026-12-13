package com.vietkey.keyboard.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** Chế độ hiển thị bàn phím. */
enum class LayoutMode { NORMAL, ONE_HAND, FLOATING }

/**
 * Ảnh chụp (snapshot) toàn bộ cấu hình bàn phím tại một thời điểm.
 */
data class KeyboardSettings(
    val themeId: String,
    val bgImagePath: String?,
    val bgImageStamp: Long,
    val dimPercent: Int,
    val keyOpacityPercent: Int,
    /** Độ trong suốt kính 50–100%: càng cao, mặt kính càng trong. */
    val glassPercent: Int,
    val heightPercent: Int,
    val cornerRadiusDp: Int,
    val keyGapDp: Int,
    val numberRow: Boolean,
    val keyPopup: Boolean,
    val spaceLabel: String,
    val haptic: Boolean,
    val sound: Boolean,
    val telex: Boolean,
    val modernTone: Boolean,
    val suggestions: Boolean,
    val autoCorrect: Boolean,
    val restoreEnglish: Boolean,
    val layoutMode: LayoutMode,
    val oneHandRight: Boolean,
    val oneHandWidthPercent: Int,
    /** Vị trí bàn phím thả nổi: lệch ngang (dp, 0 = giữa) và khoảng cách tới đáy (dp). */
    val floatOffsetXDp: Int,
    val floatBottomDp: Int,
)

/**
 * Lưu cấu hình bằng SharedPreferences (đọc đồng bộ, an toàn cho InputMethodService).
 */
class KeyboardPrefs(context: Context) {

    val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): KeyboardSettings = KeyboardSettings(
        themeId = sp.getString(KEY_THEME, DEF_THEME) ?: DEF_THEME,
        bgImagePath = sp.getString(KEY_BG_PATH, null),
        bgImageStamp = sp.getLong(KEY_BG_STAMP, 0L),
        dimPercent = snap(sp.getInt(KEY_DIM, DEF_DIM), 0, 90, 5),
        keyOpacityPercent = snap(sp.getInt(KEY_OPACITY, DEF_OPACITY), 10, 100, 5),
        glassPercent = snap(sp.getInt(KEY_GLASS, DEF_GLASS), 50, 100, 5),
        heightPercent = snap(sp.getInt(KEY_HEIGHT, DEF_HEIGHT), 70, 150, 5),
        cornerRadiusDp = snap(sp.getInt(KEY_CORNER, DEF_CORNER), 0, 20, 1),
        keyGapDp = snap(sp.getInt(KEY_GAP, DEF_GAP), 0, 12, 1),
        numberRow = sp.getBoolean(KEY_NUMBER_ROW, DEF_NUMBER_ROW),
        keyPopup = sp.getBoolean(KEY_POPUP, DEF_POPUP),
        spaceLabel = sp.getString(KEY_SPACE_LABEL, DEF_SPACE_LABEL) ?: DEF_SPACE_LABEL,
        haptic = sp.getBoolean(KEY_HAPTIC, DEF_HAPTIC),
        sound = sp.getBoolean(KEY_SOUND, DEF_SOUND),
        telex = sp.getBoolean(KEY_TELEX, DEF_TELEX),
        modernTone = sp.getBoolean(KEY_MODERN_TONE, DEF_MODERN_TONE),
        suggestions = sp.getBoolean(KEY_SUGGESTIONS, true),
        autoCorrect = sp.getBoolean(KEY_AUTOCORRECT, true),
        restoreEnglish = sp.getBoolean(KEY_RESTORE_EN, true),
        layoutMode = runCatching { LayoutMode.valueOf(sp.getString(KEY_LAYOUT_MODE, null) ?: "") }
            .getOrDefault(LayoutMode.NORMAL),
        oneHandRight = sp.getBoolean(KEY_ONE_HAND_RIGHT, true),
        oneHandWidthPercent = snap(sp.getInt(KEY_ONE_HAND_WIDTH, 80), 60, 90, 5),
        floatOffsetXDp = sp.getInt(KEY_FLOAT_X, 0),
        floatBottomDp = sp.getInt(KEY_FLOAT_BOTTOM, 120).coerceAtLeast(0),
    )

    fun putInt(key: String, v: Int) = sp.edit { putInt(key, v) }
    fun putBool(key: String, v: Boolean) = sp.edit { putBoolean(key, v) }
    fun putString(key: String, v: String) = sp.edit { putString(key, v) }

    fun setTheme(id: String) = putString(KEY_THEME, id)
    fun setBackgroundImage(path: String?) = sp.edit {
        if (path == null) remove(KEY_BG_PATH) else putString(KEY_BG_PATH, path)
        putLong(KEY_BG_STAMP, System.currentTimeMillis())
    }
    fun setTelex(v: Boolean) = putBool(KEY_TELEX, v)
    fun setLayoutMode(m: LayoutMode) = putString(KEY_LAYOUT_MODE, m.name)
    fun setOneHandRight(v: Boolean) = putBool(KEY_ONE_HAND_RIGHT, v)
    fun setFloatPosition(xDp: Int, bottomDp: Int) = sp.edit {
        putInt(KEY_FLOAT_X, xDp); putInt(KEY_FLOAT_BOTTOM, bottomDp)
    }

    /** Khôi phục mặc định phần giao diện, giữ nguyên kiểu gõ. */
    fun resetAppearance() = sp.edit {
        for (k in listOf(
            KEY_THEME, KEY_BG_PATH, KEY_DIM, KEY_OPACITY, KEY_GLASS, KEY_HEIGHT, KEY_CORNER, KEY_GAP,
            KEY_NUMBER_ROW, KEY_POPUP, KEY_SPACE_LABEL, KEY_LAYOUT_MODE, KEY_ONE_HAND_RIGHT,
            KEY_ONE_HAND_WIDTH, KEY_FLOAT_X, KEY_FLOAT_BOTTOM,
        )) remove(k)
        putLong(KEY_BG_STAMP, System.currentTimeMillis())
    }

    companion object {
        const val PREFS_NAME = "vietkey_prefs"

        const val KEY_THEME = "theme_id"
        const val KEY_BG_PATH = "bg_image_path"
        const val KEY_BG_STAMP = "bg_image_stamp"
        const val KEY_DIM = "dim_percent"
        const val KEY_OPACITY = "key_opacity_percent"
        const val KEY_GLASS = "glass_percent"
        const val KEY_HEIGHT = "height_percent"
        const val KEY_CORNER = "corner_radius_dp"
        const val KEY_GAP = "key_gap_dp"
        const val KEY_NUMBER_ROW = "number_row"
        const val KEY_POPUP = "key_popup"
        const val KEY_SPACE_LABEL = "space_label"
        const val KEY_HAPTIC = "haptic"
        const val KEY_SOUND = "sound"
        const val KEY_TELEX = "telex"
        const val KEY_MODERN_TONE = "modern_tone"
        const val KEY_SUGGESTIONS = "suggestions"
        const val KEY_AUTOCORRECT = "autocorrect"
        const val KEY_RESTORE_EN = "restore_english"
        const val KEY_LAYOUT_MODE = "layout_mode"
        const val KEY_ONE_HAND_RIGHT = "one_hand_right"
        const val KEY_ONE_HAND_WIDTH = "one_hand_width"
        const val KEY_FLOAT_X = "float_x_dp"
        const val KEY_FLOAT_BOTTOM = "float_bottom_dp"

        const val DEF_THEME = "neon"
        const val DEF_DIM = 40
        const val DEF_OPACITY = 70
        const val DEF_GLASS = 75
        const val DEF_HEIGHT = 110
        const val DEF_CORNER = 10
        const val DEF_GAP = 5
        const val DEF_NUMBER_ROW = false
        const val DEF_POPUP = true
        const val DEF_SPACE_LABEL = "Tiếng Việt"
        const val DEF_HAPTIC = true
        const val DEF_SOUND = false
        const val DEF_TELEX = true
        const val DEF_MODERN_TONE = true

        /** Ép giá trị vào khoảng [min, max] và làm tròn theo bước. */
        fun snap(v: Int, min: Int, max: Int, step: Int): Int {
            val c = v.coerceIn(min, max)
            return min + ((c - min + step / 2) / step) * step
        }
    }
}
