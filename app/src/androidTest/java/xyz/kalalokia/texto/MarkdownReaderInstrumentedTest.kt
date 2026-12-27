package xyz.kalalokia.texto

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.ListView
import android.widget.EditText
import androidx.core.view.descendants
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.data.Tab
import xyz.kalalokia.texto.ui.MainActivity
import xyz.kalalokia.texto.ui.evaluateReaderScript
import xyz.kalalokia.texto.data.ReaderPreferences
import xyz.kalalokia.texto.data.ReaderSpacing
import xyz.kalalokia.texto.data.SettingsStore
import android.view.inspector.WindowInspector
import androidx.test.filters.SdkSuppress

@RunWith(AndroidJUnit4::class)
class MarkdownReaderInstrumentedTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        DraftStore(context).clearAllDrafts()
    }

    private fun ActivityScenario<MainActivity>.until(attempts: Int = 200, condition: (MainActivity) -> Boolean) {
        repeat(attempts) {
            var ready = false
            onActivity { ready = condition(it) }
            if (ready) return
            Thread.sleep(40)
        }
        fail("Reader condition timed out")
    }

    @Test fun fiveMiBArticleFinishesLoadingAfterCancelledOpen() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val line = "a short sentence. ".repeat(56) + "end paragraph.\n\n"
                val tab = a.tabManager.createNewTab("limit.md", line.repeat(5120))
                assertEquals(5L * 1024 * 1024, tab.document.getByteLength())
                a.openMarkdownReader()
                a.closeMarkdownReader()
                a.openMarkdownReader()
            }
            scenario.until(attempts = 750) {
                it.findViewById<View>(R.id.btnReaderFind).isEnabled &&
                    (it.readerWebView?.contentHeight ?: 0) > 1000
            }
            scenario.onActivity { a ->
                assertTrue(a.isReaderOpen)
                assertFalse(a.findViewById<View>(R.id.tvReaderPlaceholder).isShown)
                a.closeMarkdownReader()
                assertEquals(5L * 1024 * 1024, a.editorView.document!!.getByteLength())
            }
        }
    }

    @Test fun switchingDocumentsWithinDiagramCacheWindowUsesFreshWebView() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.createNewTab("first.md", "# Private\n\n~~~mermaid\ngraph TD\nA-->B\n~~~")
                a.openMarkdownReader()
            }
            scenario.until { it.findViewById<View>(R.id.btnReaderFind).isEnabled }
            scenario.onActivity { a ->
                val previous = a.readerWebView!!
                a.closeMarkdownReader()
                a.tabManager.createNewTab("second.md", "Second article")
                // Same UI turn, before the 15-second expiry can run.
                assertSame(previous, a.readerWebView)
                a.openMarkdownReader()
                assertNotSame(previous, a.readerWebView)
                assertNull(previous.parent)
            }
            scenario.until { it.findViewById<View>(R.id.btnReaderFind).isEnabled }
            val result = java.util.concurrent.CompletableFuture<String>()
            scenario.onActivity { a ->
                assertEquals("second.md", a.tvReaderTitle.text.toString())
                a.readerWebView!!.evaluateReaderScript("document.body.innerText.trim()") {
                    result.complete(it)
                }
            }
            assertEquals("\"Second article\"", result.get(5, java.util.concurrent.TimeUnit.SECONDS))
        }
    }

    @Test fun immediateBackCancelsDeferredWebViewStartup() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.createNewTab("cold.md", "# First")
                a.openMarkdownReader()
                assertTrue(a.btnReaderClose.isShown)
                assertNull(a.readerWebView)
                a.btnReaderClose.performClick()
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                assertFalse(a.isReaderOpen)
                assertNull(a.readerWebView)
            }
        }
    }

    @Test fun tappingCopyKeepsWrappedCodeAndWhitespaceIntact() {
        val store = SettingsStore(context)
        val wrap = store.readerWrap
        val code = "  if (a < b && c > d) {\n\tprintln(\"😀\")  \n}\n" + "word ".repeat(80) + "\n"
        try {
            store.readerWrap = true
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    a.tabManager.createNewTab("sample.md", "~~~kotlin\n" + code + "~~~\n\n~~~\nother\n~~~")
                    a.openMarkdownReader()
                }
                scenario.until { it.findViewById<View>(R.id.btnReaderFind).isEnabled }
                val point = java.util.concurrent.CompletableFuture<String>()
                scenario.onActivity { a ->
                    a.getSystemService(android.content.ClipboardManager::class.java)
                        .setPrimaryClip(android.content.ClipData.newPlainText("Test", "before copy"))
                    a.readerWebView!!.evaluateReaderScript("""
                        (() => {
                            const tools = document.querySelector('.block-tools');
                            if (tools.querySelector('span').textContent !== 'kotlin') return null;
                            const r = tools.querySelector('a').getBoundingClientRect();
                            return [(r.left + r.width/2)*devicePixelRatio, (r.top + r.height/2)*devicePixelRatio];
                        })()
                    """.trimIndent()) { point.complete(it) }
                }
                val xy = org.json.JSONArray(point.get(5, java.util.concurrent.TimeUnit.SECONDS))
                scenario.onActivity { a ->
                    val view = a.readerWebView!!
                    val down = android.os.SystemClock.uptimeMillis()
                    for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                        val event = android.view.MotionEvent.obtain(down, down + action * 40, action,
                            xy.getDouble(0).toFloat(), xy.getDouble(1).toFloat(), 0)
                        view.dispatchTouchEvent(event)
                        event.recycle()
                    }
                }
                scenario.until { a ->
                    a.getSystemService(android.content.ClipboardManager::class.java)
                        .primaryClip?.getItemAt(0)?.text?.toString() == code
                }
                scenario.onActivity {
                    assertFalse(it.readerWebView!!.settings.javaScriptEnabled)
                    assertTrue(it.readerWebView!!.settings.blockNetworkLoads)
                }
            }
        } finally {
            store.readerWrap = wrap
        }
    }

    @Test fun externalLinkUsesSystemIntentWithoutNavigatingReader() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val filter = android.content.IntentFilter(android.content.Intent.ACTION_VIEW).apply {
            addDataScheme("https")
            addDataAuthority("example.invalid", null)
        }
        val monitor = instrumentation.addMonitor(filter, null, true)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    a.tabManager.createNewTab("link.md", "[Open](https://example.invalid/reader)")
                    a.openMarkdownReader()
                }
                scenario.until { it.findViewById<View>(R.id.btnReaderFind).isEnabled }
                var articleUrl: String? = null
                scenario.onActivity { a ->
                    articleUrl = a.readerWebView!!.url
                    a.readerWebView!!.evaluateReaderScript("document.querySelector('a').click()") {}
                }
                scenario.until { monitor.hits == 1 }
                scenario.onActivity { a ->
                    assertTrue(a.isReaderOpen)
                    assertEquals(articleUrl, a.readerWebView!!.url)
                    assertTrue(a.readerWebView!!.settings.blockNetworkLoads)
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test fun bottomControlsSurviveRotationAndDetachOnSwitch() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            val ime = WindowInsetsCompat.Type.ime()
            val software = android.provider.Settings.Secure.getInt(
                context.contentResolver, "show_ime_with_hard_keyboard", 0
            ) == 1
            scenario.onActivity { a ->
                a.tabManager.createNewTab("rotate.md", "# River\n\nTrail\n\n## Map")
                a.openMarkdownReader()
            }
            scenario.until { it.findViewById<View>(R.id.btnReaderContents).isShown }
            scenario.onActivity { a ->
                a.findViewById<View>(R.id.btnReaderContents).performClick()
                a.findViewById<View>(R.id.btnReaderFind).performClick()
                a.findViewById<ViewGroup>(R.id.readerFindDock).descendants
                    .filterIsInstance<EditText>().single().setText("Trail")
            }
            scenario.until { a ->
                val dock = a.findViewById<View>(R.id.readerFindDock)
                val inset = ViewCompat.getRootWindowInsets(dock)!!
                (!software || inset.isVisible(ime)) && dock.height > 0 &&
                    a.readerContainer.height <= a.window.decorView.height - inset.getInsets(ime).bottom
            }
            scenario.onActivity { it.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            scenario.until { it.readerContainer.width > it.readerContainer.height && it.readerContainer.width > it.resources.displayMetrics.density * 500 }
            scenario.onActivity { a ->
                val dock = a.findViewById<ViewGroup>(R.id.readerFindDock)
                assertEquals("Trail", dock.descendants.filterIsInstance<EditText>().single().text.toString())
                assertTrue(a.tvReaderTitle.isShown)
                a.findViewById<View>(R.id.btnReaderContents).performClick()
                assertEquals(0, dock.childCount)
                val other = a.tabManager.createNewTab("other.txt", "unchanged")
                assertFalse(a.isReaderOpen)
                assertSame(other.document, a.editorView.document)
                a.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    @Test fun contentsJumpsByHeadingIndexAndBackDismissesOutlineFirst() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            val filler = "paragraph\n\n".repeat(80)
            scenario.onActivity { a ->
                val tab = a.tabManager.createNewTab("outline.md", "# **Same**\n\n" + filler)
                tab.document.insert(tab.document.getUtf16Length(), "### Same\n\n" + filler)
                a.openMarkdownReader()
            }
            fun outline(a: MainActivity) = a.readerContentContainer.descendants.filterIsInstance<ListView>().firstOrNull()
            scenario.until { it.findViewById<View>(R.id.btnReaderContents).isShown }
            scenario.onActivity { it.findViewById<View>(R.id.btnReaderContents).performClick() }
            scenario.until { (outline(it)?.getChildAt(1) as? TextView)?.text == "Same" }
            scenario.onActivity { a ->
                val list = outline(a)!!
                assertTrue(list.height < a.readerContentContainer.height)
                assertTrue(a.tvReaderTitle.isShown)
                assertEquals("Same", (list.getChildAt(0) as TextView).text)
                assertTrue(list.getChildAt(1).paddingStart > list.getChildAt(0).paddingStart)
                list.performItemClick(list.getChildAt(1), 1, 1L)
            }
            scenario.until { outline(it) == null && it.readerWebView!!.scrollY > 0 }
            scenario.onActivity { a ->
                assertFalse(a.readerWebView!!.settings.javaScriptEnabled)
                a.findViewById<View>(R.id.btnReaderContents).performClick()
            }
            scenario.until { (outline(it)?.getChildAt(1) as? TextView)?.text == "Same" }
            scenario.onActivity { a ->
                assertEquals(a.getEffectiveReaderTheme().accent, (outline(a)!!.getChildAt(1) as TextView).currentTextColor)
                a.onBackPressedDispatcher.onBackPressed()
                assertTrue(a.isReaderOpen)
                assertNull(outline(a))
                a.btnReaderClose.performClick()
                assertFalse(a.isReaderOpen)
            }
        }
    }

    @Test fun findSearchesOnlyRenderedTextInProtectedHeadingFreePage() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            val doc = DocumentWrapper.fromText("[Trail](https://example.org/hidden) **TRAIL**")
            doc.setReadOnly(true)
            scenario.onActivity { a ->
                a.tabManager.addTab(Tab(document = doc, title = "protected.md", isReadOnly = true), makeActive = true)
                a.openMarkdownReader()
            }
            fun controls(a: MainActivity) = a.findViewById<ViewGroup>(R.id.readerFindDock).descendants
            fun count(a: MainActivity) = controls(a).filterIsInstance<TextView>()
                .first { it.contentDescription == "Match count" }.text.toString()
            scenario.until { it.findViewById<View>(R.id.btnReaderFind).isEnabled }
            scenario.onActivity { a ->
                assertFalse(a.findViewById<View>(R.id.btnReaderContents).isShown)
                a.findViewById<View>(R.id.btnReaderFind).performClick()
                controls(a).filterIsInstance<EditText>().first().setText("trail")
            }
            scenario.until { count(it) == "1/2" }
            scenario.onActivity { a ->
                val dock = a.findViewById<View>(R.id.readerFindDock)
                assertTrue(a.tvReaderTitle.isShown)
                assertTrue(a.btnReaderTheme.isShown)
                assertEquals(a.readerContentContainer.bottom, dock.top)
                assertEquals(a.readerContainer.height, dock.bottom)
                controls(a).first { it.contentDescription == "Next match" }.performClick()
            }
            scenario.until { count(it) == "2/2" }
            scenario.onActivity { a -> controls(a).first { it.contentDescription == "Previous match" }.performClick() }
            scenario.until { count(it) == "1/2" }
            scenario.onActivity { a -> controls(a).filterIsInstance<EditText>().first().setText("hidden") }
            scenario.until { count(it) == "0/0" }
            scenario.onActivity { a ->
                a.btnReaderClose.performClick()
                assertTrue(a.isReaderOpen)
                assertTrue(controls(a).none { it is EditText })
                a.onBackPressedDispatcher.onBackPressed()
                assertFalse(a.isReaderOpen)
                assertFalse(a.editorView.isEditable)
                assertSame(doc, a.editorView.document)
            }
        }
    }

    @Test
    fun readerReturnsToUnsavedSourceWithOriginalKeyboardVisibility() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            val ime = WindowInsetsCompat.Type.ime()
            fun keyboardVisible(): Boolean {
                var visible = false
                scenario.onActivity {
                    visible = ViewCompat.getRootWindowInsets(it.window.decorView)!!.isVisible(ime)
                }
                return visible
            }
            fun awaitKeyboard(expected: Boolean) {
                repeat(60) {
                    if (keyboardVisible() == expected) return
                    Thread.sleep(50)
                }
                assertEquals(expected, keyboardVisible())
            }
            scenario.onActivity { a ->
                val tab = a.tabManager.createNewTab("draft.md", "# Note")
                tab.document.insert(6, "!")
                a.switchToEditMode()
            }
            val softwareKeyboard = android.provider.Settings.Secure.getInt(
                context.contentResolver, "show_ime_with_hard_keyboard", 0
            ) == 1
            if (softwareKeyboard) awaitKeyboard(true)
            for (visible in listOf(keyboardVisible(), false)) {
                scenario.onActivity { a ->
                    if (!visible) a.editorView.hideKeyboard()
                }
                awaitKeyboard(visible)
                scenario.onActivity { a ->
                    a.btnModeToggle.performLongClick()
                    assertTrue(a.isReaderOpen)
                    assertEquals("● draft.md", a.tvReaderTitle.text.toString())
                }
                awaitKeyboard(false)
                scenario.onActivity { a ->
                    a.btnReaderClose.performClick()
                    assertTrue(a.editorView.isEditable)
                    assertEquals("# Note!", a.editorView.document!!.getLine(0))
                }
                // Allow any deferred keyboard request to reach the IME.
                Thread.sleep(400)
                awaitKeyboard(visible)
            }
        }
    }

    @Test
    fun onlyLatestReaderCanPublishAfterSwitchCloseAndReopen() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val tabs = activity.tabManager
                val previous = tabs.createNewTab("old.md", "# old")
                val diagram = "~~~mermaid\ngraph TD\nA-->B\n~~~"
                val first = tabs.createNewTab("same.md", diagram)
                tabs.createNewTab("other.md", "# other")
                tabs.selectTab(first)
                activity.openMarkdownReader()
                tabs.forceCloseTab(previous)
                assertSame(first, tabs.activeTab)
                assertTrue(activity.isReaderOpen)
                activity.toggleReaderTheme()
                activity.closeMarkdownReader()
                first.document.insert(0, "# edited\n")
                activity.openMarkdownReader()
                tabs.forceCloseTab(first)
                assertFalse(first.document.isValid)
                assertFalse(activity.isReaderOpen)

                // Same URI and revision, but an unrelated native document.
                val uri = android.net.Uri.parse("content://test/same.md")
                val replaced = tabs.createNewTab("same.md", diagram, uri)
                activity.openMarkdownReader()
                activity.closeMarkdownReader()
                tabs.forceCloseTab(replaced)
                tabs.createNewTab("same.md", "# current", uri)
                activity.openMarkdownReader()
                activity.toggleReaderTheme()
            }
            val deadline = android.os.SystemClock.elapsedRealtime() + 10000
            var shown = false
            while (!shown && android.os.SystemClock.elapsedRealtime() < deadline) {
                scenario.onActivity { activity ->
                    val view = activity.readerWebView ?: return@onActivity
                    shown = view.visibility == View.VISIBLE && view.progress == 100 && view.contentHeight > 0
                    if (shown) {
                        assertTrue(activity.isReaderOpen)
                        assertFalse(view.settings.javaScriptEnabled)
                        assertEquals("# current", activity.tabManager.activeTab!!.document.getLine(0))
                        activity.closeMarkdownReader()
                        activity.openMarkdownReader()
                        assertEquals(View.VISIBLE, activity.readerWebView!!.visibility)
                    }
                }
                if (!shown) android.os.SystemClock.sleep(30)
            }
            assertTrue("Latest reader never loaded", shown)
        }
    }

    @Test
    fun modeHoldOpensReaderInBothWritableModes() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            // Create a .md tab
            val doc = DocumentWrapper.fromText("# Hello Markdown\n\nThis is a test.")
            val tab = Tab(document = doc, title = "notes.md")
            activity.tabManager.addTab(tab, makeActive = true)

            // Start in edit mode
            activity.switchToEditMode()
            assertTrue(activity.editorView.isEditable)

            assertTrue(activity.btnModeToggle.performLongClick())
            assertTrue(activity.isReaderOpen)
            activity.closeMarkdownReader()
            assertTrue(activity.editorView.isEditable)

            // Switch to view mode
            activity.switchToViewMode()
            assertFalse(activity.editorView.isEditable)

            // Long press in view mode on .md file -> should open reader
            val consumedInView = activity.btnModeToggle.performLongClick()
            assertTrue("Long click in view mode on .md file should be consumed", consumedInView)
            assertTrue("Reader should be open", activity.isReaderOpen)
            assertEquals(View.VISIBLE, activity.readerContainer.visibility)
            assertEquals(View.GONE, activity.mainEditorContainer.visibility)
            assertEquals("notes.md", activity.tvReaderTitle.text.toString())

            // Return via the header arrow
            val btnClose = activity.readerBar.findViewById<View>(R.id.btnReaderClose)
            btnClose.performClick()
            assertFalse("Reader should be closed", activity.isReaderOpen)
            assertEquals(View.GONE, activity.readerContainer.visibility)
            assertEquals(View.VISIBLE, activity.mainEditorContainer.visibility)
            assertFalse("Should restore View mode", activity.editorView.isEditable)
        }
        scenario.close()
    }

    @Test
    fun testLongPressOnNonEligibleFileDoesNothing() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val doc = DocumentWrapper.fromText("Plain text file")
            val tab = Tab(document = doc, title = "notes.txt")
            activity.tabManager.addTab(tab, makeActive = true)

            activity.switchToViewMode()
            assertFalse(activity.editorView.isEditable)

            val consumed = activity.btnModeToggle.performLongClick()
            assertFalse("Long click on .txt file should not be consumed", consumed)
            assertFalse("Reader should not open on .txt file", activity.isReaderOpen)
        }
        scenario.close()
    }

    @Test
    fun testSingleTapOnEyeStillTogglesEditAndView() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val doc = DocumentWrapper.fromText("Content")
            val tab = Tab(document = doc, title = "test.md")
            activity.tabManager.addTab(tab, makeActive = true)

            activity.switchToEditMode()
            assertTrue(activity.editorView.isEditable)

            // Tap eye -> switches to View mode
            activity.btnModeToggle.performClick()
            assertFalse(activity.editorView.isEditable)

            // Tap again -> switches to Edit mode
            activity.btnModeToggle.performClick()
            assertTrue(activity.editorView.isEditable)
        }
        scenario.close()
    }

    @Test
    fun testOverflowMenuForEligibleAndNonEligibleFiles() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val docTxt = DocumentWrapper.fromText("Text")
            val tabTxt = Tab(document = docTxt, title = "test.txt")
            activity.tabManager.addTab(tabTxt, makeActive = true)

            // Click more
            val btnMore = activity.findViewById<View>(R.id.btnMore)
            btnMore.performClick()
            val popupTxt = activity.lastOverflowPopupView!!
            val menuReadMarkdownTxt = popupTxt.findViewById<View>(R.id.menuReadMarkdown)
            assertNotNull(menuReadMarkdownTxt)
            assertEquals(View.GONE, menuReadMarkdownTxt.visibility)
            assertFalse(menuReadMarkdownTxt.isClickable)

            // Now switch to eligible tab (.markdown)
            val docMd = DocumentWrapper.fromText("# Markdown")
            val tabMd = Tab(document = docMd, title = "doc.markdown")
            activity.tabManager.addTab(tabMd, makeActive = true)

            btnMore.performClick()
            val popupMd = activity.lastOverflowPopupView!!
            val menuReadMarkdownMd = popupMd.findViewById<View>(R.id.menuReadMarkdown)
            assertNotNull(menuReadMarkdownMd)
            assertEquals(View.VISIBLE, menuReadMarkdownMd.visibility)
            assertTrue(menuReadMarkdownMd.isClickable)

            // Clicking Read as Markdown opens reader
            menuReadMarkdownMd.performClick()
            assertTrue("Reader should be open", activity.isReaderOpen)
            assertEquals("doc.markdown", activity.tvReaderTitle.text.toString())
        }
        scenario.close()
    }

    @Test
    fun readerBackRestoresEditSelectionAndProtectedView() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val doc = DocumentWrapper.fromText("Line 1\nLine 2\nLine 3\nLine 4\nLine 5")
            val tab = Tab(document = doc, title = "guide.md")
            activity.tabManager.addTab(tab, makeActive = true)

            activity.switchToEditMode()
            activity.editorView.selectionManager.setSelection(2, 5, doc.getUtf16Length())
            activity.editorView.setScrollOffsets(0f, 10f)

            // Open reader
            activity.openMarkdownReader()
            assertTrue(activity.isReaderOpen)

            assertEquals("Back", activity.btnReaderClose.contentDescription)
            activity.btnReaderClose.performClick()
            assertFalse(activity.isReaderOpen)
            assertTrue("Should be in Edit mode", activity.editorView.isEditable)
            assertEquals(2, activity.editorView.selectionManager.start)
            assertEquals(5, activity.editorView.selectionManager.end)

            val docRo = DocumentWrapper.fromText("Read only markdown")
            docRo.setReadOnly(true)
            val tabRo = Tab(document = docRo, title = "readonly.md", isReadOnly = true)
            activity.tabManager.addTab(tabRo, makeActive = true)

            activity.openMarkdownReader()
            assertTrue(activity.isReaderOpen)

            // Test back press closes reader and restores read-only tab in view mode
            activity.onBackPressedDispatcher.onBackPressed()
            assertFalse(activity.isReaderOpen)
            assertFalse(activity.editorView.isEditable)
        }
        scenario.close()
    }

    @Test
    fun testShortcutsIgnoredWhileReaderIsOpen() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val doc = DocumentWrapper.fromText("Hello")
            val tab = Tab(document = doc, title = "doc.md")
            activity.tabManager.addTab(tab, makeActive = true)

            activity.openMarkdownReader()
            assertTrue(activity.isReaderOpen)

            // Send Ctrl+F, Ctrl+H, Ctrl+G, Ctrl+Tab
            val ctrlF = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F, 0, KeyEvent.META_CTRL_ON)
            val ctrlH = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_H, 0, KeyEvent.META_CTRL_ON)
            val ctrlG = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_G, 0, KeyEvent.META_CTRL_ON)
            val ctrlTab = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB, 0, KeyEvent.META_CTRL_ON)

            assertTrue(activity.dispatchKeyEvent(ctrlF))
            assertFalse("Find bar should not be open", activity.isFindBarOpen)

            assertTrue(activity.dispatchKeyEvent(ctrlH))
            assertFalse("Replace bar should not be open", activity.isReplaceModeExpanded)

            assertTrue(activity.dispatchKeyEvent(ctrlG))
            assertTrue(activity.dispatchKeyEvent(ctrlTab))
        }
        scenario.close()
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun sharedReaderPickerLeavesEditorUntouched() {
        val store = SettingsStore(context)
        val original = store.readerPreferences
        try {
            store.readerPreferences = ReaderPreferences()
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    a.tabManager.createNewTab("theme.md", "# Preview")
                    a.openMarkdownReader()
                    a.btnReaderTheme.performClick()
                }
                scenario.until {
                    WindowInspector.getGlobalWindowViews().any { it.findViewById<View>(R.id.readerSizePlus) != null }
                }
                scenario.onActivity { a ->
                    val editor = a.editorView.theme
                    val sheet = WindowInspector.getGlobalWindowViews().filterIsInstance<ViewGroup>()
                        .first { it.findViewById<View>(R.id.readerSizePlus) != null }
                    sheet.findViewById<View>(R.id.readerSizePlus).performClick()
                    val option = sheet.descendants.filterIsInstance<TextView>().first { it.text == "AMOLED Black" }
                    (option.parent as View).performClick()
                    assertEquals("amoled", store.readerTheme)
                    assertEquals(18, store.readerSize)
                    assertEquals("amoled", a.getEffectiveReaderTheme().id)
                    assertEquals(editor, a.editorView.theme)
                    a.closeMarkdownReader()
                }
            }
            ActivityScenario.launch(xyz.kalalokia.texto.ui.SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    a.findViewById<View>(R.id.categoryReader).performClick()
                    assertEquals("AMOLED Black", a.findViewById<TextView>(R.id.tvReaderThemeValue).text)
                    assertEquals("18 sp", a.findViewById<TextView>(R.id.readerSizeValue).text)
                    a.findViewById<View>(R.id.readerSizeMinus).performClick()
                    assertEquals(17, store.readerSize)
                    a.findViewById<View>(R.id.readerWrap).performClick()
                    assertTrue(store.readerWrap)
                }
                scenario.openResetConfirmation()
                assertTrue(store.readerWrap)
                val font = store.fontSizeSp
                val theme = store.theme
                scenario.onActivity {
                    WindowInspector.getGlobalWindowViews().firstNotNullOf {
                        it.findViewById<View>(android.R.id.button1)
                    }.performClick()
                }
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                assertEquals(ReaderPreferences(), store.readerPreferences)
                assertEquals(theme, store.theme)
                assertEquals(font, store.fontSizeSp)
            }
        } finally {
            store.readerPreferences = original
        }
    }

    @Test fun readerReflowsAtSameParagraphAndInvalidatesCachedPage() {
        val store = SettingsStore(context)
        val original = store.readerPreferences
        try {
            store.readerPreferences = ReaderPreferences(size = 12)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                val text = (1..200).joinToString("\n\n") { "Paragraph $it " + "a long sentence ".repeat(it % 8) }
                scenario.onActivity { a ->
                    a.tabManager.createNewTab("long.md", text)
                    a.openMarkdownReader()
                }
                fun ready(a: MainActivity) = a.findViewById<View>(R.id.btnReaderFind).isEnabled
                scenario.until { ready(it) && it.readerWebView!!.contentHeight > 1000 }
                var height = 0
                scenario.onActivity {
                    height = it.readerWebView!!.contentHeight
                    it.readerWebView!!.scrollTo(0, 6500)
                }
                fun paragraph(): Int {
                    val result = java.util.concurrent.CompletableFuture<Int>()
                    scenario.onActivity { a ->
                        xyz.kalalokia.texto.ui.ReaderPosition.capture(a.readerWebView!!) {
                            result.complete(it?.block ?: -1)
                        }
                    }
                    return result.get(5, java.util.concurrent.TimeUnit.SECONDS)
                }
                scenario.until { it.readerWebView!!.scrollY > 0 }
                Thread.sleep(350)
                val before = paragraph()
                assertTrue("Expected a visible paragraph, got $before", before > 0)
                scenario.onActivity {
                    store.readerPreferences = ReaderPreferences("dark", 28, ReaderSpacing.RELAXED, true)
                    it.applySettings()
                }
                scenario.until { ready(it) && it.readerWebView!!.contentHeight > height * 2 && it.readerWebView!!.scrollY > 7000 }
                assertEquals(before, paragraph())
                scenario.onActivity {
                    it.closeMarkdownReader()
                    store.readerPreferences = ReaderPreferences(size = 12)
                    it.openMarkdownReader()
                }
                scenario.until { ready(it) && it.readerWebView!!.contentHeight == height && it.readerWebView!!.scrollY > 0 }
                assertEquals(before, paragraph())
                scenario.onActivity {
                    it.closeMarkdownReader()
                    it.tabManager.activeTab!!.document.insert(0, "# Changed\n\n")
                    it.openMarkdownReader()
                }
                scenario.until { ready(it) && it.findViewById<View>(R.id.btnReaderContents).isShown }
                scenario.onActivity { assertEquals(0, it.readerWebView!!.scrollY) }
            }
        } finally {
            store.readerPreferences = original
        }
    }
}
