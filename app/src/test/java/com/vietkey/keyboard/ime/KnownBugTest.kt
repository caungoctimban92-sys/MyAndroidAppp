package com.vietkey.keyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Lỗi đã xác minh, CHƯA sửa: so với kết quả ĐÚNG mong muốn nên hiện FAIL thật (cố ý, không bỏ qua, không đảo ngược).
 * Một ca chuyển sang PASS nghĩa là lỗi đã hết → đổi ca đó sang Kind.WORKING và cập nhật phase2_baseline.tsv.
 */
@RunWith(Parameterized::class)
class KnownBugTest(private val case: Case) {
    @Test fun loiChuaSua() = assertEquals(case.toString(), case.expected, case.run())

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun cases() = Phase2Cases.all.filter { it.kind == Kind.KNOWN_BUG }
    }
}
