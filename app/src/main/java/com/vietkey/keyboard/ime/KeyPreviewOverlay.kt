package com.vietkey.keyboard.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils
import com.vietkey.keyboard.theme.KeyboardTheme
import com.vietkey.keyboard.theme.ThemePresets
import kotlin.math.max

/**
 * Lớp phủ trong suốt vẽ bong bóng phóng to ký tự phía trên ngón tay.
 * Không nhận sự kiện chạm.
 */
class KeyPreviewOverlay @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private var theme: KeyboardTheme = ThemePresets.NEON
    private var label: String? = null
    private val keyRect = RectF()
    private val bubble = RectF()
    private var rowHeight = dp(52f)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setTheme(theme: KeyboardTheme, rowHeight: Float) {
        this.theme = theme
        this.rowHeight = rowHeight
        invalidate()
    }

    /** [rect] tính theo tọa độ của chính overlay này. */
    fun show(label: String, rect: RectF) {
        this.label = label
        keyRect.set(rect)
        invalidate()
    }

    fun hide() {
        if (label != null) {
            label = null
            invalidate()
        }
    }

    // ------------------------------------------------------------ menu chọn dấu
    private var accentItems: List<String>? = null
    private var accentSelected = 0
    private val accentRect = RectF()
    private val cellRect = RectF()
    private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** [rect] tính theo tọa độ của chính overlay này. */
    fun showAccentPanel(items: List<String>, selected: Int, rect: RectF) {
        accentItems = items
        accentSelected = selected
        accentRect.set(rect)
        if (accentRect.top < 0f) accentRect.offset(0f, -accentRect.top)
        invalidate()
    }

    fun hideAccentPanel() {
        if (accentItems != null) {
            accentItems = null
            invalidate()
        }
    }

    private fun drawAccentPanel(canvas: Canvas, items: List<String>) {
        val radius = dp(12f)
        shadowPaint.color = ColorUtils.setAlphaComponent(0xFF000000.toInt(), 70)
        accentRect.offset(0f, dp(2f))
        canvas.drawRoundRect(accentRect, radius, radius, shadowPaint)
        accentRect.offset(0f, -dp(2f))

        bgPaint.color = theme.previewBackground
        canvas.drawRoundRect(accentRect, radius, radius, bgPaint)
        theme.previewBorderColor?.let {
            borderPaint.strokeWidth = dp(1.2f)
            borderPaint.color = it
            canvas.drawRoundRect(accentRect, radius, radius, borderPaint)
        }

        val cellW = accentRect.width() / items.size
        textPaint.textSize = accentRect.height() * 0.46f
        items.forEachIndexed { i, s ->
            cellRect.set(
                accentRect.left + i * cellW, accentRect.top,
                accentRect.left + (i + 1) * cellW, accentRect.bottom
            )
            if (i == accentSelected) {
                cellRect.inset(dp(3f), dp(4f))
                selPaint.color = theme.glowColor
                canvas.drawRoundRect(cellRect, dp(8f), dp(8f), selPaint)
                // Neon: chữ tối trên nền Cyan để dễ đọc
                textPaint.color = if (theme.id == "neon") 0xFF001018.toInt() else theme.accentTextColor
            } else {
                textPaint.color = theme.previewTextColor
            }
            val cy = cellRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(s, cellRect.centerX(), cy, textPaint)
        }
    }

    override fun onDraw(canvas: Canvas) {
        accentItems?.let {
            drawAccentPanel(canvas, it)
            return
        }
        val text = label ?: return
        val w = max(keyRect.width() * 1.35f, dp(46f))
        val h = rowHeight * 1.25f
        var left = keyRect.centerX() - w / 2f
        if (width > w + dp(4f)) left = left.coerceIn(dp(2f), width - w - dp(2f))
        val bottom = keyRect.top + dp(6f)
        val top = max(0f, bottom - h)
        bubble.set(left, top, left + w, top + h)
        val radius = dp(12f)

        // bóng đổ mềm
        shadowPaint.color = ColorUtils.setAlphaComponent(0xFF000000.toInt(), 60)
        bubble.offset(0f, dp(2f))
        canvas.drawRoundRect(bubble, radius, radius, shadowPaint)
        bubble.offset(0f, -dp(2f))

        bgPaint.color = theme.previewBackground
        canvas.drawRoundRect(bubble, radius, radius, bgPaint)

        theme.previewBorderColor?.let { border ->
            if (theme.glassHighlight) {
                for (i in 3 downTo 1) {
                    val spread = dp(2f) * i
                    glowPaint.strokeWidth = spread
                    glowPaint.color = ColorUtils.setAlphaComponent(border, 60 / i)
                    canvas.drawRoundRect(bubble, radius, radius, glowPaint)
                }
            }
            borderPaint.strokeWidth = dp(1.2f)
            borderPaint.color = border
            canvas.drawRoundRect(bubble, radius, radius, borderPaint)
        }

        textPaint.color = theme.previewTextColor
        textPaint.textSize = if (text.codePointCount(0, text.length) > 1 && text.length > 2)
            h * 0.36f else h * 0.52f
        val cy = bubble.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(text, bubble.centerX(), cy, textPaint)
    }
}
