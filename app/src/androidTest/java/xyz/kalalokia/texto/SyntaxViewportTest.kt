package xyz.kalalokia.texto

import android.content.Intent
import android.net.Uri
import android.view.MotionEvent
import androidx.core.view.doOnPreDraw
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.editor.SyntaxViewport
import xyz.kalalokia.texto.ui.MainActivity
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SyntaxViewportTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun holdOnGiantSyntaxLineOnlyShowsBoundedExcerpt() {
        val context = instrumentation.targetContext
        DraftStore(context).clearAllDrafts()
        // Launch directly in View mode. A blank draft requests the IME, and
        // the resulting resize can legitimately cancel the pending hold.
        val file = File.createTempFile("large", ".rs", context.cacheDir)
        try {
            file.writeText("fn ".repeat(100000) + "\n" + "more\n".repeat(500))
            val intent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                setDataAndType(Uri.fromFile(file), "text/plain")
            }
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                checkGiantLineHold(scenario)
            }
        } finally {
            file.delete()
        }
    }

    private fun checkGiantLineHold(scenario: ActivityScenario<MainActivity>) {
        scenario.awaitFileTasks()
        val laidOut = CountDownLatch(1)
        scenario.onActivity { a ->
            assertFalse(a.editorView.isEditable)
            val view = a.editorView
            view.wordWrap = false
            // A resize cancels any pending hold. Start after the new tab is laid out.
            view.doOnPreDraw { laidOut.countDown() }
            view.invalidate()
        }
        assertTrue(laidOut.await(5, TimeUnit.SECONDS))
        val excerptReady = CountDownLatch(1)
        scenario.onActivity { a ->
            val view = a.editorView
            view.navigation.configure(true, false)
            view.navigation.insets(0, 0)
            val time = android.os.SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN,
                view.width - 30f, 40f, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
            view.postOnAnimation(object : Runnable {
                override fun run() {
                    if (view.navigation.excerpt != null) excerptReady.countDown()
                    else if (view.isAttachedToWindow) view.postOnAnimation(this)
                }
            })
        }
        assertTrue("No scrubber excerpt", excerptReady.await(5, TimeUnit.SECONDS))
        scenario.onActivity { a ->
            val view = a.editorView
            assertEquals(0, view.navigation.targetLine)
            assertEquals(101, view.navigation.excerpt!!.length)
            view.navigation.cancel()
            assertNull(view.navigation.excerpt)
            assertFalse(view.selectionManager.hasSelection)
        }
    }

    @Test fun giantRecordFallsBackToPlainTextAndNextLineStillHighlights() {
        val ready = CountDownLatch(1)
        DocumentWrapper.fromText("fn ".repeat(100000) + "\nfn next() {}").use { doc ->
            doc.setLanguage("Rust")
            val viewport = SyntaxViewport { ready.countDown() }
            try {
                instrumentation.runOnMainSync { assertTrue(viewport.lines(doc, 0, 1).isEmpty()) }
                assertTrue(ready.await(5, TimeUnit.SECONDS))
                instrumentation.runOnMainSync {
                    val tokens = viewport.lines(doc, 0, 1)
                    assertTrue(tokens[0].isNullOrEmpty())
                    assertTrue(tokens[1]!!.isNotEmpty())
                }
            } finally {
                instrumentation.runOnMainSync { viewport.close() }
            }
        }
    }

    @Test fun rapidScrollLanguageEditAndCloseDiscardStaleColors() {
        val ready = CountDownLatch(1)
        val text = "/*\n" + "fn example() {}\n".repeat(20000)
        DocumentWrapper.fromText(text).use { doc ->
            doc.setLanguage("Rust")
            val published = mutableListOf<IntRange>()
            val viewport = SyntaxViewport {
                published.add(it)
                ready.countDown()
            }
            try {
                instrumentation.runOnMainSync {
                    // No result can publish until this UI event returns.
                    for (line in listOf(19990, 2, 13000, 800, 9000)) {
                        assertTrue(viewport.lines(doc, line, line + 5).isEmpty())
                    }
                    doc.delete(0, 2)
                    doc.setLanguage("Python")
                    assertTrue(viewport.lines(doc, 100, 105).isEmpty())
                    doc.setLanguage("Rust")
                    assertTrue(viewport.lines(doc, 4500, 4510).isEmpty())
                }
                assertTrue(ready.await(10, TimeUnit.SECONDS))
                instrumentation.runOnMainSync {
                    assertEquals(listOf(4500..4510), published)
                    val cached = viewport.lines(doc, 4500, 4510)
                    assertTrue(cached.size <= 140)
                    val expected = doc.getVisibleTokens(4500, 4510)
                    assertTrue(expected[4500]!!.isNotEmpty())
                    for ((line, spans) in expected) assertEquals(spans, cached[line])
                    doc.undo()
                    assertTrue(viewport.lines(doc, 4500, 4510).isEmpty())
                    doc.redo()
                    assertTrue(viewport.lines(doc, 4500, 4510).isEmpty())
                    doc.setLanguage("Plain Text")
                    assertTrue(viewport.lines(doc, 4500, 4510).isEmpty())
                    doc.setLanguage("Rust")
                    viewport.lines(doc, 19990, 19999)
                    doc.close()
                }
            } finally {
                instrumentation.runOnMainSync { viewport.close() }
            }
            assertEquals(1, published.size)
        }
    }

    @Test fun incrementalRowsMatchCompleteLayout() {
        DraftStore(instrumentation.targetContext).clearAllDrafts()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val view = a.editorView
                val doc = view.document!!
                doc.insert(0, "a\r\nb\n" + "😀body ".repeat(40) + "\nend")
                view.wordWrap = true
                fun checkRows() {
                    view.onTextOrSelectionChanged()
                    val layout = view.wrapLayout!!
                    val expected = doc.getWrappedLineCounts(layout.maxCols)
                    assertArrayEquals(expected, layout.lineRowCounts)
                    var row = 0
                    for (line in expected.indices) {
                        assertEquals(row, layout.lineStartRows[line])
                        assertEquals(line, layout.getLogicalLineForVisualRow(row).first)
                        row += expected[line]
                    }
                    assertEquals(row, layout.totalVisualRows)
                }
                checkRows()
                doc.insert(2, "x")
                checkRows()
                doc.delete(2, 1)
                checkRows()
                doc.insert(0, "y".repeat(400))
                checkRows()
                doc.insert(17, "\r\n\nabc\n")
                checkRows()
                doc.delete(6, 370)
                checkRows()
                doc.insert(doc.getUtf16Length(), "\n")
                checkRows()
                doc.undo()
                checkRows()
                doc.redo()
                checkRows()
                doc.delete(0, doc.getUtf16Length())
                checkRows()
            }
        }
    }
}
