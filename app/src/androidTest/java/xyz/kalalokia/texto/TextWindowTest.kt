package xyz.kalalokia.texto

import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import xyz.kalalokia.texto.editor.InputConnectionImpl
import xyz.kalalokia.texto.editor.TextWindow
import xyz.kalalokia.texto.ui.MainActivity

@RunWith(AndroidJUnit4::class)
class TextWindowTest {
    private val prefix = "α😀abc\r\n".repeat(4096)
    private val source = prefix + "teh" + "हिन्दी മലയാളം".repeat(500)
    private val cursor = prefix.length + 3

    private fun withEditor(block: (MainActivity) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { activity ->
                activity.tabManager.createNewTab(initialText = source)
                activity.editorView.selectionManager.setCursor(cursor, source.length)
                block(activity)
            }
        }
    }

    @Test fun boundariesAndReversedSelections() = withEditor { activity ->
        val doc = activity.tabManager.activeTab!!.document
        val window = TextWindow.read(doc, cursor, cursor - 3, limit = 13)!!
        assertEquals(cursor, window.offset + window.start)
        assertEquals(cursor - 3, window.offset + window.end)
        assertTrue(window.text.length <= 13)
        assertEquals(source.substring(window.offset, window.offset + window.text.length), window.text)
        assertEquals("", TextWindow.read(doc, 1, 1, 0, 1)!!.text)
        assertEquals("", TextWindow.read(doc, 3, 3, 1, 0)!!.text)
        assertNull(TextWindow.read(doc, 2, 3, before = 0))
        assertNull(TextWindow.read(doc, source.length, 0))
        assertEquals(source.take(2048), TextWindow.read(doc, 0, 0)!!.text)
        val tail = TextWindow.read(doc, source.length, source.length)!!
        assertEquals(source.takeLast(2048), tail.text)
    }

    @Test @SdkSuppress(minSdkVersion = 33)
    fun composingSnapshotAndCorrectionUseAbsoluteOffsets() = withEditor { activity ->
        val view = activity.editorView
        val info = EditorInfo()
        val ic = view.onCreateInputConnection(info) as InputConnectionImpl
        assertEquals("teh", info.getInitialTextBeforeCursor(3, 0).toString())
        assertTrue(ic.setComposingRegion(cursor - 3, cursor))
        val surrounding = ic.getSurroundingText(3, 0, 0)!!
        assertEquals("teh", surrounding.text.toString())
        assertEquals(cursor - 3, surrounding.offset)
        val snapshot = ic.takeSnapshot()!!
        assertEquals(cursor - 3, snapshot.compositionStart)
        assertEquals(cursor, snapshot.compositionEnd)
        assertEquals(cursor, snapshot.selectionEnd)
        assertTrue(snapshot.surroundingText.text.length <= 2048)
        val extracted = ic.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 64 }, 0)!!
        assertTrue(extracted.text.length <= 64)
        assertEquals(cursor, extracted.startOffset + extracted.selectionEnd)
        assertEquals("teh", extracted.text.substring(extracted.selectionEnd - 3, extracted.selectionEnd))
        assertTrue(ic.commitText("the", 1))
        val doc = activity.tabManager.activeTab!!.document
        assertEquals("the", doc.getTextSlice(cursor - 3, 3))
        assertEquals(cursor, view.selectionManager.cursorOffset)
        doc.undo()
        assertEquals("teh", doc.getTextSlice(cursor - 3, 3))
    }

    @Test fun boundedQueriesDoNotReplaceOrNarrowHugeSelections() = withEditor { activity ->
        val view = activity.editorView
        val ic = view.onCreateInputConnection(EditorInfo()) as InputConnectionImpl
        assertTrue(ic.getTextBeforeCursor(Int.MAX_VALUE, 0).length <= 2048)
        assertTrue(ic.getTextAfterCursor(Int.MAX_VALUE, 0).length <= 2048)
        view.selectionManager.setSelection(cursor, cursor - 3, source.length)
        val extracted = ic.getExtractedText(null, 0)!!
        assertEquals(cursor, extracted.startOffset + extracted.selectionStart)
        assertEquals(cursor - 3, extracted.startOffset + extracted.selectionEnd)
        assertEquals("teh", ic.getSelectedText(0))
        view.selectionManager.setSelection(source.length, 0, source.length)
        assertNull(ic.getExtractedText(null, 0))
        assertNull(ic.getSelectedText(0))
        assertEquals(source.length, view.selectionManager.start)
        assertEquals(0, view.selectionManager.end)
        activity.tabManager.createNewTab(initialText = "unrelated")
        assertNull(ic.getExtractedText(null, 0))
        assertEquals("", ic.getTextAfterCursor(100, 0))
    }

    @Test fun codePointDeletionNearEndIsOneUndoableEdit() = withEditor { activity ->
        val view = activity.editorView
        val ic = view.onCreateInputConnection(EditorInfo())!!
        val doc = activity.tabManager.activeTab!!.document
        val offset = prefix.length - 5 // after the final emoji
        view.selectionManager.setCursor(offset, source.length)
        assertTrue(ic.deleteSurroundingTextInCodePoints(1, 1))
        assertEquals("αbc", doc.getTextSlice(offset - 3, 3))
        assertEquals(offset - 2, view.selectionManager.cursorOffset)
        doc.undo()
        assertEquals("α😀abc", doc.getTextSlice(offset - 3, 6))
    }

    @Test fun accessibilityUsesLocalIndicesAndRejectsStaleActions() = withEditor { activity ->
        val view = activity.editorView
        val node = view.createAccessibilityNodeInfo()
        val offset = node.extras.getInt("xyz.kalalokia.texto.windowOffset")
        assertTrue(offset > 0)
        assertTrue(node.text.length <= 2048)
        assertEquals(cursor, node.textSelectionEnd + offset)
        assertEquals(source.substring(offset, offset + node.text.length), node.text.toString())
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED)
        view.onInitializeAccessibilityEvent(event)
        assertEquals(node.text.toString(), event.text.single().toString())
        assertEquals(cursor, offset + event.toIndex)
        assertEquals(node.text.length, event.itemCount)
        fun select(start: Int, end: Int) = view.performAccessibilityAction(
            AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end)
            }
        )
        assertFalse(select(0, node.text.length + 1))
        assertTrue(select(node.textSelectionEnd, node.textSelectionEnd - 3))
        assertEquals(cursor, view.selectionManager.start)
        assertEquals(cursor - 3, view.selectionManager.end)
        assertFalse(select(0, 1))
        view.selectionManager.selectAll(source.length)
        val huge = view.createAccessibilityNodeInfo()
        assertTrue(huge.text.length <= 2048)
        assertEquals(source.length, huge.extras.getInt("xyz.kalalokia.texto.selectionEnd"))
        activity.tabManager.createNewTab(initialText = "safe")
        assertFalse(select(0, 1))
    }
}
