package xyz.kalalokia.texto.editor

import xyz.kalalokia.texto.core.DocumentWrapper
import kotlin.math.min

/** Offsets inside [text] are relative to [offset]. Never truncate a selection for an IME. */
internal data class TextWindow(
    val text: String,
    val offset: Int,
    val start: Int,
    val end: Int
) {
    companion object {
        const val LIMIT = 2048

        fun read(
            doc: DocumentWrapper,
            start: Int,
            end: Int,
            before: Int = LIMIT,
            after: Int = LIMIT,
            limit: Int = LIMIT
        ): TextWindow? {
            val total = doc.getUtf16Length()
            val low = minOf(start, end)
            val high = maxOf(start, end)
            if (low < 0 || high > total || high - low > LIMIT) return null
            val room = limit.coerceIn(high - low, LIMIT) - (high - low)
            val left = min(low, before.coerceAtLeast(0))
            val right = min(total - high, after.coerceAtLeast(0))
            val suffix = min(right, room - min(left, room / 2))
            var base = low - min(left, room - suffix)
            // Ropey rounds both endpoints down to code point boundaries. A one-unit
            // slice at a low surrogate therefore returns the whole pair. Skip it
            // at the left edge so the advertised offset is exact.
            if (base > 0 && base < total && doc.getTextSlice(base, 1).length == 2) {
                if (base == low) return null
                base++
            }
            val text = doc.getTextSlice(base, high + suffix - base)
            if (high - base > text.length) return null
            return TextWindow(text, base, start - base, end - base)
        }
    }
}
