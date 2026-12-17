package xyz.kalalokia.texto

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.TextView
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

@RunWith(AndroidJUnit4::class)
class MarkdownReaderInstrumentedTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        DraftStore(context).clearAllDrafts()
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
                    val view = activity.readerWebView!!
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
    fun testLongPressEyeOpensReaderOnlyInViewModeOnEligibleFile() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            // Create a .md tab
            val doc = DocumentWrapper.fromText("# Hello Markdown\n\nThis is a test.")
            val tab = Tab(document = doc, title = "notes.md")
            activity.tabManager.addTab(tab, makeActive = true)

            // Start in edit mode
            activity.switchToEditMode()
            assertTrue(activity.editorView.isEditable)

            // Long press in edit mode -> should NOT open reader
            val consumedInEdit = activity.btnModeToggle.performLongClick()
            assertFalse("Long click in edit mode should not be consumed", consumedInEdit)
            assertFalse("Reader should not be open", activity.isReaderOpen)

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

            // Close reader via Close X button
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

            // Count clickable items in popup for non-eligible file -> exactly 8
            val containerTxt = (popupTxt as android.view.ViewGroup).getChildAt(0) as android.view.ViewGroup
            var clickableCount = 0
            for (i in 0 until containerTxt.childCount) {
                if (containerTxt.getChildAt(i).isClickable) clickableCount++
            }
            assertEquals(8, clickableCount)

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
    fun testExactStateRestoreAndEditButton() {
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

            // Edit button should be visible (not read-only)
            assertEquals(View.VISIBLE, activity.btnReaderEdit.visibility)

            // Click Edit button
            activity.btnReaderEdit.performClick()
            assertFalse(activity.isReaderOpen)
            assertTrue("Should be in Edit mode", activity.editorView.isEditable)
            assertEquals(2, activity.editorView.selectionManager.start)
            assertEquals(5, activity.editorView.selectionManager.end)

            // Test read-only tab hides Edit button in reader
            val docRo = DocumentWrapper.fromText("Read only markdown")
            docRo.setReadOnly(true)
            val tabRo = Tab(document = docRo, title = "readonly.md", isReadOnly = true)
            activity.tabManager.addTab(tabRo, makeActive = true)

            activity.openMarkdownReader()
            assertTrue(activity.isReaderOpen)
            assertEquals(View.GONE, activity.btnReaderEdit.visibility)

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
    fun testReaderThemeToggleOnlyAffectsReader() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val initialEditorTheme = activity.editorView.theme.id
            val initialSettingsTheme = activity.settingsStore.theme

            val doc = DocumentWrapper.fromText("# Theme Test")
            val tab = Tab(document = doc, title = "theme.md")
            activity.tabManager.addTab(tab, makeActive = true)

            activity.openMarkdownReader()
            assertTrue(activity.isReaderOpen)
            assertEquals(View.VISIBLE, activity.btnReaderTheme.visibility)

            val initialReaderTheme = activity.getEffectiveReaderTheme().id

            // Tap theme button to toggle
            activity.btnReaderTheme.performClick()

            val toggledReaderTheme = activity.getEffectiveReaderTheme().id
            assertNotEquals(initialReaderTheme, toggledReaderTheme)

            // Main editor and settings themes must NOT have changed!
            assertEquals(initialEditorTheme, activity.editorView.theme.id)
            assertEquals(initialSettingsTheme, activity.settingsStore.theme)

            // Tap again to toggle back
            activity.btnReaderTheme.performClick()
            assertEquals(initialReaderTheme, activity.getEffectiveReaderTheme().id)
            assertEquals(initialEditorTheme, activity.editorView.theme.id)

            // Close reader
            activity.closeMarkdownReader()
            assertFalse(activity.isReaderOpen)
            assertEquals(initialEditorTheme, activity.editorView.theme.id)
            assertEquals(initialSettingsTheme, activity.settingsStore.theme)
        }
        scenario.close()
    }
}
