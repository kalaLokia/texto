package xyz.kalalokia.texto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ListView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.ui.MainActivity

class BookmarkTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @Before fun setup() = DraftStore(instrumentation.targetContext).clearAllDrafts()

    private fun EditorView.touch(action: Int, row: Int) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, 4f, (row + 0.5f) * lineHeight, 0)
        dispatchTouchEvent(event)
        event.recycle()
    }

    @Test fun bookmarkAddedDuringReplaceAllFollowsTextWhenPublished() {
        DocumentWrapper.fromText("drop\nkeep\n😀 target").use { live ->
            val revision = live.getRevision()
            live.forkDraft().use { prepared ->
                assertEquals(1, prepared.replaceAll("drop\n", ""))
                live.toggleBookmark(2)
                assertTrue(live.publishReplacement(revision, prepared))
            }
            assertEquals(listOf(1), live.bookmarks())
            live.undo()
            assertEquals(listOf(2), live.bookmarks())
            live.redo()
            assertEquals(listOf(1), live.bookmarks())
        }
    }

    @Test fun laterBookmarksFollowReplaceAllInBothHistoryDirections() {
        DocumentWrapper.fromText("a\nsecond\nthird\nlast").use { doc ->
            assertEquals(1, doc.replaceAll("a\n", "😀\nb\n"))
            doc.toggleBookmark(2)
            doc.undo()
            assertEquals(listOf(1), doc.bookmarks())
            doc.toggleBookmark(2)
            doc.redo()
            assertEquals(listOf(2, 3), doc.bookmarks())
        }
    }

    @Test fun gutterAndTrackReflectEditsAndBatchedExcerptsAreBounded() {
        val text = "😀".repeat(10000) + "\r\n" + "abc\n".repeat(500)
        DocumentWrapper.fromText(text).use { doc ->
            doc.restoreBookmarks((0..500 step 5).toList())
            val excerpts = doc.bookmarkExcerpts(doc.bookmarks().take(48))
            assertEquals(48, excerpts.size)
            assertEquals("😀".repeat(100) + "…", excerpts.first())
            assertEquals("abc", excerpts.last())
            instrumentation.runOnMainSync {
                val view = EditorView(instrumentation.targetContext)
                view.layout(0, 0, 720, 900)
                view.document = doc
                val bitmap = Bitmap.createBitmap(720, 900, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                view.draw(canvas)
                val middle = (view.lineHeight / 2).toInt()
                assertEquals(view.theme.accent, bitmap.getPixel(8, middle))
                assertTrue((708..719).any { x -> (0..899).any { y -> bitmap.getPixel(x, y) == view.theme.accent } })
                doc.insert(0, "before\n")
                view.onTextOrSelectionChanged()
                view.draw(canvas)
                assertNotEquals(view.theme.accent, bitmap.getPixel(8, middle))
                assertEquals(view.theme.accent, bitmap.getPixel(8, (view.lineHeight * 1.5f).toInt()))
                doc.undo()
                view.onTextOrSelectionChanged()
                view.draw(canvas)
                assertEquals(view.theme.accent, bitmap.getPixel(8, middle))
                bitmap.recycle()
            }
        }
    }

    @Test fun holdWrappedGutterPreservesSelectionAndCancelledPressDoesNothing() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.createNewTab("test.csv", "start\n" + "a,".repeat(500) + "\nend")
                val view = a.editorView
                view.showLineNumbers = true
                view.wordWrap = true
                view.selectionManager.setSelection(4, 1, 1000)
                view.touch(MotionEvent.ACTION_DOWN, 2)
            }
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 200L)
            scenario.onActivity { a ->
                val view = a.editorView
                view.touch(MotionEvent.ACTION_UP, 2)
                val doc = view.validDocument!!
                assertEquals(listOf(1), doc.bookmarks())
                assertFalse(doc.isModified())
                assertFalse(doc.canUndo())
                assertEquals(4, view.selectionManager.start)
                assertEquals(1, view.selectionManager.end)
                view.touch(MotionEvent.ACTION_DOWN, 0)
                view.touch(MotionEvent.ACTION_CANCEL, 0)
                assertEquals(4, view.selectionManager.start)
            }
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 100L)
            scenario.onActivity { a ->
                val view = a.editorView
                assertEquals(listOf(1), view.validDocument!!.bookmarks())
                view.touch(MotionEvent.ACTION_DOWN, 0)
                view.touch(MotionEvent.ACTION_UP, 0)
                assertEquals(0, view.selectionManager.minOffset)
                assertEquals(6, view.selectionManager.maxOffset)
                view.touch(MotionEvent.ACTION_DOWN, 0)
                view.touch(MotionEvent.ACTION_UP, 0)
                assertFalse(view.selectionManager.hasSelection)
                view.touch(MotionEvent.ACTION_DOWN, 0)
                view.touch(MotionEvent.ACTION_MOVE, 2)
                view.touch(MotionEvent.ACTION_UP, 2)
                assertEquals(1007, view.selectionManager.maxOffset)
                assertEquals(listOf(1), view.validDocument!!.bookmarks())
            }
        }
    }

    @Test fun listHasBoundedExcerptsAndReadOnlyActionsAcrossTabsAndRotation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val tab = a.tabManager.createNewTab("marked", "head\n" + "x".repeat(10000), isReadOnly = true)
                a.editorView.toggleBookmark(1)
                a.tabManager.createNewTab("other", "short")
                assertTrue(a.editorView.validDocument!!.bookmarks().isEmpty())
                a.tabManager.selectTab(a.tabManager.tabs.indexOf(tab))
                assertEquals(listOf(1), a.editorView.validDocument!!.bookmarks())
            }
            scenario.recreate()
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val doc = a.editorView.validDocument!!
                assertEquals(listOf(1), doc.bookmarks())
                a.showGotoLineBar()
                a.findViewById<View>(R.id.btnBookmarks).performClick()
                a.currentBottomSheet!!.findViewById<View>(R.id.bookmarkToggle)!!.performClick()
                assertEquals(listOf(0, 1), doc.bookmarks())
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { a ->
                val list = a.currentBottomSheet!!.findViewById<ListView>(R.id.bookmarkList)!!
                val row = list.adapter.getView(1, null, list)
                val jump = row.findViewById<TextView>(R.id.bookmarkJump)
                assertTrue(jump.text.startsWith("Line 2"))
                assertTrue(jump.text.length < 120)
                jump.performClick()
                assertEquals(5, a.editorView.selectionManager.cursorOffset)
                a.showGotoLineBar()
                a.findViewById<View>(R.id.btnBookmarks).performClick()
                val next = a.currentBottomSheet!!.findViewById<ListView>(R.id.bookmarkList)!!
                next.adapter.getView(0, null, next).findViewById<View>(R.id.bookmarkRemove).performClick()
                assertEquals(listOf(1), a.editorView.validDocument!!.bookmarks())
                assertFalse(a.editorView.validDocument!!.isModified())
                a.currentBottomSheet!!.dismiss()
            }
        }
    }
}
