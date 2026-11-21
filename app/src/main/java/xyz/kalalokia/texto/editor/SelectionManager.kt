package xyz.kalalokia.texto.editor

import kotlin.math.max
import kotlin.math.min

class SelectionManager {

    var start: Int = 0
        private set
    var end: Int = 0
        private set

    val cursorOffset: Int
        get() = end

    val hasSelection: Boolean
        get() = start != end

    val minOffset: Int
        get() = min(start, end)

    val maxOffset: Int
        get() = max(start, end)

    val length: Int
        get() = maxOffset - minOffset

    fun setCursor(offset: Int, totalLength: Int) {
        val clamped = offset.coerceIn(0, totalLength.coerceAtLeast(0))
        start = clamped
        end = clamped
    }

    fun setSelection(newStart: Int, newEnd: Int, totalLength: Int) {
        val maxLen = totalLength.coerceAtLeast(0)
        start = newStart.coerceIn(0, maxLen)
        end = newEnd.coerceIn(0, maxLen)
    }

    fun selectAll(totalLength: Int) {
        start = 0
        end = totalLength.coerceAtLeast(0)
    }

    fun clearSelection() {
        start = end
    }

    fun clampTo(totalLength: Int) {
        val maxLen = totalLength.coerceAtLeast(0)
        start = start.coerceIn(0, maxLen)
        end = end.coerceIn(0, maxLen)
    }

    fun moveCursorLeft(totalLength: Int): Int {
        val newPos = if (hasSelection) minOffset else (end - 1).coerceAtLeast(0)
        setCursor(newPos, totalLength)
        return newPos
    }

    fun moveCursorRight(totalLength: Int): Int {
        val newPos = if (hasSelection) maxOffset else (end + 1).coerceAtMost(totalLength)
        setCursor(newPos, totalLength)
        return newPos
    }
}
