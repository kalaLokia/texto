package xyz.kalalokia.texto.editor

import xyz.kalalokia.texto.core.DocumentWrapper

// Never copy an entire long line to decide what a keystroke should do.
private const val PREFIX_LIMIT = 4096
private val brackets = mapOf('(' to ')', '[' to ']', '{' to '}')
private const val quotes = "\"'\u0060"
private val marker = Regex("""^(?:([-+*•])|([0-9]{1,9})([.)]))([ \t]+)(?:\[[xX ]\]([ \t]+))?""")

// Distances from EOF stay stable while typing inside a pair. Only known
// edits before a closer may carry it forward to another document revision.
internal class GeneratedClosers {
    private val pending = ArrayDeque<Pair<Int, Char>>()
    private var revision = -1L

    fun clear() = pending.clear()

    fun beforeEdit(doc: DocumentWrapper, end: Int) {
        if (pending.isEmpty()) return
        if (doc.getRevision() != revision) return clear()
        val remaining = doc.getUtf16Length() - end
        while (pending.isNotEmpty() && pending.last().first > remaining) pending.removeLast()
    }

    fun afterEdit(doc: DocumentWrapper) {
        if (pending.isNotEmpty()) revision = doc.getRevision()
    }

    fun add(doc: DocumentWrapper, offset: Int, closer: Char) {
        if (pending.size == 128) pending.removeFirst()
        pending.addLast((doc.getUtf16Length() - offset) to closer)
        revision = doc.getRevision()
    }

    fun consume(doc: DocumentWrapper, offset: Int, key: Char): Boolean {
        beforeEdit(doc, offset)
        val next = pending.lastOrNull() ?: return false
        if (next.second != key || next.first != doc.getUtf16Length() - offset) return false
        pending.removeLast()
        return true
    }
}

private fun DocumentWrapper.prefix(cursor: Int, column: Int): String? {
    val start = cursor - column
    val length = minOf(column, PREFIX_LIMIT)
    val prefix = getTextSlice(start, length)
    // A truncated run of spaces has no known indentation boundary.
    return prefix.takeUnless { cursor - start > length && it.all { c -> c == ' ' || c == '\t' } }
}

private fun EditorView.editAtCaret(doc: DocumentWrapper, start: Int, end: Int, text: String, caret: Int) {
    generatedClosers.beforeEdit(doc, end)
    doc.beginUndoGroup()
    try {
        if (end > start) doc.delete(start, end - start)
        if (text.isNotEmpty()) doc.insert(start, text)
    } finally {
        doc.endUndoGroup()
    }
    generatedClosers.afterEdit(doc)
    selectionManager.setCursor(caret, doc.getUtf16Length())
    onTextOrSelectionChanged()
}

private fun EditorView.newLine(doc: DocumentWrapper, cursor: Int): Boolean {
    val column = doc.offsetToLineCol(cursor).second
    val prefix = doc.prefix(cursor, column) ?: return false
    val indent = prefix.takeWhile { it == ' ' || it == '\t' }
    val body = prefix.drop(indent.length)
    val ending = doc.getLineEnding()
    val complete = column == prefix.length
    val opening = if (complete && closeBrackets) body.lastOrNull()?.let { brackets[it] } else null
    // Enter between paired brackets belongs to the block, even inside a list.
    if (opening != null && doc.getTextSlice(cursor, 1) == opening.toString()) {
        if (!autoIndent) return false
        val inner = ending + indent + if (useSpacesForTab) " ".repeat(tabWidth) else "\t"
        editAtCaret(doc, cursor, cursor, inner + ending + indent, cursor + inner.length)
        return true
    }
    val match = if (continueLists) marker.find(body) else null
    if (match != null) {
        val (bullet, number, suffix, space, taskSpace) = match.destructured
        val atEnd = cursor == doc.getUtf16Length() || doc.getTextSlice(cursor, 1) in listOf("\r", "\n")
        if (atEnd && complete && body.length == match.value.length) {
            val from = cursor - body.length
            editAtCaret(doc, from, cursor, "", from)
            return true
        }
        val next = bullet.ifEmpty { (number.toInt() + 1).toString().padStart(number.length, '0') + suffix }
        val task = if (taskSpace.isEmpty()) "" else "[ ]$taskSpace"
        insertTextAtCursor(ending + indent + next + space + task)
        return true
    }
    if (!autoIndent) return false
    val extra = if (opening == null) "" else if (useSpacesForTab) " ".repeat(tabWidth) else "\t"
    insertTextAtCursor(ending + indent + extra)
    return true
}

internal fun EditorView.trySmartBackspace(): Boolean {
    if (!smartBackspace || !useSpacesForTab || !canEdit || selectionManager.hasSelection) return false
    val doc = validDocument ?: return false
    val cursor = selectionManager.cursorOffset
    val column = doc.offsetToLineCol(cursor).second
    if (column !in 1..PREFIX_LIMIT) return false
    val prefix = doc.getTextSlice(cursor - column, column)
    if (prefix.length != column || prefix.any { it != ' ' }) return false
    val start = cursor - ((column - 1) % tabWidth + 1)
    editAtCaret(doc, start, cursor, "", start)
    return true
}

// Only single, committed keystrokes come here. Paste, suggestions and composing
// ranges continue to use the editor's literal replacement path.
internal fun EditorView.tryTypingKey(key: Char, shift: Boolean = false): Boolean {
    // Filter normal typing before querying native document state.
    val quote = key in quotes
    val enabled = when (key) {
        '\n' -> !shift && (autoIndent || continueLists)
        '\t' -> smartTab && useSpacesForTab
        in quotes -> closeQuotes
        in "(){}[]" -> closeBrackets
        else -> false
    }
    if (!enabled || selectionManager.hasSelection || !canEdit) return false
    val doc = validDocument ?: return false
    val cursor = selectionManager.cursorOffset
    if (key == '\n') return newLine(doc, cursor)
    if (key == '\t') {
        indentSelection()
        return true
    }
    val next = if (cursor < doc.getUtf16Length()) doc.getTextSlice(cursor, 1).firstOrNull() else null
    val previous = if (quote && cursor > 0) doc.getTextSlice(cursor - 1, 1).lastOrNull() else null
    if (quote && previous == '\\') return false
    if (next == key && generatedClosers.consume(doc, cursor, key)) {
        moveCursorRight()
        return true
    }
    val closer = if (quote) key else brackets[key] ?: return false
    if (next != null && (next.isLetterOrDigit() || next == '_')) return false
    if (quote && previous != null && (previous.isLetterOrDigit() || previous == '_')) return false
    editAtCaret(doc, cursor, cursor, "$key$closer", cursor + 1)
    generatedClosers.add(doc, cursor + 1, closer)
    return true
}
