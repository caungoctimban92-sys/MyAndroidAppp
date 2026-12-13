package com.vietkey.keyboard.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Ảnh chụp (snapshot) toàn bộ cấu hình bàn phím tại một thời điểm.
 */
data class KeyboardSettings(
    val themeId: String,
    val bgImagePath: String?,
    val bgImageStamp: Long,
    val dimPercent: Int,
    val keyOpacityPercent: Int,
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
    )

    fun setTheme(id: String) = sp.edit { putString(KEY_THEME, id) }
    fun setBackgroundImage(path: String?) = sp.edit {
        if (path == null) remove(KEY_BG_PATH) else putString(KEY_BG_PATH, path)
        putLong(KEY_BG_STAMP, System.currentTimeMillis())
    }
    fun setDim(v: Int) = sp.edit { putInt(KEY_DIM, v) }
    fun setKeyOpacity(v: Int) = sp.edit { putInt(KEY_OPACITY, v) }
    fun setHeight(v: Int) = sp.edit { putInt(KEY_HEIGHT, v) }
    fun setCorner(v: Int) = sp.edit { putInt(KEY_CORNER, v) }
    fun setGap(v: Int) = sp.edit { putInt(KEY_GAP, v) }
    fun setNumberRow(v: Boolean) = sp.edit { putBoolean(KEY_NUMBER_ROW, v) }
    fun setKeyPopup(v: Boolean) = sp.edit { putBoolean(KEY_POPUP, v) }
    fun setSpaceLabel(v: String) = sp.edit { putString(KEY_SPACE_LABEL, v) }
    fun setHaptic(v: Boolean) = sp.edit { putBoolean(KEY_HAPTIC, v) }
    fun setSound(v: Boolean) = sp.edit { putBoolean(KEY_SOUND, v) }
    fun setTelex(v: Boolean) = sp.edit { putBoolean(KEY_TELEX, v) }
    fun setModernTone(v: Boolean) = sp.edit { putBoolean(KEY_MODERN_TONE, v) }

    /** Khôi phục mặc định, giữ nguyên trạng thái Telex. */
    fun resetAppearance() = sp.edit {
        remove(KEY_THEME); remove(KEY_BG_PATH); putLong(KEY_BG_STAMP, System.currentTimeMillis())
        remove(KEY_DIM); remove(KEY_OPACITY); remove(KEY_HEIGHT); remove(KEY_CORNER)
        remove(KEY_GAP); remove(KEY_NUMBER_ROW); remove(KEY_POPUP); remove(KEY_SPACE_LABEL)
        remove(KEY_HAPTIC); remove(KEY_SOUND)
    }

    companion object {
        const val PREFS_NAME = "vietkey_prefs"

        const val KEY_THEME = "theme_id"
        const val KEY_BG_PATH = "bg_image_path"
        const val KEY_BG_STAMP = "bg_image_stamp"
        const val KEY_DIM = "dim_percent"
        const val KEY_OPACITY = "key_opacity_percent"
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

        const val DEF_THEME = "neon"
        const val DEF_DIM = 40
        const val DEF_OPACITY = 70
        const val DEF_HEIGHT = 100
        const val DEF_CORNER = 8
        const val DEF_GAP = 5
        const val DEF_NUMBER_ROW = false
        const val DEF_POPUP = true
        const val DEF_SPACE_LABEL = "Tiếng Việt"
        const val DEF_HAPTIC = true
        const val DEF_SOUND = false
        const val DEF_TELEX = true
        const val DEF_MODERN_TONE = true

        /** Ép giá trị vào khoảng [min, max] và làm tròn theo bước (Material Slider yêu cầu). */
        fun snap(v: Int, min: Int, max: Int, step: Int): Int {
            val c = v.coerceIn(min, max)
            return min + ((c - min + step / 2) / step) * step
        }
    }
}
