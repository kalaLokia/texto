package com.texto.editor

import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import com.texto.core.DocumentWrapper
import kotlin.math.max
import kotlin.math.min

class InputConnectionImpl(
    private val editorView: EditorView,
    private val selectionManager: SelectionManager
) : BaseInputConnection(editorView, true) {

    private val document: DocumentWrapper?
        get() = editorView.document

    private var composingStart: Int = -1
    private var composingEnd: Int = -1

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

        if (doc.isReadOnly()) return false

        val textStr = text.toString()

        doc.beginUndoGroup()
        if (composingStart >= 0 && composingEnd >= composingStart) {
            val len = (composingEnd - composingStart).coerceAtMost(doc.getUtf16Length() - composingStart)
            if (len > 0) {
                doc.delete(composingStart, len)
            }
            selectionManager.setCursor(composingStart, doc.getUtf16Length())
            composingStart = -1
            composingEnd = -1
        } else if (selectionManager.hasSelection) {
            val start = selectionManager.minOffset
            val len = selectionManager.length
            doc.delete(start, len)
            selectionManager.setCursor(start, doc.getUtf16Length())
        }

        val insertOffset = selectionManager.cursorOffset
        val newCursor = doc.insert(insertOffset, textStr)
        selectionManager.setCursor(newCursor, doc.getUtf16Length())
        doc.endUndoGroup()

        editorView.onTextOrSelectionChanged()
        return true
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        val doc = document ?: return false
        if (doc.isReadOnly()) return false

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

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        if (text == null) return false
        val doc = document ?: return false
        if (doc.isReadOnly()) return false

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

        editorView.onTextOrSelectionChanged()
        return true
    }

    override fun finishComposingText(): Boolean {
        composingStart = -1
        composingEnd = -1
        return true
    }

    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence {
        val doc = document ?: return ""
        val cursor = selectionManager.cursorOffset
        if (cursor <= 0 || n <= 0) return ""
        val start = max(0, cursor - n)
        val len = cursor - start
        return doc.getTextSlice(start, len)
    }

    override fun getTextAfterCursor(n: Int, flags: Int): CharSequence {
        val doc = document ?: return ""
        val cursor = selectionManager.cursorOffset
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

    override fun setSelection(start: Int, end: Int): Boolean {
        val doc = document ?: return false
        selectionManager.setSelection(start, end, doc.getUtf16Length())
        editorView.onTextOrSelectionChanged()
        return true
    }

    override fun sendKeyEvent(event: KeyEvent?): Boolean {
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
