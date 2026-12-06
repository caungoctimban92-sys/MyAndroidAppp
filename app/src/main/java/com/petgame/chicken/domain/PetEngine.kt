package com.petgame.chicken.domain

import com.petgame.chicken.domain.GameConfig as C

/**
 * ============================================================
 *  OFFLINE TIME ENGINE + LOGIC CHĂM SÓC
 * ============================================================
 * Object thuần Kotlin, KHÔNG dùng bất kỳ API Android nào -> chạy được trong unit test JVM.
 *
 * Nguyên tắc:
 *  - Mọi hàm đều "pure": nhận PetState cũ, trả PetState mới.
 *  - Thời gian trôi qua (dù 1 giây khi đang mở app hay 3 ngày khi tắt app) đều đi qua
 *    cùng một hàm [simulate], nên hành vi online và offline luôn nhất quán.
 *  - Thời gian dài được chia nhỏ thành từng bước 1 phút để các ngưỡng (bị ốm, tự thức dậy,
 *    nở trứng, lên giai đoạn) xảy ra đúng thời điểm thay vì bị "nhảy cóc".
 */
object PetEngine {

    // ------------------------------------------------------------------
    //  1. TÍNH THỜI GIAN
    // ------------------------------------------------------------------

    /**
     * Tính thời gian đã trôi qua giữa lần lưu trước và hiện tại.
     * - Nếu chưa từng lưu (lastExit <= 0) -> 0 (game mới).
     * - Nếu đồng hồ máy bị chỉnh lùi (now < lastExit) -> 0, không cho "quay ngược thời gian".
     * - Giới hạn tối đa [GameConfig.MAX_OFFLINE_MS].
     */
    fun elapsedSince(lastExitMs: Long, nowMs: Long, timeScale: Long = 1L): Long {
        if (lastExitMs <= 0L || nowMs <= lastExitMs) return 0L
        val raw = (nowMs - lastExitMs).coerceAtMost(C.MAX_OFFLINE_MS)
        return (raw * timeScale).coerceAtMost(C.MAX_OFFLINE_MS)
    }

    /**
     * Mô phỏng [elapsedMs] mili-giây trôi qua. Dùng cho cả:
     *  - Bù thời gian ngoại tuyến khi onResume.
     *  - Nhịp "tick" mỗi giây khi app đang mở.
     */
    fun simulate(start: PetState, elapsedMs: Long): PetState {
        if (elapsedMs <= 0L) return start
        var state = start
        var remaining = elapsedMs
        while (remaining > 0L) {
            val dt = minOf(remaining, C.SIMULATION_STEP_MS)
            state = step(state, dt)
            remaining -= dt
        }
        return state
    }

    /** Một bước mô phỏng nhỏ (<= 1 phút). */
    private fun step(s: PetState, dtMs: Long): PetState {
        val newAge = s.ageMs + dtMs

        // --- Giai đoạn TRỨNG: chỉ số đứng yên, chỉ đếm thời gian ấp ---
        if (s.stage == Stage.EGG) {
            return if (newAge >= C.EGG_HATCH_MS) {
                s.copy(stage = Stage.BABY, ageMs = newAge, growthPoints = 0f)
            } else {
                s.copy(ageMs = newAge)
            }
        }

        val hours = dtMs / 3_600_000f

        // --- Đói & Vệ sinh giảm dần (ngủ thì giảm chậm hơn) ---
        val hungerRate = C.HUNGER_DECAY_PER_HOUR * if (s.isSleeping) C.SLEEP_HUNGER_FACTOR else 1f
        val hygieneRate = C.HYGIENE_DECAY_PER_HOUR * if (s.isSleeping) C.SLEEP_HYGIENE_FACTOR else 1f
        val hunger = clamp(s.hunger - hungerRate * hours)
        val hygiene = clamp(s.hygiene - hygieneRate * hours)

        // --- Năng lượng: ngủ thì hồi, thức thì giảm (ốm giảm nhanh hơn) ---
        val energy = if (s.isSleeping) {
            clamp(s.energy + C.ENERGY_REGEN_PER_HOUR * hours)
        } else {
            val factor = if (s.isSick) C.SICK_ENERGY_FACTOR else 1f
            clamp(s.energy - C.ENERGY_DECAY_PER_HOUR * factor * hours)
        }
        // Ngủ đủ (năng lượng đầy) thì tự thức dậy
        val sleeping = s.isSleeping && energy < 100f

        // --- Bộ đếm bỏ bê -> quyết định ốm ---
        val critical = hunger < C.CRITICAL_STAT || hygiene < C.CRITICAL_STAT
        val neglect = if (critical) s.neglectMs + dtMs else (s.neglectMs - dtMs).coerceAtLeast(0L)
        var sick = s.isSick || neglect >= C.SICK_AFTER_NEGLECT_MS

        var next = s.copy(
            ageMs = newAge,
            hunger = hunger,
            energy = energy,
            hygiene = hygiene,
            isSleeping = sleeping,
            neglectMs = neglect,
            isSick = sick,
        )
        next = checkRecovery(next)
        sick = next.isSick

        // --- Tăng trưởng: chỉ khi khỏe mạnh và mọi chỉ số đủ tốt ---
        val wellCared = !sick &&
            hunger >= C.GOOD_CARE_MIN_STAT &&
            energy >= C.GOOD_CARE_MIN_STAT &&
            hygiene >= C.GOOD_CARE_MIN_STAT
        if (wellCared) {
            val growth = next.growthPoints + C.GROWTH_PER_HOUR * hours
            next = when {
                next.stage == Stage.BABY && growth >= C.GROWTH_TO_ADULT ->
                    next.copy(stage = Stage.ADULT, growthPoints = 0f)
                else ->
                    next.copy(growthPoints = growth.coerceAtMost(C.GROWTH_TO_ADULT))
            }
        }
        return next
    }

    // ------------------------------------------------------------------
    //  2. KIỂM TRA ỐM / KHỎI ỐM
    // ------------------------------------------------------------------

    /** Khỏi ốm khi Đói và Vệ sinh đều đã được chăm lên mức an toàn. */
    private fun checkRecovery(s: PetState): PetState =
        if (s.isSick && s.hunger >= C.RECOVER_MIN_STAT && s.hygiene >= C.RECOVER_MIN_STAT) {
            s.copy(isSick = false, neglectMs = 0L)
        } else s

    /** Có đang ở vùng nguy hiểm (sắp ốm) không — dùng cho UI cảnh báo. */
    fun isInDanger(s: PetState): Boolean =
        s.stage != Stage.EGG && (s.hunger < C.CRITICAL_STAT || s.hygiene < C.CRITICAL_STAT)

    // ------------------------------------------------------------------
    //  3. CÁC HÀM CHĂM SÓC
    // ------------------------------------------------------------------

    /** Cho ăn: tăng Đói (no hơn), hơi giảm Vệ sinh. */
    fun feed(s: PetState): ActionResult {
        if (s.stage == Stage.EGG) return fail(s, "Trứng chưa nở, chưa ăn được!")
        if (s.isSleeping) return fail(s, "Gà đang ngủ, đừng đánh thức để cho ăn nhé.")
        if (s.hunger >= 100f) return fail(s, "Gà đã no căng rồi!")
        val fed = s.copy(
            hunger = clamp(s.hunger + C.FEED_AMOUNT),
            hygiene = clamp(s.hygiene - C.FEED_HYGIENE_COST),
        )
        val after = checkRecovery(fed)
        val msg = if (s.isSick && !after.isSick) "Ăn ngon! Gà đã khỏi ốm 🎉" else "Măm măm! Gà đã được cho ăn."
        return ActionResult(after, true, msg)
    }

    /** Ngủ / Thức: bật tắt trạng thái ngủ. Khi ngủ năng lượng được hồi phục. */
    fun sleep(s: PetState): ActionResult {
        if (s.stage == Stage.EGG) return fail(s, "Trứng thì lúc nào cũng đang ngủ rồi 🥚")
        return if (s.isSleeping) {
            ActionResult(s.copy(isSleeping = false), true, "Gà đã thức dậy!")
        } else {
            if (s.energy >= 100f) return fail(s, "Gà còn đầy năng lượng, chưa buồn ngủ.")
            ActionResult(s.copy(isSleeping = true), true, "Gà đi ngủ... Zzz")
        }
    }

    /** Dọn vệ sinh: tăng Vệ sinh, tốn chút năng lượng. */
    fun clean(s: PetState): ActionResult {
        if (s.stage == Stage.EGG) return fail(s, "Trứng vẫn sạch bóng!")
        if (s.isSleeping) return fail(s, "Gà đang ngủ, để lát nữa dọn nhé.")
        if (s.hygiene >= 100f) return fail(s, "Đã sạch sẽ tinh tươm rồi!")
        val cleaned = s.copy(
            hygiene = clamp(s.hygiene + C.CLEAN_AMOUNT),
            energy = clamp(s.energy - C.CLEAN_ENERGY_COST),
        )
        val after = checkRecovery(cleaned)
        val msg = if (s.isSick && !after.isSick) "Sạch sẽ! Gà đã khỏi ốm 🎉" else "Đã dọn dẹp sạch sẽ ✨"
        return ActionResult(after, true, msg)
    }

    // ------------------------------------------------------------------
    //  Tiện ích
    // ------------------------------------------------------------------
    private fun clamp(v: Float) = v.coerceIn(0f, 100f)
    private fun fail(s: PetState, msg: String) = ActionResult(s, false, msg)
}
