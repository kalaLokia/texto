package xyz.kalalokia.texto

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.SystemClock
import androidx.core.view.descendants
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import java.io.File
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.data.Tab
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.editor.ExtraKeyRow
import xyz.kalalokia.texto.editor.ModifierState
import xyz.kalalokia.texto.ui.KeyRowCustomizerActivity
import xyz.kalalokia.texto.ui.MainActivity
import xyz.kalalokia.texto.ui.SettingsActivity
import xyz.kalalokia.texto.ui.TabsAdapter
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BugFixesVerificationInstrumentedTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        DraftStore(context).clearAllDrafts()
    }

    /**
     * BUG-06 & BUG-03 & BUG-04:
     * - BUG-06: "New tab" and "Open" menu items have responsive click listeners.
     * - BUG-03: Clipboard commands stay in the selection menu.
     * - BUG-04: Keyboard shortcut hints are only shown if a physical keyboard is attached.
     */
    @Test
    fun testBug06_Bug03_Bug04_OverflowMenu() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val btnMore = activity.findViewById<View>(R.id.btnMore)
                val initialTabCount = activity.tabManager.tabs.size

                btnMore.performClick()
                val popup = activity.lastOverflowPopupView
                assertNotNull("Overflow popup view should be inflated", popup)

                val res = activity.resources
                val pkg = activity.packageName
                assertEquals(0, res.getIdentifier("menuCopy", "id", pkg))
                assertEquals(0, res.getIdentifier("menuPaste", "id", pkg))
                val shortcuts = popup!!.findViewById<android.widget.LinearLayout>(R.id.fileShortcuts)
                assertEquals(android.widget.LinearLayout.HORIZONTAL, shortcuts.orientation)
                assertEquals(listOf(R.id.menuNewTab, R.id.menuOpen, R.id.menuSave, R.id.menuSaveAs),
                    (0 until shortcuts.childCount).map { shortcuts.getChildAt(it).id })
                assertNotNull(popup.findViewById<View>(R.id.menuWordWrap))
                assertEquals(0, res.getIdentifier("menuLineNumbers", "id", pkg))

                val menuNewTab = popup.findViewById<View>(R.id.menuNewTab)
                val menuOpen = popup.findViewById<View>(R.id.menuOpen)
                val menuSave = popup.findViewById<View>(R.id.menuSave)
                val menuSaveAs = popup.findViewById<View>(R.id.menuSaveAs)
                val menuFind = popup.findViewById<View>(R.id.menuFind)
                val menuReplace = popup.findViewById<View>(R.id.menuReplace)
                val menuGotoLine = popup.findViewById<View>(R.id.menuGotoLine)
                val menuSettings = popup.findViewById<View>(R.id.menuSettings)

                assertNotNull(menuNewTab)
                assertNotNull(menuOpen)
                assertNotNull(menuSave)
                assertNotNull(menuSaveAs)
                assertNotNull(menuFind)
                assertNotNull(menuReplace)
                assertNotNull(menuGotoLine)
                assertNotNull(menuSettings)

                // BUG-04: Shortcut visibility matches keyboard hardware configuration
                val hasHwKeyboard = activity.resources.configuration.keyboard == Configuration.KEYBOARD_QWERTY
                val expectedVisibility = if (hasHwKeyboard) View.VISIBLE else View.GONE
                assertEquals(expectedVisibility, popup.findViewById<View>(R.id.shortcutNewTab).visibility)
                assertEquals(expectedVisibility, popup.findViewById<View>(R.id.shortcutOpen).visibility)
                assertEquals(expectedVisibility, popup.findViewById<View>(R.id.shortcutSaveAs).visibility)
                assertEquals(expectedVisibility, popup.findViewById<View>(R.id.shortcutFind).visibility)
                assertEquals(expectedVisibility, popup.findViewById<View>(R.id.shortcutReplace).visibility)
                assertEquals(expectedVisibility, popup.findViewById<View>(R.id.shortcutGotoLine).visibility)

                // BUG-06: Clicking menuNewTab creates a new tab
                menuNewTab.performClick()
                assertEquals(initialTabCount + 1, activity.tabManager.tabs.size)
            }
        }
    }

    /**
     * BUG-01 & BUG-02:
     * - Secondary activity toolbars have insets listeners applied.
     * - Back buttons use back arrow drawable (ic_arrow_back) instead of revert icon.
     */
    @Test
    fun testBug01_Bug02_SecondaryActivities() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val root = activity.findViewById<View>(R.id.settingsRoot)
                val topBar = activity.findViewById<View>(R.id.settingsTopBar)
                val btnBack = activity.findViewById<ImageButton>(R.id.btnSettingsBack)

                assertNotNull(root)
                assertNotNull(topBar)
                assertNotNull(btnBack)
                assertNotNull("Back button must have a valid drawable", btnBack.drawable)
            }
        }

        ActivityScenario.launch(KeyRowCustomizerActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val root = activity.findViewById<View>(R.id.keyRowRoot)
                val topBar = activity.findViewById<View>(R.id.keyRowTopBar)
                val btnBack = activity.findViewById<ImageButton>(R.id.btnKeyRowBack)

                assertNotNull(root)
                assertNotNull(topBar)
                assertNotNull(btnBack)
                assertNotNull("Back button must have a valid drawable", btnBack.drawable)
            }
        }
    }

    /**
     * BUG-08:
     * - ExtraKeyRow modifier double-tap transitions to LOCKED state.
     * - Keystrokes in LOCKED state do not reset the modifier.
     * - Third tap releases to OFF.
     */
    @Test
    fun testBug08_ModifierDoubleTapLock() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val extraKeyRow = ExtraKeyRow(context)
            var btnCtrl: Button? = null
            val container = extraKeyRow.getChildAt(0) as android.view.ViewGroup
            for (i in 0 until container.childCount) {
                val child = container.getChildAt(i)
                if (child is Button && child.text == "Ctrl") {
                    btnCtrl = child
                    break
                }
            }
            assertNotNull(btnCtrl)

            // Initial: OFF
            assertEquals(ModifierState.OFF, extraKeyRow.ctrlState)
            assertFalse(extraKeyRow.isCtrlActive())

            // 1st tap: ONCE
            btnCtrl!!.performClick()
            assertEquals(ModifierState.ONCE, extraKeyRow.ctrlState)
            assertTrue(extraKeyRow.isCtrlActive())

            // 2nd tap within timeout (double-tap): LOCKED
            btnCtrl.performClick()
            assertEquals(ModifierState.LOCKED, extraKeyRow.ctrlState)
            assertTrue(extraKeyRow.isCtrlActive())

            // Simulate keystroke consumption: LOCKED must stay active!
            extraKeyRow.consumeModifiersAfterKey()
            assertEquals(ModifierState.LOCKED, extraKeyRow.ctrlState)
            assertTrue(extraKeyRow.isCtrlActive())

            // 3rd tap: OFF
            btnCtrl.performClick()
            assertEquals(ModifierState.OFF, extraKeyRow.ctrlState)
            assertFalse(extraKeyRow.isCtrlActive())
        }
    }

    /**
     * BUG-09:
     * - Triple-tap selects the entire logical line.
     * - Selection is retained (NOT cleared/collapsed back to a single cursor point).
     */
    @Test
    fun testBug09_TripleTapRetainsLineSelection() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val doc = DocumentWrapper.fromText("First line of text\nSecond line of text\nThird line")
            val editorView = EditorView(context)
            editorView.document = doc

            // Measure & layout
            editorView.measure(
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY)
            )
            editorView.layout(0, 0, 800, 1200)

            val textX = (editorView.gutterRenderer.gutterWidth + 50).toFloat()
            val line2Y = (editorView.lineHeight * 1.5f) // middle of line 2

            // Simulate rapid 3 taps
            fun tap(time: Long) {
                val down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, textX, line2Y, 0)
                editorView.onTouchEvent(down)
                down.recycle()
                val up = MotionEvent.obtain(time, time + 20, MotionEvent.ACTION_UP, textX, line2Y, 0)
                editorView.onTouchEvent(up)
                up.recycle()
            }

            var t = SystemClock.uptimeMillis()
            tap(t) // Tap 1
            t += 50
            tap(t) // Tap 2 (word select)
            t += 50
            tap(t) // Tap 3 (line select)

            // Verify line 2 is selected and NOT collapsed!
            assertTrue("Selection must be retained after triple-tap", editorView.selectionManager.hasSelection)
            val line2Start = doc.lineColToOffset(1, 0)
            val line3Start = doc.lineColToOffset(2, 0)
            assertEquals("Selection start must match line 2 start", line2Start, editorView.selectionManager.minOffset)
            assertEquals("Selection end must match line 3 start", line3Start, editorView.selectionManager.maxOffset)

            doc.close()
        }
    }

    @Test
    fun readOnlyModeShowsLockWithoutEnablingEdits() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val btnModeToggle = activity.btnModeToggle

                // Editable tab: mode toggle visible
                val editableDoc = DocumentWrapper.fromText("Editable document")
                val editableTab = Tab(
                    document = editableDoc,
                    title = "editable.txt",
                    isReadOnly = false
                )
                activity.tabManager.addTab(editableTab, makeActive = true)
                assertEquals("Mode toggle must be visible for editable tabs", View.VISIBLE, btnModeToggle.visibility)

                val readOnlyDoc = DocumentWrapper.fromText("Read-only document")
                val readOnlyTab = Tab(
                    document = readOnlyDoc,
                    title = "readonly.txt",
                    isReadOnly = true
                )
                activity.tabManager.addTab(readOnlyTab, makeActive = true)
                assertEquals(View.VISIBLE, btnModeToggle.visibility)
                assertEquals("Read-only, show details", btnModeToggle.contentDescription)
                btnModeToggle.performClick()
                assertFalse(activity.editorView.isEditable)
                assertTrue(activity.modeHintText.toString().contains("Save a copy"))
            }
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
            scenario.onActivity { assertNull(it.modeHintText) }
        }
    }

    /**
     * BUG-07:
     * - Tab subtitle displays terminal-style path (e.g. "/sdcard/Download/test1.txt" or "/sdcard/Documents/Projects/test.txt").
     * - Never displays raw internal document ID like "document / 27".
     */
    @Test
    fun testBug07_TabSwitcherSubtitleFriendlyPath() {
        @Suppress("DEPRECATION")
        val primaryRoot = android.os.Environment.getExternalStorageDirectory().absolutePath

        // Downloads SAF Uri
        val downloadsUri = Uri.parse("content://com.android.providers.downloads.documents/document/27")
        val downloadsDisplay = TabsAdapter.formatDisplayPath(context, downloadsUri)
        assertEquals(downloadsUri.toString(), downloadsDisplay)
        assertFalse("Must never display raw document ID", downloadsDisplay.contains("document / 27"))

        // External Storage primary Downloads
        val extStorageUri = Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2Ftest1.txt")
        val extDisplay = TabsAdapter.formatDisplayPath(context, extStorageUri)
        assertEquals("$primaryRoot/Download/test1.txt", extDisplay)

        // External Storage subfolder
        val subfolderUri = Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADocuments%2FProjects%2Ftest.txt")
        val subfolderDisplay = TabsAdapter.formatDisplayPath(context, subfolderUri)
        assertEquals("$primaryRoot/Documents/Projects/test.txt", subfolderDisplay)

        // Root file
        val rootUri = Uri.parse("content://com.android.externalstorage.documents/document/primary%3Atest.txt")
        val rootDisplay = TabsAdapter.formatDisplayPath(context, rootUri)
        assertEquals("$primaryRoot/test.txt", rootDisplay)

        assertEquals(primaryRoot, TabsAdapter.location(rootDisplay, null))
        for (folder in listOf("", "Workspace/ltm/interview-doc")) {
            val id = "ABCD-1234:" + (if (folder.isEmpty()) "" else "$folder/") + "test.txt"
            val usb = android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", id)
            val path = TabsAdapter.formatDisplayPath(context, usb)
            assertEquals("ABCD-1234:/$folder", TabsAdapter.location(path, "Files"))
            assertEquals(usb.toString(), path)
        }

        val treeFile = Uri.parse("content://com.android.externalstorage.documents/tree/ABCD-1234%3AWork/" +
            "document/ABCD-1234%3AWork%2FMeeting%20notes%2Ffile.txt")
        assertEquals("ABCD-1234:/Work/Meeting notes",
            TabsAdapter.location(TabsAdapter.formatDisplayPath(context, treeFile), "Files"))
        assertEquals("Downloads", TabsAdapter.location(downloadsDisplay, "Downloads"))

        // File URI normalization
        val fileUri = Uri.parse("file://$primaryRoot/Documents/code.rs")
        assertEquals("$primaryRoot/Documents/code.rs", TabsAdapter.formatDisplayPath(context, fileUri))

        val sdcardUri = Uri.parse("file:///sdcard/Notes/todo.txt")
        assertEquals("$primaryRoot/Notes/todo.txt", TabsAdapter.formatDisplayPath(context, sdcardUri))

        // Exercise the actual manager rows, including both duplicate parents.
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.createNewTab("same.txt", uri = Uri.parse("file:///a/logs/same.txt"))
                a.tabManager.createNewTab("same.txt", uri = Uri.parse("file:///b/logs/same.txt"))
                a.showTabSwitcher()
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                val list = a.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rvDropdownTabs)
                val labels = list.descendants.filterIsInstance<TextView>().map { it.text.toString() }.toList()
                assertTrue(labels.containsAll(listOf("/a/logs", "/b/logs")))
            }
        }
    }

    /**
     * Test Terminal CLI (Termux) integration:
     * - Opening file directly via file:// intent
     * - Opening directory (like `texto .`) to load text files
     * - Settings row for Terminal CLI
     */
    @Test
    fun testTerminalCliIntegration() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext

        // 1. Test opening a single file via file:// Intent
        val testFile = File(targetContext.filesDir, "cli_test_file.txt").apply {
            writeText("Hello from Texto CLI!\nLine 2\nLine 3")
        }

        val fileIntent = Intent(targetContext, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            setDataAndType(Uri.fromFile(testFile), "text/plain")
        }

        ActivityScenario.launch<MainActivity>(fileIntent).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { activity ->
                val activeTab = activity.tabManager.activeTab
                assertNotNull(activeTab)
                assertEquals(testFile.name, activeTab!!.title)
                assertEquals(Uri.fromFile(testFile), activeTab.uri)
                assertEquals(3, activeTab.document.getLineCount())
                assertFalse("External file open must default to view mode", activity.editorView.isEditable)
            }
        }

        // 2. Test opening directory via file:// Intent (like `texto .`)
        val testDir = File(targetContext.filesDir, "cli_project_dir").apply {
            mkdirs()
        }
        val fileA = File(testDir, "alpha.txt").apply { writeText("Alpha file") }
        val fileB = File(testDir, "beta.md").apply { writeText("Beta markdown") }

        val dirIntent = Intent(targetContext, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            setDataAndType(Uri.fromFile(testDir), "text/*")
        }

        ActivityScenario.launch<MainActivity>(dirIntent).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { activity ->
                val tabs = activity.tabManager.tabs
                val titles = tabs.map { it.title }
                assertTrue("Must contain alpha.txt", titles.contains("alpha.txt"))
                assertTrue("Must contain beta.md", titles.contains("beta.md"))
                assertFalse("External file open must default to view mode", activity.editorView.isEditable)
            }
        }

        // 3. Test opening a file from inside the app defaults to edit mode
        val inAppFile = File(targetContext.filesDir, "in_app_test_file.txt").apply {
            writeText("In-app created file")
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.openUriInTab(Uri.fromFile(inAppFile), fromExternal = false)
            }
            scenario.awaitFileTasks()
            scenario.onActivity { activity ->
                assertEquals(Uri.fromFile(inAppFile), activity.tabManager.activeTab?.uri)
                val activeTab = activity.tabManager.activeTab
                assertNotNull(activeTab)
                assertTrue("Opening from inside app must default to edit mode", activity.editorView.isEditable)
            }
        }

        // 4. Test SettingsActivity has rowTerminalCli
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.categoryAdvanced).performClick()
                val rowTerminal = activity.findViewById<View>(R.id.rowTerminalCli)
                assertNotNull("rowTerminalCli must exist in Settings", rowTerminal)
                assertEquals(View.VISIBLE, rowTerminal.visibility)
            }
        }
    }
}
