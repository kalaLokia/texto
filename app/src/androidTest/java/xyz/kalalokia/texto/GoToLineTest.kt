package xyz.kalalokia.texto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import xyz.kalalokia.texto.ui.MainActivity

@RunWith(AndroidJUnit4::class)
class GoToLineTest {
    @Before fun resetDrafts() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        xyz.kalalokia.texto.data.DraftStore(context).clearAllDrafts()
    }

    private val prefix = "row\r\n".repeat(180)
    private val line = "\t👩🏽‍💻e\u0301क्षക്ഷא"
    private val source = prefix + line + "\rfinal\n"

    private fun withBar(block: (MainActivity, EditText, View) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.createNewTab(initialText = source)
                a.editorView.selectionManager.setSelection(9, 2, source.length)
                a.editorView.setScrollOffsets(0f, 90f)
                a.showGotoLineBar()
                block(a, a.findViewById(R.id.etGotoLine), a.findViewById(R.id.btnGotoGo))
            }
        }
    }

    @Test fun returnAfterGoUsesPrePreviewViewportAndKeepsNewCaret() = withBar { a, field, go ->
        val original = a.editorView.scrollYOffset
        field.setText("181")
        go.performClick()
        val back = a.findViewById<View>(R.id.returnToPosition)
        assertEquals(View.VISIBLE, back.visibility)
        back.performClick()
        assertEquals(original, a.editorView.scrollYOffset, 0.1f)
        assertEquals(prefix.length, a.editorView.selectionManager.cursorOffset)
        assertEquals(View.GONE, back.visibility)
    }

    @Test fun invalidInputNeverMovesCaretOrCommitsFromKeyboard() = withBar { a, field, go ->
        val editor = a.editorView
        val original = editor.scrollYOffset
        assertFalse(go.isEnabled)
        for (value in listOf("0", "184", "-1", "1:", ":2", "1:0", "1:2:3", "181:8",
            "183:2", "2147483648", "1:99999999999", "1x2")) {
            field.setText(value)
            assertFalse(value, go.isEnabled)
            field.onEditorAction(EditorInfo.IME_ACTION_GO)
            assertEquals(View.VISIBLE, a.findViewById<View>(R.id.gotoLineBar).visibility)
            assertTrue(a.findViewById<TextView>(R.id.tvGotoHelper).text.contains("183"))
            assertEquals(9, editor.selectionManager.start)
            assertEquals(2, editor.selectionManager.end)
            assertEquals(original, editor.scrollYOffset, 0.01f)
        }
    }

    @Test fun cancelRestoresViewportAndReversedSelection() = withBar { a, field, _ ->
        val editor = a.editorView
        val original = editor.scrollYOffset
        field.setText("181:7")
        assertTrue(editor.scrollYOffset > original)
        assertEquals(9, editor.selectionManager.start)
        assertEquals(2, editor.selectionManager.end)
        field.setText("181:8")
        assertEquals(original, editor.scrollYOffset, 0.01f)
        field.setText("182")
        a.findViewById<View>(R.id.btnGotoClose).performClick()
        assertEquals(original, editor.scrollYOffset, 0.01f)
        assertEquals(9, editor.selectionManager.start)
        assertEquals(2, editor.selectionManager.end)
    }

    @Test fun commitsGraphemeColumnsAndEmptyFinalLine() = withBar { a, field, go ->
        val editor = a.editorView
        field.setText("181:7")
        assertTrue(go.isEnabled)
        go.performClick()
        assertEquals(prefix.length + line.length, editor.selectionManager.cursorOffset)
        assertFalse(editor.selectionManager.hasSelection)
        a.showGotoLineBar()
        field.setText("183")
        field.onEditorAction(EditorInfo.IME_ACTION_GO)
        assertEquals(source.length, editor.selectionManager.cursorOffset)
        assertEquals(View.GONE, a.findViewById<View>(R.id.gotoLineBar).visibility)
    }

    @Test fun colonShortcutAndTabSwitchKeepOriginalReadingPosition() = withBar { a, field, go ->
        val original = a.tabManager.activeTab!!
        val y = a.editorView.scrollYOffset
        field.setText("181")
        field.setSelection(3)
        a.findViewById<View>(R.id.btnGotoColon).performClick()
        assertEquals("181:", field.text.toString())
        assertFalse(go.isEnabled)
        field.append("3")
        assertEquals(prefix.length + 8, a.editorView.jumpPreview)
        a.tabManager.createNewTab(initialText = "other")
        assertNull(a.editorView.jumpPreview)
        assertEquals(View.GONE, a.findViewById<View>(R.id.gotoLineBar).visibility)
        a.tabManager.selectTab(original)
        assertEquals(y, a.editorView.scrollYOffset, 0.01f)
        assertEquals(9, a.editorView.selectionManager.start)
        assertEquals(2, a.editorView.selectionManager.end)
    }

    @Test fun wrappedLongLinePreviewRejectsStaleResults() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            val text = "e\u0301".repeat(5000) + "\n"
            scenario.onActivity { a ->
                a.tabManager.createNewTab(initialText = text)
                a.editorView.wordWrap = true
                a.showGotoLineBar()
                val field = a.findViewById<EditText>(R.id.etGotoLine)
                field.setText("1:5001")
                field.setText("1:3001")
            }
            val deadline = android.os.SystemClock.uptimeMillis() + 5000
            var ready = false
            while (!ready && android.os.SystemClock.uptimeMillis() < deadline) {
                scenario.onActivity { ready = it.findViewById<View>(R.id.btnGotoGo).isEnabled }
                if (!ready) android.os.SystemClock.sleep(20)
            }
            scenario.onActivity { a ->
                val editor = a.editorView
                assertEquals(6000, editor.jumpPreview)
                assertTrue(editor.scrollYOffset > 0f)
                assertEquals(0f, editor.scrollXOffset, 0f)
                a.findViewById<View>(R.id.btnGotoGo).performClick()
                assertEquals(6000, editor.selectionManager.cursorOffset)
                a.showGotoLineBar()
                a.findViewById<EditText>(R.id.etGotoLine).setText("1:4500")
                a.hideGotoLineBar()
            }
            scenario.onActivity { a ->
                assertNull(a.editorView.jumpPreview)
                assertEquals(6000, a.editorView.selectionManager.cursorOffset)
            }
        }
    }

    @Test fun viewModeCanPreviewOffscreenColumnsWithoutEditing() = withBar { a, field, go ->
        val tab = a.tabManager.createNewTab(initialText = "a".repeat(500))
        val editor = a.editorView
        editor.wordWrap = false
        editor.isEditable = false
        val revision = tab.document.getRevision()
        a.showGotoLineBar()
        field.setText("1:501")
        assertTrue(editor.scrollXOffset > 0f)
        assertEquals(500, editor.jumpPreview)
        a.hideGotoLineBar()
        assertEquals(0f, editor.scrollXOffset, 0.01f)
        a.showGotoLineBar()
        field.setText("1:501")
        go.performClick()
        assertEquals(500, editor.selectionManager.cursorOffset)
        assertFalse(editor.isEditable)
        assertEquals(revision, tab.document.getRevision())
    }

    @Test fun previewKeepsDestinationTextVisible() = withBar { a, field, _ ->
        val editor = a.editorView
        field.setText("182:6")
        val bitmap = Bitmap.createBitmap(editor.width, editor.height, Bitmap.Config.ARGB_8888)
        editor.draw(Canvas(bitmap))
        val top = (editor.getCoordinatesForOffset(editor.jumpPreview!!).second - editor.scrollYOffset).toInt()
        val left = editor.gutterRenderer.gutterWidth.toInt() + 2
        val right = left + (editor.charWidth * 5).toInt()
        val colors = mutableSetOf<Int>()
        for (y in top + 2 until top + editor.lineHeight.toInt() - 2) {
            for (x in left until right) colors.add(bitmap.getPixel(x, y))
        }
        bitmap.recycle()
        assertTrue("Preview must retain the glyphs under the highlight", colors.size > 3)
    }

    @Test fun emptyDocumentHasOnlyOnePosition() = withBar { a, field, go ->
        a.tabManager.createNewTab()
        a.showGotoLineBar()
        field.setText("1:2")
        assertFalse(go.isEnabled)
        field.setText("1:1")
        assertTrue(go.isEnabled)
        assertEquals(0, a.editorView.jumpPreview)
        go.performClick()
        assertEquals(0, a.editorView.selectionManager.cursorOffset)
    }
}
