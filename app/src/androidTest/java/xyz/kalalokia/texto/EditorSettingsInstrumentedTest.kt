package xyz.kalalokia.texto

import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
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
    fun testDualPillHeaderTabRendering() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val pillActive = activity.findViewById<View>(R.id.pillActive)
            val tvActiveTitle = activity.findViewById<TextView>(R.id.tvActiveTitle)
            val pillSecond = activity.findViewById<View>(R.id.pillSecond)
            val chipTabList = activity.findViewById<View>(R.id.chipTabList)

            assertNotNull(pillActive)
            assertNotNull(tvActiveTitle)
            assertTrue(tvActiveTitle.text.contains("Untitled"))

            // With 1 tab: second pill and chip are GONE
            assertEquals(View.GONE, pillSecond.visibility)
            assertEquals(View.GONE, chipTabList.visibility)

            // Add second tab: both second pill and counter chip are VISIBLE (Spec: counter always there if > 1)
            activity.tabManager.createNewTab("File2.txt")
            activity.updateTabsUI()
            assertEquals(View.VISIBLE, pillSecond.visibility)
            assertEquals(View.VISIBLE, chipTabList.visibility)

            // Add third tab: both second pill and chip VISIBLE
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
    fun testSettingsActivityLaunch() {
        val scenario = ActivityScenario.launch(SettingsActivity::class.java)
        scenario.onActivity { activity ->
            assertNotNull(activity)
            val tvFontSize = activity.findViewById<TextView>(R.id.tvFontSizeValue)
            assertNotNull(tvFontSize)
            val tvSignature = activity.findViewById<TextView>(R.id.tvSettingsSignature)
            assertNotNull("Signature view should exist in SettingsActivity", tvSignature)
            assertEquals("Created by kalaLokia", tvSignature.text.toString())
        }
        scenario.close()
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
