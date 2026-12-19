package xyz.kalalokia.texto.editor

import android.graphics.Canvas
import android.graphics.Paint
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.WrappedLines

/** Reused by one canvas. All coordinates are relative to the current text window. */
internal class CanvasCues(private val view: EditorView) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var leading = 0
    private var trailing = 0

    fun style(layout: EditorView.WrapLayout): WrappedLines = when (view.wrappedLines) {
        WrappedLines.AUTOMATIC -> if (view.csvFile &&
            layout.totalVisualRows.toLong() >= 2L * layout.lineRowCounts.size
        ) WrappedLines.BANDS else WrappedLines.PLAIN
        else -> view.wrappedLines
    }

    fun wrapRow(canvas: Canvas, style: WrappedLines, line: Int, subRow: Int,
                top: Float, gutter: Float, textStart: Float) {
        if (style == WrappedLines.BANDS && line % 2 == 1) {
            paint.color = view.theme.textColor
            paint.alpha = 13
            canvas.drawRect(gutter, top, view.width.toFloat(), top + view.lineHeight, paint)
        } else if (style == WrappedLines.ARROWS && subRow > 0) {
            // Use the existing inset when line numbers are hidden.
            val right = if (gutter > 0) gutter else textStart
            val size = minOf(view.charWidth * 0.7f, right * 0.72f)
            val x = (right - size) / 2
            val y = top + view.lineHeight * 0.56f
            paint.color = view.theme.textSecondary
            paint.alpha = 128
            paint.strokeWidth = maxOf(1f, size / 9)
            canvas.drawLine(x, y - size * 0.6f, x, y, paint)
            canvas.drawLine(x, y, x + size, y, paint)
            canvas.drawLine(x + size, y, x + size * 0.65f, y - size * 0.32f, paint)
            canvas.drawLine(x + size, y, x + size * 0.65f, y + size * 0.32f, paint)
        }
    }

    // A clipped window cannot prove that adjacent whitespace is indentation
    // or a trailing run. Never classify an interior gap as either one.
    fun window(text: String, atStart: Boolean, atEnd: Boolean) {
        leading = 0
        trailing = text.length
        if (atStart && view.indentGuides) {
            while (leading < text.length && blank(text[leading])) leading++
        }
        if (atEnd && view.highlightTrailingSpaces) {
            while (trailing > 0 && blank(text[trailing - 1])) trailing--
        }
    }

    private fun blank(c: Char) = c == ' ' || c == '\t'

    fun row(canvas: Canvas, text: String, from: Int, to: Int, x: Float, top: Float) {
        val cell = view.charWidth
        val bottom = top + view.lineHeight
        if (trailing < to) {
            paint.color = view.theme.danger
            paint.alpha = 58
            canvas.drawRect(x + (maxOf(from, trailing) - from) * cell, top,
                x + (to - from) * cell, bottom, paint)
        }
        if (leading <= from) return
        paint.color = view.theme.textSecondary
        paint.alpha = 72
        paint.strokeWidth = maxOf(1f, cell / 18)
        val step = view.tabWidth.coerceAtLeast(1)
        for (i in from until minOf(leading, to)) {
            if (text[i] == '\t' || (i % step == 0 && i + step <= leading)) {
                val left = x + (i - from) * cell
                canvas.drawLine(left, top, left, bottom, paint)
            }
        }
    }

    private var generation = -1L
    private var revision = -1L
    private var offset = -1
    private var pair = IntArray(0)

    fun brackets(canvas: Canvas, doc: DocumentWrapper, textStart: Float) {
        if (view.selectionManager.hasSelection || !view.isEditable) return
        val caret = view.selectionManager.cursorOffset
        val current = doc.getRevision()
        if (generation != doc.generation || revision != current || offset != caret) {
            pair = doc.bracketPair(caret)
            generation = doc.generation
            revision = current
            offset = caret
        }
        paint.color = view.theme.accent
        paint.alpha = 55
        for (index in pair) {
            val (x, y) = view.getCoordinatesForOffset(index)
            val left = textStart + x
            val top = y - view.scrollYOffset
            canvas.drawRoundRect(left, top, left + view.charWidth, top + view.lineHeight, 4f, 4f, paint)
        }
    }
}
