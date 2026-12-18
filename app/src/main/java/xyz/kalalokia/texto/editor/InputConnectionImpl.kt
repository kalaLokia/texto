package xyz.kalalokia.texto.editor

import android.view.KeyEvent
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

    private val session = editorView.inputSession
    private val generation = editorView.validDocument?.generation
    private val document: DocumentWrapper?
        get() = editorView.validDocument?.takeIf {
            session == editorView.inputSession && it.generation == generation && editorView.canEdit
        }

    var composingStart: Int = -1
        private set
    var composingEnd: Int = -1
        private set

    val hasComposingText: Boolean
        get() = composingStart in 0 until composingEnd

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        if (text == null) return false
        val doc = document ?: return false

        // Check if Ctrl or Alt modifier is active from ExtraKeyRow
        val isCtrl = editorView.isCtrlModifierActive()
        val isAlt = editorView.isAltModifierActive()

        if (text.length == 1 && (isCtrl || isAlt)) {
            val char = text[0].lowercaseChar()
            val handled = editorView.handleShortcutChar(char, isCtrl = isCtrl, isAlt = isAlt)
            editorView.consumeModifiers()
            if (handled) {
                return true
            }
        }


        val composing = composingStart >= 0 && composingEnd >= composingStart
        val start = if (composing) composingStart else selectionManager.minOffset
        val end = if (composing) composingEnd else selectionManager.maxOffset
        return commitRange(doc, start, end, text, newCursorPosition)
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
            if (to > from) doc.delete(from, to - from)
            if (replacement.isNotEmpty()) doc.insert(from, replacement)
        } finally {
            doc.endUndoGroup()
        }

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
        editorView.onComposingRegionChanged(composingStart, composingEnd)
        return true
    }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        if (text == null) return false
        val doc = document ?: return false

        val textStr = text.toString()
        val docLen = doc.getUtf16Length()

        doc.beginUndoGroup()
        if (composingStart >= 0 && composingEnd >= composingStart) {
            val validStart = composingStart.coerceIn(0, docLen)
            val validLen = (composingEnd - composingStart).coerceIn(0, docLen - validStart)
            if (validLen > 0) {
                doc.delete(validStart, validLen)
            }
            selectionManager.setCursor(validStart, doc.getUtf16Length())
            composingStart = validStart
        } else if (selectionManager.hasSelection) {
            val start = selectionManager.minOffset
            val len = selectionManager.length
            doc.delete(start, len)
            selectionManager.setCursor(start, doc.getUtf16Length())
            composingStart = start
        } else {
            composingStart = selectionManager.cursorOffset
        }

        val insertOffset = selectionManager.cursorOffset
        doc.insert(insertOffset, textStr)
        composingEnd = insertOffset + textStr.length

        val cursor = if (newCursorPosition > 0) {
            composingEnd + (newCursorPosition - 1)
        } else {
            composingStart + newCursorPosition
        }.coerceIn(0, doc.getUtf16Length())

        selectionManager.setCursor(cursor, doc.getUtf16Length())
        doc.endUndoGroup()

        editorView.onComposingRegionChanged(composingStart, composingEnd)
        editorView.onTextOrSelectionChanged()
        return true
    }

    override fun finishComposingText(): Boolean {
        if (document == null) return false
        composingStart = -1
        composingEnd = -1
        editorView.onComposingRegionChanged(-1, -1)
        return true
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        val doc = document ?: return false

        finishComposingText()

        if (selectionManager.hasSelection) {
            val start = selectionManager.minOffset
            val len = selectionManager.length
            doc.delete(start, len)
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
            doc.delete(deleteStart, deleteLen)
            newCursor = deleteStart
        }

        // Delete after cursor
        if (afterLength > 0) {
            val totalLen = doc.getUtf16Length()
            if (newCursor < totalLen) {
                val deleteLen = min(afterLength, totalLen - newCursor)
                doc.delete(newCursor, deleteLen)
            }
        }

        selectionManager.setCursor(newCursor, doc.getUtf16Length())
        editorView.onTextOrSelectionChanged()
        return true
    }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
        val doc = document ?: return false

        finishComposingText()

        if (selectionManager.hasSelection) {
            val start = selectionManager.minOffset
            val len = selectionManager.length
            doc.delete(start, len)
            selectionManager.setCursor(start, doc.getUtf16Length())
            editorView.onTextOrSelectionChanged()
            return true
        }

        val cursor = selectionManager.cursorOffset
        val totalLen = doc.getUtf16Length()
        var newCursor = cursor

        // Convert code points before cursor to UTF-16 code units
        if (beforeLength > 0 && cursor > 0) {
            val textBefore = doc.getTextSlice(0, cursor)
            var codePointsCount = 0
            var charIndex = textBefore.length
            while (charIndex > 0 && codePointsCount < beforeLength) {
                val codePoint = Character.codePointBefore(textBefore, charIndex)
                charIndex -= Character.charCount(codePoint)
                codePointsCount++
            }
            val deleteStart = charIndex
            val deleteLen = cursor - deleteStart
            if (deleteLen > 0) {
                doc.delete(deleteStart, deleteLen)
                newCursor = deleteStart
            }
        }

        // Convert code points after cursor to UTF-16 code units
        if (afterLength > 0 && newCursor < totalLen) {
            val textAfter = doc.getTextSlice(newCursor, totalLen - newCursor)
            var codePointsCount = 0
            var charIndex = 0
            while (charIndex < textAfter.length && codePointsCount < afterLength) {
                val codePoint = Character.codePointAt(textAfter, charIndex)
                charIndex += Character.charCount(codePoint)
                codePointsCount++
            }
            val deleteLen = charIndex
            if (deleteLen > 0) {
                doc.delete(newCursor, deleteLen)
            }
        }

        selectionManager.setCursor(newCursor, doc.getUtf16Length())
        editorView.onTextOrSelectionChanged()
        return true
    }

    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence {
        val doc = document ?: return ""
        val cursor = if (selectionManager.hasSelection) selectionManager.minOffset else selectionManager.cursorOffset
        if (cursor <= 0 || n <= 0) return ""
        val start = max(0, cursor - n)
        val len = cursor - start
        return doc.getTextSlice(start, len)
    }

    override fun getTextAfterCursor(n: Int, flags: Int): CharSequence {
        val doc = document ?: return ""
        val cursor = if (selectionManager.hasSelection) selectionManager.maxOffset else selectionManager.cursorOffset
        val total = doc.getUtf16Length()
        if (cursor >= total || n <= 0) return ""
        val len = min(n, total - cursor)
        return doc.getTextSlice(cursor, len)
    }

    override fun getSelectedText(flags: Int): CharSequence {
        val doc = document ?: return ""
        if (!selectionManager.hasSelection) return ""
        return doc.getTextSlice(selectionManager.minOffset, selectionManager.length)
    }

    override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? {
        val doc = document ?: return null
        val total = doc.getUtf16Length()
        return ExtractedText().apply {
            text = doc.getTextSlice(0, total)
            startOffset = 0
            selectionStart = selectionManager.start
            selectionEnd = selectionManager.end
            this.flags = 0
        }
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
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        editorView.moveCursorWordLeft()
                        editorView.consumeModifiers()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        editorView.moveCursorWordRight()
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
                KeyEvent.KEYCODE_ENTER -> {
                    return commitText("\n", 1)
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    document?.let {
                        selectionManager.moveCursorLeft(it.getUtf16Length())
                        editorView.onTextOrSelectionChanged()
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    document?.let {
                        selectionManager.moveCursorRight(it.getUtf16Length())
                        editorView.onTextOrSelectionChanged()
                    }
                    return true
                }
            }
        }
        return super.sendKeyEvent(event)
    }
}
