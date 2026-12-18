package xyz.kalalokia.texto

import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.editor.ExtraKeyRow
import xyz.kalalokia.texto.editor.InputConnectionImpl
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorEditingInstrumentedTest {

    @Test
    fun caretMovesDoNotNotifyTextChangesAndModeChangesExpireTheConnection() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            DocumentWrapper.fromText("😀note").use { doc ->
                val view = EditorView(instrumentation.targetContext)
                view.document = doc
                var changes = 0
                view.onDocumentModifiedListener = { changes++ }
                val input = view.onCreateInputConnection(EditorInfo())!!
                assertTrue(input.setSelection(6, 2))
                view.moveCursorLeft()
                assertEquals(0, changes)
                assertTrue(input.commitText("a", 1))
                assertEquals(1, changes)
                view.isEditable = false
                view.isEditable = true
                assertFalse(input.commitText("stale", 1))
                assertFalse(input.deleteSurroundingText(1, 0))
                assertEquals(1, changes)
            }
        }
    }

    @Test
    fun testInputConnectionCommitAndDelete() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext

        instrumentation.runOnMainSync {
            val editorView = EditorView(context)
            val doc = DocumentWrapper.fromText("Hello")
            editorView.document = doc

            val ic = editorView.onCreateInputConnection(EditorInfo()) as InputConnectionImpl
            assertNotNull(ic)

            // Cursor starts at 0 -> commit "Start: "
            ic.commitText("Start: ", 1)
            assertEquals("Start: Hello", doc.getLine(0, trimNewline = true))
            assertEquals(7, editorView.selectionManager.cursorOffset)

            // Backspace 2 chars (": ")
            ic.deleteSurroundingText(2, 0)
            assertEquals("StartHello", doc.getLine(0, trimNewline = true))
            assertEquals(5, editorView.selectionManager.cursorOffset)

            // Forward delete 1 char ('H')
            ic.deleteSurroundingText(0, 1)
            assertEquals("Startello", doc.getLine(0, trimNewline = true))

            // Test text before/after cursor
            assertEquals("Start", ic.getTextBeforeCursor(10, 0).toString())
            assertEquals("ello", ic.getTextAfterCursor(10, 0).toString())

            doc.close()
        }
    }

    @Test
    fun testExtraKeyRowNavigationAndActions() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext

        instrumentation.runOnMainSync {
            val editorView = EditorView(context)
            val doc = DocumentWrapper.fromText("Line 1\nLine 2")
            editorView.document = doc

            // Cursor at 0
            assertEquals(0, editorView.selectionManager.cursorOffset)

            // Insert Tab
            editorView.insertTextAtCursor("    ")
            assertEquals("    Line 1", doc.getLine(0, trimNewline = true))
            assertEquals(4, editorView.selectionManager.cursorOffset)

            // Move Home
            editorView.moveCursorHome()
            assertEquals(0, editorView.selectionManager.cursorOffset)

            // Move End
            editorView.moveCursorEnd()
            assertEquals(10, editorView.selectionManager.cursorOffset)

            // Move Down
            editorView.moveCursorDown()
            val (line, _) = doc.offsetToLineCol(editorView.selectionManager.cursorOffset)
            assertEquals(1, line)

            // Undo restores initial text
            editorView.undo()
            assertEquals("Line 1", doc.getLine(0, trimNewline = true))

            // Redo restores tab
            editorView.redo()
            assertEquals("    Line 1", doc.getLine(0, trimNewline = true))

            doc.close()
        }
    }

    @Test
    fun testViewModeAndReadOnlyGuards() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext

        instrumentation.runOnMainSync {
            val editorView = EditorView(context)
            val doc = DocumentWrapper.fromText("Content")
            editorView.document = doc

            // Normal edit mode
            assertTrue(editorView.isEditable)
            assertNotNull(editorView.onCreateInputConnection(EditorInfo()))

            // Toggle view mode
            editorView.isEditable = false
            assertFalse(editorView.isEditable)
            assertNull(editorView.onCreateInputConnection(EditorInfo()))

            // Insertion blocked in view mode
            editorView.insertTextAtCursor("New ")
            assertEquals("Content", doc.getLine(0, trimNewline = true))

            // Read-only document permanently blocks editing
            doc.setReadOnly(true)
            editorView.isEditable = true
            assertFalse("Read-only document cannot be made editable", editorView.isEditable)

            doc.close()
        }
    }
}
