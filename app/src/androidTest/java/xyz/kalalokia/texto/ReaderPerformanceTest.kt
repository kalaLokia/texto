package xyz.kalalokia.texto

import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.view.ViewTreeObserver
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.ui.MainActivity

/** Opt in with -e readerPerf article|diagram|cycles|longWords, one process per invocation. */
class ReaderPerformanceTest {
    // Synthetic stand-in matching the gallery's documented line and match counts.
    private val orchid = listOf(
        "# Orchid", "", "## Field notes", "Take the east trail.",
        "Cross the stream.", "Follow the trail uphill.", "",
        "## Checklist", "- Map the trail", "- Check trail signs", "- Pack water",
        "", "## Observations", "Pink petals beside the trail.", "Two new buds.",
        "", "## Return", "West trail closed.", "Stay on the marked trail.",
        "", "## Notes", "Photograph the trail junction.", "", "## Next visit",
        "Bring a lens.", "", "End of log."
    ).joinToString("\n", postfix = "\n")

    private var diagrams = false
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val views = mutableListOf<WeakReference<WebView>>()
    private val pages = mutableListOf<WeakReference<Any>>()
    // Both builds expose the same private onPageFinished timing and one-entry cache.
    private fun field(name: String) = MainActivity::class.java.getDeclaredField(name).apply { isAccessible = true }
    private val duration = field("lastReopenDurationMs")
    private val cache = field("cachedMarkdown")

    private fun report(line: String) {
        instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\nReaderPerf $line\n") })
    }

    private fun memory(step: String) {
        instrumentation.waitForIdleSync()
        repeat(2) {
            Runtime.getRuntime().gc()
            System.runFinalization()
            SystemClock.sleep(200)
        }
        val runtime = Runtime.getRuntime()
        val peak = File("/proc/self/status").useLines { lines ->
            lines.first { it.startsWith("VmHWM:") }.substringAfter(':').trim().substringBefore(' ')
        }
        report("step=$step pssKiB=${Debug.getPss()} javaKiB=${(runtime.totalMemory() - runtime.freeMemory()) / 1024} " +
            "nativeKiB=${Debug.getNativeHeapAllocatedSize() / 1024} views=${views.count { it.get() != null }} " +
            "pages=${pages.count { it.get() != null }} peakRssKiB=$peak")
    }

    private fun ActivityScenario<MainActivity>.measure(label: String, theme: Boolean = false) {
        val drawn = CountDownLatch(1)
        var start = 0L
        var controls = 0L
        var cached = false
        lateinit var listener: ViewTreeObserver.OnDrawListener
        onActivity { a ->
            val previous = cache.get(a)
            duration.setLong(a, -1)
            listener = ViewTreeObserver.OnDrawListener {
                if (drawn.count > 0 && a.btnReaderClose.isShown && a.btnReaderTheme.isShown &&
                    a.btnReaderClose.isEnabled && a.btnReaderTheme.isEnabled) {
                    controls = SystemClock.elapsedRealtimeNanos() - start
                    drawn.countDown()
                }
            }
            start = SystemClock.elapsedRealtimeNanos()
            if (theme) a.toggleReaderTheme() else a.openMarkdownReader()
            cached = !theme && previous != null && a.readerWebView?.isShown == true && previous === cache.get(a)
            if (!theme) {
                a.readerBar.viewTreeObserver.addOnDrawListener(listener)
            }
        }
        if (!theme) assertTrue(drawn.await(10, TimeUnit.SECONDS))
        var ms = -1L
        val deadline = SystemClock.elapsedRealtime() + 15000
        while (ms < 0 && SystemClock.elapsedRealtime() < deadline) {
            onActivity { ms = duration.getLong(it) }
            if (ms < 0) SystemClock.sleep(10)
        }
        assertTrue("No page completion", ms >= 0)
        onActivity { a ->
            if (!theme) a.readerBar.viewTreeObserver.removeOnDrawListener(listener)
            val view = a.readerWebView!!
            val page = cache.get(a)!!
            if (views.none { it.get() === view }) views.add(WeakReference(view))
            if (pages.none { it.get() === page }) pages.add(WeakReference(page))
        }
        report("label=$label cached=$cached controlsMs=${controls / 1000000.0} pageMs=$ms")
        if (label == "cached") assertTrue(cached)
        if (diagrams) {
            val deadline = SystemClock.elapsedRealtime() + 15000
            val svg = CountDownLatch(1)
            while (svg.count > 0 && SystemClock.elapsedRealtime() < deadline) {
                onActivity { a ->
                    a.readerWebView!!.evaluateJavascript("!!document.querySelector('pre.mermaid svg:not([aria-roledescription=error])') && !document.querySelector('pre.mermaid > div')") {
                        if (it == "true") svg.countDown()
                    }
                }
                svg.await(30, TimeUnit.MILLISECONDS)
            }
            assertEquals(0L, svg.count)
            report("svgMs=${(SystemClock.elapsedRealtimeNanos() - start) / 1000000.0}")
        }
    }

    // Keep the slow legacy WebView workload separate from the ordinary article.
    private fun longWords() {
        val source = ("a".repeat(1023) + "\n").repeat(5120)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            var started = 0L
            scenario.onActivity { a ->
                a.tabManager.createNewTab("long.md", source)
                a.openMarkdownReader()
                a.closeMarkdownReader()
                started = SystemClock.elapsedRealtime()
                a.openMarkdownReader()
            }
            var ready = false
            while (!ready && SystemClock.elapsedRealtime() - started < 60000) {
                SystemClock.sleep(20)
                scenario.onActivity { a ->
                    ready = (a.readerWebView?.contentHeight ?: 0) > 1000 &&
                        a.findViewById<android.view.View>(R.id.btnReaderFind).isEnabled
                }
            }
            assertTrue("Long paragraph did not finish", ready)
            report("longWordsReadyMs=${SystemClock.elapsedRealtime() - started}")
            scenario.onActivity { a ->
                a.closeMarkdownReader()
                assertEquals(source, a.editorView.document!!.getTextSlice(0, source.length))
            }
        }
    }

    @Test fun reader() {
        val mode = InstrumentationRegistry.getArguments().getString("readerPerf")
        assumeTrue(mode in listOf("article", "diagram", "cycles", "longWords"))
        diagrams = mode != "article"
        DraftStore(instrumentation.targetContext).clearAllDrafts()
        if (mode == "longWords") return longWords()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            val loaded = File("/proc/self/maps").useLines { lines ->
                lines.any { "r-x" in it && ("libwebviewchromium.so" in it || "libmonochrome.so" in it) }
            }
            report("mode=$mode editorWebViewExecutable=$loaded")
            android.util.Log.i("ReaderPerf", "Editor ready, before first Reader request")
            scenario.onActivity { a ->
                assertNull(a.readerWebView)
                val extra = if (mode == "article") "" else "\n~~~mermaid\ngraph TD\nA-->B\n~~~\n"
                a.tabManager.createNewTab("Orchid.md", orchid + extra)
            }
            instrumentation.waitForIdleSync()
            memory("editor")
            android.util.Log.i("ReaderPerf", "Opening Reader")
            scenario.measure("cold")
            scenario.onActivity { it.closeMarkdownReader() }
            SystemClock.sleep(300)
            scenario.measure("cached")
            scenario.onActivity { it.closeMarkdownReader() }
            if (mode == "cycles") {
                memory("warm")
                for (i in 1..20) {
                    scenario.measure("open$i")
                    scenario.measure("theme$i", theme = true)
                    SystemClock.sleep(300)
                    scenario.onActivity { it.closeMarkdownReader() }
                    if (i % 5 == 0) memory(i.toString())
                }
                SystemClock.sleep(32000)
                memory("idle")
                scenario.onActivity { assertNull(it.readerWebView) }
            }
        }
        if (mode == "cycles") memory("destroyed")
    }
}
