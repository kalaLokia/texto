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

    fun getLineCount(): Int {
        checkValid()
        return NativeLib.getLineCount(handle)
    }

    fun getUtf16Length(): Int {
        checkValid()
        return NativeLib.getUtf16Length(handle)
    }

    fun getLine(lineIndex: Int, trimNewline: Boolean = false): String? {
        checkValid()
        return NativeLib.getLine(handle, lineIndex, trimNewline)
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
        maxMatches: Int = 1000
    ): List<Match> {
        checkValid()
        val flat = NativeLib.searchFindMatches(
            handle,
            query,
            matchCase,
            wholeWord,
            isRegex,
            maxMatches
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
        isRegex: Boolean = false
    ): Int {
        checkValid()
        return NativeLib.searchReplaceAll(
            handle,
            query,
            replacement,
            matchCase,
            wholeWord,
            isRegex
        )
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

    fun setLanguage(langName: String) {
        checkValid()
        NativeLib.documentSetLanguage(handle, langName)
    }

    fun autoDetectLanguage(fileName: String): String {
        checkValid()
        return NativeLib.documentAutoDetectLanguage(handle, fileName)
    }

    fun getVisibleTokens(startLine: Int, endLine: Int): Map<Int, List<TokenSpan>> {
        checkValid()
        val packed = NativeLib.documentGetVisibleTokens(handle, startLine, endLine)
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

    fun saveToUri(context: android.content.Context, uri: android.net.Uri): Boolean {
        checkValid()
        if (uri.scheme == "file") {
            val path = uri.path ?: return false
            return save(path)
        }

        try {
            val pfd = context.contentResolver.openFileDescriptor(uri, "wt")
            if (pfd != null) {
                return pfd.use {
                    save("/proc/self/fd/${it.fd}")
                }
            }
        } catch (_: Exception) {
            // Fallback to stream writing below
        }

        return try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { stream ->
                val totalLen = getUtf16Length()
                val text = if (totalLen > 0) getTextSlice(0, totalLen) else ""
                stream.write(text.toByteArray(Charsets.UTF_8))
                stream.flush()
                setModified(false)
                true
            } ?: false
        } catch (_: Exception) {
            false
        }
    }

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

        fun openUri(context: android.content.Context, uri: android.net.Uri, encoding: String? = null): DocumentWrapper {
            if (uri.scheme == "file") {
                val path = uri.path ?: throw java.io.IOException("Empty file path for: $uri")
                return openFile(path, encoding)
            }

            try {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                if (pfd != null) {
                    return pfd.use {
                        openFile("/proc/self/fd/${it.fd}", encoding)
                    }
                }
            } catch (_: Exception) {
                // Fallback to reading stream below
            }

            return context.contentResolver.openInputStream(uri)?.use { stream ->
                val bytes = stream.readBytes()
                val charset = when (encoding?.uppercase()?.trim()) {
                    "UTF-16LE", "UTF-16 LE" -> Charsets.UTF_16LE
                    "UTF-16BE", "UTF-16 BE" -> Charsets.UTF_16BE
                    "WINDOWS-1252", "ISO-8859-1", "LATIN-1" -> Charsets.ISO_8859_1
                    else -> Charsets.UTF_8
                }
                val text = String(bytes, charset)
                fromText(text)
            } ?: throw java.io.IOException("Cannot open input stream for: $uri")
        }
    }
}
