package xyz.kalalokia.texto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.data.WrappedLines
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.ui.MainActivity
import xyz.kalalokia.texto.ui.SettingsActivity

class CanvasCuesTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun EditorView.snapshot(): Bitmap {
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(image))
        return image
    }

    @Test fun automaticBandsFollowPhysicalLinesAndArrowsPreserveWidth() {
        instrumentation.runOnMainSync {
            val view = EditorView(context)
            view.layout(0, 0, 720, 1600)
            // At least four middle rows reach Automatic's 2:1 threshold at any density.
            val columns = kotlin.math.ceil(view.width / view.charWidth).toInt()
            val text = "header\n\"" + "x,".repeat(columns * 2) + "\nnext\""
            DocumentWrapper.fromText(text).use { doc ->
                view.document = doc
                view.highlightCurrentLine = false
                view.wordWrap = true
                val layout = view.wrapLayout!!
                assertTrue(layout.lineRowCounts[1] >= 4)
                val plain = view.snapshot()
                view.csvFile = true
                val bands = view.snapshot()
                fun pixel(image: Bitmap, row: Int) =
                    image.getPixel(716, ((row + 0.5f) * view.lineHeight).toInt())
                assertEquals(pixel(plain, 0), pixel(bands, 0))
                for (row in 1 until layout.lineStartRows[2]) {
                    assertNotEquals(pixel(plain, row), pixel(bands, row))
                }
                assertEquals(pixel(plain, 0), pixel(bands, layout.lineStartRows[2]))
                view.wrappedLines = WrappedLines.PLAIN
                assertTrue(plain.sameAs(view.snapshot()))
                view.wrappedLines = WrappedLines.ARROWS
                val arrows = view.snapshot()
                assertFalse(plain.sameAs(arrows))
                assertEquals(pixel(plain, 1), pixel(arrows, 1))
                view.csvFile = false
                view.wrappedLines = WrappedLines.BANDS
                assertTrue(bands.sameAs(view.snapshot()))
                assertSame(layout, view.wrapLayout)
                assertEquals(0, view.selectionManager.cursorOffset)
                assertFalse(doc.isModified())
            }
        }
    }

    @Test fun whitespaceGuidesAndTrailingSpacesAreIndependentInBothModes() {
        DocumentWrapper.fromText("    abc   \r\n\txyz\t").use { doc ->
            instrumentation.runOnMainSync {
                val view = EditorView(context)
                view.layout(0, 0, 720, 600)
                view.document = doc
                view.tabWidth = 4
                for (wrap in listOf(false, true)) {
                    view.wordWrap = wrap
                    val plain = view.snapshot()
                    view.highlightTrailingSpaces = true
                    val tails = view.snapshot()
                    view.highlightTrailingSpaces = false
                    view.indentGuides = true
                    val guides = view.snapshot()
                    view.indentGuides = false
                    view.showWhitespace = true
                    val marks = view.snapshot()
                    view.showWhitespace = false
                    assertFalse(plain.sameAs(tails))
                    assertFalse(plain.sameAs(guides))
                    assertFalse(plain.sameAs(marks))
                    assertFalse(guides.sameAs(tails))
                    assertTrue(plain.sameAs(view.snapshot()))
                }
                assertFalse(doc.isModified())
            }
        }
    }

    @Test fun cuesFollowCaretAndEdits() {
        DocumentWrapper.fromText("😀(abc\n[def])").use { doc ->
            assertArrayEquals(intArrayOf(2, 12), doc.bracketPair(2))
            assertTrue(doc.bracketPair(4).isEmpty())
            doc.delete(12, 1)
            assertTrue(doc.bracketPair(2).isEmpty())
            doc.undo()
            assertArrayEquals(intArrayOf(2, 12), doc.bracketPair(13))
        }
    }

    @Test fun settingsControlsApplyWithoutEnablingWhitespace() {
        val store = SettingsStore(context)
        val previous = store.wrappedLines
        val guides = store.indentGuides
        val trailing = store.highlightTrailingSpaces
        val whitespace = store.showWhitespace
        try {
            store.wrappedLines = WrappedLines.ARROWS
            store.indentGuides = false
            store.highlightTrailingSpaces = false
            store.showWhitespace = false
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    a.findViewById<View>(R.id.categoryEditor).performClick()
                    a.findViewById<View>(R.id.switchIndentGuides).performClick()
                    a.findViewById<View>(R.id.switchTrailingSpaces).performClick()
                    a.onBackPressedDispatcher.onBackPressed()
                    a.findViewById<View>(R.id.categoryTabs).performClick()
                    assertEquals("Continuation arrows", a.findViewById<TextView>(R.id.wrappedLinesValue).text)
                }
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    assertTrue(a.editorView.indentGuides)
                    assertTrue(a.editorView.highlightTrailingSpaces)
                    assertFalse(a.editorView.showWhitespace)
                    assertEquals(WrappedLines.ARROWS, a.editorView.wrappedLines)
                }
            }
        } finally {
            store.wrappedLines = previous
            store.indentGuides = guides
            store.highlightTrailingSpaces = trailing
            store.showWhitespace = whitespace
        }
    }

    @Test fun pinchAndResetPreserveCaretAndAppearanceSize() {
        DraftStore(context).clearAllDrafts()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.createNewTab("table.CSV", "one two three")
                val view = a.editorView
                assertTrue(view.csvFile)
                val base = a.settingsStore.fontSizeSp
                view.selectionManager.setCursor(4, 13)
                val time = SystemClock.uptimeMillis()
                var tick = time
                fun send(action: Int, distance: Float, count: Int = 2) {
                    val props = Array(count) { i -> MotionEvent.PointerProperties().apply {
                        id = i
                        toolType = MotionEvent.TOOL_TYPE_FINGER
                    } }
                    val coords = Array(count) { i -> MotionEvent.PointerCoords().apply {
                        x = view.width / 2f + if (i == 0) -distance else distance
                        y = 240f
                        pressure = 1f
                        size = 1f
                    } }
                    val event = MotionEvent.obtain(time, tick, action, count, props, coords, 0, 0,
                        1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
                    view.dispatchTouchEvent(event)
                    event.recycle()
                    tick += 16
                }
                send(MotionEvent.ACTION_DOWN, 100f, 1)
                send(MotionEvent.ACTION_POINTER_DOWN or (1 shl 8), 100f)
                send(MotionEvent.ACTION_MOVE, 170f)
                send(MotionEvent.ACTION_MOVE, 230f)
                send(MotionEvent.ACTION_MOVE, 310f)
                send(MotionEvent.ACTION_MOVE, 410f)
                send(MotionEvent.ACTION_POINTER_UP or (1 shl 8), 410f)
                send(MotionEvent.ACTION_UP, 410f, 1)
                val reset = a.findViewById<TextView>(R.id.editorZoomReset)
                assertTrue("base=$base actual=${view.fontSizeSp}", view.fontSizeSp > base)
                assertEquals(View.VISIBLE, reset.visibility)
                assertEquals(a.getString(R.string.editor_zoom_reset, view.fontSizeSp), reset.text.toString())
                reset.performClick()
                assertEquals(View.GONE, reset.visibility)
                assertEquals(base, view.fontSizeSp, 0f)
                assertEquals(base, a.settingsStore.fontSizeSp, 0f)
                assertEquals(4, view.selectionManager.cursorOffset)
                a.tabManager.createNewTab("plain.txt")
                assertFalse(view.csvFile)
            }
        }
    }
}
