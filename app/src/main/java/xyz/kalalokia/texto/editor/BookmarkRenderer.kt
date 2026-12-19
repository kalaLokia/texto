package xyz.kalalokia.texto.editor

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.withTranslation

/** Build track ticks only when positions or layout change. Scrolling uses the
 * same path and visits just the visible subset of the sorted logical lines. */
internal class BookmarkRenderer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ticks = Path()
    private var lines: List<Int>? = null
    private var layout: EditorView.WrapLayout? = null
    private var rows = 0
    private var height = 0

    fun draw(canvas: Canvas, view: EditorView, marks: List<Int>) {
        if (marks.isEmpty()) {
            lines = null
            layout = null
            return
        }
        val wrapped = view.wrapLayout
        val count = view.totalVisualRows
        val density = view.resources.displayMetrics.density
        paint.color = view.theme.accent
        if (marks !== lines || layout !== wrapped || rows != count || height != view.height) {
            lines = marks
            rows = count
            height = view.height
            layout = wrapped
            ticks.rewind()
            // Merge overlapping ticks so dense bookmark sets cost at most
            // one rectangle per distinguishable span on the track.
            var start = -1f
            var end = -1f
            for (line in marks) {
                val row = wrapped?.getVisualRowForLogicalLine(line) ?: line
                val y = (row + 0.5f) * height / count
                val top = (y - density).coerceAtLeast(0f)
                if (top > end) {
                    if (start >= 0f) ticks.addRect(0f, start, 3 * density, end, Path.Direction.CW)
                    start = top
                }
                end = y + density
            }
            ticks.addRect(0f, start, 3 * density, end, Path.Direction.CW)
        }
        if (view.navigation.enabled && count * view.lineHeight > view.height) {
            val x = if (view.navigation.left) view.gutterRenderer.gutterWidth + density else view.width - 4 * density
            canvas.withTranslation(x, 0f) {
                drawPath(ticks, paint)
            }
        }
        if (!view.showLineNumbers) return
        val firstRow = ViewportMath.computeFirstVisibleLine(view.scrollYOffset, view.lineHeight)
        val first = wrapped?.getLogicalLineForVisualRow(firstRow)?.first ?: firstRow
        val index = marks.binarySearch(first)
        val radius = minOf(2f * density, 5f)
        for (i in (if (index >= 0) index else -index - 1) until marks.size) {
            val row = wrapped?.getVisualRowForLogicalLine(marks[i]) ?: marks[i]
            val top = row * view.lineHeight - view.scrollYOffset
            if (top >= height) break
            canvas.drawCircle(8f, top + view.lineHeight / 2, radius, paint)
        }
    }
}
