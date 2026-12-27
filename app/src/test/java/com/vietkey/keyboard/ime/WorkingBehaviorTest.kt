package com.vietkey.keyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Hành vi hiện đang đúng: mọi ca phải PASS. FAIL ở đây = hồi quy. */
@RunWith(Parameterized::class)
class WorkingBehaviorTest(private val case: Case) {
    @Test fun dangDung() = assertEquals(case.toString(), case.expected, case.run())

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases() = Phase2Cases.all.filter { it.kind == Kind.WORKING }
    }
}
