package com.vietkey.keyboard.ime

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Chụp lại hành vi HIỆN TẠI (kể cả hành vi sai) để thấy mọi thay đổi ngoài ý muốn.
 * PASS ở đây chỉ có nghĩa "không đổi so với mốc", KHÔNG có nghĩa là đúng.
 * Kết quả mới nhất luôn được ghi ra app/build/phase2/; khi thay đổi là cố ý và đã duyệt thì chép đè vào src/test/resources.
 */
class BaselineTest {
    private fun compare(name: String, lines: List<String>) {
        File("build/phase2").apply { mkdirs() }.resolve(name).writeText(lines.joinToString("\n", postfix = "\n"))
        val saved = javaClass.classLoader!!.getResource(name)?.readText(Charsets.UTF_8) ?: ""
        assertEquals("Khác mốc $name", saved, lines.joinToString("\n", postfix = "\n"))
    }

    @Test fun ketQuaTungCaKhongDoi() = compare("phase2_baseline.tsv",
        listOf("id\ttrang_thai\tca\tdung_phai_la\thien_tai_ra") + Phase2Cases.all.map { c ->
            val now = c.run()
            listOf(c.id, if (now == c.expected) "PASS" else "FAIL", c.title, c.expected, now).joinToString("\t")
        })

    @Test fun soDoDienRongKhongDoi() = compare("phase2_metrics.tsv", Phase2Metrics.all().map { (k, v) -> "$k\t$v" })
}
