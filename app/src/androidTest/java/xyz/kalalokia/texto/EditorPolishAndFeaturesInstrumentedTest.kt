package xyz.kalalokia.texto

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.ui.MainActivity
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class EditorPolishAndFeaturesInstrumentedTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        DraftStore(context).clearAllDrafts()
    }

    @Test
    fun testSelectionLongPressAndMultiLine() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val sampleText = """
                fun calculateTotal() {
                    val x = 10
                    val y = 20
                    return x + y
                }
            """.trimIndent()

            val doc = DocumentWrapper.fromText(sampleText)
            val editorView = EditorView(context)
            editorView.document = doc

            // 1. Initial state
            assertFalse(editorView.selectionManager.hasSelection)
            assertEquals(0, editorView.selectionManager.cursorOffset)

            // 2. Select All
            editorView.selectAll()
            assertTrue(editorView.selectionManager.hasSelection)
            assertEquals(0, editorView.selectionManager.minOffset)
            assertEquals(doc.getUtf16Length(), editorView.selectionManager.maxOffset)

            // 3. Clear Selection
            editorView.clearSelection()
            assertFalse(editorView.selectionManager.hasSelection)

            // 4. Multi-line selection spanning lines 1 to 3
            val line1Start = doc.lineColToOffset(1, 4) // "val x = 10"
            val line3End = doc.lineColToOffset(3, 16)   // "return x + y"
            editorView.selectionManager.setSelection(line1Start, line3End, doc.getUtf16Length())

            assertTrue(editorView.selectionManager.hasSelection)
            assertEquals(line1Start, editorView.selectionManager.minOffset)
            assertEquals(line3End, editorView.selectionManager.maxOffset)

            val selectedText = doc.getTextSlice(
                editorView.selectionManager.minOffset,
                editorView.selectionManager.length
            )
            assertTrue(selectedText.contains("val x = 10"))
            assertTrue(selectedText.contains("val y = 20"))
            assertTrue(selectedText.contains("return x + y"))

            doc.close()
        }
    }

    @Test
    fun testTopBarLayoutAndDotModified() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val pillActive = activity.findViewById<View>(R.id.pillActive)
                val tvActiveTitle = activity.findViewById<TextView>(R.id.tvActiveTitle)
                val dotActiveModified = activity.findViewById<View>(R.id.dotActiveModified)
                val btnModeToggle = activity.findViewById<View>(R.id.btnModeToggle)
                val btnCloseActiveTab = activity.findViewById<View>(R.id.btnCloseActiveTab)
                val btnMore = activity.findViewById<View>(R.id.btnMore)

                assertNotNull(pillActive)
                assertNotNull(tvActiveTitle)
                assertNotNull(dotActiveModified)
                assertNotNull(btnModeToggle)
                assertNotNull(btnCloseActiveTab)
                assertNotNull(btnMore)

                // Clean doc: dotActiveModified must be GONE
                assertEquals(View.GONE, dotActiveModified.visibility)

                // In edit mode: btnModeToggle is visible
                assertEquals(View.VISIBLE, btnModeToggle.visibility)

                // Modify document -> dotActiveModified must become VISIBLE
                val activeTab = activity.tabManager.activeTab
                assertNotNull(activeTab)
                activeTab!!.document.insert(0, "// modified\n")

                activity.findViewById<EditorView>(R.id.editorView).onTextOrSelectionChanged()
                assertEquals(View.VISIBLE, dotActiveModified.visibility)

                // Mode toggle to view mode
                btnModeToggle.performClick()
                assertFalse(activity.findViewById<EditorView>(R.id.editorView).isEditable)

                // Mode toggle back to edit mode
                btnModeToggle.performClick()
                assertTrue(activity.findViewById<EditorView>(R.id.editorView).isEditable)
            }
        }
    }

    @Test
    fun testStatusBarCleanLayout() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val tvStatusPos = activity.findViewById<TextView>(R.id.tvStatusPos)
                val tvStatusEncoding = activity.findViewById<TextView>(R.id.tvStatusEncoding)
                val tvStatusLineEnding = activity.findViewById<TextView>(R.id.tvStatusLineEnding)
                val tvStatusLanguage = activity.findViewById<TextView>(R.id.tvStatusLanguage)

                assertNotNull(tvStatusPos)
                assertNotNull(tvStatusEncoding)
                assertNotNull(tvStatusLineEnding)
                assertNotNull(tvStatusLanguage)

                assertEquals(View.VISIBLE, tvStatusPos.visibility)
                assertEquals(View.VISIBLE, tvStatusEncoding.visibility)
                assertEquals(View.VISIBLE, tvStatusLineEnding.visibility)
                assertEquals(View.VISIBLE, tvStatusLanguage.visibility)

                // Verify status bar text
                assertTrue(tvStatusPos.text.toString().startsWith("Ln 1, Col 1"))
                assertEquals("UTF-8", tvStatusEncoding.text.toString())
            }
        }
    }

    @Test
    fun testOpenUriAndDisplayNameResolution() {
        // Create temporary test file with Markdown syntax
        val tempFile = File(context.cacheDir, "sample_guide.md")
        tempFile.writeText("# Sample Guide\n\nThis is a test document.\n- Item 1\n- Item 2\n")

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.openUriInTab(Uri.fromFile(tempFile))
            }
            scenario.awaitFileTasks()
            scenario.onActivity { activity ->
                val activeTab = activity.tabManager.activeTab
                assertNotNull(activeTab)
                assertEquals("sample_guide.md", activeTab!!.title)
                assertEquals("Markdown", activeTab.document.getLanguage())
                assertEquals(6, activeTab.document.getLineCount())
            }
        }

        tempFile.delete()
    }

    @Test
    fun overflowDisablesCleanSaveAndViewReplace() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val btnMore = activity.findViewById<View>(R.id.btnMore)
                assertNotNull(btnMore)

                btnMore.performClick()

                val popup = activity.lastOverflowPopupView
                assertNotNull("Overflow popup should open", popup)

                val menuNewTab = popup!!.findViewById<View>(R.id.menuNewTab)
                val menuOpen = popup.findViewById<View>(R.id.menuOpen)
                val menuSave = popup.findViewById<View>(R.id.menuSave)
                val menuSaveAs = popup.findViewById<View>(R.id.menuSaveAs)
                val menuFind = popup.findViewById<View>(R.id.menuFind)
                val menuReplace = popup.findViewById<View>(R.id.menuReplace)
                val menuGotoLine = popup.findViewById<View>(R.id.menuGotoLine)
                val menuSettings = popup.findViewById<View>(R.id.menuSettings)

                assertNotNull(menuNewTab)
                assertNotNull(menuOpen)
                assertNotNull(menuSave)
                assertNotNull(menuSaveAs)
                assertNotNull(menuFind)
                assertNotNull(menuReplace)
                assertNotNull(menuGotoLine)
                assertNotNull(menuSettings)

                // Clean doc: Save item is disabled in overflow
                assertFalse("Save should be disabled when clean", menuSave.isEnabled)
                assertTrue(menuReplace.isEnabled)
                activity.switchToViewMode()
                btnMore.performClick()
                assertFalse(activity.lastOverflowPopupView!!.findViewById<View>(R.id.menuReplace).isEnabled)
            }
        }
    }

    @Test
    fun testSelectLineLogicalLineAndMultiLineExtend() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val sampleText = "line zero\nline one\nline two\nline three"
            val doc = DocumentWrapper.fromText(sampleText)
            val editorView = EditorView(context)
            editorView.document = doc

            // 1. Cursor on line 1 -> selectLine() selects full line 1 including newline
            val line1Pos = doc.lineColToOffset(1, 4) // inside "line one"
            editorView.selectionManager.setCursor(line1Pos, doc.getUtf16Length())
            editorView.selectLine()

            assertTrue(editorView.selectionManager.hasSelection)
            val line1Start = doc.lineColToOffset(1, 0)
            val line2Start = doc.lineColToOffset(2, 0)
            assertEquals(line1Start, editorView.selectionManager.minOffset)
            assertEquals(line2Start, editorView.selectionManager.maxOffset)
            val line1Text = doc.getTextSlice(editorView.selectionManager.minOffset, editorView.selectionManager.length)
            assertEquals("line one\n", line1Text)

            // 2. Multi-line selection spanning line 1 to line 2 -> selectLine() extends to cover full lines at both ends
            val partialStart = doc.lineColToOffset(1, 3)
            val partialEnd = doc.lineColToOffset(2, 4)
            editorView.selectionManager.setSelection(partialStart, partialEnd, doc.getUtf16Length())
            editorView.selectLine()

            assertTrue(editorView.selectionManager.hasSelection)
            val line3Start = doc.lineColToOffset(3, 0)
            assertEquals(line1Start, editorView.selectionManager.minOffset)
            assertEquals(line3Start, editorView.selectionManager.maxOffset)
            val multiText = doc.getTextSlice(editorView.selectionManager.minOffset, editorView.selectionManager.length)
            assertEquals("line one\nline two\n", multiText)

            // Selecting the same range backwards must not add the next line.
            editorView.selectionManager.setSelection(line3Start, line1Start, doc.getUtf16Length())
            editorView.selectLine()
            assertEquals(line1Start, editorView.selectionManager.minOffset)
            assertEquals(line3Start, editorView.selectionManager.maxOffset)

            // 3. Last line (line 3, no trailing newline)
            editorView.selectionManager.setCursor(doc.lineColToOffset(3, 2), doc.getUtf16Length())
            editorView.selectLine()
            assertEquals(line3Start, editorView.selectionManager.minOffset)
            assertEquals(doc.getUtf16Length(), editorView.selectionManager.maxOffset)
            val lastLineText = doc.getTextSlice(editorView.selectionManager.minOffset, editorView.selectionManager.length)
            assertEquals("line three", lastLineText)

            doc.close()
        }
    }

    @Test
    fun testHardwareCtrlLSelectLine() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val editorView = activity.findViewById<EditorView>(R.id.editorView)
                assertNotNull(editorView)

                val doc = DocumentWrapper.fromText("first line\nsecond line\nthird line")
                editorView.document = doc

                // Position cursor on second line
                val line1Start = doc.lineColToOffset(1, 2)
                editorView.selectionManager.setCursor(line1Start, doc.getUtf16Length())

                // Dispatch Ctrl+L key event
                val ctrlDown = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_L, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
                activity.dispatchKeyEvent(ctrlDown)

                assertTrue("Ctrl+L must select the line", editorView.selectionManager.hasSelection)
                assertEquals(doc.lineColToOffset(1, 0), editorView.selectionManager.minOffset)
                assertEquals(doc.lineColToOffset(2, 0), editorView.selectionManager.maxOffset)
                assertEquals("second line\n", doc.getTextSlice(editorView.selectionManager.minOffset, editorView.selectionManager.length))
            }
        }
    }

    @Test
    fun testGutterTapAndDeselectAndDrag() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val sampleText = "line 0\nline 1\nline 2\nline 3\nline 4"
            val doc = DocumentWrapper.fromText(sampleText)
            val editorView = EditorView(context)
            editorView.document = doc
            editorView.showLineNumbers = true

            // Layout editorView
            editorView.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
            )
            editorView.layout(0, 0, 1080, 1920)

            val lineHeight = editorView.lineHeight
            val gutterX = editorView.gutterRenderer.gutterWidth / 2f
            val line1Y = (1 * lineHeight) + (lineHeight / 2f)

            // 1. Tap line 1 in gutter -> select line 1
            val now = SystemClock.uptimeMillis()
            val down1 = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, gutterX, line1Y, 0)
            val up1 = MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, gutterX, line1Y, 0)
            editorView.onTouchEvent(down1)
            editorView.onTouchEvent(up1)

            assertTrue(editorView.selectionManager.hasSelection)
            assertEquals(doc.lineColToOffset(1, 0), editorView.selectionManager.minOffset)
            assertEquals(doc.lineColToOffset(2, 0), editorView.selectionManager.maxOffset)
            assertEquals("line 1\n", doc.getTextSlice(editorView.selectionManager.minOffset, editorView.selectionManager.length))

            // 2. Tap line 1 again in gutter -> deselect
            val now2 = now + 200
            val down2 = MotionEvent.obtain(now2, now2, MotionEvent.ACTION_DOWN, gutterX, line1Y, 0)
            val up2 = MotionEvent.obtain(now2, now2 + 50, MotionEvent.ACTION_UP, gutterX, line1Y, 0)
            editorView.onTouchEvent(down2)
            editorView.onTouchEvent(up2)

            assertFalse("Tapping selected line in gutter again must deselect", editorView.selectionManager.hasSelection)

            // 3. Drag along gutter from line 1 to line 3 -> select all lines passed over
            val now3 = now + 400
            val line3Y = (3 * lineHeight) + (lineHeight / 2f)
            val down3 = MotionEvent.obtain(now3, now3, MotionEvent.ACTION_DOWN, gutterX, line1Y, 0)
            val move3 = MotionEvent.obtain(now3, now3 + 50, MotionEvent.ACTION_MOVE, gutterX, line3Y, 0)
            val up3 = MotionEvent.obtain(now3, now3 + 100, MotionEvent.ACTION_UP, gutterX, line3Y, 0)
            editorView.onTouchEvent(down3)
            editorView.onTouchEvent(move3)
            editorView.onTouchEvent(up3)

            assertTrue("Gutter drag must select lines passed over", editorView.selectionManager.hasSelection)
            assertEquals(doc.lineColToOffset(1, 0), editorView.selectionManager.minOffset)
            assertEquals(doc.lineColToOffset(4, 0), editorView.selectionManager.maxOffset)
            assertEquals("line 1\nline 2\nline 3\n", doc.getTextSlice(editorView.selectionManager.minOffset, editorView.selectionManager.length))

            doc.close()
        }
    }

    @Test
    fun testLongPressEmptyDocShowsPasteWhenClipboardNotEmpty() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("test", "Copied text content"))

                val editorView = activity.findViewById<EditorView>(R.id.editorView)
                val doc = editorView.document
                assertNotNull(doc)
                if (doc!!.getUtf16Length() > 0) {
                    doc.delete(0, doc.getUtf16Length())
                }
                editorView.isEditable = true

                editorView.showCursorActionMode()
                assertNotNull("Floating action mode should start when clipboard has text", editorView.actionMode)
            }
        }
    }

    @Test
    fun blankHintTracksEditingAndContentAcrossWrapModes() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val editor = a.editorView
                assertTrue(editor.isFocused)
                assertEquals(0, editor.selectionManager.cursorOffset)
                assertEquals("Start typing…", editor.emptyHint)
                editor.wordWrap = !editor.wordWrap
                assertEquals("Start typing…", editor.emptyHint)
                editor.insertTextAtCursor("H")
                assertNull(editor.emptyHint)
                assertTrue(editor.undo())
                assertEquals("Start typing…", editor.emptyHint)
                a.switchToViewMode()
                assertNull(editor.emptyHint)
                a.tabManager.createNewTab("locked", isReadOnly = true)
                assertNull(editor.emptyHint)
            }
        }
    }

    @Test
    fun longActiveNameLeavesNonInteractiveNeighbor() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val pillActive = activity.findViewById<View>(R.id.pillActive)
                val pillSecond = activity.findViewById<View>(R.id.pillSecond)
                val chipTabList = activity.findViewById<View>(R.id.chipTabList)
                val tvTabCountChip = activity.findViewById<TextView>(R.id.tvTabCountChip)

                // Add short tab 2: both pills fit, counter chip visible
                activity.tabManager.createNewTab("notes.txt")
                activity.updateTabsUI()
                assertEquals(View.VISIBLE, pillActive.visibility)
                assertEquals(View.VISIBLE, pillSecond.visibility)
                assertEquals(View.VISIBLE, chipTabList.visibility)
                assertEquals("2", tvTabCountChip.text.toString())

                // A long title leaves a swipe cue.
                val active = activity.tabManager.activeTab
                assertNotNull(active)
                active!!.title = "super_extra_long_document_name_exceeding_tab_limit.txt"
                activity.updateHeaderUI()

                assertEquals(View.VISIBLE, pillActive.visibility)
                val strip = activity.findViewById<View>(R.id.headerTabArea)
                val density = activity.resources.displayMetrics.density
                strip.measure(View.MeasureSpec.makeMeasureSpec((220 * density).toInt(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec((48 * density).toInt(), View.MeasureSpec.EXACTLY))
                assertEquals(View.VISIBLE, pillSecond.visibility)
                assertTrue(pillSecond.measuredWidth in 1 until (48 * density).toInt())
                assertFalse(pillSecond.isClickable)
                assertEquals("Counter chip must remain visible", View.VISIBLE, chipTabList.visibility)
                assertEquals("2", tvTabCountChip.text.toString())
            }
        }
    }
}
