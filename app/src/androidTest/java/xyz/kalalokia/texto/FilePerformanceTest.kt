package xyz.kalalokia.texto

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.view.ViewTreeObserver
import androidx.test.core.app.ActivityScenario
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.ui.MainActivity
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class FilePerformanceTest {
    @Test fun cachedFileInfoFirstDraw() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        DraftStore(instrumentation.targetContext).clearAllDrafts()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val tab = a.tabManager.createNewTab(initialText = "two words")
                val doc = tab.document
                assertTrue(doc.cacheStatistics(doc.getRevision(), doc.textStatistics()))
                a.showFileInfo(tab)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { it.currentBottomSheet!!.dismiss() }
            instrumentation.waitForIdleSync()
            val drawn = CountDownLatch(1)
            scenario.onActivity { a ->
                val start = SystemClock.elapsedRealtime()
                a.showFileInfo(a.tabManager.activeTab!!)
                val sheet = a.currentBottomSheet!!
                val words = sheet.findViewById<android.widget.TextView>(R.id.infoWords)!!
                assertEquals("2", words.text.toString())
                sheet.window!!.decorView.viewTreeObserver.addOnDrawListener {
                    if (drawn.count > 0) {
                        Log.i("TextoBench", "cached File info draw=${SystemClock.elapsedRealtime() - start}ms")
                        drawn.countDown()
                    }
                }
            }
            assertTrue(drawn.await(5, TimeUnit.SECONDS))
            scenario.onActivity { it.currentBottomSheet!!.dismiss() }
        }
    }

    @Test fun detachedStatisticsRejectConcurrentEdits() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val size = if (InstrumentationRegistry.getArguments().getString("largeFiles") == "true") 100 else 1
        val block = ("x".repeat(999) + "\n").repeat(1000).toByteArray()
        val file = File.createTempFile("statistics", ".txt", context.cacheDir)
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            file.outputStream().use { out -> repeat(size) { out.write(block) } }
            xyz.kalalokia.texto.core.DocumentWrapper.openFile(file.path).use { doc ->
                val revision = doc.getRevision()
                doc.forkDraft().use { snapshot ->
                    val started = SystemClock.elapsedRealtime()
                    val result = worker.submit(java.util.concurrent.Callable { snapshot.textStatistics() })
                    doc.insert(0, "new ")
                    val counts = result.get(60, TimeUnit.SECONDS)
                    assertEquals(size * 1000, counts.words)
                    assertEquals(size * 1000000, counts.characters)
                    assertFalse(doc.cacheStatistics(revision, counts))
                    assertNull(doc.cachedStatistics())
                    Log.i("TextoBench", "statistics ${size}MB elapsed=${SystemClock.elapsedRealtime() - started}ms")
                }
            }
        } finally {
            worker.shutdown()
            file.delete()
        }
    }

    @Test fun detachedConversionKeepsLiveEditsAndSource() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val size = if (InstrumentationRegistry.getArguments().getString("largeFiles") == "true") 100 else 1
        val block = ("x".repeat(999) + "\n").repeat(1000).toByteArray()
        val file = File.createTempFile("normalize", ".txt", context.cacheDir)
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            file.outputStream().use { out -> repeat(size) { out.write(block) } }
            xyz.kalalokia.texto.core.DocumentWrapper.openFile(file.path).use { doc ->
                val rev = doc.getRevision()
                doc.forkDraft().use { copy ->
                    val started = SystemClock.elapsedRealtime()
                    val result = worker.submit<Boolean> { copy.convertLineEndings("CRLF") }
                    val edit = SystemClock.elapsedRealtime()
                    doc.insert(0, "!")
                    val editMs = SystemClock.elapsedRealtime() - edit
                    assertTrue(result.get(60, TimeUnit.SECONDS))
                    assertEquals(size * 1001000, copy.getUtf16Length())
                    assertFalse(doc.publishReplacement(rev, copy))
                    assertEquals("!", doc.getTextSlice(0, 1))
                    assertEquals("LF", doc.endingLabel)
                    Log.i("TextoBench", "normalize ${size}MB elapsed=${SystemClock.elapsedRealtime() - started}ms edit=${editMs}ms")
                }
                assertEquals(size * 1000000L, file.length())
            }
        } finally {
            worker.shutdown()
            file.delete()
        }
    }

    @Test fun startupPrioritizesActiveDraft() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val large = InstrumentationRegistry.getArguments().getString("largeFiles") == "true"
        val store = DraftStore(context)
        store.clearAllDrafts()
        val size = if (large) 100 else 1
        val dir = store.draftsDir
        val block = ("x".repeat(999) + "\n").repeat(1000).toByteArray()
        File(dir, "old.seed.draft").outputStream().use { out -> repeat(size) { out.write(block) } }
        File(dir, "old.meta").writeText("""{"id":"old","title":"large","orderIndex":0,"content":"old.seed.draft"}""")
        File(dir, "new.seed.draft").writeText("active")
        File(dir, "new.meta").writeText("""{"id":"new","title":"active","orderIndex":1,"active":true,"content":"new.seed.draft"}""")
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val ready = CountDownLatch(1)
        var first = 0L
        var both = 0L
        var start = 0L
        // ActivityScenario.launch may return after both tabs have already drawn.
        val callback = ActivityLifecycleCallback { activity, stage ->
            if (activity is MainActivity && stage == Stage.CREATED) {
                val view = activity.editorView
                view.viewTreeObserver.addOnDrawListener {
                    val tabs = activity.tabManager
                    if (both == 0L && tabs.activeTab?.id == "new" &&
                        view.document === tabs.activeTab?.document) {
                        val elapsed = SystemClock.elapsedRealtime() - start
                        if (first == 0L) first = elapsed
                        if (tabs.tabs.any { it.id == "old" }) {
                            both = elapsed
                            ready.countDown()
                        }
                    }
                }
            }
        }
        monitor.addLifecycleCallback(callback)
        val scenario = try {
            start = SystemClock.elapsedRealtime()
            ActivityScenario.launch(MainActivity::class.java)
        } finally {
            monitor.removeLifecycleCallback(callback)
        }
        scenario.use {
            assertTrue(ready.await(15, TimeUnit.SECONDS))
            scenario.awaitFileTasks()
            scenario.onActivity {
                assertEquals("new", it.tabManager.activeTab!!.id)
                assertEquals(size * 1000000, it.tabManager.tabs.first().document.getUtf16Length())
            }
            Log.i("TextoBench", "restore size=$size activeDraw=$first bothDraw=$both")
        }
        store.clearAllDrafts()
    }

    // Pass -e largeFiles true to the instrumentation runner for the full matrix.
    @Test fun openDrawEditAndSave() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val large = InstrumentationRegistry.getArguments().getString("largeFiles") == "true"
        val store = DraftStore(context)
        store.clearAllDrafts()
        val block = ("x".repeat(999) + "\n").repeat(1000).toByteArray()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            for (size in if (large) listOf(1, 10, 50, 100) else listOf(1)) {
                val file = File.createTempFile("bench", ".txt", context.cacheDir)
                val uri = Uri.fromFile(file)
                try {
                    repeat(if (large) 6 else 1) { run ->
                        file.outputStream().use { out -> repeat(size) { out.write(block) } }
                        val drawn = CountDownLatch(1)
                        var start = 0L
                        var openCall = 0L
                        var saveCall = 0L
                        lateinit var listener: ViewTreeObserver.OnDrawListener
                        scenario.onActivity { a ->
                            listener = ViewTreeObserver.OnDrawListener {
                                if (a.tabManager.activeTab?.uri == uri) drawn.countDown()
                            }
                            a.editorView.viewTreeObserver.addOnDrawListener(listener)
                            start = SystemClock.elapsedRealtime()
                            a.openUriInTab(uri, true)
                            openCall = SystemClock.elapsedRealtime() - start
                        }
                        assertTrue("file never drawn", drawn.await(60, TimeUnit.SECONDS))
                        val draw = SystemClock.elapsedRealtime() - start
                        scenario.onActivity { a ->
                            a.editorView.viewTreeObserver.removeOnDrawListener(listener)
                            val doc = a.tabManager.activeTab!!.document
                            assertEquals(size * 1000000, doc.getUtf16Length())
                            doc.insert(0, "!")
                            start = SystemClock.elapsedRealtime()
                            a.saveActiveTabOrSaveAs()
                            saveCall = SystemClock.elapsedRealtime() - start
                        }
                        var clean = false
                        while (!clean && SystemClock.elapsedRealtime() - start < 60000) {
                            scenario.onActivity { clean = !it.tabManager.activeTab!!.isModified }
                            if (!clean) SystemClock.sleep(5)
                        }
                        val saved = SystemClock.elapsedRealtime() - start
                        assertTrue("save failed", clean)
                        assertEquals(size * 1000000L + 1, file.length())
                        file.inputStream().buffered().use { input ->
                            assertEquals('!'.code, input.read())
                            val actual = ByteArray(block.size)
                            repeat(size) {
                                java.io.DataInputStream(input).readFully(actual)
                                assertArrayEquals(block, actual)
                            }
                        }
                        Log.i("TextoBench", "MB=$size run=$run openCall=$openCall draw=$draw saveCall=$saveCall saved=$saved")
                        scenario.onActivity { a -> a.tabManager.forceCloseTab(a.tabManager.activeTab!!) }
                        store.awaitIdle()
                    }
                } finally { file.delete() }
            }
        }
    }
}
