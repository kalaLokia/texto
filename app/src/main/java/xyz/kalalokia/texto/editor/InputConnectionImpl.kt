package xyz.kalalokia.texto.editor

import android.text.TextUtils
import android.view.KeyEvent
import android.view.inputmethod.SurroundingText
import android.view.inputmethod.TextSnapshot
import androidx.annotation.RequiresApi
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.TextAttribute
import xyz.kalalokia.texto.core.DocumentWrapper
import kotlin.math.max
import kotlin.math.min

class InputConnectionImpl(
    private val editorView: EditorView,
    private val selectionManager: SelectionManager
) : BaseInputConnection(editorView, true) {

    private var closed = false
    private val session = editorView.inputSession
    private val generation = editorView.validDocument?.generation
    private val document: DocumentWrapper?
        get() = editorView.validDocument?.takeIf {
            !closed && session == editorView.inputSession && it.generation == generation && editorView.canEdit
        }

    override fun closeConnection() {
        if (editorView.currentInputConnection === this) {
            finishComposingText()
            editorView.connectionClosed(this)
        }
        closed = true
        super.closeConnection()
    }

    private var shiftedComposition = false
    var composingStart: Int = -1
        private set
    var composingEnd: Int = -1
        private set

    val hasComposingText: Boolean
        get() = composingStart in 0 until composingEnd

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        if (text == null) return false
        val doc = document ?: return false

        val shift = editorView.isShiftModifierActive()
        if (text.length == 1 && editorView.isCtrlModifierActive() &&
            editorView.handleShortcutChar(text[0], isCtrl = true, isAlt = editorView.isAltModifierActive())) {
            return true
        }
        if (text.isNotEmpty()) editorView.consumeModifiers()
        val composing = composingStart >= 0 && composingEnd >= composingStart
        if (!composing && newCursorPosition == 1 && text.length == 1 &&
            editorView.tryTypingKey(text[0], shift)) return true
        val start = if (composing) composingStart else selectionManager.minOffset
        val end = if (composing) composingEnd else selectionManager.maxOffset
        val input = when {
            text.length == 1 && text[0] == '\n' -> doc.getLineEnding()
            shift && text.length == 1 -> text[0].uppercaseChar().toString()
            shiftedComposition && editorView.extraKeyRow?.shiftState == ModifierState.LOCKED -> text.toString().uppercase()
            shiftedComposition && text.isNotEmpty() -> text.toString().replaceFirstChar { it.uppercaseChar() }
            else -> text
        }
        return commitRange(doc, start, end, input, newCursorPosition)
    }

    // Android 14+ IMEs can replace just a suffix without setting a composing span.
    // BaseInputConnection would write to its own Editable instead of our document.
    override fun replaceText(
        start: Int,
        end: Int,
        text: CharSequence,
        newCursorPosition: Int,
        textAttribute: TextAttribute?
    ): Boolean {
        val doc = document ?: return false
        if (start < 0 || end < 0) return false
        return commitRange(doc, min(start, end), max(start, end), text, newCursorPosition)
    }

    private fun commitRange(
        doc: DocumentWrapper,
        start: Int,
        end: Int,
        text: CharSequence,
        newCursorPosition: Int
    ): Boolean {
        val length = doc.getUtf16Length()
        val from = start.coerceAtMost(length)
        val to = end.coerceAtMost(length)
        val replacement = text.toString()

        doc.beginUndoGroup()
        try {
            if (to > from) editorView.generatedClosers.delete(doc, from, to - from)
            if (replacement.isNotEmpty()) editorView.generatedClosers.insert(doc, from, replacement)
        } finally {
            doc.endUndoGroup()
        }

        shiftedComposition = false
        composingStart = -1
        composingEnd = -1
        val cursor = if (newCursorPosition > 0) {
            from + replacement.length + (newCursorPosition - 1)
        } else {
            from + newCursorPosition
        }
        selectionManager.setCursor(cursor, doc.getUtf16Length())
        editorView.onTextOrSelectionChanged()
        return true
    }

    override fun setComposingRegion(start: Int, end: Int): Boolean {
        val doc = document ?: return false
        val docLen = doc.getUtf16Length()
        val validStart = min(start, end).coerceIn(0, docLen)
        val validEnd = max(start, end).coerceIn(0, docLen)
        composingStart = validStart
        composingEnd = validEnd
        editorView.onComposingRegionChanged(this)
        return true
    }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        if (text == null) return false
        val doc = document ?: return false

        if (!hasComposingText && text.length == 1 && editorView.isCtrlModifierActive() &&
            editorView.handleShortcutChar(text[0], isCtrl = true, isAlt = editorView.isAltModifierActive())) {
            return true
        }
        if (!hasComposingText) shiftedComposition = editorView.isShiftModifierActive()
        val textStr = when {
            editorView.extraKeyRow?.shiftState == ModifierState.LOCKED -> text.toString().uppercase()
            shiftedComposition -> text.toString().replaceFirstChar { it.uppercaseChar() }
            else -> text.toString()
        }
        if (text.isNotEmpty()) editorView.consumeModifiers()
        val docLen = doc.getUtf16Length()

        doc.beginUndoGroup()
        if (composingStart >= 0 && composingEnd >= composingStart) {
            val validStart = composingStart.coerceIn(0, docLen)
            val validLen = (composingEnd - composingStart).coerceIn(0, docLen - validStart)
            if (validLen > 0) {
                editorView.generatedClosers.delete(doc, validStart, validLen)
            }
            selectionManager.setCursor(validStart, doc.getUtf16Length())
            composingStart = validStart
        } else if (selectionManager.hasSelection) {
            val start = selectionManager.minOffset
            val len = selectionManager.length
            editorView.generatedClosers.delete(doc, start, len)
            selectionManager.setCursor(start, doc.getUtf16Length())
            composingStart = start
        } else {
            composingStart = selectionManager.cursorOffset
        }

        val insertOffset = selectionManager.cursorOffset
        editorView.generatedClosers.insert(doc, insertOffset, textStr)
        composingEnd = insertOffset + textStr.length

        val cursor = if (newCursorPosition > 0) {
            composingEnd + (newCursorPosition - 1)
        } else {
            composingStart + newCursorPosition
        }.coerceIn(0, doc.getUtf16Length())

        selectionManager.setCursor(cursor, doc.getUtf16Length())
        doc.endUndoGroup()

        editorView.onComposingRegionChanged(this)
        editorView.onTextOrSelectionChanged()
        return true
    }

    override fun finishComposingText(): Boolean {
        if (document == null) return false
        shiftedComposition = false
        composingStart = -1
        composingEnd = -1
        editorView.onComposingRegionChanged(this)
        return true
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        val doc = document ?: return false
        val singleBackspace = beforeLength == 1 && afterLength == 0 && !hasComposingText
        finishComposingText()
        if (singleBackspace && editorView.trySmartBackspace()) return true

        if (selectionManager.hasSelection) {
            val start = selectionManager.minOffset
            val len = selectionManager.length
            editorView.generatedClosers.delete(doc, start, len)
            selectionManager.setCursor(start, doc.getUtf16Length())
            editorView.onTextOrSelectionChanged()
            return true
        }

        val cursor = selectionManager.cursorOffset
        var newCursor = cursor

        // Delete before cursor
        if (beforeLength > 0 && cursor > 0) {
            val deleteStart = max(0, cursor - beforeLength)
            val deleteLen = cursor - deleteStart
            editorView.generatedClosers.delete(doc, deleteStart, deleteLen)
            newCursor = deleteStart
        }

        // Delete after cursor
        if (afterLength > 0) {
            val totalLen = doc.getUtf16Length()
            if (newCursor < totalLen) {
                val deleteLen = min(afterLength, totalLen - newCursor)
                editorView.generatedClosers.delete(doc, newCursor, deleteLen)
            }
        }

        selectionManager.setCursor(newCursor, doc.getUtf16Length())
        editorView.onTextOrSelectionChanged()
        return true
    }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
        val doc = document ?: return false
        val singleBackspace = beforeLength == 1 && afterLength == 0 && !hasComposingText
        finishComposingText()
        if (singleBackspace && editorView.trySmartBackspace()) return true

        if (selectionManager.hasSelection) {
            val start = selectionManager.minOffset
            val len = selectionManager.length
            editorView.generatedClosers.delete(doc, start, len)
            selectionManager.setCursor(start, doc.getUtf16Length())
            editorView.onTextOrSelectionChanged()
            return true
        }

        val cursor = selectionManager.cursorOffset
        val start = doc.offsetByCodePoints(cursor, -beforeLength.coerceAtLeast(0))
        val end = doc.offsetByCodePoints(cursor, afterLength.coerceAtLeast(0))
        if (start < 0 || end < start) return false
        if (end > start) {
            editorView.generatedClosers.delete(doc, start, end - start)
        }
        selectionManager.setCursor(start, doc.getUtf16Length())
        editorView.onTextOrSelectionChanged()
        return true
    }

    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence {
        val doc = document ?: return ""
        val cursor = selectionManager.minOffset
        return TextWindow.read(doc, cursor, cursor, before = n, after = 0)?.text.orEmpty()
    }

    override fun getTextAfterCursor(n: Int, flags: Int): CharSequence {
        val doc = document ?: return ""
        val cursor = selectionManager.maxOffset
        return TextWindow.read(doc, cursor, cursor, before = 0, after = n)?.text.orEmpty()
    }

    override fun getSelectedText(flags: Int): CharSequence? {
        val doc = document ?: return null
        if (!selectionManager.hasSelection) return null
        return TextWindow.read(doc, selectionManager.start, selectionManager.end, 0, 0)?.text
    }

    override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? {
        val doc = document ?: return null
        val limit = request?.hintMaxChars?.takeIf { it > 0 } ?: TextWindow.LIMIT
        val window = TextWindow.read(doc, selectionManager.start, selectionManager.end, limit = limit)
            ?: return null
        return ExtractedText().apply {
            text = window.text
            startOffset = window.offset
            partialStartOffset = -1
            partialEndOffset = -1
            selectionStart = window.start
            selectionEnd = window.end
        }
    }

    @RequiresApi(31)
    override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? {
        val doc = document ?: return null
        val window = TextWindow.read(
            doc, selectionManager.start, selectionManager.end, beforeLength, afterLength
        ) ?: return null
        return SurroundingText(window.text, window.start, window.end, window.offset)
    }

    @RequiresApi(33)
    override fun takeSnapshot(): TextSnapshot? {
        val context = getSurroundingText(TextWindow.LIMIT, TextWindow.LIMIT, 0) ?: return null
        val caps = TextUtils.getCapsMode(
            context.text, min(context.selectionStart, context.selectionEnd),
            TextUtils.CAP_MODE_CHARACTERS or TextUtils.CAP_MODE_WORDS or TextUtils.CAP_MODE_SENTENCES
        )
        return TextSnapshot(context, composingStart, composingEnd, caps)
    }

    override fun requestCursorUpdates(cursorUpdateMode: Int): Boolean {
        if (document == null) return false
        editorView.updateCursorAnchorInfo()
        return true
    }

    override fun setSelection(start: Int, end: Int): Boolean {
        val doc = document ?: return false
        selectionManager.setSelection(start, end, doc.getUtf16Length())
        editorView.onTextOrSelectionChanged()
        return true
    }

    override fun sendKeyEvent(event: KeyEvent?): Boolean {
        if (document == null) return false
        if (event == null) return false
        if (event.action == KeyEvent.ACTION_DOWN) {
            val isCtrl = editorView.isCtrlModifierActive() || event.isCtrlPressed
            val isAlt = editorView.isAltModifierActive() || event.isAltPressed

            if (editorView.moveByKey(event.keyCode, isCtrl, isAlt, event.isShiftPressed || editorView.isShiftModifierActive())) {
                editorView.consumeModifiers()
                return true
            }
            if (isCtrl || isAlt) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DEL -> {
                        editorView.deleteWordBackward()
                        editorView.consumeModifiers()
                        return true
                    }
                    KeyEvent.KEYCODE_FORWARD_DEL -> {
                        editorView.deleteWordForward()
                        editorView.consumeModifiers()
                        return true
                    }
                }
            }

            when (event.keyCode) {
                KeyEvent.KEYCODE_DEL -> {
                    return deleteSurroundingText(1, 0)
                }
                KeyEvent.KEYCODE_FORWARD_DEL -> {
                    return deleteSurroundingText(0, 1)
                }
                KeyEvent.KEYCODE_TAB -> {
                    val shift = event.isShiftPressed || editorView.isShiftModifierActive()
                    if (!isCtrl && !isAlt && !hasComposingText && editorView.tryTypingKey('\t', shift)) {
                        editorView.consumeModifiers()
                        return true
                    }
                }
                KeyEvent.KEYCODE_ENTER -> {
                    if (event.isShiftPressed && !hasComposingText) {
                        val doc = document ?: return false
                        if (editorView.tryTypingKey('\n', shift = true)) return true
                        return commitRange(doc, selectionManager.minOffset, selectionManager.maxOffset, doc.getLineEnding(), 1)
                    }
                    return commitText("\n", 1)
                }
            }
        }
        return super.sendKeyEvent(event)
    }
}
