package com.petgame.chicken.data

import android.content.Context
import android.content.SharedPreferences
import com.petgame.chicken.domain.PetState
import com.petgame.chicken.domain.Stage

/**
 * ============================================================
 *  LỚP LƯU TRỮ (Persistence)
 * ============================================================
 * Lưu PetState và last_exit_timestamp vào SharedPreferences.
 * Trạng thái và mốc thời gian luôn được ghi CÙNG LÚC (một lần apply) để
 * đảm bảo "chỉ số này đúng tại thời điểm này" — tránh tính trùng hoặc mất thời gian.
 */
class PetRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Snapshot đã lưu: trạng thái + thời điểm lưu (epoch ms). */
    data class Snapshot(val state: PetState, val lastExitTimestamp: Long)

    /** Đọc dữ liệu; nếu chưa có (lần đầu cài) trả về trứng mới với timestamp = 0. */
    fun load(): Snapshot {
        if (!prefs.contains(KEY_STAGE)) return Snapshot(PetState(), 0L)
        val state = PetState(
            stage = runCatching { Stage.valueOf(prefs.getString(KEY_STAGE, null)!!) }
                .getOrDefault(Stage.EGG),
            hunger = prefs.getFloat(KEY_HUNGER, 80f),
            energy = prefs.getFloat(KEY_ENERGY, 80f),
            hygiene = prefs.getFloat(KEY_HYGIENE, 80f),
            growthPoints = prefs.getFloat(KEY_GROWTH, 0f),
            ageMs = prefs.getLong(KEY_AGE, 0L),
            isSleeping = prefs.getBoolean(KEY_SLEEPING, false),
            isSick = prefs.getBoolean(KEY_SICK, false),
            neglectMs = prefs.getLong(KEY_NEGLECT, 0L),
        )
        return Snapshot(state, prefs.getLong(KEY_LAST_EXIT, 0L))
    }

    /** Ghi trạng thái kèm mốc thời gian [timestamp] (mặc định: bây giờ). */
    fun save(state: PetState, timestamp: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putString(KEY_STAGE, state.stage.name)
            .putFloat(KEY_HUNGER, state.hunger)
            .putFloat(KEY_ENERGY, state.energy)
            .putFloat(KEY_HYGIENE, state.hygiene)
            .putFloat(KEY_GROWTH, state.growthPoints)
            .putLong(KEY_AGE, state.ageMs)
            .putBoolean(KEY_SLEEPING, state.isSleeping)
            .putBoolean(KEY_SICK, state.isSick)
            .putLong(KEY_NEGLECT, state.neglectMs)
            .putLong(KEY_LAST_EXIT, timestamp)
            .apply()
    }

    /** Chế độ tua nhanh để test (lưu lại để thời gian offline cũng được tua nhanh). */
    var fastMode: Boolean
        get() = prefs.getBoolean(KEY_FAST_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_FAST_MODE, value).apply()

    /** Xóa toàn bộ dữ liệu -> bắt đầu lại từ quả trứng. */
    fun reset() = prefs.edit().clear().apply()

    companion object {
        private const val PREFS_NAME = "chicken_pet_save"
        const val KEY_LAST_EXIT = "last_exit_timestamp"
        private const val KEY_STAGE = "stage"
        private const val KEY_HUNGER = "hunger"
        private const val KEY_ENERGY = "energy"
        private const val KEY_HYGIENE = "hygiene"
        private const val KEY_GROWTH = "growth_points"
        private const val KEY_AGE = "age_ms"
        private const val KEY_SLEEPING = "is_sleeping"
        private const val KEY_SICK = "is_sick"
        private const val KEY_NEGLECT = "neglect_ms"
        private const val KEY_FAST_MODE = "fast_mode"
    }
}
