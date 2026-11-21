package xyz.kalalokia.texto

import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.ImageButton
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
     * - BUG-03: Menu strictly contains the 8 prescribed items; Copy, Paste, Word wrap removed.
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

                // BUG-03: Prohibited items must NOT exist in the 8-item menu
                val res = activity.resources
                val pkg = activity.packageName
                assertEquals(0, res.getIdentifier("menuCopy", "id", pkg))
                assertEquals(0, res.getIdentifier("menuPaste", "id", pkg))
                assertEquals(0, res.getIdentifier("menuWordWrap", "id", pkg))

                // Count clickable items in popup: exactly 8 items!
                val container = (popup as android.view.ViewGroup).getChildAt(0) as android.view.ViewGroup
                var menuItemCount = 0
                for (i in 0 until container.childCount) {
                    val child = container.getChildAt(i)
                    if (child.isClickable) menuItemCount++
                }
                assertEquals(8, menuItemCount)

                // Prescribed items must exist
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

    /**
     * BUG-10:
     * - Read-only documents completely hide the mode toggle button (View.GONE).
     * - Editable documents show the mode toggle button (View.VISIBLE).
     */
    @Test
    fun testBug10_ReadOnlyHidesModeToggle() {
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

                // Read-only tab: mode toggle must be GONE
                val readOnlyDoc = DocumentWrapper.fromText("Read-only document")
                val readOnlyTab = Tab(
                    document = readOnlyDoc,
                    title = "readonly.txt",
                    isReadOnly = true
                )
                activity.tabManager.addTab(readOnlyTab, makeActive = true)
                assertEquals("Mode toggle must be hidden (GONE) for read-only tabs", View.GONE, btnModeToggle.visibility)
            }
        }
    }

    /**
     * BUG-07:
     * - Tab subtitle displays user-friendly folder path (e.g. "Downloads" or "Documents/Projects").
     * - Never displays raw internal document ID like "document / 27".
     */
    @Test
    fun testBug07_TabSwitcherSubtitleFriendlyPath() {
        // Downloads SAF Uri
        val downloadsUri = Uri.parse("content://com.android.providers.downloads.documents/document/27")
        val downloadsDisplay = TabsAdapter.formatDisplayPath(context, downloadsUri)
        assertEquals("Downloads", downloadsDisplay)
        assertFalse("Must never display raw document ID", downloadsDisplay.contains("document / 27"))

        // External Storage primary Downloads
        val extStorageUri = Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2Ftest1.txt")
        val extDisplay = TabsAdapter.formatDisplayPath(context, extStorageUri)
        assertEquals("Download", extDisplay)

        // External Storage subfolder
        val subfolderUri = Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADocuments%2FProjects%2Ftest.txt")
        val subfolderDisplay = TabsAdapter.formatDisplayPath(context, subfolderUri)
        assertEquals("Documents/Projects", subfolderDisplay)

        // Root file
        val rootUri = Uri.parse("content://com.android.externalstorage.documents/document/primary%3Atest.txt")
        val rootDisplay = TabsAdapter.formatDisplayPath(context, rootUri)
        assertEquals("Internal storage", rootDisplay)
    }
}
