package xyz.kalalokia.texto.core

object NativeLib {
    init {
        System.loadLibrary("editor_core")
    }

    external fun stringFromJNI(): String
    external fun coreVersion(): String

    // Document lifecycle
    external fun createDocument(initialText: String?): Long
    external fun openDocument(path: String): Long
    external fun openDocumentWithEncoding(path: String, encoding: String?): Long
    external fun saveDocument(handle: Long, path: String?): Boolean
    external fun bracketPair(handle: Long, caret: Int): IntArray
    external fun textStatistics(handle: Long): IntArray // words, grapheme clusters
    external fun endingSummary(handle: Long): IntArray // LF, CRLF, CR, final newline
    external fun fileStyle(handle: Long): Int
    external fun restoreFileStyle(handle: Long, style: Int)
    external fun forkDraft(handle: Long): Long
    external fun writeDraft(handle: Long, path: String)
    external fun openDraft(path: String): Long
    external fun exportSnapshot(handle: Long, path: String): Boolean
    external fun destroyDocument(handle: Long)

    // Editing
    external fun insertText(handle: Long, utf16Offset: Int, text: String): Int
    external fun deleteText(handle: Long, utf16Offset: Int, lengthUtf16: Int): Int

    // Undo / Redo
    external fun undo(handle: Long): Int
    external fun redo(handle: Long): Int
    external fun canUndo(handle: Long): Boolean
    external fun canRedo(handle: Long): Boolean
    external fun beginUndoGroup(handle: Long)
    external fun endUndoGroup(handle: Long)

    // Lines & Metadata
    external fun bookmarkExcerpts(handle: Long, lines: IntArray): Array<String>
    external fun bookmarks(handle: Long): IntArray
    external fun toggleBookmark(handle: Long, line: Int)
    external fun restoreBookmarks(handle: Long, lines: IntArray)
    external fun sameText(handle: Long, other: Long): Boolean
    external fun getLineCount(handle: Long): Int
    external fun offsetByCodePoints(handle: Long, cursor: Int, delta: Int): Int
    external fun getUtf16Length(handle: Long): Int
    external fun getLine(handle: Long, lineIndex: Int, trimNewline: Boolean): String?
    external fun lineWindows(handle: Long, first: Int, column: Int, width: Int, metrics: IntArray): Array<String>
    external fun getLines(handle: Long, startLine: Int, endLine: Int, trimNewline: Boolean): Array<String>
    external fun getWrappedLineCounts(handle: Long, maxCols: Int, previous: Long = -1, oldCount: Int = 0): IntArray
    external fun isModified(handle: Long): Boolean
    external fun setModified(handle: Long, modified: Boolean)
    external fun isEmptyOrWhitespace(handle: Long): Boolean
    external fun isReadOnly(handle: Long): Boolean
    external fun setReadOnly(handle: Long, readOnly: Boolean)
    external fun getEncoding(handle: Long): String
    external fun getLineEnding(handle: Long): String

    // Position mapping & text slicing
    // Caret returns zero-based line and grapheme column. Selection returns line and grapheme counts.
    external fun displayRange(handle: Long, start: Int, end: Int): IntArray
    external fun displayOffset(handle: Long, line: Int, column: Int): Int // -1 if invalid
    external fun offsetToLineCol(handle: Long, utf16Offset: Int): IntArray
    external fun lineColToOffset(handle: Long, lineIndex: Int, colUtf16: Int): Int
    external fun getTextSlice(handle: Long, utf16Offset: Int, lengthUtf16: Int): String

    // Search & Replace
    external fun validateSearchRegex(pattern: String, matchCase: Boolean): String?
    external fun cancelSearch(handle: Long)
    external fun stageTool(handle: Long, command: String, low: Int, high: Int, width: Int): IntArray
    external fun publishReplacement(handle: Long, revision: Long, prepared: Long): Boolean
    external fun searchFindMatches(
        handle: Long,
        query: String,
        matchCase: Boolean,
        wholeWord: Boolean,
        isRegex: Boolean,
        maxMatches: Int,
        scopeStart: Int,
        scopeEnd: Int
    ): IntArray?
    external fun searchReplaceMatch(
        handle: Long,
        startUtf16: Int,
        endUtf16: Int,
        replacement: String,
        query: String,
        matchCase: Boolean,
        isRegex: Boolean
    ): String?
    external fun searchReplaceAll(
        handle: Long,
        query: String,
        replacement: String,
        matchCase: Boolean,
        wholeWord: Boolean,
        isRegex: Boolean,
        scopeStart: Int,
        scopeEnd: Int
    ): Array<String>

    // Syntax & Language
    external fun documentGetLanguage(handle: Long): String
    external fun documentSetLanguage(handle: Long, langName: String)
    external fun documentAutoDetectLanguage(handle: Long, fileName: String): String
    external fun nextSyntaxRequest(handle: Long): Long
    external fun documentGetVisibleTokens(handle: Long, startLine: Int, endLine: Int, epoch: Long): IntArray

    // Encoding & Line ending configuration
    external fun fitsWindows1252(handle: Long): Boolean
    external fun documentSetEncoding(handle: Long, encodingName: String): Boolean
    external fun documentSetLineEnding(handle: Long, lineEndingName: String): Boolean
    external fun documentConvertLineEndings(handle: Long, lineEndingName: String): Boolean

    // Markdown & Document stats
    external fun markdownToHtml(handle: Long): String
    external fun documentGetRevision(handle: Long): Long
    external fun documentGetByteLength(handle: Long): Long
}
