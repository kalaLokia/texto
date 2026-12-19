package xyz.kalalokia.texto

import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.CompoundButton
import android.widget.ScrollView
import android.widget.LinearLayout
import androidx.core.view.children
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.editor.ExtraKeyRow
import xyz.kalalokia.texto.theme.EditorTheme
import xyz.kalalokia.texto.ui.KeyRowCustomizerActivity
import xyz.kalalokia.texto.ui.MainActivity
import xyz.kalalokia.texto.ui.SettingsActivity
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorSettingsInstrumentedTest {

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val draftStore = DraftStore(context)
        draftStore.clearAllDrafts()
    }

    @Test
    fun testSettingsApplyToEditorView() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val editorView = activity.findViewById<EditorView>(R.id.editorView)
            val settings = activity.settingsStore

            // Test line numbers toggle
            settings.showLineNumbers = false
            activity.applySettings()
            assertFalse(editorView.showLineNumbers)
            assertEquals(0f, editorView.gutterRenderer.gutterWidth, 0.01f)

            settings.showLineNumbers = true
            activity.applySettings()
            assertTrue(editorView.showLineNumbers)
            assertTrue(editorView.gutterRenderer.gutterWidth > 0f)

            // Test highlight current line
            settings.highlightCurrentLine = false
            activity.applySettings()
            assertFalse(editorView.highlightCurrentLine)

            settings.highlightCurrentLine = true
            activity.applySettings()
            assertTrue(editorView.highlightCurrentLine)

            // Test show whitespace
            settings.showWhitespace = true
            activity.applySettings()
            assertTrue(editorView.showWhitespace)

            // Test font size
            settings.fontSizeSp = 20f
            activity.applySettings()
            assertEquals(20f, editorView.fontSizeSp, 0.01f)

            // Test font family
            settings.fontFamily = "Sans-Serif"
            activity.applySettings()
            assertEquals("Sans-Serif", editorView.fontFamily)

            // Test tab width and spaces
            settings.tabWidth = 2
            settings.useSpacesForTab = true
            activity.applySettings()
            assertEquals(2, editorView.tabWidth)
            assertTrue(editorView.useSpacesForTab)

            // Test themes
            settings.theme = "LIGHT"
            activity.applySettings()
            assertEquals(EditorTheme.LIGHT.id, editorView.theme.id)

            settings.theme = "AMOLED"
            activity.applySettings()
            assertEquals(EditorTheme.AMOLED.id, editorView.theme.id)
        }

        scenario.close()
    }

    @Test
    fun joinedHeaderKeepsCountReachable() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val pillActive = activity.findViewById<View>(R.id.pillActive)
            val tvActiveTitle = activity.findViewById<TextView>(R.id.tvActiveTitle)
            val pillSecond = activity.findViewById<View>(R.id.pillSecond)
            val chipTabList = activity.findViewById<View>(R.id.chipTabList)

            assertNotNull(pillActive)
            assertNotNull(tvActiveTitle)
            assertTrue(tvActiveTitle.text.contains("Untitled"))

            // One tab still opens the switcher.
            assertEquals(View.GONE, pillSecond.visibility)
            assertEquals(View.VISIBLE, chipTabList.visibility)
            assertEquals("1", activity.findViewById<TextView>(R.id.tvTabCountChip).text)

            chipTabList.performClick()
            assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.tabDropdownOverlay).visibility)
            activity.hideTabSwitcher()

            activity.tabManager.createNewTab("File2.txt")
            activity.updateTabsUI()
            assertEquals(View.VISIBLE, pillSecond.visibility)
            assertEquals(View.VISIBLE, chipTabList.visibility)

            activity.tabManager.createNewTab("File3.txt")
            activity.updateTabsUI()
            assertEquals(View.VISIBLE, pillSecond.visibility)
            assertEquals(View.VISIBLE, chipTabList.visibility)
        }

        scenario.close()
    }

    @Test
    fun testKeyRowCustomizerConfiguration() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val extraKeyRow = activity.findViewById<ExtraKeyRow>(R.id.extraKeyRow)
            val settings = activity.settingsStore

            val customKeys = listOf("Tab", "Ctrl", "/", "{", "}")
            settings.keyRowKeys = customKeys
            activity.applySettings()

            assertEquals(customKeys, extraKeyRow.currentKeys)
        }

        scenario.close()
    }

    @Test
    fun settingsIndexOpensOnlyTheRequestedCategory() {
        val destinations = linkedMapOf(
            R.id.categoryAppearance to R.id.tvFontSizeValue,
            R.id.categoryEditor to R.id.switchWordWrap,
            R.id.categoryKeyboard to R.id.rowKeyRowCustomizer,
            R.id.categoryTabs to R.id.switchTabStrip,
            R.id.categoryFiles to R.id.switchOpenInViewMode,
            R.id.categoryReader to R.id.rowReaderTheme,
            R.id.categoryAdvanced to R.id.rowTerminalCli,
            R.id.categoryAbout to R.id.tvSettingsSignature
        )
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val content = activity.findViewById<LinearLayout>(R.id.settingsContent)
                val groups = content.children.filterIsInstance<LinearLayout>().map { group ->
                    group.children.filter { it.isClickable }.map { it.id }.toList()
                }.toList()
                assertEquals(destinations.keys.chunked(4), groups)
                for ((category, control) in destinations) {
                    assertNull(activity.findViewById<View>(control))
                    activity.findViewById<View>(category).performClick()
                    assertNotNull(activity.findViewById<View>(control))
                    if (category == R.id.categoryAbout) {
                        assertEquals("Created by kalaLokia", activity.findViewById<TextView>(control).text)
                    }
                    activity.findViewById<View>(R.id.btnSettingsBack).performClick()
                    assertNotNull(activity.findViewById<View>(category))
                }
            }
        }
    }

    @Test
    fun recreationKeepsCategoryAndBackRestoresIndexPosition() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            var indexY = 0
            scenario.onActivity { activity ->
                val scroll = activity.findViewById<ScrollView>(R.id.settingsScroll)
                // Exercise a short window even on a tall emulator.
                scroll.layoutParams = scroll.layoutParams.apply { height = 400 }
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val scroll = activity.findViewById<ScrollView>(R.id.settingsScroll)
                scroll.scrollTo(0, 220)
                indexY = scroll.scrollY
                assertTrue(indexY > 0)
                activity.findViewById<View>(R.id.categoryAdvanced).performClick()
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertNotNull(activity.findViewById<View>(R.id.switchFullscreen))
                val scroll = activity.findViewById<ScrollView>(R.id.settingsScroll)
                scroll.layoutParams = scroll.layoutParams.apply { height = 400 }
                activity.onBackPressedDispatcher.onBackPressed()
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertNotNull(activity.findViewById<View>(R.id.categoryAdvanced))
                assertEquals(indexY, activity.findViewById<ScrollView>(R.id.settingsScroll).scrollY)
            }
        }
    }

    @Test
    fun overflowAndSettingsShareDisplayChoicesWithoutLosingSelection() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val store = SettingsStore(instrumentation.targetContext)
        val wrap = store.wordWrap
        val numbers = store.showLineNumbers
        try {
            ActivityScenario.launch(MainActivity::class.java).use { main ->
                main.awaitFileTasks()
                main.onActivity { a ->
                    a.editorView.insertTextAtCursor("a😀bc")
                    a.editorView.selectionManager.setSelection(5, 1, 5)
                    a.findViewById<View>(R.id.btnMore).performClick()
                    val menu = checkNotNull(a.lastOverflowPopupView)
                    menu.findViewById<View>(R.id.menuWordWrap).performClick()
                    menu.findViewById<View>(R.id.menuLineNumbers).performClick()
                }
                val monitor = instrumentation.addMonitor(SettingsActivity::class.java.name, null, false)
                try {
                    main.onActivity { a ->
                        checkNotNull(a.lastOverflowPopupView).findViewById<View>(R.id.menuSettings).performClick()
                    }
                    val a = instrumentation.waitForMonitorWithTimeout(monitor, 5000) as SettingsActivity
                    instrumentation.waitForIdleSync()
                    instrumentation.runOnMainSync {
                        a.findViewById<View>(R.id.categoryEditor).performClick()
                        val wrapToggle = a.findViewById<CompoundButton>(R.id.switchWordWrap)
                        val numbersToggle = a.findViewById<CompoundButton>(R.id.switchLineNumbers)
                        assertEquals(!wrap, wrapToggle.isChecked)
                        assertEquals(!numbers, numbersToggle.isChecked)
                        wrapToggle.performClick()
                        numbersToggle.performClick()
                        assertEquals(wrap, store.wordWrap)
                        assertEquals(numbers, store.showLineNumbers)
                        a.onBackPressedDispatcher.onBackPressed()
                        a.findViewById<View>(R.id.btnSettingsBack).performClick()
                    }
                } finally {
                    instrumentation.removeMonitor(monitor)
                }
                // The main queue can be idle before Android resumes the editor.
                val deadline = android.os.SystemClock.elapsedRealtime() + 5000
                while (main.state != androidx.lifecycle.Lifecycle.State.RESUMED &&
                    android.os.SystemClock.elapsedRealtime() < deadline) android.os.SystemClock.sleep(10)
                assertEquals(androidx.lifecycle.Lifecycle.State.RESUMED, main.state)
                main.onActivity { a ->
                    assertEquals(wrap, a.editorView.wordWrap)
                    assertEquals(numbers, a.editorView.showLineNumbers)
                    assertEquals(5, a.editorView.selectionManager.start)
                    assertEquals(1, a.editorView.selectionManager.end)
                    a.findViewById<View>(R.id.btnMore).performClick()
                    val menu = checkNotNull(a.lastOverflowPopupView)
                    assertEquals(wrap, menu.findViewById<CompoundButton>(R.id.menuWordWrap).isChecked)
                    assertEquals(numbers, menu.findViewById<CompoundButton>(R.id.menuLineNumbers).isChecked)
                }
            }
        } finally {
            store.wordWrap = wrap
            store.showLineNumbers = numbers
        }
    }

    @Test
    fun reopeningCategoriesPreservesExplicitChoicesAndKeyOrder() {
        val store = SettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val strip = store.tabStripEnabled
        val theme = store.theme
        val amoled = store.systemDarkAmoled
        val keys = store.keyRowKeys
        try {
            store.tabStripEnabled = false
            store.theme = "FOLLOW_SYSTEM"
            store.systemDarkAmoled = true
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    a.findViewById<View>(R.id.categoryTabs).performClick()
                    assertFalse(a.findViewById<CompoundButton>(R.id.switchTabStrip).isChecked)
                    a.onBackPressedDispatcher.onBackPressed()
                    a.findViewById<View>(R.id.categoryAppearance).performClick()
                    val black = a.findViewById<CompoundButton>(R.id.switchSystemDarkAmoled)
                    assertTrue(black.isChecked)
                    black.performClick()
                    assertFalse(store.systemDarkAmoled)
                }
                scenario.recreate()
                scenario.onActivity { a ->
                    assertFalse(a.findViewById<CompoundButton>(R.id.switchSystemDarkAmoled).isChecked)
                    assertFalse(store.tabStripEnabled)
                    assertEquals(keys, store.keyRowKeys)
                    assertEquals("FOLLOW_SYSTEM", store.theme)
                }
            }
        } finally {
            store.tabStripEnabled = strip
            store.theme = theme
            store.systemDarkAmoled = amoled
        }
    }

    @Test
    fun readerFollowsEditorUntilExplicitlyOverridden() {
        val store = SettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val theme = store.theme
        val reader = store.readerTheme
        try {
            store.theme = "AMOLED"
            store.readerTheme = null
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    assertEquals(EditorTheme.AMOLED, a.getEffectiveReaderTheme())
                    a.toggleReaderTheme()
                    assertEquals(EditorTheme.LIGHT, a.getEffectiveReaderTheme())
                    assertEquals(EditorTheme.AMOLED, a.editorView.theme)
                    a.toggleReaderTheme()
                    assertEquals(EditorTheme.AMOLED, a.getEffectiveReaderTheme())
                    a.settingsStore.theme = "LIGHT"
                    assertEquals(EditorTheme.AMOLED, a.getEffectiveReaderTheme())
                    assertEquals(EditorTheme.LIGHT, a.editorView.theme)
                }
            }
        } finally {
            store.theme = theme
            store.readerTheme = reader
        }
    }

    @Test
    fun testKeyRowCustomizerActivityLaunch() {
        val scenario = ActivityScenario.launch(KeyRowCustomizerActivity::class.java)
        scenario.onActivity { activity ->
            assertNotNull(activity)
            val previewContainer = activity.findViewById<LinearLayout>(R.id.keyRowPreviewContainer)
            assertNotNull(previewContainer)
            assertTrue(previewContainer.childCount > 0)
        }
        scenario.close()
    }
}
