package xyz.kalalokia.texto.editor

import android.os.Handler
import android.os.Looper
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.core.LatestTask
import java.io.Closeable

private typealias Lines = Map<Int, List<DocumentWrapper.TokenSpan>>

/** UI-owned single page with overscan. Only the worker enters the lexer. */
internal class SyntaxViewport(private val redraw: (IntRange) -> Unit) : Closeable {
    private data class Key(val document: DocumentWrapper, val revision: Long, val language: String)
    private val worker = LatestTask(Handler(Looper.getMainLooper())::post)
    private var key: Key? = null
    private var pending: IntRange? = null
    private var visible = IntRange.EMPTY
    private var cached = IntRange.EMPTY
    private var tokens: Lines = emptyMap()

    private fun keyFor(doc: DocumentWrapper) = Key(doc, doc.getRevision(), doc.getLanguage())

    fun reset() {
        worker.cancel()
        if (pending != null) key?.document?.takeIf { it.isValid }?.nextSyntaxRequest()
        key = null
        pending = null
        cached = IntRange.EMPTY
        tokens = emptyMap()
    }

    fun lines(doc: DocumentWrapper, first: Int, last: Int): Lines {
        val current = keyFor(doc)
        if (key != current) {
            reset()
            key = current
        }
        if (first > last || current.language == "Plain Text") return emptyMap()
        visible = first..last
        val end = doc.getLineCount() - 1
        val margin = (last - first + 1).coerceIn(16, 64)
        val nearby = maxOf(0, first - margin / 2)..minOf(end, last + margin / 2)
        if (nearby.first in cached && nearby.last in cached) return tokens
        pending?.let { if (first in it && last in it) return tokens }

        val range = maxOf(0, first - margin * 2)..minOf(end, last + margin * 2)
        pending = range
        val request = doc.nextSyntaxRequest()
        worker.submit({ doc.getVisibleTokens(range.first, range.last, request) }) { result ->
            pending = null
            if (!doc.isValid || current != key || current != keyFor(doc)) return@submit
            val page = result.getOrNull() ?: return@submit
            if (page.isEmpty()) return@submit
            cached = range
            tokens = page
            val affected = maxOf(visible.first, range.first)..minOf(visible.last, range.last)
            if (!affected.isEmpty()) redraw(affected)
        }
        return tokens
    }

    override fun close() {
        reset()
        worker.close()
    }
}
