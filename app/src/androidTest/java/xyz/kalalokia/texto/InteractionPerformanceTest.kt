package xyz.kalalokia.texto

import android.util.Log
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
            }
        } finally {
            store.awaitIdle()
            store.clearAllDrafts()
        }
    }
}
