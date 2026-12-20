package com.vietkey.keyboard.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import com.vietkey.keyboard.prefs.KeyboardSettings

/**
 * Bộ màu & hiệu ứng của một chủ đề bàn phím.
 * Màu dạng ARGB (Int).
 */
data class KeyboardTheme(
    val id: String,
    val name: String,
    /** Nền: gradient từ trên xuống dưới. */
    val backgroundTop: Int,
    val backgroundBottom: Int,
    /** Phím ký tự thường & phím Space. */
    val keyColor: Int,
    /** Phím chức năng (Shift, Xóa, 123...). */
    val specialKeyColor: Int,
    /** Phím Enter. */
    val accentKeyColor: Int,
    /** Màu phím khi đang nhấn. */
    val pressedKeyColor: Int,
    val textColor: Int,
    val specialTextColor: Int,
    val accentTextColor: Int,
    /** Ký tự phụ nhỏ ở góc phím. */
    val hintColor: Int,
    /** Viền phím phẳng (null = không viền). Theme kính dùng viền cong 3D thay thế. */
    val borderColor: Int?,
    val borderWidthDp: Float,
    /** Màu nhấn: phát sáng khi chạm, Shift đang bật, gợi ý đầu tiên, VI/EN. */
    val glowColor: Int,
    /** Theme kính: mặt phím trong suốt (theo thanh "Độ trong suốt kính") + viền kính lỏng 4 lớp. */
    val glassHighlight: Boolean,
    /** Bóng đổ phía dưới phím (null = không bóng). */
    val keyShadowColor: Int?,
    /** Màu biểu tượng & chữ trên thanh công cụ. */
    val toolbarColor: Int,
    /** Bong bóng phóng to ký tự. */
    val previewBackground: Int,
    val previewTextColor: Int,
    val previewBorderColor: Int?,
    val isDark: Boolean,
    /** Kiểu iOS: bàn phím là tấm kính bo góc lớn lùi khỏi mép màn hình, phím không phát sáng khi chạm. */
    val iosPanel: Boolean = false,
    /** Màu viên gợi ý từ trên thanh công cụ. */
    val pillColor: Int = 0x1AFFFFFF,
) {
    /** Kính lỏng (kể cả khi có hình nền: id "liquid_img"). */
    val isLiquid: Boolean get() = id.startsWith("liquid")
    /** Kiểu iOS (Trong suốt) hoặc Kính lỏng, chưa có hình nền: chữ phím đen, tấm nền trong. */
    val clearLike: Boolean get() = id == "clear" || id == "liquid"
    /** Bộ giao diện "Thiên thần": hình nền cố định + phím kính viền vàng (vẽ riêng trong KeyboardView). */
    val isAngel: Boolean get() = id == "angel"
    /** Bộ giao diện "Tết": phím lông đỏ/kem/vàng, nền lông đỏ, đệm dưới kỳ lân & pháo. */
    val isTet: Boolean get() = id == "tet"
    /** Bộ giao diện có hình nền riêng, cố định (không theo lựa chọn hình nền). */
    val hasFixedBg: Boolean get() = isAngel || isTet || isDevil || isCar || isNeon || isXmas || isCute || isGlassRain
    /** Bộ giao diện "Cute": phím lông trắng chữ thêu hồng, hàng số hồng khâu chỉ, Shift/Xoá/Enter lông đỏ, nền lông hồng kem. */
    val isCute: Boolean get() = id == "cute"
    /** Bộ giao diện "Thủy Tinh": phím giọt thủy tinh 3D (trong / vàng / xanh), nền pastel vẽ bằng code, chữ xanh đen. */
    val isGlassRain: Boolean get() = id == "thuytinh"
    /** Bộ giao diện "Giáng Sinh": phím trắng có tuyết/nhựa ruồi, Shift xanh, Xoá/Enter đỏ, nền hồng kem. */
    val isXmas: Boolean get() = id == "xmas"
    /** Bộ giao diện "Neon": phím đen viền neon cầu vồng phát sáng, nền sao & tia chớp tím. */
    val isNeon: Boolean get() = id == "neon_rgb"
    /** Bộ giao diện "Siêu xe": phím đen kim tuyến, Shift/Xoá/Enter vàng bóng, nền carbon. */
    val isCar: Boolean get() = id == "car"
    /**
     * Bộ giao diện có kiểu chữ ở đệm dưới thiết kế sẵn (font, màu, icon) — người dùng chỉ đổi nội dung chữ.
     * Trả về (font, màu, icon) hoặc null nếu không phải bộ giao diện.
     */
    val packDeco: Triple<String, String, String>? get() = when (id) {
        "angel" -> Triple("lora", "gold", "canh_thien_than")
        "tet" -> Triple("new_rocker", "gold", "none")
        "devil" -> Triple("new_rocker", "fire", "canh_ac_quy")
        "car" -> Triple("sport", "chrome", "canh_toc_do")
        "neon_rgb" -> Triple("new_rocker", "neon", "none")
        "xmas" -> Triple("nunito", "xmas", "holly")
        "cute" -> Triple("nunito", "cute", "none")
        "thuytinh" -> Triple("fiolex_girls", "glass", "giot_nuoc")
        else -> null
    }
    /** Bộ giao diện "Ác quỷ": phím kính đen viền đỏ, lửa dưới chân phím, phím cách dung nham. */
    val isDevil: Boolean get() = id == "devil"
}

object ThemePresets {

    /** Mặc định – giống bàn phím iOS 26 bản sáng: phím trắng đặc trên tấm kính xám nhạt. */
    val DEFAULT = KeyboardTheme(
        id = "default",
        name = "Sáng",
        backgroundTop = Color.parseColor("#DCDDE2"),
        backgroundBottom = Color.parseColor("#D2D4D9"),
        keyColor = Color.parseColor("#FFFFFF"),
        specialKeyColor = Color.parseColor("#FFFFFF"),
        accentKeyColor = Color.parseColor("#BDBFC6"),
        pressedKeyColor = Color.parseColor("#C9CCD3"),
        textColor = Color.parseColor("#0D0D12"),
        specialTextColor = Color.parseColor("#1C1F24"),
        accentTextColor = Color.parseColor("#5E616A"),
        hintColor = Color.parseColor("#8A8F99"),
        borderColor = null,
        borderWidthDp = 0f,
        glowColor = Color.parseColor("#2F6BFF"),
        glassHighlight = false,
        keyShadowColor = Color.parseColor("#3A000000"),
        toolbarColor = Color.parseColor("#3C3F46"),
        previewBackground = Color.parseColor("#FFFFFFFF"),
        previewTextColor = Color.parseColor("#0D0D12"),
        previewBorderColor = Color.parseColor("#22000000"),
        isDark = false,
        iosPanel = true,
        pillColor = Color.parseColor("#B3FFFFFF"),
    )

    /** Glass Tối – iOS 26 bản tối: phím kính trong suốt, viền kính lỏng cong 3D. */
    val GLASS_DARK = KeyboardTheme(
        id = "glass_dark",
        name = "Tối",
        backgroundTop = Color.parseColor("#23252C"),
        backgroundBottom = Color.parseColor("#1A1C21"),
        keyColor = Color.parseColor("#40FFFFFF"),
        specialKeyColor = Color.parseColor("#33FFFFFF"),
        accentKeyColor = Color.parseColor("#4D66BFFF"),
        pressedKeyColor = Color.parseColor("#66FFFFFF"),
        textColor = Color.parseColor("#FFFFFF"),
        specialTextColor = Color.parseColor("#F0F2F5"),
        accentTextColor = Color.parseColor("#9FD6FF"),
        hintColor = Color.parseColor("#9AA0AA"),
        borderColor = null,
        borderWidthDp = 0f,
        glowColor = Color.parseColor("#66BFFF"),
        glassHighlight = true,
        keyShadowColor = Color.parseColor("#33000000"),
        toolbarColor = Color.parseColor("#DDE3EA"),
        previewBackground = Color.parseColor("#F02A2D35"),
        previewTextColor = Color.parseColor("#FFFFFF"),
        previewBorderColor = Color.parseColor("#80FFFFFF"),
        isDark = true,
        iosPanel = true,
        pillColor = Color.parseColor("#1FFFFFFF"),
    )

    /** Trong suốt: tấm nền trong mờ, phím kính sáng, chữ đen đậm (dễ đọc như bàn phím sáng iPhone). */
    val CLEAR = KeyboardTheme(
        id = "clear",
        name = "iOS",
        backgroundTop = Color.parseColor("#8E8A9A"),
        backgroundBottom = Color.parseColor("#7A7688"),
        keyColor = Color.parseColor("#B8FFFFFF"),
        specialKeyColor = Color.parseColor("#73FFFFFF"),
        accentKeyColor = Color.parseColor("#73FFFFFF"),
        pressedKeyColor = Color.parseColor("#F2FFFFFF"),
        textColor = Color.parseColor("#111114"),
        specialTextColor = Color.parseColor("#111114"),
        accentTextColor = Color.parseColor("#111114"),
        hintColor = Color.parseColor("#99111114"),
        borderColor = null,
        borderWidthDp = 0f,
        glowColor = Color.parseColor("#FFFFFF"),
        glassHighlight = true,
        keyShadowColor = Color.parseColor("#26000000"),
        toolbarColor = Color.parseColor("#FFFFFF"),
        previewBackground = Color.parseColor("#F2EDEBF2"),
        previewTextColor = Color.parseColor("#1C1F24"),
        previewBorderColor = Color.parseColor("#80FFFFFF"),
        isDark = true,
        iosPanel = true,
        pillColor = Color.parseColor("#33FFFFFF"),
    )

    val NEON = KeyboardTheme(
        id = "neon",
        name = "Liquid Glass",
        backgroundTop = Color.parseColor("#0B1020"),
        backgroundBottom = Color.parseColor("#141C38"),
        keyColor = Color.parseColor("#40FFFFFF"),
        specialKeyColor = Color.parseColor("#55FFFFFF"),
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
        pillColor = Color.parseColor("#1AFFFFFF"),
    )

    val OBSIDIAN = KeyboardTheme(
        id = "obsidian",
        name = "Obsidian",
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
        pillColor = Color.parseColor("#1FFFFFFF"),
    )

    val LIGHT = KeyboardTheme(
        id = "light",
        name = "Light",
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
        pillColor = Color.parseColor("#CCFFFFFF"),
    )

    /** Chỉ còn 2 giao diện như iPhone: Sáng & Tối (+ Tự động theo máy). */
    /** Kính lỏng: phím như iOS, tấm nền là kính trong suốt 100% với viền mảnh cong 3D (vẽ trong KeyboardRootView). */
    val LIQUID = CLEAR.copy(
        id = "liquid", name = "Kính lỏng",
        // phím có viền tối mảnh + bóng rõ hơn → vẫn nổi trên app nền trắng
        borderColor = Color.parseColor("#2E000000"),
        borderWidthDp = 0.6f,
        keyShadowColor = Color.parseColor("#40000000"),
    )

    /**
     * Thiên thần: nền trời mây & đôi cánh (cố định, không đổi được), phím kính trắng sữa viền vàng,
     * chữ trắng viền vàng, hào quang & cánh nhỏ trên phím.
     */
    val ANGEL = KeyboardTheme(
        id = "angel",
        name = "Thiên Thần",
        backgroundTop = Color.parseColor("#C9D6E6"),
        backgroundBottom = Color.parseColor("#EBDDC2"),
        keyColor = Color.parseColor("#80FFFFFF"),
        specialKeyColor = Color.parseColor("#80FFFFFF"),
        accentKeyColor = Color.parseColor("#B3FFF1CC"),
        pressedKeyColor = Color.parseColor("#E6FFF8E6"),
        textColor = Color.WHITE,
        specialTextColor = Color.WHITE,
        accentTextColor = Color.WHITE,
        hintColor = Color.parseColor("#B8862F"),
        borderColor = Color.parseColor("#D9AE5C"),
        borderWidthDp = 1.3f,
        glowColor = Color.parseColor("#E0A93A"),
        glassHighlight = false,
        keyShadowColor = Color.parseColor("#40865A14"),
        toolbarColor = Color.parseColor("#7A5A22"),
        previewBackground = Color.parseColor("#FFFFFBF0"),
        previewTextColor = Color.parseColor("#8A6424"),
        previewBorderColor = Color.parseColor("#D9AE5C"),
        isDark = false,
        iosPanel = true,
        pillColor = Color.parseColor("#B3FFFFFF"),
    )

    /** Tết: phím lông (vẽ bằng ảnh trong KeyboardView), chữ đỏ sẫm / kem, nền lông đỏ. */
    val TET = KeyboardTheme(
        id = "tet",
        name = "Tết Nguyên Đán",
        backgroundTop = Color.parseColor("#9E1418"),
        backgroundBottom = Color.parseColor("#7E0E12"),
        keyColor = Color.parseColor("#FFF3E2"),
        specialKeyColor = Color.parseColor("#F1C878"),
        accentKeyColor = Color.parseColor("#D3262A"),
        pressedKeyColor = Color.parseColor("#55FFFFFF"),
        textColor = Color.parseColor("#8E1A1A"),
        specialTextColor = Color.parseColor("#8E1A1A"),
        accentTextColor = Color.parseColor("#F4C850"),
        hintColor = Color.parseColor("#B86A2A"),
        borderColor = null,
        borderWidthDp = 0f,
        glowColor = Color.parseColor("#F4C850"),
        glassHighlight = false,
        keyShadowColor = Color.parseColor("#6E3C0000"),
        toolbarColor = Color.parseColor("#FFE3A6"),
        previewBackground = Color.parseColor("#FFFFF3E2"),
        previewTextColor = Color.parseColor("#8E1A1A"),
        previewBorderColor = Color.parseColor("#F1C878"),
        isDark = true,
        iosPanel = true,
        pillColor = Color.parseColor("#33FFE3A6"),
    )

    /** Ác quỷ: phím vẽ bằng ảnh tách từ ảnh mẫu (KeyboardView), chữ trắng hồng phát sáng đỏ. */
    val DEVIL = KeyboardTheme(
        id = "devil",
        name = "Ác Quỷ",
        backgroundTop = Color.parseColor("#0E0404"),
        backgroundBottom = Color.parseColor("#1C0706"),
        keyColor = Color.parseColor("#331A0A0A"),
        specialKeyColor = Color.parseColor("#331A0A0A"),
        accentKeyColor = Color.parseColor("#66C0200A"),
        pressedKeyColor = Color.parseColor("#55FF5A2A"),
        textColor = Color.parseColor("#FFE6DC"),
        specialTextColor = Color.parseColor("#FFE6DC"),
        accentTextColor = Color.parseColor("#FFE6DC"),
        hintColor = Color.parseColor("#FF9A7A"),
        borderColor = null,
        borderWidthDp = 0f,
        glowColor = Color.parseColor("#FF4A1A"),
        glassHighlight = false,
        keyShadowColor = Color.parseColor("#66000000"),
        toolbarColor = Color.parseColor("#FFC2B0"),
        previewBackground = Color.parseColor("#F21A0606"),
        previewTextColor = Color.parseColor("#FFE6DC"),
        previewBorderColor = Color.parseColor("#FF4A1A"),
        isDark = true,
        iosPanel = true,
        pillColor = Color.parseColor("#33FF6A3A"),
    )

    /** Siêu xe: phím vẽ bằng ảnh tách từ ảnh mẫu; chữ trắng, số vàng. */
    val CAR = KeyboardTheme(
        id = "car",
        name = "Siêu Xe",
        backgroundTop = Color.parseColor("#121214"),
        backgroundBottom = Color.parseColor("#0A0A0B"),
        keyColor = Color.parseColor("#FF1A1A1C"),
        specialKeyColor = Color.parseColor("#FF1A1A1C"),
        accentKeyColor = Color.parseColor("#FFF2C230"),
        pressedKeyColor = Color.parseColor("#44FFFFFF"),
        textColor = Color.WHITE,
        specialTextColor = Color.parseColor("#F5C842"),
        accentTextColor = Color.parseColor("#151515"),
        hintColor = Color.parseColor("#F5C842"),
        borderColor = null,
        borderWidthDp = 0f,
        glowColor = Color.parseColor("#F5C842"),
        glassHighlight = false,
        keyShadowColor = Color.parseColor("#88000000"),
        toolbarColor = Color.parseColor("#F5C842"),
        previewBackground = Color.parseColor("#F21C1C1E"),
        previewTextColor = Color.WHITE,
        previewBorderColor = Color.parseColor("#F5C842"),
        isDark = true,
        iosPanel = true,
        pillColor = Color.parseColor("#33F5C842"),
    )

    /** Neon: phím vẽ trong KeyboardView (màu neon theo vị trí phím). */
    val NEON_PACK = KeyboardTheme(
        id = "neon_rgb",
        name = "Neon",
        backgroundTop = Color.parseColor("#080412"),
        backgroundBottom = Color.parseColor("#0E061C"),
        keyColor = Color.parseColor("#F00A0B14"),
        specialKeyColor = Color.parseColor("#F00A0B14"),
        accentKeyColor = Color.parseColor("#F00A0B14"),
        pressedKeyColor = Color.parseColor("#33FFFFFF"),
        textColor = Color.WHITE,
        specialTextColor = Color.WHITE,
        accentTextColor = Color.WHITE,
        hintColor = Color.parseColor("#B98CFF"),
        borderColor = null,
        borderWidthDp = 0f,
        glowColor = Color.parseColor("#B060FF"),
        glassHighlight = false,
        keyShadowColor = null,
        toolbarColor = Color.parseColor("#D6B8FF"),
        previewBackground = Color.parseColor("#F00A0B14"),
        previewTextColor = Color.WHITE,
        previewBorderColor = Color.parseColor("#B060FF"),
        isDark = true,
        iosPanel = true,
        pillColor = Color.parseColor("#33B060FF"),
    )

    /** Giáng Sinh: phím vẽ bằng ảnh tách từ ảnh mẫu; chữ đen, phím màu chữ trắng. */
    val XMAS = KeyboardTheme(
        id = "xmas",
        name = "Giáng Sinh",
        backgroundTop = Color.parseColor("#FBE9DF"),
        backgroundBottom = Color.parseColor("#F8E4DA"),
        keyColor = Color.WHITE,
        specialKeyColor = Color.WHITE,
        accentKeyColor = Color.parseColor("#D9363A"),
        pressedKeyColor = Color.parseColor("#33000000"),
        textColor = Color.parseColor("#1E1E1E"),
        specialTextColor = Color.WHITE,
        accentTextColor = Color.WHITE,
        hintColor = Color.parseColor("#C0393B"),
        borderColor = null,
        borderWidthDp = 0f,
        glowColor = Color.parseColor("#D9363A"),
        glassHighlight = false,
        keyShadowColor = Color.parseColor("#22963A2A"),
        toolbarColor = Color.parseColor("#8E2A2A"),
        previewBackground = Color.parseColor("#FFFFFFFF"),
        previewTextColor = Color.parseColor("#1E1E1E"),
        previewBorderColor = Color.parseColor("#D9363A"),
        isDark = false,
        iosPanel = true,
        pillColor = Color.parseColor("#B3FFFFFF"),
    )

    /** Cute: phím vẽ bằng ảnh tách từ ảnh mẫu; chữ thêu hồng, phím màu chữ trắng. */
    val CUTE = KeyboardTheme(
        id = "cute",
        name = "Cute",
        backgroundTop = Color.parseColor("#F8ECEF"),
        backgroundBottom = Color.parseColor("#F6E6EA"),
        keyColor = Color.WHITE,
        specialKeyColor = Color.WHITE,
        accentKeyColor = Color.parseColor("#DC4048"),
        pressedKeyColor = Color.parseColor("#33000000"),
        textColor = Color.parseColor("#D44E74"),
        specialTextColor = Color.WHITE,
        accentTextColor = Color.WHITE,
        hintColor = Color.parseColor("#D44E74"),
        borderColor = null,
        borderWidthDp = 0f,
        glowColor = Color.parseColor("#DC4048"),
        glassHighlight = false,
        keyShadowColor = Color.parseColor("#22963A50"),
        toolbarColor = Color.parseColor("#C43A60"),
        previewBackground = Color.parseColor("#FFFFFFFF"),
        previewTextColor = Color.parseColor("#D44E74"),
        previewBorderColor = Color.parseColor("#DC4048"),
        isDark = false,
        iosPanel = true,
        pillColor = Color.parseColor("#B3FFFFFF"),
    )

    /** Thủy Tinh: phím giọt thủy tinh tách từ ảnh mẫu; chữ xanh đen trên mọi phím. */
    val GLASS_RAIN = KeyboardTheme(
        id = "thuytinh",
        name = "Thủy Tinh",
        backgroundTop = Color.parseColor("#FBDDB4"),
        backgroundBottom = Color.parseColor("#F5CBBE"),
        keyColor = Color.TRANSPARENT,
        specialKeyColor = Color.TRANSPARENT,
        accentKeyColor = Color.TRANSPARENT,
        pressedKeyColor = Color.parseColor("#2E1B2333"),
        textColor = Color.parseColor("#1B2333"),
        specialTextColor = Color.parseColor("#1B2333"),
        accentTextColor = Color.parseColor("#1B2333"),
        hintColor = Color.parseColor("#4A5570"),
        borderColor = null,
        borderWidthDp = 0f,
        glowColor = Color.parseColor("#2F6BCB"),
        glassHighlight = false,
        keyShadowColor = Color.parseColor("#33784830"),
        toolbarColor = Color.parseColor("#3A4256"),
        previewBackground = Color.parseColor("#F2FFFFFF"),
        previewTextColor = Color.parseColor("#1B2333"),
        previewBorderColor = Color.parseColor("#B3FFFFFF"),
        isDark = false,
        iosPanel = true,
        pillColor = Color.parseColor("#99FFFFFF"),
    )

    val ALL = listOf(DEFAULT, GLASS_DARK, CLEAR, LIQUID, ANGEL, TET, DEVIL, CAR, NEON_PACK, XMAS, CUTE, GLASS_RAIN)

    /** Theme cũ đã bỏ được chuyển về Sáng / Tối tương ứng. */
    fun byId(id: String?): KeyboardTheme = when (id) {
        GLASS_DARK.id, NEON.id, OBSIDIAN.id -> GLASS_DARK
        CLEAR.id -> CLEAR
        LIQUID.id -> LIQUID
        ANGEL.id -> ANGEL
        TET.id -> TET
        DEVIL.id -> DEVIL
        CAR.id -> CAR
        NEON_PACK.id -> NEON_PACK
        XMAS.id -> XMAS
        CUTE.id -> CUTE
        GLASS_RAIN.id -> GLASS_RAIN
        else -> DEFAULT
    }

    /**
     * Theme thực dùng: Sáng / Tối / Tự động (theo chế độ tối của máy).
     * Có hình nền (Trống đồng / Ảnh của bạn) → phím kính trong suốt, chữ trắng; mặt kính khúc xạ
     * do KeyboardRootView vẽ (GlassRefraction).
     */
    fun resolve(context: Context, settings: KeyboardSettings): KeyboardTheme {
        val base = if (!settings.autoTheme) byId(settings.themeId) else {
            val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            if (night) GLASS_DARK else DEFAULT
        }
        // Thiên thần có hình nền riêng, cố định → bỏ qua lựa chọn hình nền
        return if (base.hasFixedBg || settings.bgKind == KeyboardSettings.BG_NONE) base else imageGlass(base)
    }

    /**
     * Biến thể "kính trên hình nền": thân phím trong suốt (mặt kính khúc xạ vẽ riêng).
     * Sáng: kính trắng sữa + chữ đen (như iPhone). Tối: kính đen trong + chữ trắng.
     */
    fun imageGlass(base: KeyboardTheme): KeyboardTheme {
        val dark = base.isDark
        val text = if (dark) Color.WHITE else base.textColor
        return base.copy(
            id = base.id + "_img",
            keyColor = Color.TRANSPARENT,
            specialKeyColor = Color.TRANSPARENT,
            accentKeyColor = Color.TRANSPARENT,
            pressedKeyColor = if (dark) Color.argb(90, 255, 255, 255) else Color.argb(70, 0, 0, 0),
            textColor = text,
            specialTextColor = text,
            accentTextColor = text,
            hintColor = if (dark) Color.argb(190, 255, 255, 255) else Color.argb(170, 40, 40, 48),
            borderColor = null,
            borderWidthDp = 0f,
            glassHighlight = false,
            keyShadowColor = null,
            toolbarColor = if (dark) Color.WHITE else Color.parseColor("#1C1F24"),
            iosPanel = true,
            pillColor = if (dark) Color.argb(51, 255, 255, 255) else Color.argb(150, 255, 255, 255),
        )
    }
}
