package xyz.kalalokia.texto

import android.net.Uri
import android.view.View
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
            assertTrue(tvActiveTitle.text.contains("Untitled"))

            activity.findViewById<View>(R.id.pillActive).performClick()
        }
        instrumentation.waitForIdleSync()

        scenario.onActivity { activity ->
            val overlay = activity.findViewById<android.view.View>(R.id.tabDropdownOverlay)
            assertEquals(android.view.View.VISIBLE, overlay.visibility)

            val tvHeader = activity.findViewById<TextView>(R.id.tvTabCountHeader)
            assertEquals("1 tab", tvHeader.text.toString())

            val btnNewTab = activity.findViewById<View>(R.id.btnDropdownNewTab)
            assertNotNull(btnNewTab)
            btnNewTab.performClick()
        }
        instrumentation.waitForIdleSync()

        scenario.onActivity { activity ->
            val tvActiveTitle = activity.findViewById<TextView>(R.id.tvActiveTitle)
            val tvSecondTitle = activity.findViewById<TextView>(R.id.tvSecondTitle)
            assertTrue(tvActiveTitle.text.contains("Untitled 1"))
            assertTrue(tvSecondTitle.text.contains("Untitled"))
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
            assertEquals("Untitled", activity.tabManager.activeTab?.title)

            val tvActiveTitle = activity.findViewById<TextView>(R.id.tvActiveTitle)
            assertTrue(tvActiveTitle.text.contains("Untitled"))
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
            assertEquals("Untitled", activity.tabManager.activeTab?.title)
        }

        scenario.close()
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
            assertEquals("Untitled", activity.tabManager.activeTab?.title)
        }

        scenario.close()
    }

    @Test
    fun testSwipeBetweenTabs() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            activity.tabManager.createNewTab("Untitled 1")
            assertEquals(2, activity.tabManager.tabs.size)
            assertEquals(1, activity.tabManager.activeTabIndex)

            // Next tab wraps around
            assertTrue(activity.tabManager.nextTab())
            assertEquals(0, activity.tabManager.activeTabIndex)
            assertEquals("Untitled", activity.tabManager.activeTab?.title)

            // Prev tab wraps around
            assertTrue(activity.tabManager.prevTab())
            assertEquals(1, activity.tabManager.activeTabIndex)
            assertEquals("Untitled 1", activity.tabManager.activeTab?.title)
        }

        scenario.close()
    }
}
