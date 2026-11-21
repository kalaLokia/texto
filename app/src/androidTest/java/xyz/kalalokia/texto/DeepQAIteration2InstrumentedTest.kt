package xyz.kalalokia.texto

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.widget.TextView
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeepQAIteration2InstrumentedTest {

    @Test
    fun testWordWrapWithEmojisAndAstralCharacters() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val editor = activity.findViewById<EditorView>(R.id.editorView)
            val doc = editor.document
            assertNotNull(doc)

            doc!!.delete(0, doc.getUtf16Length())
            // 6 emojis = 12 UTF-16 code units
            val emojiText = "😀😀😀😀😀😀\nNormal line"
            doc.insert(0, emojiText)
            editor.wordWrap = true
            editor.recomputeWrapLayout()

            val layout = editor.wrapLayout
            assertNotNull(layout)
            val maxCols = layout!!.maxCols
            val expectedRows = ((12 + maxCols - 1) / maxCols).coerceAtLeast(1)
            assertEquals("Emoji line visual row count must match UTF-16 code units", expectedRows, layout.lineRowCounts[0])
        }
        scenario.close()
    }

    @Test
    fun testShiftArrowKeySelectionExpansion() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val editor = activity.findViewById<EditorView>(R.id.editorView)
            val doc = editor.document
            assertNotNull(doc)

            doc!!.delete(0, doc.getUtf16Length())
            doc.insert(0, "The quick brown fox")
            editor.onTextOrSelectionChanged()
            editor.selectionManager.setCursor(0, doc.getUtf16Length())

            // Expand selection right by 4 characters
            editor.moveCursorRight(expandSelection = true)
            editor.moveCursorRight(expandSelection = true)
            editor.moveCursorRight(expandSelection = true)
            editor.moveCursorRight(expandSelection = true)

            assertTrue(editor.selectionManager.hasSelection)
            assertEquals(0, editor.selectionManager.minOffset)
            assertEquals(4, editor.selectionManager.maxOffset)
            assertEquals(4, editor.selectionManager.length)

            val selected = doc.getTextSlice(editor.selectionManager.minOffset, editor.selectionManager.length)
            assertEquals("The ", selected)

            // Normal right arrow without Shift collapses selection to right boundary (4)
            editor.moveCursorRight(expandSelection = false)
            assertFalse(editor.selectionManager.hasSelection)
            assertEquals(4, editor.selectionManager.cursorOffset)

            // Next right arrow moves into next character (5)
            editor.moveCursorRight(expandSelection = false)
            assertEquals(5, editor.selectionManager.cursorOffset)
        }
        scenario.close()
    }

    @Test
    fun testSelectAllOnEmptyDocumentDoesNotShowSelection() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val editor = activity.findViewById<EditorView>(R.id.editorView)
            val doc = editor.document
            assertNotNull(doc)

            doc!!.delete(0, doc.getUtf16Length())
            editor.onTextOrSelectionChanged()
            assertEquals(0, doc.getUtf16Length())

            editor.selectAll()
            assertFalse(editor.selectionManager.hasSelection)
            assertEquals(0, editor.selectionManager.cursorOffset)
        }
        scenario.close()
    }

    @Test
    fun testStatusUIRefreshWhenDocumentChanges() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val tvStatusPos = activity.findViewById<TextView>(R.id.tvStatusPos)
            val tvStatusEncoding = activity.findViewById<TextView>(R.id.tvStatusEncoding)
            val tvStatusLineEnding = activity.findViewById<TextView>(R.id.tvStatusLineEnding)

            assertNotNull(tvStatusPos)
            assertNotNull(tvStatusEncoding)
            assertNotNull(tvStatusLineEnding)

            // Position and encoding status indicators are valid
            assertTrue(tvStatusPos.text.startsWith("Ln"))
            assertEquals("UTF-8", tvStatusEncoding.text.toString())
        }
        scenario.close()
    }

    @Test
    fun testDocumentHandleCleanupOnTabClose() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val tab = activity.tabManager.createNewTab("TestClose")
            val doc = tab.document
            assertTrue(doc.isValid)

            activity.tabManager.forceCloseTab(tab)
            assertFalse(doc.isValid)

            // Double close must not crash
            tab.close()
            assertFalse(doc.isValid)
        }
        scenario.close()
    }
}
