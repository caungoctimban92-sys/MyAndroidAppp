package com.vietkey.thietbi

import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import androidx.appcompat.view.ContextThemeWrapper
import com.vietkey.keyboard.R
import com.vietkey.keyboard.ime.*
import com.vietkey.keyboard.prefs.KeyboardPrefs
import com.vietkey.keyboard.theme.ThemePresets
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowLooper

/** Một màn hình trong ma trận Đợt C. Kích thước máy gập là ước lượng, cần đo lại trên máy thật. */
class Device(val name: String, val w: Int, val h: Int, val dpi: Int) {
    val landscape get() = w > h
    val qualifiers get() = "w${w}dp-h${h}dp-${if (landscape) "land" else "port"}-${dpi}dpi"
    override fun toString() = name

    companion object {
        val ALL = listOf(
            Device("Nho 320dp", 320, 569, 240), Device("Nho 360dp 320dpi", 360, 640, 320), Device("360dp 480dpi", 360, 800, 480),
            Device("Pho thong 393dp", 393, 851, 440), Device("Pho thong 412dp", 412, 915, 420), Device("Pho thong 412dp 560dpi", 412, 892, 560),
            Device("Lon 432dp", 432, 960, 480), Device("X Fold3 man ngoai", 376, 876, 480), Device("X Fold3 man trong", 733, 806, 480),
            Device("Z Fold man trong", 674, 842, 420), Device("May tinh bang", 800, 1280, 240), Device("Xoay ngang nho", 640, 360, 320),
            Device("Xoay ngang 851dp", 851, 393, 440), Device("X Fold3 man trong ngang", 806, 733, 480), Device("May tinh bang ngang", 1280, 800, 240),
        )
    }
}

/** Bàn phím THẬT (keyboard_root.xml, KeyboardView) dựng trên màn hình đang giả lập, chạm bằng MotionEvent. */
class Rig(val numberRow: Boolean = true, theme: String? = null, search: Boolean = true) {
    val ctx = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_VietKey)
    val density = ctx.resources.displayMetrics.density
    val screenW = ctx.resources.displayMetrics.widthPixels
    val screenH = ctx.resources.displayMetrics.heightPixels
    val out = ArrayList<String>()
    val root = LayoutInflater.from(ctx).inflate(R.layout.keyboard_root, null) as KeyboardRootView
    val kv get() = root.keyboardView

    init {
        val prefs = KeyboardPrefs(ctx)
        prefs.putBool(KeyboardPrefs.KEY_NUMBER_ROW, numberRow)
        prefs.putBool(KeyboardPrefs.KEY_SEARCH_BAR, search)
        if (theme != null) prefs.setTheme(theme)
        val st = prefs.load()
        kv.listener = object : KeyboardView.Listener {
            override fun onKeyDown(key: Key) = Unit
            override fun onKey(key: Key) { out += if (key.type == KeyType.CHAR) key.output else key.type.name }
            override fun onLongPressText(text: String) { out += "giu:$text" }
            override fun onSpaceLongPress() { out += "giu:SPACE" }
            override fun onCursorMove(steps: Int) { out += "vuot:$steps" }
        }
        root.applySettings(ThemePresets.resolve(ctx, st), st)
        kv.keyboard = KeyboardLayouts.alpha(numberRow, st.spaceLabel, st.iosBottomRow)
        layout()
    }

    fun layout() {
        repeat(2) {
            root.measure(View.MeasureSpec.makeMeasureSpec(screenW, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(screenH, View.MeasureSpec.AT_MOST))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        }
        ShadowLooper.idleMainLooper()
    }

    val keys: List<Key> get() = kv.keyboard!!.rows.flatten().filter { it.type != KeyType.SPACER }
    fun key(label: String): Key = keys.first { it.label == label }
    fun key(type: KeyType): Key = keys.first { it.type == type }

    private var downAt = 0L
    private fun now() = android.os.SystemClock.uptimeMillis()
    fun idle(ms: Long) { ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS) }
    private fun send(action: Int, vararg pts: Pair<Float, Float>) {
        val props = Array(pts.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val co = Array(pts.size) { i -> MotionEvent.PointerCoords().apply { x = pts[i].first; y = pts[i].second; pressure = 1f; size = 1f } }
        val e = MotionEvent.obtain(downAt, now(), action, pts.size, props, co, 0, 0, 1f, 1f, 0, 0, 0, 0)
        kv.onTouchEvent(e); e.recycle()
    }
    fun down(x: Float, y: Float) { downAt = now(); send(MotionEvent.ACTION_DOWN, x to y) }
    fun move(x: Float, y: Float) = send(MotionEvent.ACTION_MOVE, x to y)
    fun up(x: Float, y: Float) = send(MotionEvent.ACTION_UP, x to y)

    /** Chạm một phím, lệch ([fx], [fy]) so với tâm, tính theo bề ngang và chiều cao phím. */
    fun tap(k: Key, fx: Float = 0f, fy: Float = 0f, holdMs: Long = 60) {
        val x = k.bounds.centerX() + k.bounds.width() * fx; val y = k.bounds.centerY() + k.bounds.height() * fy
        down(x, y); idle(holdMs); up(x, y); idle(60)
    }
    /** Hai ngón chồng nhau: ngón sau chạm trước khi ngón trước nhấc. */
    fun overlap(a: Key, b: Key) {
        val p = a.bounds.centerX() to a.bounds.centerY(); val q = b.bounds.centerX() to b.bounds.centerY()
        downAt = now(); send(MotionEvent.ACTION_DOWN, p); idle(50)
        send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), p, q); idle(25)
        send(MotionEvent.ACTION_POINTER_UP, p, q); idle(25)
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_FINGER })
        val co = arrayOf(MotionEvent.PointerCoords().apply { x = q.first; y = q.second; pressure = 1f; size = 1f })
        MotionEvent.obtain(downAt, now(), MotionEvent.ACTION_UP, 1, props, co, 0, 0, 1f, 1f, 0, 0, 0, 0).let { kv.onTouchEvent(it); it.recycle() }
        idle(60)
    }
    fun take(): List<String> = out.toList().also { out.clear() }
}
