package xyz.kalalokia.texto.editor

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface

class GutterRenderer(
    var isVisible: Boolean = true,
    var horizontalPaddingDp: Float = 16f,
) {
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        color = Color.parseColor("#888888")
        textAlign = Paint.Align.RIGHT
    }

    private val activeLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        color = Color.parseColor("#FFFFFF")
        textAlign = Paint.Align.RIGHT
    }

    private val backgroundPaint = Paint().apply {
        color = Color.parseColor("#181818")
        style = Paint.Style.FILL
    }

    private val dividerPaint = Paint().apply {
        color = Color.parseColor("#333333")
        strokeWidth = 2f
        style = Paint.Style.STROKE
    }

    var gutterWidth: Float = 0f
        private set

    fun updateMetrics(totalLines: Int, textSizePx: Float) {
        textPaint.textSize = textSizePx
        activeLinePaint.textSize = textSizePx
        val digitWidth = textPaint.measureText("0")
        gutterWidth = if (isVisible) {
            ViewportMath.computeGutterWidth(totalLines, digitWidth, horizontalPaddingDp * 2)
        } else {
            0f
        }
    }

    fun applyTheme(theme: xyz.kalalokia.texto.theme.EditorTheme) {
        textPaint.color = theme.gutterTextColor
        activeLinePaint.color = theme.activeLineNumberColor
        backgroundPaint.color = theme.gutterBackgroundColor
        dividerPaint.color = if (theme.backgroundColor == Color.BLACK) {
            Color.parseColor("#222222")
        } else {
            Color.parseColor("#333333")
        }
    }

    fun drawBackground(canvas: Canvas, viewHeight: Float) {
        if (!isVisible || gutterWidth <= 0f) return
        canvas.drawRect(0f, 0f, gutterWidth, viewHeight, backgroundPaint)
        canvas.drawLine(gutterWidth, 0f, gutterWidth, viewHeight, dividerPaint)
    }

    fun drawLineNumber(
        canvas: Canvas,
        visualRow: Int,
        lineNumStr: String?,
        lineHeight: Float,
        textBaselineOffset: Float,
        scrollY: Float,
        isActive: Boolean = false
    ) {
        if (!isVisible || gutterWidth <= 0f || lineNumStr == null) return
        val rightX = gutterWidth - horizontalPaddingDp
        val lineY = (visualRow * lineHeight) - scrollY + textBaselineOffset
        val paint = if (isActive) activeLinePaint else textPaint
        canvas.drawText(lineNumStr, rightX, lineY, paint)
    }

    fun draw(
        canvas: Canvas,
        viewHeight: Float,
        lineHeight: Float,
        textBaselineOffset: Float,
        scrollY: Float,
        firstVisibleLine: Int,
        lastVisibleLine: Int,
        activeLine: Int = -1
    ) {
        if (!isVisible || gutterWidth <= 0f) return

        // Draw gutter background
        canvas.drawRect(0f, 0f, gutterWidth, viewHeight, backgroundPaint)

        // Draw divider line
        canvas.drawLine(gutterWidth, 0f, gutterWidth, viewHeight, dividerPaint)

        // Right padding position for line numbers
        val rightX = gutterWidth - horizontalPaddingDp

        for (lineIdx in firstVisibleLine..lastVisibleLine) {
            val lineY = (lineIdx * lineHeight) - scrollY + textBaselineOffset
            val lineNumStr = (lineIdx + 1).toString()
            val paint = if (lineIdx == activeLine) activeLinePaint else textPaint

            canvas.drawText(lineNumStr, rightX, lineY, paint)
        }
    }
}
