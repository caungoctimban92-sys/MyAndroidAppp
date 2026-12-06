package com.petgame.chicken.domain

/**
 * ============================================================
 *  THÔNG SỐ CÂN BẰNG GAME (chỉnh ở đây, không cần sửa logic)
 * ============================================================
 * Tất cả tốc độ đều tính theo "điểm / giờ thời gian thực".
 */
object GameConfig {
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE

    // ---------- Tốc độ suy giảm khi THỨC ----------
    const val HUNGER_DECAY_PER_HOUR = 8f      // ~12.5 giờ từ 100 về 0
    const val ENERGY_DECAY_PER_HOUR = 6f      // ~16.6 giờ từ 100 về 0
    const val HYGIENE_DECAY_PER_HOUR = 5f     // ~20 giờ từ 100 về 0

    // ---------- Khi NGỦ ----------
    const val ENERGY_REGEN_PER_HOUR = 25f     // hồi đầy từ 0 trong ~4 giờ
    const val SLEEP_HUNGER_FACTOR = 0.5f      // ngủ thì đói chậm hơn một nửa
    const val SLEEP_HYGIENE_FACTOR = 0.5f

    // ---------- Khi ỐM ----------
    const val SICK_ENERGY_FACTOR = 1.5f       // ốm thì mệt nhanh hơn

    // ---------- Tăng trưởng ----------
    /** Thời gian ấp để trứng nở (thời gian thực). */
    const val EGG_HATCH_MS = 10 * MINUTE

    /** Điểm tăng trưởng mỗi giờ khi gà con được chăm tốt. */
    const val GROWTH_PER_HOUR = 12.5f         // => ~8 giờ chăm tốt để trưởng thành
    const val GROWTH_TO_ADULT = 100f

    /** Chỉ số tối thiểu để gà được tính là "đang được chăm tốt" (mới tăng trưởng). */
    const val GOOD_CARE_MIN_STAT = 30f

    // ---------- Ốm ----------
    /** Dưới mức này Đói/Vệ sinh được coi là nguy hiểm. */
    const val CRITICAL_STAT = 20f

    /** Ở mức nguy hiểm cộng dồn quá lâu sẽ bị ốm. */
    const val SICK_AFTER_NEGLECT_MS = 2 * HOUR

    /** Khỏi ốm khi cả Đói và Vệ sinh đều đạt mức này. */
    const val RECOVER_MIN_STAT = 60f

    // ---------- Thao tác ----------
    const val FEED_AMOUNT = 25f
    const val FEED_HYGIENE_COST = 4f          // ăn xong hơi bẩn
    const val CLEAN_AMOUNT = 40f
    const val CLEAN_ENERGY_COST = 3f
    const val MIN_ENERGY_TO_WAKE = 0f

    // ---------- Engine ----------
    /** Bước tích phân khi mô phỏng thời gian ngoại tuyến. */
    const val SIMULATION_STEP_MS = MINUTE

    /** Giới hạn thời gian ngoại tuyến tối đa được tính (tránh mô phỏng vô hạn). */
    const val MAX_OFFLINE_MS = 14 * 24 * HOUR

    /** Hệ số tua nhanh khi bật chế độ test trên điện thoại. */
    const val DEBUG_TIME_SCALE = 60L          // 1 phút thật = 1 giờ trong game
}
