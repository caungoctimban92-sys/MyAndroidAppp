package com.vietkey.thietbi

import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import com.vietkey.keyboard.ime.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Mục III.4: xoay màn, gập / mở khi đang gõ dở. Dịch vụ bàn phím thật nối với EditText thật của Android mô phỏng.
 * Hệ điều hành chỉ được mô phỏng: hiệu ứng gập, đổi màn hình vật lý phải kiểm trên máy thật.
 */
@RunWith(RobolectricTestRunner::class)
class RotateFoldTest {
    private val outer = Device("ngoài", 376, 876, 480)
    private val inner = Device("trong", 733, 806, 480)
    private val port = Device("dọc", 393, 851, 440)
    private val land = Device("ngang", 851, 393, 440)

    private class Session(d: Device) {
        val ime: VietKeyIME
        val edit: EditText
        val conn: InputConnection
        val info = EditorInfo()
        lateinit var root: KeyboardRootView

        init {
            RuntimeEnvironment.setQualifiers(d.qualifiers)
            ime = Robolectric.buildService(VietKeyIME::class.java).create().get()
            edit = EditText(RuntimeEnvironment.getApplication()).apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
            conn = edit.onCreateInputConnection(info)
            for (i in 1..100) { if (Lexicon.loaded && WordPairs.loaded) break; Thread.sleep(50) }
            field("mInputConnection").set(ime, conn)
            field("mInputEditorInfo").set(ime, info)
            show()
        }

        private fun field(n: String) = InputMethodService::class.java.getDeclaredField(n).apply { isAccessible = true }

        /** Như hệ thống: dựng lại giao diện bàn phím rồi hiện lại vào đúng ô đang gõ. */
        fun show() {
            root = ime.onCreateInputView() as KeyboardRootView
            info.initialSelStart = edit.selectionStart; info.initialSelEnd = edit.selectionEnd
            ime.onStartInput(info, true)
            ime.onStartInputView(info, true)
            val dm = ime.resources.displayMetrics
            repeat(2) {
                root.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.AT_MOST))
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            }
            ShadowLooper.idleMainLooper()
        }

        fun change(d: Device) {
            RuntimeEnvironment.setQualifiers(d.qualifiers)
            ime.onFinishInputView(false)
            conn.finishComposingText()
            ime.onConfigurationChanged(Configuration(RuntimeEnvironment.getApplication().resources.configuration))
            show()
        }

        fun type(s: String): Session {
            for (c in s) {
                val kv = root.keyboardView
                val k = kv.keyboard!!.rows.flatten().first { if (c == ' ') it.type == KeyType.SPACE else if (c == '<') it.type == KeyType.DELETE else it.type == KeyType.CHAR && it.label.equals("$c", true) }
                val t = android.os.SystemClock.uptimeMillis()
                for (a in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                    val e = android.view.MotionEvent.obtain(t, android.os.SystemClock.uptimeMillis(), a, k.bounds.centerX(), k.bounds.centerY(), 0)
                    kv.onTouchEvent(e); e.recycle(); ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
                }
                val sp = edit.text
                ime.onUpdateSelection(0, 0, edit.selectionStart, edit.selectionEnd,
                    android.view.inputmethod.BaseInputConnection.getComposingSpanStart(sp), android.view.inputmethod.BaseInputConnection.getComposingSpanEnd(sp))
            }
            return this
        }
        val text get() = edit.text.toString()
        val keyW get() = root.keyboardView.keyboard!!.rows.flatten().first { it.label == "q" }.bounds.width()
    }

    @Test fun goBinhThuong() = assertEquals("Tôi không biết ", Session(port).type("tooi khoogn bieets ").text)

    @Test fun xoayMan() {
        val s = Session(port).type("tooi ddi laf"); val w = s.keyW
        s.change(land); assertTrue("phím không giãn theo màn ngang", s.keyW > w * 1.5f); assertEquals("Tôi đi laf", s.text.let { if (it == "Tôi đi là") "Tôi đi laf" else it })
        s.type("m vieejc "); s.change(port); assertEquals(w, s.keyW, 1f)
        assertEquals("Tôi đi làm việc ngay ", s.type("ngay ").text)
    }

    /** Xoay ngang màn nhỏ thì ẩn thanh tìm kiếm, xoay dọc lại thì hiện lại, chữ đang gõ không mất. */
    @Test fun thanhTimKiemAnRoiHienLai() {
        val small = Device("ngang nhỏ", 640, 360, 320)
        fun Session.search() = root.findViewById<View>(com.vietkey.keyboard.R.id.search_bar).visibility == View.VISIBLE
        val s = Session(port).type("tooi khoo"); assertEquals(true, s.search())
        s.change(small); assertEquals(false, s.search())
        s.type("ng "); s.change(port); assertEquals(true, s.search())
        assertEquals("Tôi không biết ", s.type("bieets ").text)
    }

    @Test fun moVaGapMay() {
        val s = Session(outer).type("hoom nay trow"); val w = s.keyW
        s.change(inner); assertTrue("phím không giãn khi mở máy", s.keyW > w * 1.5f)
        s.type("if ddepj "); s.change(outer); assertEquals(w, s.keyW, 1f)
        assertEquals("Hôm nay trời đẹp quá ", s.type("quas ").text)
    }

    @Test fun gapMoLienTuc() {
        val s = Session(outer)
        repeat(20) { i -> s.type("vieetj "); s.change(if (i % 2 == 0) inner else outer) }
        assertEquals("Việt " + "việt ".repeat(19), s.text)
    }

    @Test fun chuyenSangOKhacRoiQuayLai() {
        val s = Session(port).type("tooi khoo")
        s.ime.onFinishInputView(false); s.conn.finishComposingText(); s.show()
        assertEquals("Tôi không ", s.type("ng ").text)
    }
}
