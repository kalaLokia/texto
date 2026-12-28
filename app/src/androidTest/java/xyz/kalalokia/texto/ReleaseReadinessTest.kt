package xyz.kalalokia.texto

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.core.view.descendants
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import xyz.kalalokia.texto.data.ReaderPreferences
import xyz.kalalokia.texto.data.ReaderSpacing
import xyz.kalalokia.texto.data.SettingsStore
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
            var details = ""
            while (!rendered && SystemClock.elapsedRealtime() < deadline) {
                val done = CountDownLatch(1)
                scenario.onActivity { a ->
                    val view = a.readerWebView ?: run { done.countDown(); return@onActivity }
                    assertTrue(view.settings.blockNetworkLoads)
                    if (view.settings.javaScriptEnabled && view.progress == 100) {
                        view.evaluateJavascript("""
                            (!!document.querySelector('pre.mermaid svg') &&
                            document.querySelectorAll('.diagram-error-msg').length === 1 &&
                            document.querySelectorAll('svg').length === 1 &&
                            !document.querySelector('svg .error-text') &&
                            !document.querySelector('.diagram-error details').open &&
                            document.querySelector('.diagram-error pre').textContent.includes('invalid diagram') &&
                            document.body.innerText.includes('Last paragraph')) || document.body.innerText.slice(0, 500)
                        """.trimIndent()) {
                            details = it
                            rendered = it == "true"
                            done.countDown()
                        }
                    } else done.countDown()
                }
                assertTrue(done.await(3, TimeUnit.SECONDS))
                if (!rendered) SystemClock.sleep(75)
            }
            assertTrue("Expected an offline SVG and a readable diagram error: $details", rendered)
            val controls = java.util.concurrent.CompletableFuture<String>()
            scenario.onActivity { a ->
                a.readerWebView!!.evaluateJavascript("""
                    (() => {
                        const svg = document.querySelector('pre.mermaid svg');
                        const buttons = document.querySelectorAll('.diagram button');
                        const width = svg.getBoundingClientRect().width;
                        buttons[2].click();
                        if (svg.getBoundingClientRect().width <= width) return 'zoom in';
                        buttons[1].click();
                        if (svg.getBoundingClientRect().width !== width) return 'reset';
                        buttons[0].click();
                        if (svg.getBoundingClientRect().width >= width) return 'zoom out';
                        const source = document.querySelector('.diagram-error details');
                        source.querySelector('summary').click();
                        if (!source.open || source.querySelector('pre').textContent !== 'invalid diagram\n') return 'source';
                        source.querySelector('summary').click();
                        return !source.open && svg.isConnected && document.body.scrollWidth <= innerWidth;
                    })()
                """.trimIndent()) { controls.complete(it) }
            }
            assertEquals("true", controls.get(5, TimeUnit.SECONDS))
            scenario.onActivity { a ->
                val source = a.tabManager.activeTab!!
                val page = a.readerWebView!!
                a.closeMarkdownReader()
                a.openMarkdownReader()
                assertSame(page, a.readerWebView)
                assertTrue(a.findViewById<View>(R.id.btnReaderFind).isEnabled)
                a.findViewById<View>(R.id.btnReaderContents).performClick()
                a.btnReaderClose.performClick()
                assertTrue(a.readerWebView!!.settings.javaScriptEnabled)
                a.findViewById<View>(R.id.btnReaderFind).performClick()
                val dock = a.findViewById<ViewGroup>(R.id.readerFindDock)
                dock.descendants.filterIsInstance<EditText>().single().setText("paragraph")
                val other = a.tabManager.createNewTab("other.md", "No headings")
                assertFalse(a.isReaderOpen)
                assertSame(other.document, a.editorView.document)
                assertFalse(dock.descendants.any { it is EditText })
                a.openMarkdownReader()
                assertFalse(a.findViewById<View>(R.id.btnReaderContents).isShown)
                a.closeMarkdownReader()
                assertEquals(text, source.document.getTextSlice(0, text.length))
            }
        }
    }

    @Test fun cachedReaderTracksEachAppearancePreferenceIndependently() {
        val settings = SettingsStore(context)
        val original = settings.readerPreferences
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    a.tabManager.createNewTab("style.md", "~~~text\n" + "x".repeat(500) + "\n~~~")
                }
                fun checkPage(prefs: ReaderPreferences) {
                    settings.readerPreferences = prefs
                    scenario.onActivity { it.openMarkdownReader() }
                    val deadline = SystemClock.elapsedRealtime() + 8000
                    var ready = false
                    while (!ready && SystemClock.elapsedRealtime() < deadline) {
                        scenario.onActivity { ready = it.findViewById<View>(R.id.btnReaderFind).isEnabled }
                        if (!ready) SystemClock.sleep(40)
                    }
                    assertTrue(ready)
                    val result = java.util.concurrent.CompletableFuture<String>()
                    scenario.onActivity { a ->
                        val page = a.readerWebView!!
                        assertFalse(page.settings.javaScriptEnabled)
                        page.settings.javaScriptEnabled = true
                        page.evaluateJavascript("""
                            (() => {
                                const style = getComputedStyle(document.body);
                                const code = document.querySelector('.code pre');
                                return parseFloat(style.fontSize) === ${prefs.size} &&
                                    Math.abs(parseFloat(style.lineHeight) / parseFloat(style.fontSize) - ${prefs.spacing.multiplier}) < .01 &&
                                    (style.backgroundColor === 'rgb(0, 0, 0)') === ${prefs.theme == "amoled"} &&
                                    (code.scrollWidth <= code.clientWidth) === ${prefs.wrap} &&
                                    code.textContent.trim().length === 500;
                            })()
                        """.trimIndent()) { result.complete(it) }
                        page.settings.javaScriptEnabled = false
                    }
                    assertEquals(prefs.toString(), "true", result.get(5, TimeUnit.SECONDS))
                    scenario.onActivity { it.closeMarkdownReader() }
                }
                val prefs = ReaderPreferences("light")
                checkPage(prefs)
                checkPage(prefs.copy(wrap = true))
                checkPage(prefs.copy(wrap = true, spacing = ReaderSpacing.COMPACT))
                checkPage(prefs.copy(wrap = true, spacing = ReaderSpacing.COMPACT, size = 21))
                checkPage(ReaderPreferences("amoled", 21, ReaderSpacing.COMPACT, true))
            }
        } finally {
            settings.readerPreferences = original
        }
    }

    @Test fun closingFocusedEditorReleasesBlinkCallback() {
        lateinit var editor: xyz.kalalokia.texto.editor.EditorView
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                editor = a.editorView
                assertTrue(editor.requestFocus())
                editor.insertTextAtCursor("blink")
                assertTrue(editor.hasPendingCursorBlink)
            }
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            assertFalse(editor.isAttachedToWindow)
            assertFalse(editor.hasPendingCursorBlink)
        }
    }

    @Test fun readerAcceptsExactlyFiveMiBAndRejectsOneMoreByte() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val tab = a.tabManager.createNewTab("large.md", ("a".repeat(1023) + "\n").repeat(5120))
                assertEquals(5L * 1024 * 1024, tab.document.getByteLength())
                repeat(3) {
                    a.openMarkdownReader()
                    assertTrue(a.isReaderOpen)
                    a.closeMarkdownReader()
                }
                tab.document.insert(tab.document.getUtf16Length(), "!")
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
                assertEquals("3 chars · 1 line", pos.text.toString())
                val text = "👩🏽‍💻e\u0301\r\n"
                tab.document.insert(0, text)
                v.selectionManager.setCursor(text.length - 2, tab.document.getUtf16Length())
                v.onTextOrSelectionChanged()
                assertEquals("Ln 1, Col 3", pos.text.toString())
                v.selectionManager.setSelection(text.length, 0, tab.document.getUtf16Length())
                v.onTextOrSelectionChanged()
                assertEquals("3 chars · 1 line", pos.text.toString())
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
                if (all) scenario.confirmReplacement() else scenario.awaitSearch()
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
    @Test fun draftConversionIsExplicitAndRejectsLossyEncoding() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val doc = a.tabManager.createNewTab(initialText = "😀").document
                a.showEncodingSheet()
                val sheet = a.currentBottomSheet!!
                assertEquals(android.view.View.GONE, sheet.findViewById<android.view.View>(R.id.btnSegReopen)!!.visibility)
                sheet.findViewById<android.view.View>(R.id.rowEncLatin1)!!.performClick()
                assertFalse(doc.isModified())
                sheet.findViewById<android.view.View>(R.id.btnApplyEncoding)!!.performClick()
            }
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val doc = a.editorView.validDocument!!
                assertFalse(doc.isModified())
                assertEquals("UTF-8", doc.getEncoding())
                a.showEncodingSheet()
                val sheet = a.currentBottomSheet!!
                sheet.findViewById<android.view.View>(R.id.rowEncUtf16Le)!!.performClick()
                assertEquals("UTF-8", doc.getEncoding())
                sheet.findViewById<android.view.View>(R.id.btnApplyEncoding)!!.performClick()
                assertEquals("UTF-16LE", doc.getEncoding())
                assertTrue(doc.isModified())
                assertEquals("😀", doc.getTextSlice(0, 2))
                assertEquals(1, doc.fileStyle and 1)
            }
        }
    }

    @Test fun formatDefaultsOnlyAffectNewDocumentsAndTypedEnter() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val settings = a.settingsStore
                val oldEncoding = settings.defaultEncoding
                val oldEnding = settings.defaultLineEnding
                try {
                    val existing = a.tabManager.createNewTab(initialText = "one\ntwo").document
                    settings.defaultEncoding = "UTF-16BE"
                    settings.defaultLineEnding = "CRLF"
                    val fresh = a.tabManager.createNewTab().document
                    assertFalse(fresh.isModified())
                    assertEquals("UTF-16BE", fresh.getEncoding())
                    assertEquals("CRLF", fresh.endingLabel)
                    a.editorView.onCreateInputConnection(android.view.inputmethod.EditorInfo())!!.commitText("\n", 1)
                    assertEquals("\r\n", fresh.getTextSlice(0, 2))
                    assertEquals("UTF-8", existing.getEncoding())
                    assertEquals("LF", existing.endingLabel)
                    assertEquals("CR", a.tabManager.createNewTab(initialText = "a\rb").document.endingLabel)
                } finally {
                    settings.defaultEncoding = oldEncoding
                    settings.defaultLineEnding = oldEnding
                }
            }
        }
    }

    @Test fun compactStatusRetainsMixedAndOpensDocumentFormat() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.createNewTab(initialText = "a\nb\rc")
                val bar = a.findViewById<android.view.View>(R.id.statusBar)
                bar.measure(android.view.View.MeasureSpec.makeMeasureSpec((200 * a.resources.displayMetrics.density).toInt(), android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED))
                val format = a.findViewById<TextView>(R.id.tvStatusFormat)
                assertEquals(android.view.View.VISIBLE, format.visibility)
                assertTrue(format.text.contains("Mixed"))
                format.performClick()
                assertEquals("Mixed", a.currentBottomSheet!!.findViewById<TextView>(R.id.tvDocLineEndingValue)!!.text.toString())
            }
        }
    }

    @Test fun fileInfoCountsOnlyOnExpansionAndPreservesSelection() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val tab = a.tabManager.createNewTab(initialText = "a\r\nb\rc\n")
                a.editorView.selectionManager.setSelection(6, 1, 7)
                a.findViewById<android.view.View>(R.id.btnMore).performClick()
                a.lastOverflowPopupView!!.findViewById<android.view.View>(R.id.menuFileInfo).performClick()
                assertNull(tab.document.cachedStatistics())
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                val sheet = a.currentBottomSheet!!
                assertNull(a.editorView.validDocument!!.cachedStatistics())
                assertEquals("4", sheet.findViewById<TextView>(R.id.infoLines)!!.text.toString())
                assertEquals("…", sheet.findViewById<TextView>(R.id.infoWords)!!.text.toString())
                assertNull(sheet.findViewById<TextView>(R.id.infoLocation))
                assertFalse(sheet.findViewById<TextView>(R.id.infoSize)!!.isShown)
                sheet.findViewById<TextView>(R.id.infoToggle)!!.performClick()
            }
            val deadline = SystemClock.elapsedRealtime() + 5000
            var ready = false
            while (!ready && SystemClock.elapsedRealtime() < deadline) {
                scenario.onActivity { ready = it.editorView.validDocument!!.cachedStatistics() != null }
                if (!ready) SystemClock.sleep(25)
            }
            scenario.onActivity { a ->
                val sheet = a.currentBottomSheet!!
                assertEquals("3", sheet.findViewById<TextView>(R.id.infoWords)!!.text.toString())
                assertEquals("6", sheet.findViewById<TextView>(R.id.infoCharacters)!!.text.toString())
                assertEquals("LF 1 · CRLF 1 · CR 1", sheet.findViewById<TextView>(R.id.infoEndings)!!.text.toString())
                assertEquals("Yes", sheet.findViewById<TextView>(R.id.infoFinalNewline)!!.text.toString())
                assertFalse(sheet.findViewById<TextView>(R.id.infoModified)!!.isShown)
                sheet.findViewById<TextView>(R.id.infoToggle)!!.performClick()
                sheet.dismiss()
            }
            scenario.onActivity { a ->
                assertEquals(6, a.editorView.selectionManager.start)
                assertEquals(1, a.editorView.selectionManager.end)
                assertFalse(a.tabManager.activeTab!!.isModified)
            }
        }
    }

    @Test fun fileInfoUsesStoredBytesAndLastConfirmedPrivateTextTime() {
        val file = java.io.File.createTempFile("info", ".txt", context.cacheDir)
        try {
            file.writeText("abc")
            assertTrue(file.setLastModified(1600000000000L))
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                lateinit var id: String
                scenario.onActivity { a ->
                    val tab = a.tabManager.createNewTab("example", "abc", android.net.Uri.fromFile(file))
                    tab.document.insert(3, " longer")
                    id = tab.id
                    a.retryRecovery(tab)
                }
                store.awaitIdle()
                val confirmed = requireNotNull(store.recovery(id).time)
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    tab.cursorOffset = 1
                    a.draftStore.saveDraft(tab)
                }
                store.awaitIdle()
                assertEquals(confirmed, store.recovery(id).time)
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    a.showFileInfo(tab)
                    a.draftStore.beforePublish = { throw java.io.IOException("Full") }
                    tab.document.insert(0, "!")
                    a.retryRecovery(tab)
                }
                store.awaitIdle()
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    a.draftStore.beforePublish = {}
                    val sheet = a.currentBottomSheet!!
                    fun value(id: Int) = sheet.findViewById<TextView>(id)!!.text.toString()
                    val dates = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.MEDIUM)
                    assertEquals("3 bytes", value(R.id.infoSize))
                    assertEquals(dates.format(java.util.Date(file.lastModified())), value(R.id.infoModified))
                    assertTrue(value(R.id.infoRecovery).contains("Recovery failed"))
                    assertTrue(value(R.id.infoRecovery).contains(dates.format(java.util.Date(confirmed))))
                    assertTrue(value(R.id.infoSummary).contains("Unsaved"))
                    assertEquals(file.parentFile!!.absolutePath, value(R.id.infoLocation))
                    assertEquals("abc", file.readText())
                }
            }
        } finally {
            file.delete()
        }
    }

    @Test fun inactiveTabFileInfoKeepsOpaqueUriAndDoesNotSwitchTabs() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            val uri = android.net.Uri.parse("content://xyz.kalalokia.unknown/document/opaque%2F123")
            scenario.onActivity { a ->
                val tab = a.tabManager.createNewTab("locked.txt", "read only", uri, isReadOnly = true)
                a.tabManager.createNewTab("active")
                a.showTabSwitcher()
                a.showFileInfo(tab)
            }
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val sheet = a.currentBottomSheet!!
                val path = sheet.findViewById<TextView>(R.id.infoLocation)!!
                assertEquals("External file", path.text.toString())
                path.performClick()
                assertEquals(uri.toString(), path.text.toString())
                assertTrue(path.maxLines > 1)
                assertTrue(sheet.findViewById<TextView>(R.id.infoSize)!!.text.isNullOrEmpty())
                assertTrue(sheet.findViewById<TextView>(R.id.infoModified)!!.text.isNullOrEmpty())
                assertEquals("active", a.tabManager.activeTab!!.title)
                sheet.dismiss()
            }
        }
    }
}
