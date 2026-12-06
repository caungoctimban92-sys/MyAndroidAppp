package com.petgame.chicken.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kiểm thử logic thuần — chạy trên JVM, không cần điện thoại. */
class PetEngineTest {

    private val minute = 60_000L
    private val hour = 60 * minute
    private val baby = PetState(stage = Stage.BABY, ageMs = GameConfig.EGG_HATCH_MS)

    @Test fun `trứng nở sau thời gian ấp`() {
        val s = PetEngine.simulate(PetState(), GameConfig.EGG_HATCH_MS)
        assertEquals(Stage.BABY, s.stage)
    }

    @Test fun `trứng không giảm chỉ số`() {
        val s = PetEngine.simulate(PetState(), 5 * minute)
        assertEquals(Stage.EGG, s.stage)
        assertEquals(80f, s.hunger, 0.001f)
    }

    @Test fun `đói giảm đúng tốc độ khi offline`() {
        val s = PetEngine.simulate(baby, 2 * hour)
        assertEquals(80f - 2 * GameConfig.HUNGER_DECAY_PER_HOUR, s.hunger, 0.01f)
    }

    @Test fun `đồng hồ chỉnh lùi thì không tính thời gian`() {
        assertEquals(0L, PetEngine.elapsedSince(lastExitMs = 10_000L, nowMs = 5_000L))
        assertEquals(0L, PetEngine.elapsedSince(lastExitMs = 0L, nowMs = 5_000L))
    }

    @Test fun `bỏ bê lâu thì bị ốm`() {
        val s = PetEngine.simulate(baby.copy(hunger = 10f, hygiene = 10f), GameConfig.SICK_AFTER_NEGLECT_MS)
        assertTrue(s.isSick)
    }

    @Test fun `cho ăn và dọn dẹp thì khỏi ốm`() {
        var s = baby.copy(hunger = 40f, hygiene = 30f, isSick = true)
        s = PetEngine.feed(s).state
        s = PetEngine.clean(s).state
        assertFalse(s.isSick)
    }

    @Test fun `ngủ hồi năng lượng và tự dậy khi đầy`() {
        // 50 -> 100 với tốc độ 25/giờ mất ~2 giờ; sau đó gà tự thức và năng lượng bắt đầu giảm lại
        val s = PetEngine.simulate(baby.copy(energy = 50f, isSleeping = true), 2 * hour + 5 * minute)
        assertFalse(s.isSleeping)
        assertTrue(s.energy > 99f)
    }

    @Test fun `chăm tốt thì gà con trưởng thành`() {
        var s = baby.copy(hunger = 100f, energy = 100f, hygiene = 100f)
        repeat(12) { // mô phỏng từng giờ có chăm sóc
            s = PetEngine.simulate(s, hour)
            s = s.copy(hunger = 100f, energy = 100f, hygiene = 100f)
        }
        assertEquals(Stage.ADULT, s.stage)
    }

    @Test fun `ốm thì không tăng trưởng`() {
        val s = PetEngine.simulate(baby.copy(isSick = true, hunger = 50f, hygiene = 50f), hour)
        assertEquals(0f, s.growthPoints, 0.001f)
    }

    @Test fun `không cho ăn khi đang ngủ`() {
        val r = PetEngine.feed(baby.copy(isSleeping = true))
        assertFalse(r.success)
    }
}
