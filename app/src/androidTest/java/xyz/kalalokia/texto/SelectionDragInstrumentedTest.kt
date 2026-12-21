package xyz.kalalokia.texto

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.ui.MainActivity

@RunWith(AndroidJUnit4::class)
class SelectionDragInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Before fun clearDrafts() = DraftStore(context).clearAllDrafts()

    private fun EditorView.send(action: Int, point: Pair<Float, Float>) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, point.first, point.second, 0)
        try {
            dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    private fun editor(text: String, test: EditorView.(DocumentWrapper) -> Unit) {
        instrumentation.runOnMainSync {
            DocumentWrapper.fromText(text).use { doc ->
                val view = EditorView(context)
                view.layout(0, 0, 900, 900)
                view.document = doc
                try {
                    view.test(doc)
                } finally {
                    view.document = null
                }
            }
        }
    }

    @Test fun nearestHandleKeepsGrabAndOppositeAnchorAcrossReversal() {
        editor("abcdefghijklmno") { doc ->
            selectionManager.setSelection(6, 5, doc.getUtf16Length())
            val (x, y) = selectionDrag.center(6)
            send(MotionEvent.ACTION_DOWN, x to y + 10f)
            send(MotionEvent.ACTION_MOVE, x + 3 * charWidth to y + 10f)
            assertEquals(5, selectionManager.start)
            assertEquals(9, selectionManager.end)
            assertTrue(selectionDrag.magnifying)
            draw(Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)))
            send(MotionEvent.ACTION_MOVE, x - 4 * charWidth to y + 10f)
            assertEquals(5, selectionManager.start)
            assertEquals(2, selectionManager.end)
            send(MotionEvent.ACTION_UP, x - 4 * charWidth to y + 10f)
            assertFalse(selectionDrag.magnifying)
        }
    }

    @Test fun wrappedHandleSnapsPastEmojiAndCancelsOnRebind() {
        editor("x".repeat(120)) { doc ->
            wordWrap = true
            val row = wrapLayout!!.maxCols
            doc.insert(row + 3, "😀")
            onTextOrSelectionChanged()
            selectionManager.setSelection(2, 6, doc.getUtf16Length())
            send(MotionEvent.ACTION_DOWN, selectionDrag.center(6))
            send(MotionEvent.ACTION_MOVE, selectionDrag.center(row + 4))
            assertEquals(row + 5, selectionManager.end)
            assertEquals(0f, scrollXOffset, 0f)
            assertTrue(selectionDrag.magnifying)
            DocumentWrapper.fromText("other").use { other ->
                document = other
                assertFalse(selectionDrag.magnifying)
                selectionDrag.run()
                assertEquals(0, selectionManager.end)
                document = null
            }
        }
    }

    @Test fun stationaryDragScrollsBothAxesAndStopsOnCancel() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var end = 0
            var scroll = 0f
            scenario.onActivity { activity ->
                val view = activity.findViewById<EditorView>(R.id.editorView)
                with(view) {
                    wordWrap = false
                    insertTextAtCursor(("a".repeat(150) + "\n").repeat(300))
                    scrollYOffset = 0f
                    scrollXOffset = 0f
                    selectionManager.setSelection(2, 7, document!!.getUtf16Length())
                }
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                with(activity.findViewById<EditorView>(R.id.editorView)) {
                    draw(Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)))
                    send(MotionEvent.ACTION_DOWN, selectionDrag.center(7))
                    send(MotionEvent.ACTION_MOVE, width.toFloat() to height + lineHeight)
                    end = selectionManager.end
                }
            }
            SystemClock.sleep(350)
            scenario.onActivity { activity ->
                with(activity.findViewById<EditorView>(R.id.editorView)) {
                    assertTrue(scrollYOffset > 0)
                    assertTrue(scrollXOffset > 0)
                    assertEquals(2, selectionManager.start)
                    assertTrue(selectionManager.end > end)
                    send(MotionEvent.ACTION_CANCEL, 0f to 0f)
                    assertFalse(selectionDrag.magnifying)
                    scroll = scrollYOffset
                }
            }
            SystemClock.sleep(100)
            scenario.onActivity { activity ->
                assertEquals(scroll, activity.findViewById<EditorView>(R.id.editorView).scrollYOffset, 0f)
            }
        }
    }

    @Test fun hiddenKeyboardStaysHiddenDuringPhysicalModifierSequence() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val view = activity.findViewById<EditorView>(R.id.editorView)
                view.insertTextAtCursor("one two")
                view.requestFocus()
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val view = activity.findViewById<EditorView>(R.id.editorView)
                ViewCompat.getWindowInsetsController(view)!!.hide(WindowInsetsCompat.Type.ime())
            }
            SystemClock.sleep(500)
            fun assertHidden() = scenario.onActivity { activity ->
                val view = activity.findViewById<EditorView>(R.id.editorView)
                assertFalse(ViewCompat.getRootWindowInsets(view)!!.isVisible(WindowInsetsCompat.Type.ime()))
            }
            assertHidden()
            val keys = listOf(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_DPAD_LEFT)
            val now = SystemClock.uptimeMillis()
            val events = keys.mapIndexed { i, code ->
                val meta = KeyEvent.META_CTRL_ON or (if (i > 0) KeyEvent.META_SHIFT_ON else 0)
                KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta)
            }
            events.forEach { instrumentation.sendKeySync(it) }
            events.reversed().forEach { instrumentation.sendKeySync(KeyEvent.changeAction(it, KeyEvent.ACTION_UP)) }
            SystemClock.sleep(500)
            assertHidden()
            scenario.onActivity { activity ->
                val sel = activity.findViewById<EditorView>(R.id.editorView).selectionManager
                assertEquals(7, sel.start)
                assertEquals(4, sel.end)
            }
            val all = KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A,
                0, KeyEvent.META_CTRL_ON)
            instrumentation.sendKeySync(all)
            instrumentation.sendKeySync(KeyEvent.changeAction(all, KeyEvent.ACTION_UP))
            SystemClock.sleep(400)
            assertHidden()
            scenario.onActivity { activity ->
                assertEquals(7, activity.findViewById<EditorView>(R.id.editorView).selectionManager.length)
            }
        }
    }

    @Test fun doubleTapSelectsWithoutShowingKeyboardAndSingleTapStillOpensIt() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            // Hardware-keyboard configurations may suppress the software keyboard.
            var initiallyShown = false
            SystemClock.sleep(500)
            scenario.onActivity { activity ->
                val view = activity.findViewById<EditorView>(R.id.editorView)
                initiallyShown = ViewCompat.getRootWindowInsets(view)!!.isVisible(WindowInsetsCompat.Type.ime())
                view.insertTextAtCursor("one two three four")
                ViewCompat.getWindowInsetsController(view)!!.hide(WindowInsetsCompat.Type.ime())
            }
            SystemClock.sleep(500)
            fun tap(offset: Int) {
                scenario.onActivity { activity ->
                    with(activity.findViewById<EditorView>(R.id.editorView)) {
                        val (x, _) = selectionDrag.center(offset)
                        val point = x to lineHeight / 2
                        send(MotionEvent.ACTION_DOWN, point)
                        send(MotionEvent.ACTION_UP, point)
                    }
                }
            }
            tap(1)
            SystemClock.sleep(70)
            tap(1)
            SystemClock.sleep(500)
            scenario.onActivity { activity ->
                val view = activity.findViewById<EditorView>(R.id.editorView)
                assertEquals(3, view.selectionManager.length)
                assertFalse(ViewCompat.getRootWindowInsets(view)!!.isVisible(WindowInsetsCompat.Type.ime()))
            }
            tap(14)
            SystemClock.sleep(900)
            scenario.onActivity { activity ->
                val view = activity.findViewById<EditorView>(R.id.editorView)
                assertFalse(view.selectionManager.hasSelection)
                if (initiallyShown) assertTrue(ViewCompat.getRootWindowInsets(view)!!.isVisible(WindowInsetsCompat.Type.ime()))
            }
        }
    }

    @Test fun nativePasteSelectAllAndViewModeRestrictions() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val clipboard = activity.getSystemService(ClipboardManager::class.java)
                clipboard.setPrimaryClip(ClipData.newPlainText("sample", "one two"))
                with(activity.findViewById<EditorView>(R.id.editorView)) {
                    assertEquals(0, document!!.getUtf16Length())
                    showCursorActionMode()
                    assertTrue(actionMode!!.menu.performIdentifierAction(EditorView.ID_PASTE, 0))
                    assertEquals("one two", document!!.getTextSlice(0, 7))
                    selectWordAt(1)
                    assertEquals(3, selectionManager.length)
                    assertTrue(actionMode!!.menu.performIdentifierAction(EditorView.ID_SELECT_ALL, 0))
                    assertEquals(7, selectionManager.length)
                    isEditable = false
                    assertFalse(cutSelection())
                    assertFalse(pasteFromClipboard())
                    assertEquals("one two", document!!.getTextSlice(0, 7))
                }
            }
        }
    }
}
