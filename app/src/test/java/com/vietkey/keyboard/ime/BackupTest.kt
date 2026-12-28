package com.vietkey.keyboard.ime

import java.io.StringReader
import java.io.StringWriter
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Sao lưu / nhập lại từ đã học. */
class BackupTest {
    @Before fun start() { Typist(); UserDict.clear() }
    @After fun end() = UserDict.clear()

    private fun saved() = StringWriter().also { UserDict.save(it) }.toString().trim().lines().sorted()
    private fun fill() {
        repeat(5) { UserDict.learn("Tèobin", "anh") }; repeat(3) { UserDict.learn("ơn", "cảm") }
        repeat(4) { UserDict.learn("TikTok", null) }; repeat(2) { UserDict.reject("hok") }; UserDict.reject("bik")
    }

    @Test fun xuatRoiNhapLaiGiongHet() {
        fill(); val before = saved(); val file = UserDict.exportBackup()
        UserDict.clear(); assertEquals(0, UserDict.size)
        assertEquals(before.count { it.startsWith("W") }, UserDict.importBackup(file))
        assertEquals(before, saved())
        assertTrue(UserDict.isKnown("tèobin")); assertTrue(UserDict.isRejected("hok")); assertEquals("TikTok", UserDict.formOf("tiktok"))
        assertEquals(listOf("ơn"), UserDict.next("cảm", 3))
        UserDict.reject("bik"); assertTrue("lần hoàn tác đầu phải được nhớ", UserDict.isRejected("bik"))
    }

    @Test fun nhapHaiLanKhongCongDon() {
        fill(); val file = UserDict.exportBackup(); val before = saved()
        assertEquals(0, UserDict.importBackup(file)); assertEquals(0, UserDict.importBackup(file)); assertEquals(before, saved())
    }

    @Test fun nhapKhongXoaTuDangCo() {
        fill(); val file = UserDict.exportBackup(); UserDict.clear()
        repeat(9) { UserDict.learn("ơn", null) }; repeat(4) { UserDict.learn("mới", null) }
        UserDict.importBackup(file)
        assertEquals(9, UserDict.count("ơn")); assertEquals(4, UserDict.count("mới")); assertEquals(5, UserDict.count("tèobin"))
    }

    @Test fun xuatKhongLamMatCoCanLuu() { fill(); assertTrue(UserDict.dirty); UserDict.exportBackup(); assertTrue(UserDict.dirty) }

    @Test fun tepHongHoacLaKhongDoiGi() {
        fill(); val good = UserDict.exportBackup(); val before = saved(); val l = good.trimEnd().lines()
        val bad = listOf("", "xin chào", good.dropLast(12), (l.take(3) + l.drop(4)).joinToString("\n"), l.dropLast(1).joinToString("\n"),
            good.replace("W\t", "W\t<x>"), good.replaceFirst("TU-DA-HOC\t1", "TU-DA-HOC\t2"), good.replaceFirst(Regex("\\t5\n"), "\t-5\n"),
            good.replaceFirst(Regex("\\t5\n"), "\t99999999999\n"), "W\ta\t5\n", "\u0000\u0001PK")
        for (b in bad) { assertNull(b.take(40), UserDict.importBackup(b)); assertEquals(before, saved()) }
    }

    /** Trình soạn thảo trên máy tính đổi xuống dòng hoặc thêm dấu BOM thì vẫn nhập được. */
    @Test fun tepQuaMayTinhVanNhapDuoc() {
        fill(); val before = saved(); val file = "\uFEFF" + UserDict.exportBackup().replace("\n", "\r\n"); UserDict.clear()
        assertNotNull(UserDict.importBackup(file)); assertEquals(before, saved())
    }

    @Test fun tepRatLonVanTrongGioiHan() {
        fun w(i: Int) = "x" + i.toString().map { 'a' + (it - '0') }.joinToString("")
        val rows = (0 until 9000).map { "W\t${w(it)}\t${it + 1}" } + (0 until 5000).map { "B\t${w(it)}\t${w(it + 1)}\t2" } + (0 until 20).map { "B\tzz\t${w(it)}\t${it + 1}" }
        val file = "VIE-KEYBOARD\tTU-DA-HOC\t1\n" + rows.joinToString("\n") + "\nHET\t${rows.size}\n"
        assertNotNull(UserDict.importBackup(file)); assertTrue(UserDict.size <= 6000)
        val s = saved(); assertTrue(s.filter { it.startsWith("B\t") }.map { it.split('\t')[1] }.toSet().size <= 4000)
        assertTrue(s.count { it.startsWith("B\tzz\t") } <= 8)
    }

    /** Bản cũ (1.0.59) đọc tệp từ điển như trước: định dạng lưu trong máy không đổi. */
    @Test fun dinhDangLuuTrongMayKhongDoi() {
        fill(); val s = saved(); UserDict.clear(); UserDict.load(StringReader(s.joinToString("\n"))); assertEquals(s, saved())
        assertTrue(s.all { it[0] in "WRPCB" && it[1] == '\t' })
    }
}
