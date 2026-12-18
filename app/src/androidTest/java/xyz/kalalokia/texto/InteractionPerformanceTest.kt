package xyz.kalalokia.texto

import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.ui.MainActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class InteractionPerformanceTest {
    @Test fun noteInputAndFiveTabs() {
        val large = InstrumentationRegistry.getArguments().getString("largeFiles") == "true"
        val store = DraftStore(InstrumentationRegistry.getInstrumentation().targetContext)
        store.clearAllDrafts()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { activity ->
                    repeat(4) { activity.tabManager.createNewTab("Note $it") }
                    assertEquals(5, activity.tabManager.tabs.size)
                    activity.switchToEditMode()
                }
                // Time from dispatch through the first draw traversal with the expected state.
                fun sample(action: (MainActivity) -> Unit, matches: (MainActivity) -> Boolean): Long {
                    val done = CountDownLatch(1)
                    var elapsed = 0L
                    scenario.onActivity { a ->
                        val view = a.editorView
                        var start = 0L
                        val listener = object : ViewTreeObserver.OnDrawListener {
                            var posted = false
                            override fun onDraw() {
                                if (posted || !matches(a)) return
                                posted = true
                                view.post {
                                    elapsed = (System.nanoTime() - start) / 1000
                                    view.viewTreeObserver.removeOnDrawListener(this)
                                    done.countDown()
                                }
                            }
                        }
                        view.viewTreeObserver.addOnDrawListener(listener)
                        start = System.nanoTime()
                        action(a)
                    }
                    assertTrue(done.await(5, TimeUnit.SECONDS))
                    return elapsed
                }
                lateinit var input: android.view.inputmethod.InputConnection
                scenario.onActivity { input = it.editorView.onCreateInputConnection(EditorInfo())!! }
                val count = if (large) 100 else 5
                fun measure(name: String, event: (Int) -> Long) {
                    event(0)
                    val times = (1..count).map(event)
                    Log.i("InteractionBench", "$name us=${times.joinToString(",")}")
                }
                measure("type") { i ->
                    sample({ assertTrue(input.commitText("x", 1)) }) {
                        it.editorView.selectionManager.cursorOffset == i + 1
                    }
                }
                measure("caret") { i ->
                    val pos = count - i
                    sample({ assertTrue(input.setSelection(pos, pos)) }) {
                        it.editorView.selectionManager.cursorOffset == pos
                    }
                }
                measure("tab") { i ->
                    val index = i % 5
                    sample({ it.tabManager.selectTab(index) }) {
                        it.tabManager.activeTabIndex == index &&
                            it.editorView.document === it.tabManager.activeTab!!.document
                    }
                }
                measure("swipeRelease") {
                    var expected = 0
                    var time = 0L
                    var y = 0f
                    var x = 0f
                    fun send(a: MainActivity, action: Int, position: Float) {
                        val event = MotionEvent.obtain(time, android.os.SystemClock.uptimeMillis(), action, position, y, 0)
                        a.dispatchTouchEvent(event)
                        event.recycle()
                    }
                    scenario.onActivity { a ->
                        val strip = a.findViewById<View>(R.id.headerTabArea)
                        val location = IntArray(2)
                        strip.getLocationInWindow(location)
                        y = location[1] + strip.height / 2f
                        x = location[0] + strip.width * 0.2f
                        time = android.os.SystemClock.uptimeMillis()
                        val original = a.editorView.document
                        expected = (a.tabManager.activeTabIndex + 1) % 5
                        send(a, MotionEvent.ACTION_DOWN, location[0] + strip.width * 0.8f)
                        send(a, MotionEvent.ACTION_MOVE, x)
                        assertSame(original, a.editorView.document)
                    }
                    sample({ send(it, MotionEvent.ACTION_UP, x) }) {
                        it.tabManager.activeTabIndex == expected &&
                            it.editorView.document === it.tabManager.activeTab!!.document
                    }
                }
            }
        } finally {
            store.awaitIdle()
            store.clearAllDrafts()
        }
    }
}
