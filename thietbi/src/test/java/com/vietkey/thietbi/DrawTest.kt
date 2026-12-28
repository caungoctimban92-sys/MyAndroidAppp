package com.vietkey.thietbi

import android.graphics.Bitmap
import android.graphics.Canvas
import com.vietkey.keyboard.ime.KeyType
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/** Vẽ bàn phím thật ra ảnh bằng bộ vẽ của Android (Skia) trên từng cỡ màn. Phông chữ là của Android gốc, không phải của hãng. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DrawTest(private val d: Device) {
    @Test fun veDuPhim() {
        RuntimeEnvironment.setQualifiers(d.qualifiers)
        val r = Rig()
        val bmp = Bitmap.createBitmap(r.root.measuredWidth, r.root.measuredHeight, Bitmap.Config.ARGB_8888)
        r.root.draw(Canvas(bmp))
        File("build/dot_c/anh").apply { mkdirs() }.resolve(d.name.replace(' ', '_') + ".png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        var ox = 0f; var oy = 0f; var v: android.view.View = r.kv
        while (v !== r.root) { ox += v.left; oy += v.top; v = v.parent as android.view.View }
        fun lum(c: Int) = ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10
        val blank = r.keys.filter { it.type == KeyType.CHAR }.filter { k ->
            // giữa phím phải có nét chữ: chỗ sáng nhất và tối nhất khác nhau rõ
            val b = k.bounds; var lo = 255; var hi = 0
            for (y in (b.centerY() - b.height() * .22f).toInt()..(b.centerY() + b.height() * .22f).toInt())
                for (x in (b.centerX() - b.width() * .2f).toInt()..(b.centerX() + b.width() * .2f).toInt()) { val l = lum(bmp.getPixel((x + ox).toInt(), (y + oy).toInt())); lo = minOf(lo, l); hi = maxOf(hi, l) }
            hi - lo < 60
        }.map { it.label }
        assertEquals("Phím không thấy chữ", emptyList<String>(), blank)
    }

    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0}") fun devices() = Device.ALL.map { arrayOf<Any>(it) }
    }
}
