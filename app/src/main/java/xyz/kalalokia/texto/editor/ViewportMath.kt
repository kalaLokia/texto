package xyz.kalalokia.texto.editor

import kotlin.math.ceil
import kotlin.math.log10

object ViewportMath {

    /** Intersect a logical line's visual rows with the inclusive viewport. */
    fun visibleRows(startRow: Int, rowCount: Int, first: Int, last: Int): IntRange =
        maxOf(first, startRow)..minOf(last, startRow + rowCount - 1)

    // Keep two cells of overscan on each edge, including split surrogate pairs.
    fun visibleColumns(scrollX: Float, width: Int, cell: Float): IntRange {
        val first = ((scrollX / cell).toInt() - 2).coerceAtLeast(0)
        val count = ceil(width / cell).toInt() + 5
        return first until (first.toLong() + count).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun scrubFraction(y: Float, grabOffset: Float, height: Float, thumb: Float): Float =
        if (height <= thumb) 0f else ((y - grabOffset) / (height - thumb)).coerceIn(0f, 1f)

    fun scrubRow(fraction: Float, rows: Int): Int =
        kotlin.math.round(fraction.coerceIn(0f, 1f).toDouble() * (rows - 1).coerceAtLeast(0)).toInt()

    fun scrubHit(x: Float, width: Int, left: Boolean, inset: Int, gutter: Float, target: Float): Boolean {
        val distance = if (left) x else width - x
        val edge = if (left) maxOf(inset.toFloat(), gutter) else inset.toFloat()
        return x > gutter && distance >= edge && distance <= edge + target
    }

    fun computeFirstVisibleLine(scrollY: Float, lineHeight: Float): Int {
        if (lineHeight <= 0f) return 0
        return (scrollY / lineHeight).toInt().coerceAtLeast(0)
    }

    fun computeVisibleLineCount(viewHeight: Float, lineHeight: Float, bufferLines: Int = 2): Int {
        if (lineHeight <= 0f) return 0
        return ceil(viewHeight / lineHeight).toInt() + bufferLines
    }

    fun computeGutterWidth(maxLines: Int, digitWidth: Float, horizontalPadding: Float): Float {
        val lines = maxLines.coerceAtLeast(1)
        val digits = (log10(lines.toDouble()).toInt() + 1).coerceAtLeast(1)
        return digits * digitWidth + horizontalPadding
    }

    fun computeMaxScrollY(lineCount: Int, lineHeight: Float, viewHeight: Float): Float {
        val totalContentHeight = lineCount * lineHeight
        return (totalContentHeight - viewHeight).coerceAtLeast(0f)
    }

    fun clampFontSize(targetSp: Float, minSp: Float, maxSp: Float): Float {
        return targetSp.coerceIn(minSp, maxSp)
    }
}
