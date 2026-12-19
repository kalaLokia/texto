package xyz.kalalokia.texto

import android.net.Uri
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

    @Test fun hiddenStatusUsesSameFormatPickers() {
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
                    assertNotNull(a.currentBottomSheet!!.findViewById<View>(R.id.btnApplyEncoding))
                }
            }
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
