package com.vietkey.keyboard.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** Chế độ hiển thị bàn phím. */
enum class LayoutMode { NORMAL, FLOATING }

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
    val upperLabels: Boolean = true,
    /** Dòng chữ trang trí ở đệm dưới (giữa quả địa cầu và micro). */
    val decoOn: Boolean = false,
    val decoText: String = "Vie-KeyBoard",
    val decoFont: String = "iciel_oldstyle",
    val decoColor: String = "rainbow",
    val decoIcon: String = "none",
    /** Nâng (+) / hạ (−) bàn phím so với mặc định, dp. */
    val bottomPadDp: Int = 0,
    val keyPopup: Boolean,
    val spaceLabel: String,
    val haptic: Boolean,
    val sound: Boolean,
    /** Bật gõ tiếng Việt (Telex hoặc VNI, xem [vni]). */
    val telex: Boolean,
    val modernTone: Boolean,
    val suggestions: Boolean,
    val autoCorrect: Boolean,
    val restoreEnglish: Boolean,
    val layoutMode: LayoutMode,
    /** Vị trí bàn phím thả nổi: lệch ngang (dp, 0 = giữa) và khoảng cách tới đáy (dp). */
    val floatOffsetXDp: Int,
    val floatBottomDp: Int,
    /** Tự dùng Mặc định (sáng) / Glass Tối theo chế độ tối của máy. */
    val autoTheme: Boolean,
    /** Thanh tìm kiếm kính nổi phía trên bàn phím. */
    val searchBar: Boolean,
    /** Hàng dưới kiểu iOS: 123 · ☺ · Space · Enter (thay cho ?123 , Space . Enter). */
    val iosBottomRow: Boolean,
    /** Hiện ký tự phụ nhỏ ở góc phím (nhấn giữ vẫn gõ được khi ẩn). */
    val showHints: Boolean,
    /** Nút micro gõ bằng giọng nói ở góc phải dưới. */
    val showMic: Boolean,
    /** Mức rung 0 = Nhẹ, 1 = Vừa, 2 = Mạnh. */
    val hapticStrength: Int,
    /** Âm lượng tiếng gõ 0–100. */
    val soundVolume: Int,
    /** Tự viết hoa đầu câu. */
    val autoCaps: Boolean = true,
    /** Nhấn đúp ⇧ để khoá chữ hoa. */
    val capsLock: Boolean = true,
    /** Nhấn đúp Space chèn ". ". */
    val doubleSpacePeriod: Boolean = true,
    /** Bỏ khoảng trắng thừa trước dấu câu (". , ? ! : ;"). */
    val smartPunct: Boolean = true,
    /** Vẫn phát tiếng gõ khi máy để rung / im lặng. */
    val soundWhenSilent: Boolean = false,
    /** Gõ tắt → cụm từ (Thay thế văn bản). */
    val shortcuts: Map<String, String> = emptyMap(),
    /** Học từ cách gõ của người dùng (chỉ lưu trên máy). */
    val learnHabits: Boolean = true,
    /** Hình nền bàn phím: BG_NONE / BG_DRUM (trống đồng có sẵn) / BG_PHOTO (ảnh của người dùng). */
    val bgKind: String = BG_NONE,
    /** true = kiểu gõ VNI, false = Telex. */
    val vni: Boolean = false,
) {
    companion object {
        const val BG_NONE = "none"
        const val BG_DRUM = "drum"
        const val BG_PHOTO = "photo"
    }
}

/**
 * Lưu cấu hình bằng SharedPreferences (đọc đồng bộ, an toàn cho InputMethodService).
 */
class KeyboardPrefs(context: Context) {

    val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): KeyboardSettings = KeyboardSettings(
        // "Tự động" đã bỏ → máy đang để Tự động chuyển sang iOS
        themeId = if (sp.getBoolean(KEY_AUTO_THEME, false)) "clear" else sp.getString(KEY_THEME, DEF_THEME) ?: DEF_THEME,
        bgImagePath = sp.getString(KEY_BG_PATH, null),
        bgImageStamp = sp.getLong(KEY_BG_STAMP, 0L),
        dimPercent = DEF_DIM,
        keyOpacityPercent = snap(sp.getInt(KEY_OPACITY, DEF_OPACITY), 10, 100, 5),
        // Độ trong kính & độ tối ảnh: cố định (đã chỉnh sẵn như iPhone), không còn thanh trượt
        glassPercent = DEF_GLASS,
        // Bố cục phím cố định theo iPhone: dễ bấm, ít bấm nhầm (không cho tùy chỉnh)
        heightPercent = 100,
        cornerRadiusDp = 6,
        keyGapDp = sp.getInt(KEY_GAP, 5).coerceIn(3, 8),
        // VNI bỏ dấu bằng phím số → luôn có hàng số
        numberRow = sp.getBoolean(KEY_NUMBER_ROW, false) || sp.getBoolean(KEY_VNI, false),
        vni = sp.getBoolean(KEY_VNI, false),
        upperLabels = sp.getBoolean(KEY_UPPER_LABELS, true),
        decoOn = sp.getBoolean(KEY_DECO_ON, false),
        decoText = sp.getString(KEY_DECO_TEXT, null) ?: "Vie-KeyBoard",
        decoFont = sp.getString(KEY_DECO_FONT, null) ?: "iciel_oldstyle",
        decoColor = sp.getString(KEY_DECO_COLOR, null) ?: "rainbow",
        decoIcon = (sp.getString(KEY_DECO_ICON, null) ?: "none").let {
            // cánh trắng / vàng / bạc / vàng bạc đã bỏ → không dùng icon
            if (it in setOf("canh_trang", "canh_vang", "canh_bac", "canh_vang_bac")) "none" else it
        },
        bottomPadDp = sp.getInt(KEY_BOTTOM_PAD, 0).coerceIn(-8, 40),
        keyPopup = sp.getBoolean(KEY_POPUP, DEF_POPUP),
        spaceLabel = "",
        haptic = sp.getBoolean(KEY_HAPTIC, DEF_HAPTIC),
        sound = sp.getBoolean(KEY_SOUND, DEF_SOUND),
        telex = sp.getBoolean(KEY_TELEX, DEF_TELEX),
        modernTone = sp.getBoolean(KEY_MODERN_TONE, DEF_MODERN_TONE),
        suggestions = sp.getBoolean(KEY_SUGGESTIONS, true),
        autoCorrect = sp.getBoolean(KEY_AUTOCORRECT, true),
        restoreEnglish = sp.getBoolean(KEY_RESTORE_EN, true),
        layoutMode = runCatching { LayoutMode.valueOf(sp.getString(KEY_LAYOUT_MODE, null) ?: "") }
            .getOrDefault(LayoutMode.NORMAL),
        floatOffsetXDp = sp.getInt(KEY_FLOAT_X, 0),
        floatBottomDp = sp.getInt(KEY_FLOAT_BOTTOM, 120).coerceAtLeast(0),
        autoTheme = false,
        searchBar = sp.getBoolean(KEY_SEARCH_BAR, true),
        iosBottomRow = true,
        showHints = false,
        showMic = sp.getBoolean(KEY_SHOW_MIC, true),
        hapticStrength = sp.getInt(KEY_HAPTIC_STRENGTH, 1).coerceIn(0, 2),
        soundVolume = snap(sp.getInt(KEY_SOUND_VOLUME, 60), 0, 100, 5),
        autoCaps = sp.getBoolean(KEY_AUTO_CAPS, true),
        capsLock = sp.getBoolean(KEY_CAPS_LOCK, true),
        doubleSpacePeriod = sp.getBoolean(KEY_DOUBLE_SPACE, true),
        smartPunct = sp.getBoolean(KEY_SMART_PUNCT, true),
        soundWhenSilent = sp.getBoolean(KEY_SOUND_SILENT, false),
        shortcuts = loadShortcuts(),
        bgKind = loadBgKind(),
        learnHabits = sp.getBoolean(KEY_LEARN, true),
    )

    /** Lần đầu: đã có ảnh riêng → "Ảnh của bạn"; chưa có → "Không" (giao diện Trong suốt mặc định). */
    private fun loadBgKind(): String {
        val v = sp.getString(KEY_BG_KIND, null)
        val hasPhoto = sp.getString(KEY_BG_PATH, null) != null
        return when (v) {
            KeyboardSettings.BG_NONE, KeyboardSettings.BG_DRUM -> v
            KeyboardSettings.BG_PHOTO -> if (hasPhoto) v else KeyboardSettings.BG_DRUM
            else -> if (hasPhoto) KeyboardSettings.BG_PHOTO else KeyboardSettings.BG_NONE
        }
    }

    fun setBgKind(kind: String) = putString(KEY_BG_KIND, kind)

    // ---------------------------------------------------------------- Thay thế văn bản

    /** Danh sách gõ tắt (lần đầu nạp sẵn vài mục mẫu). */
    fun loadShortcuts(): Map<String, String> {
        val raw = sp.getString(KEY_SHORTCUTS, null) ?: return TextShortcuts.DEFAULTS
        return TextShortcuts.decode(raw)
    }

    fun saveShortcuts(map: Map<String, String>) = putString(KEY_SHORTCUTS, TextShortcuts.encode(map))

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
    fun setFloatPosition(xDp: Int, bottomDp: Int) = sp.edit {
        putInt(KEY_FLOAT_X, xDp); putInt(KEY_FLOAT_BOTTOM, bottomDp)
    }

    /** Khôi phục mặc định phần giao diện, giữ nguyên kiểu gõ. */
    fun resetAppearance() = sp.edit {
        for (k in listOf(
            KEY_THEME, KEY_UPPER_LABELS, KEY_BOTTOM_PAD, KEY_DECO_ON, KEY_DECO_TEXT, KEY_DECO_FONT, KEY_DECO_COLOR, KEY_DECO_ICON, KEY_BG_PATH, KEY_DIM, KEY_OPACITY, KEY_GLASS, KEY_HEIGHT, KEY_CORNER, KEY_GAP,
            KEY_NUMBER_ROW, KEY_POPUP, KEY_SPACE_LABEL, KEY_LAYOUT_MODE,
            KEY_FLOAT_X, KEY_FLOAT_BOTTOM, KEY_AUTO_THEME, KEY_SEARCH_BAR, KEY_IOS_ROW, KEY_SHOW_HINTS, KEY_BG_KIND,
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
        const val KEY_UPPER_LABELS = "upper_labels"
        const val KEY_BOTTOM_PAD = "bottom_pad"
        const val KEY_DECO_ON = "deco_on"
        const val KEY_DECO_TEXT = "deco_text"
        const val KEY_DECO_FONT = "deco_font"
        const val KEY_DECO_COLOR = "deco_color"
        const val KEY_DECO_ICON = "deco_icon"
        const val KEY_POPUP = "key_popup"
        const val KEY_SPACE_LABEL = "space_label"
        const val KEY_HAPTIC = "haptic"
        const val KEY_SOUND = "sound"
        const val KEY_TELEX = "telex"
        const val KEY_VNI = "vni"
        const val KEY_MODERN_TONE = "modern_tone"
        const val KEY_SUGGESTIONS = "suggestions"
        const val KEY_AUTOCORRECT = "autocorrect"
        const val KEY_RESTORE_EN = "restore_english"
        const val KEY_LAYOUT_MODE = "layout_mode"
        const val KEY_FLOAT_X = "float_x_dp"
        const val KEY_FLOAT_BOTTOM = "float_bottom_dp"
        const val KEY_AUTO_THEME = "auto_theme"
        const val KEY_SEARCH_BAR = "search_bar"
        const val KEY_IOS_ROW = "ios_bottom_row"
        const val KEY_SHOW_HINTS = "show_hints"
        const val KEY_SHOW_MIC = "show_mic"
        const val KEY_HAPTIC_STRENGTH = "haptic_strength"
        const val KEY_SOUND_VOLUME = "sound_volume"
        const val KEY_AUTO_CAPS = "auto_caps"
        const val KEY_CAPS_LOCK = "caps_lock"
        const val KEY_DOUBLE_SPACE = "double_space_period"
        const val KEY_SMART_PUNCT = "smart_punct"
        const val KEY_SHORTCUTS = "text_shortcuts"
        const val KEY_SOUND_SILENT = "sound_when_silent"
        const val KEY_BG_KIND = "bg_kind"
        /** Giao diện app: "drum" (Trống đồng) / "simple" (Đơn giản kiểu iOS). Không ảnh hưởng bàn phím. */
        const val KEY_APP_STYLE = "app_style"
        const val KEY_LEARN = "learn_habits"

        const val DEF_THEME = "clear"
        const val DEF_DIM = 40
        const val DEF_OPACITY = 70
        const val DEF_GLASS = 90
        const val DEF_HEIGHT = 110
        const val DEF_CORNER = 9
        const val DEF_GAP = 5
        const val DEF_NUMBER_ROW = false
        const val DEF_POPUP = true
        const val DEF_SPACE_LABEL = ""
        const val DEF_HAPTIC = true
        const val DEF_SOUND = true
        const val DEF_TELEX = true
        const val DEF_MODERN_TONE = true

        /** Ép giá trị vào khoảng [min, max] và làm tròn theo bước. */
        fun snap(v: Int, min: Int, max: Int, step: Int): Int {
            val c = v.coerceIn(min, max)
            return min + ((c - min + step / 2) / step) * step
        }
    }
}
