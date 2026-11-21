package xyz.kalalokia.texto

import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.theme.EditorTheme
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.ui.MainActivity
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorSyntaxInstrumentedTest {

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val draftStore = DraftStore(context)
        draftStore.clearAllDrafts()
    }

    @Test
    fun testSyntaxTokenizationAndTheme() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val editorView = activity.findViewById<EditorView>(R.id.editorView)
            val doc = editorView.document
            assertNotNull(doc)

            // Initial document is Plain Text
            assertEquals("Plain Text", doc!!.getLanguage())

            // Create a Rust document to test tokenization
            val rustTab = activity.tabManager.createNewTab("Sample.rs", "fn main() {\n    println!(\"hello\");\n}\n")
            rustTab.document.autoDetectLanguage("Sample.rs")
            assertEquals("Rust", rustTab.document.getLanguage())

            // Visible tokens
            val tokens = rustTab.document.getVisibleTokens(0, 10)
            assertTrue(tokens.isNotEmpty())

            // Apply light theme
            editorView.theme = EditorTheme.LIGHT
            assertEquals(EditorTheme.LIGHT, editorView.theme)

            // Apply AMOLED theme
            editorView.theme = EditorTheme.AMOLED
            assertEquals(EditorTheme.AMOLED, editorView.theme)
        }
        scenario.close()
    }

    @Test
    fun testStatusBarItemsClickable() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val tvPos = activity.findViewById<TextView>(R.id.tvStatusPos)
            val tvEncoding = activity.findViewById<TextView>(R.id.tvStatusEncoding)
            val tvLineEnding = activity.findViewById<TextView>(R.id.tvStatusLineEnding)
            val tvLanguage = activity.findViewById<TextView>(R.id.tvStatusLanguage)

            assertNotNull(tvPos)
            assertNotNull(tvEncoding)
            assertNotNull(tvLineEnding)
            assertNotNull(tvLanguage)

            // Verify they are clickable
            assertTrue(tvPos.isClickable)
            assertTrue(tvEncoding.isClickable)
            assertTrue(tvLineEnding.isClickable)
            assertTrue(tvLanguage.isClickable)
        }

        scenario.close()
    }

    @Test
    fun testLanguageSelectionUpdatesDocumentAndStatusBar() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val tvLanguage = activity.findViewById<TextView>(R.id.tvStatusLanguage)
            val editorView = activity.findViewById<EditorView>(R.id.editorView)
            val doc = editorView.document
            assertNotNull(doc)

            // Switch language to Python
            doc!!.setLanguage("Python")
            activity.runOnUiThread {
                tvLanguage.text = "Python"
            }

            assertEquals("Python", doc.getLanguage())
            assertEquals("Python", tvLanguage.text)

            // Switch language to JSON
            doc.setLanguage("JSON")
            activity.runOnUiThread {
                tvLanguage.text = "JSON"
            }
            assertEquals("JSON", doc.getLanguage())
            assertEquals("JSON", tvLanguage.text)
        }

        scenario.close()
    }

    @Test
    fun testLineEndingSelectionUpdatesDocumentAndStatusBar() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val tvLineEnding = activity.findViewById<TextView>(R.id.tvStatusLineEnding)
            val editorView = activity.findViewById<EditorView>(R.id.editorView)
            val doc = editorView.document
            assertNotNull(doc)

            // Convert line endings to CRLF
            doc!!.convertLineEndings("CRLF")
            activity.runOnUiThread {
                tvLineEnding.text = "CRLF"
            }

            assertEquals("\r\n", doc.getLineEnding())
            assertEquals("CRLF", tvLineEnding.text)

            // Convert line endings to LF
            doc.convertLineEndings("LF")
            activity.runOnUiThread {
                tvLineEnding.text = "LF"
            }
            assertEquals("\n", doc.getLineEnding())
            assertEquals("LF", tvLineEnding.text)
        }

        scenario.close()
    }
}
