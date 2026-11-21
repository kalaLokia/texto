package xyz.kalalokia.texto.editor

import kotlin.math.ceil
import kotlin.math.log10

object ViewportMath {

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
