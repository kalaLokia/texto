package xyz.kalalokia.texto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.ListView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.ui.MainActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// A pending keyboard resize cancels a scrub by design. An idle main queue or
// a single pre-draw can precede the final IME insets from the system process.
internal fun ActivityScenario<MainActivity>.awaitScrubViewport() {
    val deadline = SystemClock.uptimeMillis() + 5000
    var height = 0
    var since = 0L
    while (SystemClock.uptimeMillis() < deadline) {
        var current = 0
        onActivity { a ->
            val view = a.editorView
            if (view.hasWindowFocus() && !view.isLayoutRequested) current = view.height
        }
        if (current != height) {
            height = current
            since = SystemClock.uptimeMillis()
        }
        if (height > 0 && SystemClock.uptimeMillis() - since >= 350) return
        SystemClock.sleep(20)
    }
    fail("Editor viewport did not settle before scrub")
}

class EdgeNavigationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Before fun setup() = DraftStore(instrumentation.targetContext).clearAllDrafts()

    private fun withEditor(text: String, wrapped: Boolean = false, block: (ActivityScenario<MainActivity>) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.createNewTab(if (wrapped) "rows.csv" else "test.log", text)
                val view = a.editorView
                view.wordWrap = wrapped
                view.showLineNumbers = true
                view.navigation.configure(true, wrapped)
                view.setScrollOffsets(0f, 0f)
                view.selectionManager.setSelection(5010, 5000, text.length)
            }
            scenario.awaitScrubViewport()
            block(scenario)
        }
    }

    private var down = 0L
    private fun EditorView.touch(action: Int, fraction: Float, overrideX: Float? = null) {
        val density = resources.displayMetrics.density
        val edges = ViewCompat.getRootWindowInsets(this)!!.getInsets(WindowInsetsCompat.Type.systemGestures())
        val x = overrideX ?: if (navigation.left) maxOf(edges.left.toFloat(), gutterRenderer.gutterWidth) + 12 * density
            else width - edges.right - 12 * density
        val y = 24 * density + (height - 48 * density) * fraction
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) down = now
        val event = MotionEvent.obtain(down, now, action, x, y, 0)
        dispatchTouchEvent(event)
        event.recycle()
    }

    @Test fun fastLogScrubCoalescesAndReturnsWithoutMovingSelection() =
        withEditor("log\n".repeat(499999) + "end") { scenario ->
            val frame = CountDownLatch(1)
            scenario.onActivity { a ->
                val view = a.editorView
                view.touch(MotionEvent.ACTION_DOWN, 0f)
                repeat(100) { view.touch(MotionEvent.ACTION_MOVE, (it + 1) / 100f) }
                assertEquals(0f, view.scrollYOffset, 0f)
                view.postOnAnimation { frame.countDown() }
            }
            assertTrue(frame.await(5, TimeUnit.SECONDS))
            scenario.onActivity { a ->
                val view = a.editorView
                assertEquals(499999, view.navigation.targetLine)
                assertNull(view.navigation.excerpt)
                view.touch(MotionEvent.ACTION_UP, 1f)
                assertEquals(-1, view.navigation.targetLine)
                assertEquals(5010, view.selectionManager.start)
                assertEquals(5000, view.selectionManager.end)
                assertTrue(view.scrollYOffset > view.height)
                val back = a.findViewById<View>(R.id.returnToPosition)
                assertTrue(back.isShown)
                back.performClick()
                assertEquals(0f, view.scrollYOffset, 0.01f)
                assertEquals(5010, view.selectionManager.start)
                assertEquals(5000, view.selectionManager.end)
            }
        }

    @Test fun leftWrappedScrubUsesPhysicalLinesBoundedExcerptsAndCancels() =
        withEditor(("csv," + "x".repeat(300) + "\n").repeat(1001), true) { scenario ->
            scenario.onActivity { a ->
                val view = a.editorView
                view.touch(MotionEvent.ACTION_DOWN, 0f)
                view.touch(MotionEvent.ACTION_MOVE, 0.5f)
            }
            SystemClock.sleep(400)
            scenario.onActivity { a ->
                val view = a.editorView
                assertEquals(500, view.navigation.targetLine)
                assertTrue(view.navigation.excerpt!!.startsWith("csv,"))
                assertTrue(view.navigation.excerpt!!.length <= 101)
                assertTrue(view.scrollYOffset > 0f)
                view.touch(MotionEvent.ACTION_CANCEL, 0.5f)
                assertNull(view.navigation.excerpt)
                assertEquals(0f, view.scrollYOffset, 0.01f)
                assertEquals(5010, view.selectionManager.start)
                assertEquals(5000, view.selectionManager.end)
                assertFalse(a.findViewById<View>(R.id.returnToPosition).isShown)
                view.touch(MotionEvent.ACTION_DOWN, 0f, 4f)
                view.touch(MotionEvent.ACTION_UP, 0f, 4f)
                assertEquals(305, view.selectionManager.maxOffset)
            }
        }

    @Test fun disabledScrubberDoesNotClaimOrdinaryDrag() = withEditor("abc\n".repeat(2000)) { scenario ->
        scenario.onActivity { a ->
            val view = a.editorView
            view.navigation.configure(false, false)
            view.touch(MotionEvent.ACTION_DOWN, 0f)
            view.touch(MotionEvent.ACTION_MOVE, 0.9f)
            view.touch(MotionEvent.ACTION_UP, 0.9f)
            assertEquals(-1, view.navigation.targetLine)
            assertEquals(0f, view.scrollYOffset, 0.01f)
        }
    }

    @Test fun searchReturnIsScopedToDocumentAndRevision() = withEditor("abc\n".repeat(2000)) { scenario ->
        scenario.onActivity { a ->
            val view = a.editorView
            val back = a.findViewById<View>(R.id.returnToPosition)
            view.gotoLine(2)
            assertFalse(back.isShown)
            view.scrollToMatch(DocumentWrapper.Match(6200, 6203))
            assertTrue(back.isShown)
            back.performClick()
            assertEquals(0f, view.scrollYOffset, 0.1f)
            assertEquals(6200, view.selectionManager.start)
            view.gotoLine(1600)
            view.validDocument!!.insert(0, "change")
            view.onTextOrSelectionChanged()
            assertFalse(back.isShown)
            view.gotoLine(1)
            assertTrue(back.isShown)
            a.tabManager.createNewTab("new", "other")
            assertFalse(back.isShown)
        }
    }

    @Test fun bookmarkReturnRestoresViewportButKeepsDestinationCaret() = withEditor("abc\n".repeat(2000)) { scenario ->
        scenario.onActivity { a ->
            val view = a.editorView
            view.setScrollOffsets(0f, 170f)
            view.toggleBookmark(1800)
            a.showGotoLineBar()
            a.findViewById<View>(R.id.btnBookmarks).performClick()
            val list = a.currentBottomSheet!!.findViewById<ListView>(R.id.bookmarkList)!!
            list.adapter.getView(0, null, list).findViewById<View>(R.id.bookmarkJump).performClick()
            val back = a.findViewById<View>(R.id.returnToPosition)
            assertTrue(back.isShown)
            back.performClick()
            assertEquals(170f, view.scrollYOffset, 0.1f)
            assertEquals(7200, view.selectionManager.cursorOffset)
        }
    }

    @Test fun systemBackRegionAndTabSwitchNeverPublishScrubTargets() =
        withEditor("abc\n".repeat(2000)) { scenario ->
            scenario.onActivity { a ->
                val view = a.editorView
                view.navigation.insets(60, 60)
                view.touch(MotionEvent.ACTION_DOWN, 0f, view.width - 2f)
                view.touch(MotionEvent.ACTION_MOVE, 0.6f, view.width - 2f)
                view.touch(MotionEvent.ACTION_CANCEL, 0.6f, view.width - 2f)
                assertEquals(-1, view.navigation.targetLine)
                view.touch(MotionEvent.ACTION_DOWN, 0f, view.width - 80f)
                view.touch(MotionEvent.ACTION_MOVE, 0.8f, view.width - 80f)
                a.tabManager.createNewTab("next.txt", "abc\n".repeat(2000))
            }
            SystemClock.sleep(350)
            scenario.onActivity { a ->
                val view = a.editorView
                assertNull(view.navigation.excerpt)
                assertEquals(-1, view.navigation.targetLine)
                assertEquals(0f, view.scrollYOffset, 0.1f)
                assertFalse(a.findViewById<View>(R.id.returnToPosition).isShown)
            }
        }

    @Test fun horizontalIndicatorFollowsLongLineAndDisappearsWithWrap() =
        withEditor("x".repeat(10000)) { scenario ->
            scenario.onActivity { a ->
                val v = a.editorView
                val image = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(image)
                v.draw(canvas)
                val y = v.height - (v.resources.displayMetrics.density * 2).toInt()
                val background = image.getPixel(v.width / 2, y)
                v.setScrollOffsets(v.getMaxScrollX() / 2, 0f)
                v.draw(canvas)
                assertTrue((v.width / 3..2 * v.width / 3).any { image.getPixel(it, y) != background })
                v.gotoLine(1, 9000)
                assertTrue(a.findViewById<View>(R.id.returnToPosition).isShown)
                v.navigation.goBack()
                assertEquals(v.getMaxScrollX() / 2, v.scrollXOffset, 1f)
                v.wordWrap = true
                v.draw(canvas)
                assertNotEquals(0, v.wrapLayout!!.totalVisualRows)
                assertEquals(0f, v.scrollXOffset, 0f)
                image.recycle()
            }
        }
}
