package xyz.kalalokia.texto

import android.content.Intent
import android.os.SystemClock
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import xyz.kalalokia.texto.data.CloseAction
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.ui.MainActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ReleaseReadinessTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = DraftStore(context)

    @Before fun reset() = store.clearAllDrafts()

    @Test fun shareStartsInViewModeAndPreservesUnicode() {
        val text = "Shared 😀\nsecond line"
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                assertFalse(a.editorView.isEditable)
                val doc = a.editorView.document!!
                assertEquals(text, doc.getTextSlice(0, doc.getUtf16Length()))
                val shared = a.tabManager.activeTab!!
                assertTrue(a.tabManager.checkCloseAction(shared) is CloseAction.PromptSaveAs)
                assertFalse(a.tabManager.closeTab(shared))
                a.switchToEditMode()
                assertTrue(a.editorView.isEditable)
            }
        }
    }

    @Test fun fiveTabsKeepOrderActiveIdentityAndEditsAfterRestart() {
        var order = listOf<String>()
        var active = ""
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val tabs = a.tabManager
                repeat(5) { index ->
                    val tab = if (index == 0) tabs.activeTab!! else tabs.createNewTab()
                    tab.document.insert(0, "note $index 😀")
                    a.editorView.onTextOrSelectionChanged()
                }
                active = tabs.activeTab!!.id
                assertTrue(tabs.moveTab(4, 1))
                assertTrue(tabs.moveTab(3, 0))
                assertEquals(active, tabs.activeTab!!.id)
                order = tabs.tabs.map { it.id }
            }
            SystemClock.sleep(650)
            store.awaitIdle()
        }
        store.awaitIdle()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val tabs = a.tabManager
                assertEquals(order, tabs.tabs.map { it.id })
                assertEquals(active, tabs.activeTab!!.id)
                assertEquals(listOf(2, 0, 4, 1, 3).map { "note $it 😀" }, tabs.tabs.map { it.document.getLine(0) })
                tabs.forceCloseTab(tabs.tabs.first())
                assertEquals(active, tabs.activeTab!!.id)
                assertSame(tabs.activeTab!!.document, a.editorView.document)
            }
        }
    }

    @Test fun offlineDiagramsAndInvalidSourceRenderTogether() {
        val text = "# Local\n\n~~~mermaid\ngraph TD\nA-->B\n~~~\n\n~~~mermaid\ninvalid diagram\n~~~\n\nLast paragraph"
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.createNewTab("local.md", text)
                a.openMarkdownReader()
            }
            val deadline = SystemClock.elapsedRealtime() + 15000
            var rendered = false
            while (!rendered && SystemClock.elapsedRealtime() < deadline) {
                val done = CountDownLatch(1)
                scenario.onActivity { a ->
                    val view = a.readerWebView!!
                    assertTrue(view.settings.blockNetworkLoads)
                    if (view.settings.javaScriptEnabled && view.progress == 100) {
                        view.evaluateJavascript("""
                            !!document.querySelector('pre.mermaid svg') &&
                            document.querySelectorAll('.diagram-error-msg').length === 1 &&
                            document.querySelectorAll('svg').length === 1 &&
                            !document.querySelector('svg .error-text') &&
                            document.body.innerText.includes('invalid diagram') &&
                            document.body.innerText.includes('Last paragraph')
                        """.trimIndent()) {
                            rendered = it == "true"
                            done.countDown()
                        }
                    } else done.countDown()
                }
                assertTrue(done.await(3, TimeUnit.SECONDS))
                if (!rendered) SystemClock.sleep(75)
            }
            assertTrue("Expected an offline SVG and a readable diagram error", rendered)
            scenario.onActivity { a ->
                a.closeMarkdownReader()
                assertEquals(text, a.editorView.document!!.getTextSlice(0, text.length))
            }
        }
    }

    @Test fun readerRejectsOneByteOverLimitWithoutChangingText() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val tab = a.tabManager.createNewTab("large.md", ("a".repeat(1023) + "\n").repeat(5120) + "!")
                assertEquals(5L * 1024 * 1024 + 1, tab.document.getByteLength())
                a.openMarkdownReader()
                assertFalse(a.isReaderOpen)
                assertSame(tab.document, a.editorView.document)
                assertEquals("!", tab.document.getLine(5120))
            }
        }
    }

    @Test fun statusFollowsEditsSelectionAndTabRestore() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val v = a.editorView
                val tab = a.tabManager.activeTab!!
                val pos = a.findViewById<TextView>(R.id.tvStatusPos)
                tab.document.insert(0, "a\rbcd")
                tab.document.setLineEnding("CR")
                v.selectionManager.setCursor(5, 5)
                v.onTextOrSelectionChanged()
                assertEquals("Ln 2, Col 4", pos.text.toString())
                assertEquals("CR", a.findViewById<TextView>(R.id.tvStatusLineEnding).text.toString())
                a.tabManager.createNewTab()
                a.tabManager.selectTab(tab)
                assertEquals("Ln 2, Col 4", pos.text.toString())
                v.selectionManager.setSelection(2, 5, 5)
                v.onTextOrSelectionChanged()
                assertEquals("3 chars selected", pos.text.toString())
            }
        }
    }

    @Test fun shorterReplacementDoesNotLeaveUnrelatedTextSelected() {
        for (all in listOf(false, true)) {
            store.clearAllDrafts()
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    a.tabManager.activeTab!!.document.insert(0, "developer notes")
                    a.showFindBar(true)
                    a.findViewById<EditText>(R.id.etFindQuery).setText("developer")
                    a.findViewById<EditText>(R.id.etReplaceQuery).setText("dev")
                }
                scenario.awaitSearch()
                scenario.onActivity { a ->
                    assertTrue(a.editorView.selectionManager.hasSelection)
                    if (all) a.replaceAllMatches() else a.replaceActive()
                }
                scenario.awaitSearch()
                scenario.onActivity { a ->
                    a.hideFindBar()
                    assertFalse(a.editorView.selectionManager.hasSelection)
                    val doc = a.editorView.document!!
                    assertEquals("dev notes", doc.getLine(0))
                    doc.undo()
                    assertEquals("developer notes", doc.getLine(0))
                }
            }
        }
    }
}
