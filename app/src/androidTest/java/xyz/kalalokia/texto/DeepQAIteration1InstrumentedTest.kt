package xyz.kalalokia.texto

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.editor.InputConnectionImpl
import xyz.kalalokia.texto.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeepQAIteration1InstrumentedTest {

    @Test
    fun testUndoGroupingOnSelectionOverwrite() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val editor = activity.findViewById<EditorView>(R.id.editorView)
            val doc = editor.document
            assertNotNull(doc)

            doc!!.delete(0, doc.getUtf16Length())
            doc.insert(0, "Hello World")
            editor.onTextOrSelectionChanged()

            // Select "World" (offsets 6..11)
            editor.selectionManager.setSelection(6, 11, doc.getUtf16Length())
            assertTrue(editor.selectionManager.hasSelection)

            // Overwrite selection with "Universe"
            editor.insertTextAtCursor("Universe")
            assertEquals("Hello Universe", doc.getTextSlice(0, doc.getUtf16Length()))

            // A single Undo must restore the entire overwritten selection "World"
            val undone = editor.undo()
            assertTrue(undone)
            assertEquals("Hello World", doc.getTextSlice(0, doc.getUtf16Length()))
        }
        scenario.close()
    }

    @Test
    fun testIMEComposingTextTracking() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val editor = activity.findViewById<EditorView>(R.id.editorView)
            val doc = editor.document
            assertNotNull(doc)

            doc!!.delete(0, doc.getUtf16Length())
            editor.onTextOrSelectionChanged()

            val ic = InputConnectionImpl(editor, editor.selectionManager)

            // Simulate Gboard autocomplete typing "t", "te", "tes", "test"
            ic.setComposingText("t", 1)
            assertEquals("t", doc.getTextSlice(0, doc.getUtf16Length()))

            ic.setComposingText("te", 1)
            assertEquals("te", doc.getTextSlice(0, doc.getUtf16Length()))

            ic.setComposingText("tes", 1)
            assertEquals("tes", doc.getTextSlice(0, doc.getUtf16Length()))

            ic.setComposingText("test", 1)
            assertEquals("test", doc.getTextSlice(0, doc.getUtf16Length()))

            ic.finishComposingText()
            assertEquals("test", doc.getTextSlice(0, doc.getUtf16Length()))
        }
        scenario.close()
    }

    @Test
    fun testMultiLineIndentAndUnindent() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val editor = activity.findViewById<EditorView>(R.id.editorView)
            val doc = editor.document
            assertNotNull(doc)

            doc!!.delete(0, doc.getUtf16Length())
            val initial = "line 1\nline 2\nline 3"
            doc.insert(0, initial)
            editor.onTextOrSelectionChanged()

            // Select lines 1 and 2
            editor.selectionManager.setSelection(0, 13, doc.getUtf16Length())
            editor.useSpacesForTab = true
            editor.tabWidth = 4

            // Indent selection
            editor.indentSelection()
            val indented = doc.getTextSlice(0, doc.getUtf16Length())
            assertTrue(indented.startsWith("    line 1\n    line 2\nline 3"))

            // Unindent selection
            editor.unindentSelection()
            val unindented = doc.getTextSlice(0, doc.getUtf16Length())
            assertEquals("line 1\nline 2\nline 3", unindented)

            // Indent again, then single Undo must revert entire multi-line indent
            editor.indentSelection()
            assertTrue(doc.getTextSlice(0, doc.getUtf16Length()).startsWith("    line 1"))
            val undone = editor.undo()
            assertTrue(undone)
            assertEquals("line 1\nline 2\nline 3", doc.getTextSlice(0, doc.getUtf16Length()))
        }
        scenario.close()
    }

    @Test
    fun testWordWrapMetricsUpdateOnFontSizeChange() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val editor = activity.findViewById<EditorView>(R.id.editorView)
            val doc = editor.document
            assertNotNull(doc)

            doc!!.delete(0, doc.getUtf16Length())
            val longLine = "This is a very long line designed to wrap across multiple lines in the editor view."
            doc.insert(0, longLine)
            editor.wordWrap = true
            editor.fontSizeSp = 14f

            val initialMaxCols = editor.wrapLayout?.maxCols ?: 0
            assertTrue(initialMaxCols > 0)

            // Double font size to 28sp -> character width increases, so maxCols must decrease
            editor.fontSizeSp = 28f
            val updatedMaxCols = editor.wrapLayout?.maxCols ?: 0
            assertTrue("Updated maxCols ($updatedMaxCols) must be less than initial ($initialMaxCols)", updatedMaxCols < initialMaxCols)
        }
        scenario.close()
    }

    @Test
    fun testScrollToMatchAndGotoLineInWordWrap() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val editor = activity.findViewById<EditorView>(R.id.editorView)
            val doc = editor.document
            assertNotNull(doc)

            doc!!.delete(0, doc.getUtf16Length())
            val sb = StringBuilder()
            for (i in 1..50) {
                sb.append("Line $i with some extended words to ensure wrapping if word wrap is active.\n")
            }
            doc.insert(0, sb.toString())
            // Direct native edits bypass editor notifications. Wrap may already be enabled.
            editor.onTextOrSelectionChanged()
            editor.wordWrap = true

            editor.gotoLine(25)
            assertEquals(0f, editor.scrollXOffset, 0.001f)
            assertTrue("ScrollY must be greater than 0", editor.scrollYOffset > 0f)

            // Scroll to match
            val match = DocumentWrapper.Match(startUtf16 = 200, endUtf16 = 205)
            editor.scrollToMatch(match)
            assertEquals(0f, editor.scrollXOffset, 0.001f)
            assertTrue(editor.scrollYOffset >= 0f)
        }
        scenario.close()
    }
}
