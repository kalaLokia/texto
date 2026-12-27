package xyz.kalalokia.texto.editor

import xyz.kalalokia.texto.core.DocumentWrapper

internal const val PREFIX_LIMIT = 4096
private val listPattern = Regex("""^([ \t]*)(?:([-+*•])|([0-9]{1,9})([.)]))([ \t]+)(?:\[([ xX])\]([ \t]+|$))?""")

internal fun String.leadingIndent() = takeWhile { it == ' ' || it == '\t' }

internal fun String.columns(width: Int): Int = fold(0) { col, ch ->
    col + if (ch == '\t') width - col % width else 1
}

internal fun String.previousStop(width: Int): String {
    if (isEmpty()) return this
    val target = (columns(width) - 1) / width * width
    var col = 0
    return takeWhile { ch ->
        col += if (ch == '\t') width - col % width else 1
        col <= target
    }
}

internal class ListItem private constructor(match: MatchResult) {
    private val fields = match.groupValues
    val indent = fields[1]
    val prefix = match.value
    private val number = fields[3]
    private val task = fields[6]
    val checked = task.equals("x", ignoreCase = true)
    private val taskSpace = fields[7].ifEmpty { " " }

    fun following(at: String = indent, first: Boolean = false, moving: ListItem? = null): String {
        val label = if (number.isEmpty()) fields[2] else {
            val value = if (first) 1 else number.toInt() + 1
            value.toString().padStart(number.length, '0') + fields[4]
        }
        // Preserve completion when moving an item. New tasks start unchecked.
        val box = when {
            moving != null && moving.task.isNotEmpty() -> "[" + moving.task + "]" + moving.taskSpace
            task.isNotEmpty() -> "[ ]$taskSpace"
            else -> ""
        }
        return at + label + fields[5] + box
    }

    companion object {
        fun parse(text: String): ListItem? = listPattern.find(text)?.let(::ListItem)
    }
}

// Drop the clipped first line. Never scan the entire document on a keystroke.
internal fun DocumentWrapper.previousLines(line: Int, start: Int): List<String> {
    if (line == 0) return emptyList()
    val first = lineColToOffset((line - 96).coerceAtLeast(0), 0)
    val from = maxOf(first, start - 16_384)
    val lines = getTextSlice(from, start - from).lines()
    return lines.drop(if (from == first) 0 else 1).dropLast(1).asReversed()
}

internal fun EditorView.indentUnit() = if (useSpacesForTab) " ".repeat(tabWidth) else "\t"

private fun EditorView.listDestination(
    item: ListItem, prior: List<String>, outdent: Boolean, empty: Boolean
): String {
    val level = item.indent.columns(tabWidth)
    val moving = if (empty) null else item
    if (outdent && level == 0) return if (empty) "" else item.prefix
    var child: ListItem? = null
    for (line in prior) {
        if (line.isBlank()) break
        val depth = line.leadingIndent().columns(tabWidth)
        if (outdent) {
            if (depth >= level) continue
            val parent = ListItem.parse(line)
            if (parent != null) return parent.following(moving = moving)
            if (depth == 0) break
            // Shift+Enter can put continuation text between a parent and a child.
            continue
        }
        if (depth < level) break
        if (depth == level) {
            if (ListItem.parse(line) != null && child != null) return child.following(moving = moving)
            break
        }
        if (child == null || depth < child.indent.columns(tabWidth)) child = ListItem.parse(line)
    }
    if (outdent) return item.indent.previousStop(tabWidth) + item.prefix.drop(item.indent.length)
    return item.following(item.indent + indentUnit(), first = true, moving = moving)
}

internal fun EditorView.changeListLevel(outdent: Boolean, emptyOnly: Boolean = false): Boolean {
    if (!smartLists || selectionManager.hasSelection || !canEdit) return false
    val doc = validDocument ?: return false
    val cursor = selectionManager.cursorOffset
    val (line, column) = doc.offsetToLineCol(cursor)
    val start = cursor - column
    val length = doc.lineColToOffset(line, Int.MAX_VALUE) - start
    val text = doc.getTextSlice(start, minOf(length, PREFIX_LIMIT))
    val item = ListItem.parse(text) ?: return false
    if (length > text.length && item.prefix.length == text.length) return false
    val empty = length == item.prefix.length && !item.checked
    if (emptyOnly && (!empty || column < item.prefix.trimEnd().length)) return false
    val destination = listDestination(item, doc.previousLines(line, start), outdent, empty)
    if (destination == item.prefix) return true
    val caret = start + destination.length + (column - item.prefix.length).coerceAtLeast(0)
    editAtCaret(doc, start, start + item.prefix.length, destination, caret)
    return true
}

internal fun EditorView.outdentBlankLine(doc: DocumentWrapper, line: Int, start: Int, indent: String): Boolean {
    if (!outdentBlank || indent.isEmpty()) return false
    val end = doc.lineColToOffset(line, Int.MAX_VALUE)
    val length = end - start
    if (length > PREFIX_LIMIT || doc.getTextSlice(start, length).leadingIndent().length != length) return false
    val level = indent.columns(tabWidth)
    val prior = doc.previousLines(line, start)
    // Consecutive blank lines inside a block must keep the block indentation.
    val parent = prior.asSequence().dropWhile { it.isBlank() }.takeWhile { it.isNotBlank() }
        .firstOrNull { it.leadingIndent().columns(tabWidth) < level }
    if (parent != null && parent.trimEnd().last() in "({[" && ListItem.parse(parent) == null) return false
    val target = parent?.leadingIndent() ?: indent.previousStop(tabWidth)
    editAtCaret(doc, start, end, target, start + target.length)
    return true
}
