package xyz.kalalokia.texto.editor

import xyz.kalalokia.texto.core.DocumentWrapper

private val brackets = mapOf('(' to ')', '[' to ']', '{' to '}')
private const val quotes = "\"'\u0060"

// Follow both delimiters through known UTF-16 edits. A change outside these
// paths (undo, document swap, bulk replacement) invalidates the marks.
internal class GeneratedClosers {
    private data class PairMark(var opening: Int, var closing: Int, val closer: Char)
    private val pending = ArrayList<PairMark>()
    private var revision = -1L

    fun clear() = pending.clear()

    private fun validate(doc: DocumentWrapper) {
        if (pending.isNotEmpty() && doc.getRevision() != revision) clear()
    }

    private inline fun edit(
        doc: DocumentWrapper, start: Int, removed: Int, added: Int, apply: () -> Int
    ): Int {
        validate(doc)
        if (pending.isEmpty()) return apply()
        val end = start + removed
        val delta = added - removed
        val expected = doc.getUtf16Length() + delta
        val cursor = apply()
        // A native edit can be refused or rounded at a surrogate boundary.
        if (doc.getUtf16Length() != expected) {
            clear()
            return cursor
        }
        pending.removeAll { pair ->
            if (pair.opening in start until end || pair.closing in start until end) true
            else {
                if (pair.opening >= end) pair.opening += delta
                if (pair.closing >= end) pair.closing += delta
                false
            }
        }
        revision = doc.getRevision()
        return cursor
    }

    fun insert(doc: DocumentWrapper, start: Int, text: String) =
        edit(doc, start, 0, text.length) { doc.insert(start, text) }

    fun delete(doc: DocumentWrapper, start: Int, length: Int) =
        edit(doc, start, length, 0) { doc.delete(start, length) }

    fun add(doc: DocumentWrapper, offset: Int, closer: Char) {
        validate(doc)
        if (pending.size == 128) pending.removeAt(0)
        pending.add(PairMark(offset - 1, offset, closer))
        revision = doc.getRevision()
    }

    fun consume(doc: DocumentWrapper, offset: Int, key: Char, empty: Boolean = false): Boolean {
        validate(doc)
        val index = pending.indexOfLast {
            it.closing == offset && it.closer == key && (!empty || it.opening == offset - 1)
        }
        if (index < 0) return false
        pending.removeAt(index)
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

internal fun EditorView.editAtCaret(doc: DocumentWrapper, start: Int, end: Int, text: String, caret: Int) {
    doc.beginUndoGroup()
    try {
        if (end > start) generatedClosers.delete(doc, start, end - start)
        if (text.isNotEmpty()) generatedClosers.insert(doc, start, text)
    } finally {
        doc.endUndoGroup()
    }
    selectionManager.setCursor(caret, doc.getUtf16Length())
    onTextOrSelectionChanged()
}

private fun EditorView.newLine(doc: DocumentWrapper, cursor: Int, shift: Boolean): Boolean {
    val (line, column) = doc.offsetToLineCol(cursor)
    val start = cursor - column
    val prefix = doc.prefix(cursor, column) ?: return false
    val indent = prefix.leadingIndent()
    val ending = doc.getLineEnding()
    val item = if (continueLists || smartLists || shift) ListItem.parse(prefix) else null
    if (shift) {
        val pad = if (item == null) "" else " ".repeat(item.prefix.columns(tabWidth) - indent.columns(tabWidth))
        insertTextAtCursor(ending + indent + pad)
        return true
    }
    val complete = column == prefix.length
    val opening = if (complete) prefix.lastOrNull()?.let { brackets[it] } else null
    if (opening != null && doc.getTextSlice(cursor, 1) == opening.toString()) {
        if (!autoIndent) return false
        val inner = ending + indent + indentUnit()
        editAtCaret(doc, cursor, cursor, inner + ending + indent, cursor + inner.length)
        return true
    }
    if (item != null) {
        if (complete && prefix == item.prefix && !item.checked) {
            if (changeListLevel(outdent = true, emptyOnly = true)) return true
            val end = doc.lineColToOffset(line, Int.MAX_VALUE)
            if (end == cursor) {
                editAtCaret(doc, start + indent.length, cursor, "", start + indent.length)
                return true
            }
        }
        insertTextAtCursor(ending + item.following())
        return true
    }
    if (complete && prefix == indent && outdentBlankLine(doc, line, start, indent)) return true
    if (!autoIndent) return false
    insertTextAtCursor(ending + indent + if (opening == null) "" else indentUnit())
    return true
}

internal fun EditorView.trySmartBackspace(): Boolean {
    if ((!smartBackspace && !smartLists && !deletePairs) || !canEdit || selectionManager.hasSelection) return false
    val doc = validDocument ?: return false
    val cursor = selectionManager.cursorOffset
    if (cursor == 0) return false
    if (deletePairs) {
        val pair = doc.getTextSlice(cursor - 1, 2)
        if (pair.length == 2 && (brackets[pair[0]] == pair[1] || pair[0] in quotes && pair[0] == pair[1]) &&
            generatedClosers.consume(doc, cursor, pair[1], empty = true)) {
            editAtCaret(doc, cursor - 1, cursor + 1, "", cursor - 1)
            return true
        }
    }
    if (changeListLevel(outdent = true, emptyOnly = true)) return true
    if (!smartBackspace) return false
    val column = doc.offsetToLineCol(cursor).second
    if (column !in 1..PREFIX_LIMIT) return false
    val prefix = doc.getTextSlice(cursor - column, column)
    if (prefix.length != column || prefix.leadingIndent() != prefix) return false
    val start = cursor - column + prefix.previousStop(tabWidth).length
    editAtCaret(doc, start, cursor, "", start)
    return true
}

private fun EditorView.surround(doc: DocumentWrapper, key: Char, closer: Char) {
    val start = selectionManager.start
    val end = selectionManager.end
    // Insert right to left so even a large selection stays in the native rope.
    doc.beginUndoGroup()
    try {
        generatedClosers.insert(doc, maxOf(start, end), closer.toString())
        generatedClosers.insert(doc, minOf(start, end), key.toString())
    } finally {
        doc.endUndoGroup()
    }
    selectionManager.setSelection(start + 1, end + 1, doc.getUtf16Length())
    onTextOrSelectionChanged()
}

private fun EditorView.closeOnOwnLine(doc: DocumentWrapper, cursor: Int, key: Char, skip: Boolean): Boolean {
    val column = doc.offsetToLineCol(cursor).second
    if (column !in 1..PREFIX_LIMIT) return false
    val start = cursor - column
    val indent = doc.getTextSlice(start, column)
    if (indent.leadingIndent() != indent) return false
    var caret = cursor + 1
    doc.beginUndoGroup()
    try {
        if (!skip) generatedClosers.insert(doc, cursor, key.toString())
        // Use the existing bounded matcher after inserting the closer.
        val pair = doc.bracketPair(cursor)
        if (pair.size == 2 && pair[1] == cursor) {
            val col = doc.offsetToLineCol(pair[0]).second
            val target = doc.getTextSlice(pair[0] - col, minOf(col, PREFIX_LIMIT)).leadingIndent()
            if (target.columns(tabWidth) < indent.columns(tabWidth)) {
                generatedClosers.delete(doc, start, column)
                if (target.isNotEmpty()) generatedClosers.insert(doc, start, target)
                caret = start + target.length + 1
            }
        }
    } finally {
        doc.endUndoGroup()
    }
    selectionManager.setCursor(caret, doc.getUtf16Length())
    onTextOrSelectionChanged()
    return true
}

// Composing ranges and multi-character paste remain literal.
internal fun EditorView.tryTypingKey(key: Char, shift: Boolean = false): Boolean {
    val quote = key in quotes
    val selected = selectionManager.hasSelection
    val enabled = when {
        selected -> surroundSelection && (quote || key in brackets)
        key == '\n' -> if (shift) alignContinuation else autoIndent || continueLists || smartLists || outdentBlank
        key == '\t' -> smartLists || smartTab && useSpacesForTab
        quote -> closeQuotes
        key in brackets -> closeBrackets
        key in brackets.values -> closeBrackets || alignClosing
        else -> false
    }
    if (!enabled || !canEdit) return false
    val doc = validDocument ?: return false
    val cursor = selectionManager.cursorOffset
    if (selected) {
        surround(doc, key, brackets[key] ?: key)
        return true
    }
    if (key == '\n') return newLine(doc, cursor, shift)
    if (key == '\t') {
        if (changeListLevel(outdent = shift)) return true
        if (shift || !smartTab || !useSpacesForTab) return false
        indentSelection()
        return true
    }
    val next = if (cursor < doc.getUtf16Length()) doc.getTextSlice(cursor, 1).firstOrNull() else null
    val previous = if (quote && cursor > 0) doc.getTextSlice(cursor - 1, 1).lastOrNull() else null
    if (quote && previous == '\\') return false
    val skip = next == key && generatedClosers.consume(doc, cursor, key)
    if (alignClosing && key in brackets.values && closeOnOwnLine(doc, cursor, key, skip)) return true
    if (skip) {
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
