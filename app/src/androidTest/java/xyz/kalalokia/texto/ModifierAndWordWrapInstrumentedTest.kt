package xyz.kalalokia.texto

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.ImageView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.editor.ExtraKeyRow
import xyz.kalalokia.texto.editor.ModifierState
import xyz.kalalokia.texto.ui.MainActivity
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ModifierAndWordWrapInstrumentedTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        DraftStore(context).clearAllDrafts()
    }

    private fun down(code: Int, modifiers: Int = 0) =
        KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, code, 0, modifiers)

    @Test fun hardwareAndImeKeepAnchorAcrossWordLineAndDocumentMoves() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            DocumentWrapper.fromText("one two\r\nthree").use { doc ->
                val view = EditorView(context)
                view.layout(0, 0, 720, 900)
                view.document = doc
                val sel = view.selectionManager
                sel.setCursor(4, 14)
                val shift = KeyEvent.META_SHIFT_ON
                val ctrlShift = KeyEvent.META_CTRL_ON or shift
                fun press(code: Int, modifiers: Int, end: Int) {
                    assertTrue(view.onKeyDown(code, down(code, modifiers)))
                    assertEquals(4, sel.start)
                    assertEquals(end, sel.end)
                }
                press(KeyEvent.KEYCODE_DPAD_LEFT, ctrlShift, 3)
                press(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.META_ALT_ON or shift, 0)
                press(KeyEvent.KEYCODE_MOVE_END, shift, 7)
                press(KeyEvent.KEYCODE_DPAD_RIGHT, ctrlShift, 9)
                press(KeyEvent.KEYCODE_MOVE_END, ctrlShift, 14)
                val ime = xyz.kalalokia.texto.editor.InputConnectionImpl(view, sel)
                assertTrue(ime.sendKeyEvent(down(KeyEvent.KEYCODE_DPAD_LEFT, ctrlShift)))
                assertEquals(4, sel.start)
                assertEquals(9, sel.end)
                press(KeyEvent.KEYCODE_MOVE_HOME, ctrlShift, 0)
                assertTrue(view.onKeyDown(KeyEvent.KEYCODE_ESCAPE, down(KeyEvent.KEYCODE_ESCAPE)))
                assertEquals(0, sel.start)
                assertEquals(0, sel.end)
            }
        }
    }

    @Test fun characterStepsKeepEmojiCombiningMarksAndCrLfTogether() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            DocumentWrapper.fromText("😀e\u0301\r\nx").use { doc ->
                val view = EditorView(context)
                view.document = doc
                view.moveCursorWordRight()
                assertEquals(2, view.selectionManager.end)
                view.moveCursorWordRight()
                assertEquals(4, view.selectionManager.end)
                view.moveCursorWordLeft()
                assertEquals(2, view.selectionManager.end)
                view.moveCursorWordLeft()
                assertEquals(0, view.selectionManager.end)
                for (offset in listOf(2, 4, 6, 7)) {
                    view.moveCursorRight(true)
                    assertEquals(offset, view.selectionManager.end)
                }
                for (offset in listOf(6, 4, 2, 0)) {
                    view.moveCursorLeft(true)
                    assertEquals(offset, view.selectionManager.end)
                }
            }
        }
    }

    @Test fun verticalMovesRetainColumnAcrossShortLinesAndUseVisiblePage() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            DocumentWrapper.fromText("abcdef\nx\n" + "abcdef\n".repeat(100)).use { doc ->
                val view = EditorView(context)
                view.layout(0, 0, 720, 900)
                view.document = doc
                view.wordWrap = false
                val sel = view.selectionManager
                sel.setCursor(5, doc.getUtf16Length())
                view.moveCursorDown(true)
                assertEquals(8, sel.end)
                view.moveCursorDown(true)
                assertEquals(14, sel.end)
                val page = KeyEvent.KEYCODE_PAGE_DOWN
                view.onKeyDown(page, down(page, KeyEvent.META_SHIFT_ON))
                assertEquals(5, sel.start)
                assertEquals(2 + (view.height / view.lineHeight).toInt() to 5, doc.offsetToLineCol(sel.end))
            }
        }
    }

    @Test fun ctrlAInFindLeavesDocumentSelectionAlone() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val view = activity.findViewById<EditorView>(R.id.editorView)
                view.document!!.insert(0, "document")
                view.onTextOrSelectionChanged()
                activity.showFindBar()
                val query = activity.findViewById<android.widget.EditText>(R.id.etFindQuery)
                query.setText("needle")
                query.requestFocus()
                query.setSelection(2)
                assertTrue(query.hasFocus())
            }
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.waitForIdleSync()
            val event = down(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
            instrumentation.sendKeySync(event)
            instrumentation.sendKeySync(KeyEvent.changeAction(event, KeyEvent.ACTION_UP))
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val query = activity.findViewById<android.widget.EditText>(R.id.etFindQuery)
                val view = activity.findViewById<EditorView>(R.id.editorView)
                assertEquals(0, query.selectionStart)
                assertEquals(6, query.selectionEnd)
                assertFalse(view.selectionManager.hasSelection)
            }
        }
    }

    @Test fun horizontalDragNearScrubberPansWithoutJumping() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            DocumentWrapper.fromText(("x".repeat(200) + "\n").repeat(80)).use { doc ->
                val view = EditorView(context)
                view.layout(0, 0, 720, 900)
                view.document = doc
                view.draw(android.graphics.Canvas(android.graphics.Bitmap.createBitmap(720, 900,
                    android.graphics.Bitmap.Config.ARGB_8888)))
                val now = android.os.SystemClock.uptimeMillis()
                fun send(action: Int, x: Float, time: Long) {
                    val e = android.view.MotionEvent.obtain(now, time, action, x, 40f, 0)
                    view.dispatchTouchEvent(e)
                    e.recycle()
                }
                send(android.view.MotionEvent.ACTION_DOWN, 704f, now)
                send(android.view.MotionEvent.ACTION_MOVE, 370f, now + 40)
                send(android.view.MotionEvent.ACTION_UP, 370f, now + 80)
                assertTrue(view.scrollXOffset > 0)
                assertEquals(0f, view.scrollYOffset, 0f)
                assertEquals(-1, view.navigation.targetLine)
            }
        }
    }

    @Test
    fun unwrappedColumnsKeepFullLengthsAndAbsoluteUtf16Origins() {
        val text = "x".repeat(999999) + "😀end\r\nshort\n"
        DocumentWrapper.fromText(text).use { doc ->
            val page = doc.lineWindows(0, 3, 1000000, 3)
            assertArrayEquals(arrayOf("😀en", "", ""), page.text)
            assertEquals(999999, page.origin(0))
            assertEquals(1000004, page.length(0))
            assertEquals(5, page.length(1))
            assertEquals(0, page.length(2))
            assertEquals(60, doc.lineWindows(0, 1, 500000, 60).text.single().length)
        }
    }

    @Test
    fun narrowGlyphsStillFillTheRightEdgeAfterHorizontalScroll() {
        DocumentWrapper.fromText("i".repeat(10000)).use { doc ->
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val view = EditorView(context)
                view.layout(0, 0, 720, 900)
                view.document = doc
                view.fontFamily = "Sans-Serif"
                view.highlightCurrentLine = false
                val bitmap = android.graphics.Bitmap.createBitmap(720, 900, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bitmap)
                view.draw(canvas)
                view.setScrollOffsets(view.charWidth * 5000, 0f)
                view.draw(canvas)
                val background = bitmap.getPixel(600, 800)
                assertTrue((600..700).any { x -> (0..120).any { y -> bitmap.getPixel(x, y) != background } })
                bitmap.recycle()
            }
        }
    }

    @Test
    fun horizontalDrawKeepsScrollExtentAndSelectionAcrossWindows() {
        val text = " ".repeat(5000) + "a".repeat(3000) + " end\nlast"
        DocumentWrapper.fromText(text).use { doc ->
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val view = EditorView(context)
                view.layout(0, 0, 720, 900)
                view.document = doc
                val bitmap = android.graphics.Bitmap.createBitmap(720, 900, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bitmap)
                view.draw(canvas)
                view.setScrollOffsets(view.charWidth * 6500, 0f)
                view.selectWordAt(6500)
                assertEquals(5000, view.selectionManager.minOffset)
                assertEquals(8000, view.selectionManager.maxOffset)
                view.selectionManager.setSelection(text.length, 0, text.length)
                view.draw(canvas)
                assertEquals(6500f, view.scrollXOffset / view.charWidth, 0.1f)
                assertEquals(text.length, view.selectionManager.start)
                bitmap.recycle()
            }
        }
    }

    @Test
    fun resizeDuringEditUsesLatestWidthAndRevision() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        DocumentWrapper.fromText(("a".repeat(99) + "\n").repeat(11000)).use { doc ->
            lateinit var view: EditorView
            var old = 0
            instrumentation.runOnMainSync {
                view = EditorView(context)
                view.layout(0, 0, 1080, 1920)
                view.document = doc
                view.wordWrap = true
                old = view.wrapLayout!!.maxCols
                view.layout(0, 0, 1920, 1080)
                doc.insert(0, "new\n" + "b".repeat(500))
                view.onTextOrSelectionChanged()
                view.layout(0, 0, 720, 1080)
                assertEquals(old, view.wrapLayout!!.maxCols)
                assertEquals(doc.getLineCount(), view.wrapLayout!!.lineRowCounts.size)
                view.restoreViewport(xyz.kalalokia.texto.data.ViewportAnchor(1234, 0f, 0.5f))
            }
            val deadline = android.os.SystemClock.elapsedRealtime() + 5000
            var ready = false
            while (!ready && android.os.SystemClock.elapsedRealtime() < deadline) {
                instrumentation.runOnMainSync { ready = view.wrapLayout!!.maxCols < old }
                if (!ready) Thread.sleep(5)
            }
            assertTrue(ready)
            instrumentation.runOnMainSync {
                val layout = view.wrapLayout!!
                assertArrayEquals(doc.getWrappedLineCounts(layout.maxCols), layout.lineRowCounts)
                assertEquals(1234, view.viewportAnchor()!!.line)
                assertEquals(0, view.selectionManager.cursorOffset)
            }
        }
    }

    @Test
    fun profileFullWrapOnResize() {
        val large = InstrumentationRegistry.getArguments().getString("largeFiles") == "true"
        val block = ("x".repeat(199) + "\n").repeat(1000)
        val file = File.createTempFile("resize", ".txt", context.cacheDir)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        try {
            file.bufferedWriter().use { out -> repeat(if (large) 500 else 5) { out.write(block) } }
            DocumentWrapper.openFile(file.path).use { doc ->
                lateinit var view: EditorView
                instrumentation.runOnMainSync {
                    view = EditorView(context)
                    view.layout(0, 0, 1080, 1920)
                    view.document = doc
                    view.wordWrap = true
                    view.restoreViewport(xyz.kalalokia.texto.data.ViewportAnchor(2000, 0f, 0f))
                }
                repeat(6) { run ->
                    val width = if (run % 2 == 0) 1920 else 1080
                    var previous = 0
                    var start = 0L
                    var call = 0L
                    instrumentation.runOnMainSync {
                        previous = view.wrapLayout!!.maxCols
                        start = System.nanoTime()
                        view.layout(0, 0, width, 1080)
                        call = System.nanoTime() - start
                    }
                    var done = false
                    while (!done && System.nanoTime() - start < 10000000000L) {
                        instrumentation.runOnMainSync { done = view.wrapLayout!!.maxCols != previous }
                        if (!done) Thread.sleep(1)
                    }
                    val elapsed = System.nanoTime() - start
                    assertTrue(done)
                    android.util.Log.i("TextoBench", "resize run=$run width=$width callUs=${call/1000} readyUs=${elapsed/1000}")
                    instrumentation.runOnMainSync {
                        assertEquals(2000, view.viewportAnchor()!!.line)
                        val layout = view.wrapLayout!!
                        assertArrayEquals(doc.getWrappedLineCounts(layout.maxCols), layout.lineRowCounts)
                    }
                }
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun wrappedGiantLineReadsOnlyVisibleColumnsAndKeepsEmoji() {
        val text = "a".repeat(999999) + "😀end"
        DocumentWrapper.fromText(text + "\r\nnext").use { doc ->
            val layout = EditorView.WrapLayout(10, intArrayOf(100001, 1), intArrayOf(0, 100001), 100002)
            assertEquals(500000 to "a".repeat(30), layout.visibleText(doc, 0, 50000, 3))
            assertEquals(999990 to "a".repeat(9), layout.visibleText(doc, 0, 99999, 1))
            assertEquals(999999 to "😀end", layout.visibleText(doc, 0, 100000, 2))
            assertEquals(0 to "next", layout.visibleText(doc, 1, 0, 1))
        }
    }

    @Test
    fun testModifierToggleClickActiveInactive() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val extraKeyRow = ExtraKeyRow(context)
            assertFalse(extraKeyRow.isCtrlActive())
            assertFalse(extraKeyRow.isAltActive())
            assertEquals(ModifierState.OFF, extraKeyRow.ctrlState)
            assertEquals(ModifierState.OFF, extraKeyRow.altState)

            // Find Ctrl and Alt buttons
            var btnCtrl: Button? = null
            var btnAlt: Button? = null
            val container = extraKeyRow.getChildAt(0) as android.view.ViewGroup
            for (i in 0 until container.childCount) {
                val child = container.getChildAt(i)
                if (child is Button) {
                    if (child.text == "Ctrl") btnCtrl = child
                    if (child.text == "Alt") btnAlt = child
                }
            }
            assertNotNull(btnCtrl)
            assertNotNull(btnAlt)

            // 1. Click Ctrl once -> ONCE (Active)
            btnCtrl!!.performClick()
            assertTrue(extraKeyRow.isCtrlActive())
            assertEquals(ModifierState.ONCE, extraKeyRow.ctrlState)

            // 2. Double-tap Ctrl (click again within timeout) -> LOCKED (Active)
            btnCtrl.performClick()
            assertTrue(extraKeyRow.isCtrlActive())
            assertEquals(ModifierState.LOCKED, extraKeyRow.ctrlState)

            // 3. Click Ctrl third time -> OFF (Inactive)
            btnCtrl.performClick()
            assertFalse(extraKeyRow.isCtrlActive())
            assertEquals(ModifierState.OFF, extraKeyRow.ctrlState)

            // 4. Click Alt once -> ONCE (Active)
            btnAlt!!.performClick()
            assertTrue(extraKeyRow.isAltActive())
            assertEquals(ModifierState.ONCE, extraKeyRow.altState)

            // 5. Double-tap Alt (click again within timeout) -> LOCKED (Active)
            btnAlt.performClick()
            assertTrue(extraKeyRow.isAltActive())
            assertEquals(ModifierState.LOCKED, extraKeyRow.altState)

            // 6. Click Alt third time -> OFF (Inactive)
            btnAlt.performClick()
            assertFalse(extraKeyRow.isAltActive())
            assertEquals(ModifierState.OFF, extraKeyRow.altState)
        }
    }

    @Test
    fun testModifierShortcutConsumptionAndTip() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val editorView = activity.findViewById<EditorView>(R.id.editorView)
                val extraKeyRow = activity.findViewById<ExtraKeyRow>(R.id.extraKeyRow)

                val doc = activity.tabManager.createNewTab(initialText = "Hello world testing modifiers").document
                assertSame(doc, editorView.document)

                var lastTip: String? = null
                editorView.onShowTipListener = { msg -> lastTip = msg }

                // Select "world" (offsets 6 to 11)
                editorView.selectionManager.setSelection(6, 11, doc.getUtf16Length())
                assertTrue(editorView.selectionManager.hasSelection)

                // Activate Ctrl
                extraKeyRow.setCtrlState(ModifierState.ONCE)
                assertTrue(editorView.isCtrlModifierActive())

                // InputConnection commits "c" with Ctrl active
                val ic = editorView.onCreateInputConnection(android.view.inputmethod.EditorInfo())
                assertNotNull(ic)

                val handled = ic!!.commitText("c", 1)
                assertTrue(handled)

                // Verify shortcut executed: Copied tip shown
                assertEquals("Copied", lastTip)

                // Verify Ctrl modifier automatically deactivated back to OFF!
                assertFalse(extraKeyRow.isCtrlActive())
                assertEquals(ModifierState.OFF, extraKeyRow.ctrlState)

                // Test Paste: activate Ctrl again
                extraKeyRow.setCtrlState(ModifierState.ONCE)
                assertTrue(extraKeyRow.isCtrlActive())

                // Place cursor at end and commit "v"
                editorView.selectionManager.setCursor(doc.getUtf16Length(), doc.getUtf16Length())
                val pasteHandled = ic.commitText("v", 1)
                assertTrue(pasteHandled)

                assertEquals("Pasted", lastTip)
                val fullText = doc.getTextSlice(0, doc.getUtf16Length())
                assertTrue(fullText.endsWith("world"))
                assertFalse(extraKeyRow.isCtrlActive())
                assertEquals(ModifierState.OFF, extraKeyRow.ctrlState)
            }
        }
    }

    @Test
    fun testWordWrapCalculationAndScrollClamping() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            // Create a long single line of 200 characters
            val longLine = "A".repeat(200)
            val doc = DocumentWrapper.fromText(longLine)
            val editorView = EditorView(context)
            editorView.document = doc

            // Measure & layout with fixed width 400px
            editorView.measure(
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
            )
            editorView.layout(0, 0, 400, 800)

            // Without word wrap: exactly 1 visual row
            editorView.wordWrap = false
            assertEquals(1, editorView.totalVisualRows)

            // Enable word wrap
            editorView.wordWrap = true
            assertTrue(editorView.wordWrap)
            assertNotNull(editorView.wrapLayout)

            // With word wrap: 200 chars in ~300px available width wraps into multiple visual rows (> 1)
            val wrapRows = editorView.totalVisualRows
            assertTrue("Expected totalVisualRows > 1, got $wrapRows", wrapRows > 1)

            // Horizontal scroll must be clamped to 0 in word wrap mode
            editorView.setScrollOffsets(150f, 0f)
            assertEquals(0f, editorView.scrollXOffset, 0.001f)

            // Test visual cursor navigation up/down
            editorView.selectionManager.setCursor(0, doc.getUtf16Length())
            val initialRow = (editorView.selectionManager.cursorOffset / (editorView.wrapLayout?.maxCols ?: 1))
            assertEquals(0, initialRow)

            editorView.moveCursorDown()
            val afterDownOffset = editorView.selectionManager.cursorOffset
            assertTrue("Cursor should move to next visual sub-row", afterDownOffset > 0)

            editorView.moveCursorUp()
            assertEquals(0, editorView.selectionManager.cursorOffset)

            doc.close()
        }
    }

    @Test
    fun displaySwitchPersistsAcrossNewDraft() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { activity ->
                val settings = activity.settingsStore
                val original = settings.wordWrap
                val count = activity.tabManager.tabs.size
                try {
                    val more = activity.findViewById<View>(R.id.btnMore)
                    more.performClick()
                    val menu = checkNotNull(activity.lastOverflowPopupView)
                    menu.findViewById<View>(R.id.menuWordWrap).performClick()
                    menu.findViewById<View>(R.id.menuNewTab).performClick()
                    assertEquals(count + 1, activity.tabManager.tabs.size)
                    assertEquals(!original, activity.editorView.wordWrap)
                    assertEquals("Start typing…", activity.editorView.emptyHint)
                    assertTrue(activity.editorView.isFocused)
                    more.performClick()
                    val reopened = checkNotNull(activity.lastOverflowPopupView)
                    assertEquals(!original, reopened.findViewById<android.widget.CompoundButton>(R.id.menuWordWrap).isChecked)
                } finally {
                    settings.wordWrap = original
                }
            }
        }
    }

    @Test
    fun testReopenWithEncodingNativeLib() {
        val testFile = File(context.cacheDir, "test_encoding_reopen.txt")
        testFile.writeText("Texto encoding roundtrip test", Charsets.UTF_8)

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val doc = DocumentWrapper.openFile(testFile.absolutePath, "UTF-8")
            assertEquals("UTF-8", doc.getEncoding())
            assertEquals("Texto encoding roundtrip test", doc.getTextSlice(0, doc.getUtf16Length()))

            // Reopen with explicit encoding parameter
            val reopenedDoc = DocumentWrapper.openFile(testFile.absolutePath, "Windows-1252")
            assertEquals("Windows-1252", reopenedDoc.getEncoding())
            assertEquals("Texto encoding roundtrip test", reopenedDoc.getTextSlice(0, reopenedDoc.getUtf16Length()))

            doc.close()
            reopenedDoc.close()
            testFile.delete()
        }
    }
}
