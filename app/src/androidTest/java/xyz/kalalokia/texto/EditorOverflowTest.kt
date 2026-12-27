package xyz.kalalokia.texto

import android.net.Uri
import androidx.core.view.descendants
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.ui.MainActivity
import java.io.File

class EditorOverflowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val settings = SettingsStore(context)

    @Before @After fun resetDrafts() = DraftStore(context).clearAllDrafts()

    private fun MainActivity.menu(): View {
        findViewById<View>(R.id.btnMore).performClick()
        return checkNotNull(lastOverflowPopupView)
    }

    @Test fun textToolsRespectModeAndSelection() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.editorView.insertTextAtCursor("one")
                a.editorView.selectionManager.setSelection(3, 0, 3)
                a.menu().findViewById<View>(R.id.menuTextTools).performClick()
                a.currentBottomSheet!!.dismiss()
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { a ->
                assertEquals(3, a.editorView.selectionManager.start)
                assertEquals(0, a.editorView.selectionManager.end)
                a.menu().findViewById<View>(R.id.menuTextTools).performClick()
                val root = a.currentBottomSheet!!.window!!.decorView as android.view.ViewGroup
                root.descendants.filterIsInstance<TextView>().single { it.text == "Duplicate" }.performClick()
            }
            var applied = false
            for (i in 1..100) {
                scenario.onActivity { applied = it.editorView.document!!.getUtf16Length() > 3 }
                if (applied) break
                android.os.SystemClock.sleep(20)
            }
            scenario.onActivity { a ->
                assertTrue(applied)
                assertTrue(a.editorView.undo())
                assertEquals(3, a.editorView.document!!.getUtf16Length())
                assertEquals("one", a.editorView.document!!.getTextSlice(0, 3))
                a.menu().findViewById<View>(R.id.menuTextTools).performClick()
                val root = a.currentBottomSheet!!.window!!.decorView as android.view.ViewGroup
                val stale = root.descendants.filterIsInstance<TextView>().single { it.text == "Duplicate" }
                a.switchToViewMode()
                stale.performClick()
                assertEquals(3, a.editorView.document!!.getUtf16Length())
                assertEquals(View.GONE, a.menu().findViewById<View>(R.id.menuTextTools).visibility)
            }
        }
    }

    @Test fun hiddenStatusUsesSameFormatPickers() {
        lateinit var encoding: android.app.Dialog
        val original = settings.showStatusBar
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    a.settingsStore.showStatusBar = false
                    a.menu().findViewById<View>(R.id.menuDocumentFormat).performClick()
                    a.currentBottomSheet!!.findViewById<View>(R.id.rowDocLineEnding)!!.performClick()
                    assertTrue(a.endingPopup!!.isShowing)
                    a.endingPopup!!.dismiss()
                    a.showDocumentSheet()
                    a.currentBottomSheet!!.findViewById<View>(R.id.rowDocEncoding)!!.performClick()
                    encoding = checkNotNull(a.currentBottomSheet)
                    assertNotNull(encoding.findViewById<View>(R.id.btnApplyEncoding))
                }
            }
            instrumentation.runOnMainSync { assertFalse(encoding.isShowing) }
        } finally {
            settings.showStatusBar = original
        }
    }

    @Test fun displaySwitchesKeepMenuAndBackwardSelection() {
        val wrap = settings.wordWrap
        val numbers = settings.showLineNumbers
        val status = settings.showStatusBar
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    a.settingsStore.showStatusBar = false
                    val editor = a.editorView
                    editor.insertTextAtCursor("a😀bc")
                    editor.selectionManager.setSelection(5, 1, 5)
                    val menu = a.menu()
                    assertEquals(View.VISIBLE, menu.findViewById<View>(R.id.menuDocumentFormat).visibility)
                    assertEquals(View.GONE, menu.findViewById<View>(R.id.menuReload).visibility)
                    assertEquals(editor.theme.accent, menu.findViewById<TextView>(R.id.tvMenuSaveTitle).currentTextColor)
                    val wordWrap = menu.findViewById<MaterialSwitch>(R.id.menuWordWrap)
                    val lineNumbers = menu.findViewById<MaterialSwitch>(R.id.menuLineNumbers)
                    assertEquals(wrap, wordWrap.isChecked)
                    assertEquals(numbers, lineNumbers.isChecked)
                    wordWrap.performClick()
                    lineNumbers.performClick()
                    assertSame(menu, a.lastOverflowPopupView)
                    assertEquals(!wrap, settings.wordWrap)
                    assertEquals(!numbers, settings.showLineNumbers)
                    assertEquals(!wrap, editor.wordWrap)
                    assertEquals(!numbers, editor.showLineNumbers)
                    assertEquals(5, editor.selectionManager.start)
                    assertEquals(1, editor.selectionManager.end)
                    menu.findViewById<View>(R.id.menuReplace).performClick()
                    assertNull(a.lastOverflowPopupView)
                    assertTrue(a.isReplaceModeExpanded)
                }
            }
        } finally {
            settings.wordWrap = wrap
            settings.showLineNumbers = numbers
            settings.showStatusBar = status
        }
    }

    @Test fun readOnlyMarkdownOffersReaderAndCopyWithoutMutations() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.createNewTab("protected.md", isReadOnly = true)
                val menu = a.menu()
                assertEquals(View.GONE, menu.findViewById<View>(R.id.menuTextTools).visibility)
                assertFalse(menu.findViewById<View>(R.id.menuSave).isEnabled)
                assertFalse(menu.findViewById<View>(R.id.menuReplace).isEnabled)
                assertEquals("Save a copy", menu.findViewById<TextView>(R.id.tvMenuSaveAsTitle).text)
                assertEquals(View.VISIBLE, menu.findViewById<View>(R.id.menuReadMarkdown).visibility)
                assertNull(a.modeHintText)
                assertFalse(a.editorView.onCheckIsTextEditor())
                a.showFindBar(true)
                assertFalse(a.isReplaceModeExpanded)
            }
        }
    }

    @Test fun writableMarkdownInEditDoesNotConsumeExternalEditHint() {
        val edit = settings.hasShownEditHint
        val reader = settings.hasShownMarkdownHint
        val openInView = settings.openInViewMode
        val markdown = File.createTempFile("note", ".md", context.cacheDir)
        val file = File.createTempFile("plain", ".txt", context.cacheDir)
        try {
            settings.hasShownEditHint = false
            settings.hasShownMarkdownHint = false
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity {
                    it.settingsStore.openInViewMode = false
                    it.openUriInTab(Uri.fromFile(markdown))
                }
                scenario.awaitFileTasks()
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    assertTrue(a.editorView.isEditable)
                    assertEquals("Hold for Reader", a.modeHintText)
                    assertFalse(settings.hasShownEditHint)
                    a.openUriInTab(Uri.fromFile(file), fromExternal = true)
                }
                scenario.awaitFileTasks()
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    assertEquals("Tap to edit", a.modeHintText)
                    a.menu()
                    assertNull(a.modeHintText)
                }
            }
        } finally {
            settings.hasShownEditHint = edit
            settings.hasShownMarkdownHint = reader
            settings.openInViewMode = openInView
            markdown.delete()
            file.delete()
        }
    }

    @Test fun externalHintsAreCombinedOnceAndDismissedOnEdit() {
        val edit = settings.hasShownEditHint
        val reader = settings.hasShownMarkdownHint
        val file = File.createTempFile("external", ".md", context.cacheDir)
        val second = File.createTempFile("external2", ".md", context.cacheDir)
        try {
            settings.hasShownEditHint = false
            settings.hasShownMarkdownHint = false
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { it.openUriInTab(Uri.fromFile(file), fromExternal = true) }
                scenario.awaitFileTasks()
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    assertFalse(a.editorView.isEditable)
                    assertNull(a.editorView.emptyHint)
                    assertEquals("Tap to edit · Hold for Reader", a.modeHintText)
                    a.btnModeToggle.performClick()
                    assertTrue(a.editorView.isEditable)
                    assertNull(a.modeHintText)
                    a.openUriInTab(Uri.fromFile(second), fromExternal = true)
                }
                scenario.awaitFileTasks()
                instrumentation.waitForIdleSync()
                scenario.onActivity { a ->
                    assertEquals(Uri.fromFile(second), a.tabManager.activeTab?.uri)
                    assertNull(a.modeHintText)
                }
            }
        } finally {
            settings.hasShownEditHint = edit
            settings.hasShownMarkdownHint = reader
            file.delete()
            second.delete()
        }
    }
}
