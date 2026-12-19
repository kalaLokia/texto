package xyz.kalalokia.texto

import android.net.Uri
import android.util.Log
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import xyz.kalalokia.texto.core.DocumentWrapper
import android.view.Choreographer
import android.view.ViewTreeObserver
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.ui.MainActivity
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SyntaxPerformanceTest {
    @Test fun navigationAndScrolling() {
        val large = InstrumentationRegistry.getArguments().getString("largeFiles") == "true"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = DraftStore(context)
        store.clearAllDrafts()
        val file = File.createTempFile("syntax", ".rs", context.cacheDir)
        val lines = if (large) 500000 else 1000
        val bookmarks = if (InstrumentationRegistry.getArguments().getString("bookmarks") == "true") {
            (0 until lines step 1000).toList()
        } else emptyList()
        val block = ("fn example() { let n = 123; } // ".padEnd(199, 'x') + "\n").repeat(1000).toByteArray()
        try {
            file.outputStream().use { out -> repeat(lines / 1000) { out.write(block) } }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { it.openUriInTab(Uri.fromFile(file)) }
                scenario.awaitFileTasks()
                scenario.onActivity {
                    assertEquals(lines + 1, it.editorView.document!!.getLineCount())
                    assertEquals("Rust", it.editorView.document!!.getLanguage())
                    if (bookmarks.isNotEmpty()) {
                        it.editorView.document!!.restoreBookmarks(bookmarks)
                        it.editorView.invalidate()
                    }
                }
                fun draw(action: (MainActivity) -> Unit): Long {
                    val latch = CountDownLatch(1)
                    var elapsed = 0L
                    scenario.onActivity { a ->
                        val v = a.editorView
                        val start = System.nanoTime()
                        val listener = object : ViewTreeObserver.OnDrawListener {
                            var posted = false
                            override fun onDraw() {
                                if (posted) return
                                posted = true
                                v.post {
                                    elapsed = (System.nanoTime() - start) / 1000
                                    v.viewTreeObserver.removeOnDrawListener(this)
                                    latch.countDown()
                                }
                            }
                        }
                        v.viewTreeObserver.addOnDrawListener(listener)
                        action(a)
                        v.invalidate()
                    }
                    assertTrue(latch.await(30, TimeUnit.SECONDS))
                    return elapsed
                }
                for (wrap in listOf(false, true)) {
                    val layout = draw { it.editorView.wordWrap = wrap }
                    repeat(if (large) 6 else 1) { run ->
                        draw {
                            it.editorView.gotoLine(1)
                            it.editorView.document!!.setLanguage("Plain Text")
                        }
                        val jump = draw {
                            it.editorView.document!!.setLanguage("Rust")
                            it.editorView.gotoLine(lines)
                        }
                        scenario.onActivity {
                            val v = it.editorView
                            assertEquals(lines - 1, v.document!!.offsetToLineCol(v.selectionManager.cursorOffset).first)
                        }
                        val back = draw { it.editorView.gotoLine(1) }
                        val edit = draw {
                            val v = it.editorView
                            v.document!!.insert(0, " ")
                            v.onTextOrSelectionChanged()
                        }
                        val revisit = draw { it.editorView.gotoLine(lines) }
                        Log.i("SyntaxBench", "wrap=$wrap run=$run layout=$layout jump=$jump back=$back edit=$edit revisit=$revisit")
                    }
                    // Measure steady scrolling independently of the 500 ms draft debounce.
                    if (large && InstrumentationRegistry.getArguments().getString("mixed") != "true") {
                        android.os.SystemClock.sleep(750)
                        store.awaitIdle()
                    }
                    val timingThread = HandlerThread("frame-metrics").apply { start() }
                    val draws = mutableListOf<Long>()
                    val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
                        draws.add(metrics.getMetric(FrameMetrics.DRAW_DURATION) / 1000)
                    }
                    val done = CountDownLatch(1)
                    val frames = mutableListOf<Long>()
                    scenario.onActivity {
                        val v = it.editorView
                        it.window.addOnFrameMetricsAvailableListener(listener, Handler(timingThread.looper))
                        val clock = Choreographer.getInstance()
                        val end = v.scrollYOffset
                        clock.postFrameCallback(object : Choreographer.FrameCallback {
                            var last = 0L
                            override fun doFrame(now: Long) {
                                if (last != 0L) frames.add((now - last) / 1000)
                                last = now
                                v.setScrollOffsets(0f, end - frames.size * v.lineHeight * 3)
                                if (frames.size < (if (large) 360 else 10)) clock.postFrameCallback(this)
                                else done.countDown()
                            }
                        })
                    }
                    assertTrue(done.await(30, TimeUnit.SECONDS))
                    scenario.onActivity { it.window.removeOnFrameMetricsAvailableListener(listener) }
                    timingThread.quitSafely()
                    timingThread.join()
                    draws.sort()
                    if (draws.isNotEmpty()) {
                        Log.i("SyntaxBench", "wrap=$wrap draws=${draws.size} median=${draws[draws.size/2]} p95=${draws[draws.size*95/100]}")
                    }
                    if (large) {
                        val misses = frames.withIndex().filter { it.value > 25000 }
                        Log.i("SyntaxBench", "wrap=$wrap lateUs=" +
                            misses.joinToString { "${it.index}=${it.value}" })
                    }
                    frames.sort()
                    Log.i("SyntaxBench", "wrap=$wrap frames=${frames.size} median=${frames[frames.size/2]} p95=${frames[frames.size*95/100]} " +
                        "over20=${frames.count { it > 20000 }} over25=${frames.count { it > 25000 }} max=${frames.last()}")
                }
                scenario.onActivity {
                    val doc = it.editorView.document!!
                    assertEquals(lines * 200 + (if (large) 12 else 2), doc.getUtf16Length())
                    assertTrue(doc.isModified())
                    assertEquals(bookmarks, doc.bookmarks())
                }
                Log.i("SyntaxBench", File("/proc/self/status").readLines().first { it.startsWith("VmHWM:") })
            }
            assertEquals(lines * 200L, file.length())
            store.awaitIdle()
            DocumentWrapper.openFile(file.path).use { doc ->
                repeat(if (large) 6 else 1) { run ->
                    doc.setLanguage("Plain Text")
                    doc.setLanguage("Rust")
                    val start = System.nanoTime()
                    val cold = doc.getVisibleTokens(lines - 1, lines - 1)
                    val mid = System.nanoTime()
                    val warm = doc.getVisibleTokens(lines - 1, lines - 1)
                    val end = System.nanoTime()
                    assertTrue(cold[lines - 1]!!.isNotEmpty())
                    assertEquals(cold, warm)
                    Log.i("SyntaxBench", "lexer run=$run cold=${(mid-start)/1000} warm=${(end-mid)/1000}")
                }
            }
        } finally {
            store.clearAllDrafts()
            file.delete()
        }
    }
}
