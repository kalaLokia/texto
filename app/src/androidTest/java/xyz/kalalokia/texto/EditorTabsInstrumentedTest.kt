package xyz.kalalokia.texto

import android.net.Uri
import android.view.View
import android.view.MotionEvent
import androidx.lifecycle.Lifecycle
import java.io.File
import android.view.inspector.WindowInspector
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import xyz.kalalokia.texto.data.CloseAction
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.ui.MainActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorTabsInstrumentedTest {

    @org.junit.Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val draftStore = xyz.kalalokia.texto.data.DraftStore(context)
        draftStore.clearAllDrafts()
    }

    @Test fun statusTabWidthTracksPreferenceAndYieldsToLabels() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val bar = a.findViewById<View>(R.id.statusBar)
                val shortcut = a.findViewById<TextView>(R.id.statusTabWidth)
                val originalWidth = a.settingsStore.tabWidth
                val original = a.settingsStore.showStatusBar
                try {
                    a.settingsStore.showStatusBar = true
                    fun resize(dp: Int) {
                        bar.measure(View.MeasureSpec.makeMeasureSpec((dp * a.resources.displayMetrics.density).toInt(),
                            View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
                    }
                    resize(900)
                    assertEquals(View.VISIBLE, shortcut.visibility)
                    val height = bar.measuredHeight
                    resize(240)
                    assertEquals(View.GONE, shortcut.visibility)
                    assertEquals(height, bar.measuredHeight)
                    a.tabManager.createNewTab()
                    resize(900)
                    assertEquals("Tab: $originalWidth", shortcut.text.toString())
                    for (width in listOf(2, 4, 8)) {
                        shortcut.performClick()
                        val popup = requireNotNull(a.statusPopup)
                        assertTrue(popup.isShowing)
                        val options = popup.contentView as android.view.ViewGroup
                        val rows = (0 until options.childCount).map { options.getChildAt(it) }.filter { it.id == R.id.rowRoot }
                        fun label(row: View) = row.findViewById<TextView>(R.id.tvOptionTitle).text.toString()
                        assertEquals("${a.settingsStore.tabWidth} spaces", label(rows.single { it.isSelected }))
                        rows.single { label(it) == "$width spaces" }.performClick()
                        assertFalse(popup.isShowing)
                        assertEquals("Tab: $width", shortcut.text.toString())
                        assertEquals(width, a.editorView.tabWidth)
                    }
                    a.settingsStore.showStatusBar = false
                    assertFalse(shortcut.isShown)
                } finally {
                    a.settingsStore.tabWidth = originalWidth
                    a.settingsStore.showStatusBar = original
                }
            }
        }
    }

    @Test
    fun changingPaletteKeepsBackwardSelectionAndDocument() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val original = a.settingsStore.theme
                val editor = a.editorView
                editor.insertTextAtCursor("a😀bc")
                editor.selectionManager.setSelection(5, 1, 5)
                val doc = a.tabManager.activeTab!!.document
                try {
                    for (id in listOf("LIGHT", "AMOLED", "DARK")) {
                        a.settingsStore.theme = id
                        val palette = editor.theme
                        assertEquals(id.lowercase(), palette.id)
                        val bar = a.findViewById<View>(R.id.topBar)
                        assertEquals(palette.surface, (bar.background as android.graphics.drawable.ColorDrawable).color)
                        assertEquals(palette.backgroundColor, palette.gutterBackgroundColor)
                        assertSame(doc, a.tabManager.activeTab!!.document)
                        assertEquals(1, editor.selectionManager.cursorOffset)
                        assertEquals(5, editor.selectionManager.maxOffset)
                    }
                } finally {
                    a.settingsStore.theme = original
                }
            }
        }
    }

    @Test
    fun openingPreferenceAppliesOnlyToNewInternalFilesAndViewCanSaveEdits() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsStore(context)
        val original = settings.openInViewMode
        val file = File.createTempFile("preference", ".txt", context.cacheDir)
        try {
            settings.openInViewMode = true
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    assertTrue(a.editorView.isEditable)
                    a.openUriInTab(Uri.fromFile(file))
                }
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    assertFalse(a.editorView.isEditable)
                    a.switchToEditMode()
                    a.editorView.insertTextAtCursor("explicit save")
                    a.switchToViewMode()
                    a.saveActiveTabOrSaveAs()
                }
                scenario.awaitFileTasks()
                assertEquals("explicit save", file.readText())
                scenario.onActivity { a ->
                    assertFalse(a.tabManager.activeTab!!.isModified)
                    assertFalse(a.editorView.isEditable)
                    a.tabManager.createNewTab()
                    assertTrue(a.editorView.isEditable)
                }
            }
        } finally {
            settings.openInViewMode = original
            file.delete()
        }
    }

    @Test
    fun duplicateExternalOpenRetainsModeSelectionViewportAndUndo() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("tabs", ".txt", context.cacheDir)
        val uri = Uri.fromFile(file)
        try {
            file.writeText("😀start\n" + "line\n".repeat(500))
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { it.openUriInTab(uri, fromExternal = true) }
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    val view = a.editorView
                    val fileTab = a.tabManager.activeTab!!
                    assertFalse(view.isEditable)
                    a.switchToEditMode()
                    view.insertTextAtCursor("a")
                    view.selectionManager.setSelection(6, 1, fileTab.document.getUtf16Length())
                    view.setScrollOffsets(0f, view.lineHeight * 150.25f)
                    val draft = a.tabManager.createNewTab()
                    assertTrue(view.isEditable)
                    a.switchToViewMode()
                    a.openUriInTab(uri, fromExternal = true)
                    assertSame(fileTab, a.tabManager.activeTab)
                    assertEquals(2, a.tabManager.tabs.size)
                    assertTrue(view.isEditable)
                    assertEquals(6, view.selectionManager.start)
                    assertEquals(1, view.selectionManager.end)
                    assertEquals(150.25f, view.scrollYOffset / view.lineHeight, 0.01f)
                    a.tabManager.selectTab(draft)
                    assertFalse(view.isEditable)
                    assertEquals(0, view.selectionManager.end)
                }
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    a.tabManager.selectTab(0)
                    assertTrue(a.editorView.undo())
                    assertEquals("😀start", a.editorView.document!!.getLine(0, true))
                }
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun reversedSelectionAndReadingPositionSurviveReflowAndRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val view = a.editorView
                val tab = a.tabManager.createNewTab(initialText = "😀abcdef\n" + ("x".repeat(250) + "\n").repeat(300))
                a.switchToViewMode()
                view.wordWrap = true
                view.selectionManager.setSelection(7, 2, tab.document.getUtf16Length())
                val row = view.wrapLayout!!.getVisualRowForLogicalLine(80, 1)
                view.setScrollOffsets(0f, (row + 0.25f) * view.lineHeight)
                val before = view.viewportAnchor()!!
                a.tabManager.createNewTab()
                view.fontSizeSp = 22f
                a.tabManager.selectTab(tab)
                assertFalse(view.isEditable)
                val after = view.viewportAnchor()!!
                assertEquals(80, after.line)
                assertTrue(before.column >= after.column && before.column < after.column + view.wrapLayout!!.maxCols)
                assertEquals(0.25f, after.rowFraction, 0.01f)
            }
            scenario.recreate()
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val view = a.editorView
                assertFalse(view.isEditable)
                assertEquals(7, view.selectionManager.start)
                assertEquals(2, view.selectionManager.end)
                assertEquals(80, view.viewportAnchor()!!.line)
            }
        }
    }

    @Test
    fun missingWriteGrantOnResumeLocksEditsWithoutLosingTheDraft() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.createNewTab(uri = Uri.parse("content://texto.revoked/note"))
                a.editorView.insertTextAtCursor("pending")
            }
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val tab = a.tabManager.activeTab!!
                assertTrue(tab.isReadOnly && tab.document.isReadOnly())
                assertFalse(a.editorView.isEditable)
                a.editorView.insertTextAtCursor("blocked")
                assertFalse(a.editorView.undo())
                assertTrue(tab.isModified)
                assertEquals("pending", tab.document.getLine(0))
            }
        }
    }

    @Test
    fun findRefreshOnTabSwitchDoesNotMoveTheSelection() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.createNewTab(initialText = "match 😀tail")
                a.editorView.selectionManager.setSelection(10, 6, 12)
                a.tabManager.createNewTab()
                a.showFindBar()
                a.findViewById<EditText>(R.id.etFindQuery).setText("match")
                a.tabManager.selectTab(1)
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                assertEquals(1, a.currentMatches.size)
                assertEquals(10, a.editorView.selectionManager.start)
                assertEquals(6, a.editorView.selectionManager.end)
                a.editorView.moveCursorLeft()
                assertFalse(a.searchPending)
                a.findNext()
                assertEquals(0, a.editorView.selectionManager.start)
            }
        }
    }

    @Test
    fun testTabCounterAndTabSwitcherOpen() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        val instrumentation = InstrumentationRegistry.getInstrumentation()

        scenario.onActivity { activity ->
            val tvActiveTitle = activity.findViewById<TextView>(R.id.tvActiveTitle)
            assertTrue(tvActiveTitle.text.contains("Untitled 1"))

            activity.findViewById<View>(R.id.pillActive).performClick()
        }
        instrumentation.waitForIdleSync()

        scenario.onActivity { activity ->
            val overlay = activity.findViewById<android.view.View>(R.id.tabDropdownOverlay)
            assertEquals(android.view.View.VISIBLE, overlay.visibility)

            val tvHeader = activity.findViewById<TextView>(R.id.tvTabCountHeader)
            assertEquals("1", tvHeader.text.toString())

            val btnNewTab = activity.findViewById<View>(R.id.btnDropdownNewTab)
            assertNotNull(btnNewTab)
            btnNewTab.performClick()
        }
        instrumentation.waitForIdleSync()

        scenario.onActivity { activity ->
            val tvActiveTitle = activity.findViewById<TextView>(R.id.tvActiveTitle)
            val tvSecondTitle = activity.findViewById<TextView>(R.id.tvSecondTitle)
            assertTrue(tvActiveTitle.text.contains("Untitled 2"))
            assertTrue(tvSecondTitle.text.contains("Untitled 1"))
        }

        scenario.close()
    }

    @Test
    fun testTabSwitching() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        val instrumentation = InstrumentationRegistry.getInstrumentation()

        scenario.onActivity { activity ->
            // Create second tab
            activity.tabManager.createNewTab("Untitled 1")
            assertEquals(2, activity.tabManager.tabs.size)
            assertEquals(1, activity.tabManager.activeTabIndex)
            assertEquals("Untitled 1", activity.tabManager.activeTab?.title)

            // Switch back to tab 0
            activity.tabManager.selectTab(0)
            assertEquals(0, activity.tabManager.activeTabIndex)
            assertEquals("Untitled 1", activity.tabManager.activeTab?.title)

            val tvActiveTitle = activity.findViewById<TextView>(R.id.tvActiveTitle)
            assertTrue(tvActiveTitle.text.contains("Untitled 1"))
        }

        scenario.close()
    }

    @Test
    fun testUntitledWithContentShowsSaveAsPrompt() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val tab = activity.tabManager.createNewTab("Untitled 1")
            tab.document.insert(0, "Important meeting notes")

            val action = activity.tabManager.checkCloseAction(tab)
            assertTrue("Untitled tab with content must prompt Save As", action is CloseAction.PromptSaveAs)

            // Close with force=false must fail
            val closed = activity.tabManager.closeTab(tab, force = false)
            assertFalse(closed)
            assertEquals(2, activity.tabManager.tabs.size)

            // Force close succeeds
            activity.tabManager.forceCloseTab(tab)
            assertEquals(1, activity.tabManager.tabs.size)
            assertEquals("Untitled 1", activity.tabManager.activeTab?.title)
        }

        scenario.close()
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun recreationDismissesClosePromptWithoutDiscardingDraft() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            lateinit var prompt: View
            scenario.onActivity { a ->
                val tab = a.tabManager.activeTab!!
                tab.document.insert(0, "keep this")
                a.requestCloseTab(tab)
                prompt = WindowInspector.getGlobalWindowViews()
                    .single { it.findViewById<View>(R.id.btnConfirmPrimary) != null }
            }
            scenario.recreate()
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                assertFalse(prompt.isAttachedToWindow)
                val doc = a.tabManager.activeTab!!.document
                assertTrue(doc.isModified())
                assertEquals("keep this", doc.getTextSlice(0, 9))
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun cancelClosePreservesErasedDraftAndUndo() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { activity ->
                val tab = activity.tabManager.activeTab!!
                tab.document.insert(0, "note")
                tab.document.delete(0, 4)
                activity.requestCloseTab(tab)
            }
            scenario.onActivity { activity ->
                val dialog = WindowInspector.getGlobalWindowViews()
                    .single { it.findViewById<View>(R.id.btnConfirmPrimary) != null }
                assertEquals("Save as", dialog.findViewById<Button>(R.id.btnConfirmPrimary).text.toString())
                assertTrue(dialog.findViewById<Button>(R.id.btnConfirmCancel).performClick())
                val doc = activity.tabManager.activeTab!!.document
                assertTrue(doc.isModified())
                doc.undo()
                assertEquals("note", doc.getTextSlice(0, 4))
            }
        }
    }

    @Test
    fun testBlankUntitledTabClosesSilently() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val blankTab = activity.tabManager.createNewTab("Untitled 1")
            assertTrue(blankTab.isEmptyOrWhitespace)

            val action = activity.tabManager.checkCloseAction(blankTab)
            assertEquals(CloseAction.CloseSilently, action)

            val closed = activity.tabManager.closeTab(blankTab, force = false)
            assertTrue("Blank untitled tab must close silently", closed)
            assertEquals(1, activity.tabManager.tabs.size)
            assertEquals("Untitled 1", activity.tabManager.activeTab?.title)
        }

        scenario.close()
    }

    @Test
    fun swipeCommitsOnlyOnReleaseAndWrapsInBothDirections() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                repeat(4) { a.tabManager.createNewTab("f$it") }
                a.editorView.insertTextAtCursor("abc")
                a.editorView.selectionManager.setSelection(3, 1, 3)
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                val manager = a.tabManager
                val original = manager.activeTab
                assertEquals(5, manager.tabs.size)
                val close = a.findViewById<View>(R.id.btnCloseActiveTab)
                drag(a, close, 72, 0)
                drag(a, close, 72, 72, MotionEvent.ACTION_CANCEL)
                drag(a, close, 20, 20)
                assertSame(original, manager.activeTab)
                assertEquals(5, manager.tabs.size)
                assertEquals(1, a.editorView.selectionManager.cursorOffset)
                assertEquals(3, a.editorView.selectionManager.maxOffset)
                for (control in listOf(a.btnTabs, a.btnModeToggle, a.findViewById<View>(R.id.btnMore))) {
                    drag(a, control, -90, -90)
                    assertSame(original, manager.activeTab)
                }
                assertTrue(a.editorView.isEditable)
                drag(a, close, -64, -64)
                assertEquals(0, manager.activeTabIndex)
                assertEquals("Untitled 1", manager.activeTab?.title)
                drag(a, a.findViewById(R.id.headerTabArea), 64, 64)
                assertSame(original, manager.activeTab)
                assertEquals(5, manager.tabs.size)
            }
        }
    }

    @Test
    fun minimalHeaderKeepsMultiDigitCountAndSwipes() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            val settings = SettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
            val initial = settings.tabStripEnabled
            try {
                scenario.onActivity { a ->
                    repeat(10) { a.tabManager.createNewTab("tab$it.txt") }
                    a.settingsStore.tabStripEnabled = false
                }
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                scenario.onActivity { a ->
                    assertEquals(View.GONE, a.findViewById<View>(R.id.pillSecond).visibility)
                    assertEquals(View.GONE, a.findViewById<View>(R.id.btnCloseActiveTab).visibility)
                    val count = a.findViewById<TextView>(R.id.tvTabCountChip)
                    assertEquals("11", count.text.toString())
                    assertTrue(count.width >= count.paint.measureText("11"))
                    drag(a, a.findViewById(R.id.headerTabArea), -60, -60)
                    assertEquals(0, a.tabManager.activeTabIndex)
                }
            } finally {
                settings.tabStripEnabled = initial
            }
        }
    }

    @Test
    fun measuredStripMirrorsAtLargeTextAndRetainsNextInSwipeOrder() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.activeTab!!.title = "first"
                a.tabManager.createNewTab("middle")
                a.tabManager.createNewTab("last")
                a.editorView.insertTextAtCursor("dirty")
                val bar = a.findViewById<View>(R.id.topBar)
                val title = a.findViewById<TextView>(R.id.tvActiveTitle)
                val neighbor = a.findViewById<View>(R.id.pillSecond)
                val close = a.findViewById<View>(R.id.btnCloseActiveTab)
                val active = a.findViewById<View>(R.id.pillActive)
                val dot = a.findViewById<View>(R.id.dotActiveModified)
                title.textSize = 28f
                bar.layoutDirection = View.LAYOUT_DIRECTION_RTL
                val density = a.resources.displayMetrics.density
                val width = (520 * density).toInt()
                val height = (48 * density).toInt()
                bar.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                bar.layout(0, 0, width, height)
                assertEquals("first", a.findViewById<TextView>(R.id.tvSecondTitle).text.toString())
                assertEquals(View.VISIBLE, dot.visibility)
                assertTrue(dot.left >= title.right)
                assertTrue(close.right <= title.left)
                assertTrue(neighbor.right <= active.left)
                assertTrue(neighbor.isClickable)
                assertTrue(neighbor.height >= height)
                neighbor.performClick()
                assertEquals(0, a.tabManager.activeTabIndex)
            }
        }
    }

    private fun drag(a: MainActivity, start: View, moveDp: Int, endDp: Int, end: Int = MotionEvent.ACTION_UP) {
        val position = IntArray(2)
        start.getLocationInWindow(position)
        val time = android.os.SystemClock.uptimeMillis()
        val original = a.editorView.document
        val countX = a.btnTabs.x
        fun send(action: Int, distance: Int, elapsed: Long) {
            val x = position[0] + start.width / 2f + distance * a.resources.displayMetrics.density
            val event = MotionEvent.obtain(time, time + elapsed, action, x, position[1] + start.height / 2f, 0)
            a.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, 0, 0)
        send(MotionEvent.ACTION_MOVE, moveDp, 50)
        assertSame(original, a.editorView.document)
        assertEquals(countX, a.btnTabs.x, 0f)
        send(MotionEvent.ACTION_MOVE, endDp, 100)
        assertSame(original, a.editorView.document)
        send(end, endDp, 150)
    }
}
