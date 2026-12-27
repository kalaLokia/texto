package xyz.kalalokia.texto.core

import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

class DocumentWrapper private constructor(private val handle: Long) : Closeable {

    // Unique for this native document, even when the same URI is reopened.
    internal val generation: Long get() = handle

    private val isClosed = AtomicBoolean(false)

    val isValid: Boolean
        get() = handle != 0L && !isClosed.get()

    private fun checkValid() {
        check(isValid) { "Document has been closed or handle is invalid" }
    }

    fun insert(utf16Offset: Int, text: String): Int {
        checkValid()
        return NativeLib.insertText(handle, utf16Offset, text)
    }

    fun delete(utf16Offset: Int, lengthUtf16: Int): Int {
        checkValid()
        return NativeLib.deleteText(handle, utf16Offset, lengthUtf16)
    }

    fun undo(): Int {
        checkValid()
        return NativeLib.undo(handle)
    }

    fun redo(): Int {
        checkValid()
        return NativeLib.redo(handle)
    }

    fun beginUndoGroup() {
        if (isValid) {
            NativeLib.beginUndoGroup(handle)
        }
    }

    fun endUndoGroup() {
        if (isValid) {
            NativeLib.endUndoGroup(handle)
        }
    }

    fun canUndo(): Boolean {
        checkValid()
        return NativeLib.canUndo(handle)
    }

    fun canRedo(): Boolean {
        checkValid()
        return NativeLib.canRedo(handle)
    }

    private var markRevision = -1L
    private var marks = emptyList<Int>()

    // Immutable sorted page shared by the gutter, bookmark list and draft metadata.
    internal fun bookmarks(): List<Int> {
        val revision = getRevision()
        if (markRevision != revision) {
            val updated = NativeLib.bookmarks(handle)
            if (updated.size != marks.size || updated.indices.any { updated[it] != marks[it] }) {
                marks = updated.toList()
            }
            markRevision = revision
        }
        return marks
    }

    internal fun bookmarkExcerpts(lines: List<Int>): Array<String> {
        checkValid()
        return NativeLib.bookmarkExcerpts(handle, lines.toIntArray())
    }

    internal fun toggleBookmark(line: Int) {
        checkValid()
        NativeLib.toggleBookmark(handle, line)
        markRevision = -1L
    }

    internal fun restoreBookmarks(lines: List<Int>) {
        checkValid()
        NativeLib.restoreBookmarks(handle, lines.toIntArray())
        markRevision = -1L
    }

    internal fun sameText(other: DocumentWrapper): Boolean = NativeLib.sameText(handle, other.handle)

    fun getLineCount(): Int {
        checkValid()
        return NativeLib.getLineCount(handle)
    }

    internal fun offsetByCodePoints(cursor: Int, delta: Int): Int {
        checkValid()
        return NativeLib.offsetByCodePoints(handle, cursor, delta)
    }

    fun getUtf16Length(): Int {
        checkValid()
        return NativeLib.getUtf16Length(handle)
    }

    fun getLine(lineIndex: Int, trimNewline: Boolean = false): String? {
        checkValid()
        return NativeLib.getLine(handle, lineIndex, trimNewline)
    }

    internal class LineWindows(val text: Array<String>, private val metrics: IntArray) {
        fun origin(index: Int) = metrics[index * 2]
        fun length(index: Int) = metrics[index * 2 + 1]
    }

    internal fun lineWindows(first: Int, count: Int, column: Int, width: Int): LineWindows {
        checkValid()
        val metrics = IntArray(count * 2)
        return LineWindows(NativeLib.lineWindows(handle, first, column, width, metrics), metrics)
    }

    fun getLines(startLine: Int, endLine: Int, trimNewline: Boolean = false): Array<String> {
        checkValid()
        return NativeLib.getLines(handle, startLine, endLine, trimNewline)
    }

    fun getWrappedLineCounts(maxCols: Int): IntArray {
        checkValid()
        return NativeLib.getWrappedLineCounts(handle, maxCols)
    }

    fun isModified(): Boolean {
        checkValid()
        return NativeLib.isModified(handle)
    }

    fun setModified(modified: Boolean) {
        checkValid()
        NativeLib.setModified(handle, modified)
    }

    fun isEmptyOrWhitespace(): Boolean {
        checkValid()
        return NativeLib.isEmptyOrWhitespace(handle)
    }

    fun isReadOnly(): Boolean {
        checkValid()
        return NativeLib.isReadOnly(handle)
    }

    fun setReadOnly(readOnly: Boolean) {
        checkValid()
        NativeLib.setReadOnly(handle, readOnly)
    }

    fun getEncoding(): String {
        checkValid()
        return NativeLib.getEncoding(handle)
    }

    fun getLineEnding(): String {
        checkValid()
        return NativeLib.getLineEnding(handle)
    }

    fun toMarkdownHtml(): String {
        checkValid()
        return NativeLib.markdownToHtml(handle)
    }

    fun getRevision(): Long {
        checkValid()
        return NativeLib.documentGetRevision(handle)
    }

    fun getByteLength(): Long {
        checkValid()
        return NativeLib.documentGetByteLength(handle)
    }

    internal fun displayRange(start: Int, end: Int): Pair<Int, Int> {
        checkValid()
        val (lines, characters) = NativeLib.displayRange(handle, start, end)
        return lines to characters
    }

    internal fun displayOffset(line: Int, column: Int): Int? {
        checkValid()
        return NativeLib.displayOffset(handle, line, column).takeIf { it >= 0 }
    }

    fun offsetToLineCol(utf16Offset: Int): Pair<Int, Int> {
        checkValid()
        val arr = NativeLib.offsetToLineCol(handle, utf16Offset)
        return if (arr.size >= 2) Pair(arr[0], arr[1]) else Pair(0, 0)
    }

    fun lineColToOffset(lineIndex: Int, colUtf16: Int): Int {
        checkValid()
        return NativeLib.lineColToOffset(handle, lineIndex, colUtf16)
    }

    fun getTextSlice(utf16Offset: Int, lengthUtf16: Int): String {
        checkValid()
        return NativeLib.getTextSlice(handle, utf16Offset, lengthUtf16)
    }

    data class Match(val startUtf16: Int, val endUtf16: Int)

    fun findMatches(
        query: String,
        matchCase: Boolean = false,
        wholeWord: Boolean = false,
        isRegex: Boolean = false,
        maxMatches: Int = 1000,
        scope: Match? = null
    ): List<Match> {
        checkValid()
        val flat = NativeLib.searchFindMatches(
            handle,
            query,
            matchCase,
            wholeWord,
            isRegex,
            maxMatches,
            scope?.startUtf16 ?: -1,
            scope?.endUtf16 ?: -1
        ) ?: return emptyList()

        val list = ArrayList<Match>(flat.size / 2)
        var i = 0
        while (i + 1 < flat.size) {
            list.add(Match(flat[i], flat[i + 1]))
            i += 2
        }
        return list
    }

    fun replaceMatch(
        startUtf16: Int,
        endUtf16: Int,
        replacement: String,
        query: String,
        matchCase: Boolean = false,
        isRegex: Boolean = false
    ): String? {
        checkValid()
        return NativeLib.searchReplaceMatch(
            handle,
            startUtf16,
            endUtf16,
            replacement,
            query,
            matchCase,
            isRegex
        )
    }

    fun replaceAll(
        query: String,
        replacement: String,
        matchCase: Boolean = false,
        wholeWord: Boolean = false,
        isRegex: Boolean = false,
        scope: Match? = null
    ): Int = prepareReplacement(query, replacement, matchCase, wholeWord, isRegex, scope).count

    internal data class Example(val line: Int, val before: String, val after: String)
    internal data class Preview(val count: Int, val examples: List<Example>)

    /** Mutates the receiver. The UI must use a private fork until confirmation. */
    internal fun prepareReplacement(
        query: String, replacement: String, matchCase: Boolean, wholeWord: Boolean,
        isRegex: Boolean, scope: Match?
    ): Preview {
        checkValid()
        val fields = NativeLib.searchReplaceAll(
            handle,
            query,
            replacement,
            matchCase,
            wholeWord,
            isRegex,
            scope?.startUtf16 ?: -1,
            scope?.endUtf16 ?: -1
        )
        return Preview(fields.first().toInt(), (1 until fields.size step 3).map {
            Example(fields[it].toInt(), fields[it + 1], fields[it + 2])
        })
    }

    data class TokenSpan(
        val startUtf16: Int,
        val endUtf16: Int,
        val tokenType: TokenType
    )

    enum class TokenType(val id: Int) {
        PLAIN_TEXT(0),
        KEYWORD(1),
        TYPE(2),
        STRING(3),
        COMMENT(4),
        NUMBER(5),
        FUNCTION(6),
        OPERATOR(7),
        PUNCTUATION(8),
        TAG(9),
        ATTRIBUTE(10),
        PREPROCESSOR(11);

        companion object {
            fun fromId(id: Int): TokenType = entries.firstOrNull { it.id == id } ?: PLAIN_TEXT
        }
    }

    fun getLanguage(): String {
        checkValid()
        return NativeLib.documentGetLanguage(handle)
    }

    internal var manualLanguage = false
        private set

    fun setLanguage(langName: String) {
        checkValid()
        NativeLib.documentSetLanguage(handle, langName)
        manualLanguage = true
    }

    fun autoDetectLanguage(fileName: String): String {
        checkValid()
        manualLanguage = false
        return NativeLib.documentAutoDetectLanguage(handle, nameForLanguageDetection(fileName))
    }

    internal fun nextSyntaxRequest() = NativeLib.nextSyntaxRequest(handle)
    internal fun wrapPatch(columns: Int, previous: Long, oldCount: Int) =
        NativeLib.getWrappedLineCounts(handle, columns, previous, oldCount)

    fun getVisibleTokens(startLine: Int, endLine: Int): Map<Int, List<TokenSpan>> =
        getVisibleTokens(startLine, endLine, 0L)

    internal fun getVisibleTokens(startLine: Int, endLine: Int, epoch: Long): Map<Int, List<TokenSpan>> {
        checkValid()
        val packed = NativeLib.documentGetVisibleTokens(handle, startLine, endLine, epoch)
        val result = HashMap<Int, MutableList<TokenSpan>>()
        var i = 0
        while (i < packed.size) {
            val lineIdx = packed[i++]
            val count = packed[i++]
            val lineTokens = ArrayList<TokenSpan>(count)
            for (c in 0 until count) {
                val start = packed[i++]
                val end = packed[i++]
                val typeId = packed[i++]
                lineTokens.add(TokenSpan(start, end, TokenType.fromId(typeId)))
            }
            result[lineIdx] = lineTokens
        }
        return result
    }

    fun setEncoding(encodingName: String): Boolean {
        checkValid()
        return NativeLib.documentSetEncoding(handle, encodingName)
    }

    fun setLineEnding(lineEndingName: String): Boolean {
        checkValid()
        return NativeLib.documentSetLineEnding(handle, lineEndingName)
    }

    fun convertLineEndings(lineEndingName: String): Boolean {
        checkValid()
        return NativeLib.documentConvertLineEndings(handle, lineEndingName)
    }

    fun save(path: String? = null): Boolean {
        checkValid()
        return NativeLib.saveDocument(handle, path)
    }

    // Only a detached search snapshot owns this one-shot cancellation flag.
    internal fun cancelSearch() = NativeLib.cancelSearch(handle)

    internal fun stageTool(command: String, low: Int, high: Int, width: Int): IntArray =
        NativeLib.stageTool(handle, command, low, high, width)

    internal fun publishReplacement(revision: Long, prepared: DocumentWrapper): Boolean {
        checkValid()
        prepared.checkValid()
        return NativeLib.publishReplacement(handle, revision, prepared.handle)
    }

    internal fun forkDraft(): DocumentWrapper {
        checkValid()
        return DocumentWrapper(NativeLib.forkDraft(handle))
    }

    internal fun writeDraft(path: String) {
        checkValid()
        NativeLib.writeDraft(handle, path)
    }

    fun exportSnapshot(path: String): Boolean {
        checkValid()
        return NativeLib.exportSnapshot(handle, path)
    }

    internal fun fitsWindows1252(): Boolean {
        checkValid()
        return NativeLib.fitsWindows1252(handle)
    }

    internal data class Statistics(val words: Int, val characters: Int)
    internal data class EndingSummary(val lf: Int, val crlf: Int, val cr: Int, val finalNewline: Boolean)

    internal fun endingSummary(): EndingSummary {
        checkValid()
        val (lf, crlf, cr, finalNewline) = NativeLib.endingSummary(handle)
        return EndingSummary(lf, crlf, cr, finalNewline != 0)
    }

    // Worker only. Native code releases the document lock before scanning.
    internal fun bracketPair(caret: Int): IntArray {
        checkValid()
        return NativeLib.bracketPair(handle, caret)
    }

    internal fun textStatistics(): Statistics {
        checkValid()
        val (words, characters) = NativeLib.textStatistics(handle)
        return Statistics(words, characters)
    }

    private var statisticsCache: Pair<Long, Statistics>? = null
    internal fun cachedStatistics() = statisticsCache?.takeIf { it.first == getRevision() }?.second
    internal fun cacheStatistics(revision: Long, counts: Statistics): Boolean {
        if (!isValid || getRevision() != revision) return false
        statisticsCache = revision to counts
        return true
    }

    internal val mixedEndings get() = fileStyle and 2 != 0
    internal val endingLabel get() = when {
        mixedEndings -> "Mixed"
        getLineEnding() == "\r\n" -> "CRLF"
        getLineEnding() == "\r" -> "CR"
        else -> "LF"
    }

    internal val fileStyle: Int get() = NativeLib.fileStyle(handle)
    internal fun restoreFileStyle(value: Int) = NativeLib.restoreFileStyle(handle, value)

    internal data class FileVersion(val revision: Long, val encoding: String, val ending: String, val style: Int)
    internal fun fileVersion() = FileVersion(getRevision(), getEncoding(), getLineEnding(), fileStyle)

    override fun close() {
        if (isClosed.compareAndSet(false, true)) {
            NativeLib.destroyDocument(handle)
        }
    }

    companion object {
        internal fun openDraft(path: String) = DocumentWrapper(NativeLib.openDraft(path))

        fun createEmpty(): DocumentWrapper {
            val handle = NativeLib.createDocument(null)
            check(handle != 0L) { "Failed to create empty Document in native core" }
            return DocumentWrapper(handle)
        }

        fun fromText(text: String): DocumentWrapper {
            val handle = NativeLib.createDocument(text)
            check(handle != 0L) { "Failed to create Document from text in native core" }
            return DocumentWrapper(handle)
        }

        fun openFile(path: String, encoding: String? = null): DocumentWrapper {
            val handle = if (encoding != null) {
                NativeLib.openDocumentWithEncoding(path, encoding)
            } else {
                NativeLib.openDocument(path)
            }
            check(handle != 0L) { "Failed to open file '$path' in native core" }
            return DocumentWrapper(handle)
        }

        fun openUri(context: android.content.Context, uri: android.net.Uri, encoding: String? = null) =
            DocumentFiles.open(context, uri, encoding)
    }
}
