package xyz.kalalokia.texto

import android.os.SystemClock
import android.util.Log
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.data.TabManager
import xyz.kalalokia.texto.ui.MainActivity
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class SearchSafetyTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = DraftStore(context)
    @Before fun reset() = store.clearAllDrafts()

    @Test fun currentQueryOnlyAndAtomicReplaceBeyondHighlightLimit() {
        val original = "😀ab12 ".repeat(1300)
        val expected = "😀12ab ".repeat(1300)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.activeTab!!.document.insert(0, original)
                a.showFindBar(true)
                a.findViewById<android.view.View>(R.id.btnToggleRegex).performClick()
                val field = a.findViewById<EditText>(R.id.etFindQuery)
                listOf("(", "absent", "ab", "(ab)(12)").forEach { field.setText(it) }
                a.findViewById<EditText>(R.id.etReplaceQuery).setText("$2$1")
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                assertEquals(1000, a.currentMatches.size)
                assertEquals(2, a.currentMatches.first().startUtf16)
                a.replaceAllMatches()
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                val doc = a.tabManager.activeTab!!.document
                assertEquals(expected, doc.getLine(0))
                assertTrue(doc.isModified())
                assertTrue(a.currentMatches.isEmpty())
                doc.undo()
                assertEquals(original, doc.getLine(0))
                doc.redo()
                assertEquals(expected, doc.getLine(0))
            }
        }
        store.awaitIdle()
        val restored = TabManager()
        try {
            assertEquals(1, restored.restoreDrafts(store))
            assertEquals(expected, restored.activeTab!!.document.getLine(0))
        } finally { restored.closeAllTabs() }
    }

    @Test fun changingTabClosingFindAndEditingInvalidatePendingWork() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val first = a.tabManager.activeTab!!
                first.document.insert(0, "first")
                a.showFindBar(true)
                a.findViewById<EditText>(R.id.etFindQuery).setText("first")
                a.findViewById<EditText>(R.id.etReplaceQuery).setText("lost")
                a.replaceAllMatches()
                a.tabManager.createNewTab(initialText = "second")
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                assertTrue(a.currentMatches.isEmpty())
                a.tabManager.selectTab(0)
                val doc = a.tabManager.activeTab!!.document
                assertEquals("first", doc.getLine(0))
                a.replaceAllMatches()
                doc.insert(5, "!")
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                assertEquals("first!", a.tabManager.activeTab!!.document.getLine(0))
                a.replaceAllMatches()
                a.hideFindBar()
                assertFalse(a.searchPending)
            }
            scenario.onActivity { a ->
                assertEquals("first!", a.tabManager.activeTab!!.document.getLine(0))
                assertTrue(a.currentMatches.isEmpty())
            }
        }
    }

    @Test fun nativeCancellationAndStalePublish() {
        DocumentWrapper.fromText("original").use { live ->
            val revision = live.getRevision()
            live.forkDraft().use { snapshot ->
                assertEquals(1, snapshot.replaceAll("original", "result"))
                live.insert(8, "!")
                assertFalse(live.publishReplacement(revision, snapshot))
                assertEquals("original!", live.getLine(0))
            }
        }
        val large = InstrumentationRegistry.getArguments().getString("largeFiles") == "true"
        val file = File.createTempFile("cancel", ".txt", context.cacheDir)
        try {
            val block = ("x".repeat(999) + "\n").repeat(1000).toByteArray()
            file.outputStream().use { out -> repeat(if (large) 100 else 2) { out.write(block) } }
            DocumentWrapper.openFile(file.path).use { live ->
                repeat(if (large) 6 else 1) { run ->
                    for (replace in listOf(false, true)) {
                        live.forkDraft().use { snapshot ->
                            val started = CountDownLatch(1)
                            var count = -1
                            if (!large) snapshot.cancelSearch()
                            val worker = thread {
                                started.countDown()
                                count = if (replace) snapshot.replaceAll("xxx", "y")
                                    else snapshot.findMatches("missing").size
                            }
                            assertTrue(started.await(5, TimeUnit.SECONDS))
                            if (large) SystemClock.sleep(10)
                            val start = System.nanoTime()
                            snapshot.cancelSearch()
                            worker.join(5000)
                            assertFalse(worker.isAlive)
                            val us = (System.nanoTime() - start) / 1000
                            assertEquals(0, count)
                            assertEquals(0L, snapshot.getRevision())
                            assertFalse(snapshot.canUndo())
                            Log.i("SearchBench", "cancel run=$run replace=$replace us=$us")
                        }
                    }
                }
            }
        } finally { file.delete() }
    }

    @Test fun findLatencyAndConcurrentEdit() {
        val large = InstrumentationRegistry.getArguments().getString("largeFiles") == "true"
        val file = File.createTempFile("ui-search", ".txt", context.cacheDir)
        val block = ("x".repeat(999) + "\n").repeat(1000).toByteArray()
        val size = if (large) 100 else 1
        try {
            file.outputStream().use { out ->
                repeat(size) { out.write(block) }
                out.write("rare-end".toByteArray())
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { it.openUriInTab(android.net.Uri.fromFile(file)) }
                scenario.awaitFileTasks()
                scenario.onActivity {
                    assertEquals(size * 1000000 + 8, it.tabManager.activeTab!!.document.getUtf16Length())
                    it.showFindBar(true)
                }
                repeat(if (large) 6 else 1) { run ->
                    var start = 0L
                    var call = 0L
                    scenario.onActivity {
                        val field = it.findViewById<EditText>(R.id.etFindQuery)
                        field.setText("discard")
                        start = SystemClock.elapsedRealtime()
                        field.setText("rare-end")
                        call = SystemClock.elapsedRealtime() - start
                    }
                    scenario.awaitSearch()
                    val total = SystemClock.elapsedRealtime() - start
                    scenario.onActivity {
                        assertEquals(size * 1000000, it.currentMatches.single().startUtf16)
                    }
                    Log.i("SearchBench", "ui size=$size run=$run call=$call total=$total")
                }
                lateinit var edit: java.util.concurrent.FutureTask<Unit>
                scenario.onActivity { activity ->
                    assertTrue(activity.editorView.isEditable)
                    activity.findViewById<EditText>(R.id.etFindQuery).setText("xxx")
                    activity.findViewById<EditText>(R.id.etReplaceQuery).setText("z")
                    activity.replaceAllMatches()
                    // Queue behind snapshot dispatch before its worker can enqueue publication.
                    // A second onActivity call can wait until even the follow-up search starts.
                    edit = java.util.concurrent.FutureTask {
                        assertTrue(activity.searchPending)
                        activity.tabManager.activeTab!!.document.insert(0, "!")
                        activity.editorView.onTextOrSelectionChanged()
                        Unit
                    }
                    activity.editorView.post(edit)
                }
                edit.get(5, TimeUnit.SECONDS)
                scenario.awaitSearch()
                scenario.onActivity {
                    val doc = it.tabManager.activeTab!!.document
                    assertEquals("!xxx", doc.getTextSlice(0, 4))
                    assertEquals(size * 1000000 + 9, doc.getUtf16Length())
                    assertEquals(1, it.currentMatches.first().startUtf16)
                    it.hideFindBar()
                }
            }
            assertEquals(size * 1000000L + 8, file.length())
            file.inputStream().buffered().use { input ->
                val read = ByteArray(block.size)
                repeat(size) {
                    java.io.DataInputStream(input).readFully(read)
                    assertArrayEquals(block, read)
                }
                assertEquals("rare-end", input.readBytes().decodeToString())
            }
        } finally {
            store.clearAllDrafts()
            file.delete()
        }
    }
}
