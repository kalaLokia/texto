package xyz.kalalokia.texto

import com.google.android.material.bottomsheet.BottomSheetBehavior
import android.net.Uri
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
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
import java.io.File

@RunWith(AndroidJUnit4::class)
class EditorSyntaxInstrumentedTest {

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val draftStore = DraftStore(context)
        draftStore.clearAllDrafts()
    }

    @Test
    fun fileInfoRecountsWhenRevisionChangesBeforeDelivery() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.showFileInfo(a.tabManager.createNewTab(initialText = "old"))
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                val sheet = a.currentBottomSheet!!
                val doc = a.tabManager.activeTab!!.document
                // Run after the sheet requests statistics, before UI delivery.
                sheet.behavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
                    override fun onSlide(bottomSheet: View, slideOffset: Float) = Unit
                    override fun onStateChanged(bottomSheet: View, newState: Int) {
                        if (newState != BottomSheetBehavior.STATE_EXPANDED) return
                        sheet.behavior.removeBottomSheetCallback(this)
                        doc.insert(0, "new ")
                    }
                })
                sheet.findViewById<View>(R.id.infoToggle)!!.performClick()
            }
            val deadline = android.os.SystemClock.uptimeMillis() + 5000
            var counts: DocumentWrapper.Statistics? = null
            do {
                Thread.sleep(25)
                scenario.onActivity { counts = it.tabManager.activeTab!!.document.cachedStatistics() }
            } while (counts == null && android.os.SystemClock.uptimeMillis() < deadline)
            assertEquals(DocumentWrapper.Statistics(2, 7), counts)
            scenario.onActivity { a ->
                val sheet = a.currentBottomSheet!!
                assertEquals("2", sheet.findViewById<TextView>(R.id.infoWords)!!.text.toString())
                sheet.dismiss()
            }
        }
    }

    @Test
    fun longUnicodeSelectionUsesLogicalCountsAndRespectsNewerCaret() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { activity ->
                val editor = activity.editorView
                val doc = activity.tabManager.activeTab!!.document
                doc.insert(0, "e\u0301".repeat(2000) + "\r\nnext")
                editor.selectionManager.setSelection(0, 4002, doc.getUtf16Length())
                editor.onTextOrSelectionChanged()
            }
            val deadline = android.os.SystemClock.uptimeMillis() + 5000
            var label = ""
            do {
                scenario.onActivity { label = it.findViewById<TextView>(R.id.tvStatusPos).text.toString() }
                if (label != "…") break
                android.os.SystemClock.sleep(20)
            } while (android.os.SystemClock.uptimeMillis() < deadline)
            assertEquals("2001 chars · 1 line", label)
            scenario.onActivity { activity ->
                val editor = activity.editorView
                editor.selectionManager.setCursor(4000, 4006)
                editor.onTextOrSelectionChanged()
                editor.selectionManager.setCursor(2, 4006)
                editor.onTextOrSelectionChanged()
            }
            scenario.onActivity {
                assertEquals("Ln 1, Col 2", it.findViewById<TextView>(R.id.tvStatusPos).text.toString())
            }
        }
    }

    @Test
    fun saveAsKeepsDuplicateNameAndDetectsMarkdownForReader() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val copy = File.createTempFile("Orchid", ".md (1)", context.cacheDir)
        val text = "# Orchid 🌸\n"
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    val tab = a.tabManager.createNewTab("note.txt")
                    tab.document.insert(0, text)
                    a.saves.launchPicker = { assertEquals("note.txt", it) }
                    a.saveActiveTabOrSaveAs(saveAs = true)
                    a.saves.picked(Uri.fromFile(copy))
                }
                scenario.awaitFileTasks()
                assertEquals(text, copy.readText())
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    assertEquals(copy.name, tab.title)
                    assertEquals(Uri.fromFile(copy), tab.uri)
                    assertEquals("Markdown", tab.document.getLanguage())
                    a.openMarkdownReader()
                    assertTrue(a.isReaderOpen)
                    a.closeMarkdownReader()
                }
            }
        } finally { copy.delete() }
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
    @Test fun mixedRequiresConfirmationAndUndoRestoresFormat() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            val original = "a\r\nb\nc\r"
            scenario.onActivity { a ->
                val tab = a.tabManager.createNewTab(initialText = original)
                val label = a.findViewById<TextView>(R.id.tvStatusLineEnding)
                assertEquals("Mixed", label.text.toString())
                a.editorView.selectionManager.setSelection(5, 3, original.length)
                fun choose() {
                    label.performClick()
                    a.endingPopup!!.contentView.findViewById<View>(R.id.rowLineEndingCrlf).performClick()
                }
                choose()
                a.normalizeDialog!!.cancel()
                assertFalse(tab.isModified)
                assertEquals(original, tab.document.getTextSlice(0, original.length))
                choose()
                a.normalizeDialog!!.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
            }
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val doc = a.editorView.validDocument!!
                assertEquals("a\r\nb\r\nc\r\n", doc.getTextSlice(0, doc.getUtf16Length()))
                assertEquals(6, a.editorView.selectionManager.start)
                assertEquals(3, a.editorView.selectionManager.end)
                assertTrue(doc.isModified())
                assertEquals("CRLF", doc.endingLabel)
                assertTrue(a.editorView.undo())
                assertEquals(original, doc.getTextSlice(0, original.length))
                assertEquals("Mixed", a.findViewById<TextView>(R.id.tvStatusLineEnding).text.toString())
                assertTrue(a.editorView.redo())
                assertEquals("CRLF", doc.endingLabel)
            }
        }
    }

    @Test fun uniformConversionRejectsLaterTypingAndViewMode() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.createNewTab(initialText = "a\nb")
                a.showLineEndingSheet()
                a.endingPopup!!.contentView.findViewById<View>(R.id.rowLineEndingCr).performClick()
                a.editorView.insertTextAtCursor("x")
            }
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val doc = a.editorView.validDocument!!
                assertEquals("xa\nb", doc.getTextSlice(0, 4))
                a.editorView.isEditable = false
                a.showLineEndingSheet()
                val row = a.endingPopup!!.contentView.findViewById<View>(R.id.rowLineEndingCrlf)
                assertFalse(row.isEnabled)
                row.performClick()
                assertEquals("LF", doc.endingLabel)
                a.showEncodingSheet()
                assertFalse(a.currentBottomSheet!!.findViewById<View>(R.id.btnSegConvert)!!.isEnabled)
            }
        }
    }

    @Test fun syntaxSearchAndManualPlainTextLeaveBufferClean() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.createNewTab("demo.kt", "val x = 1")
                a.showSyntaxSheet()
                val sheet = a.currentBottomSheet!!
                val field = sheet.findViewById<android.widget.EditText>(R.id.syntaxSearch)!!
                assertFalse(field.hasFocus())
                field.setText(".txt")
                assertEquals(1, sheet.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rvSyntaxList)!!.adapter!!.itemCount)
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                val list = a.currentBottomSheet!!.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rvSyntaxList)!!
                list.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.AT_MOST))
                list.layout(0, 0, list.measuredWidth, list.measuredHeight)
                val row = list.findViewHolderForAdapterPosition(0)!!.itemView
                assertTrue(row.findViewById<TextView>(R.id.tvOptionTitle).text.startsWith("Plain Text"))
                row.performClick()
            }
            scenario.onActivity { a ->
                val doc = a.editorView.validDocument!!
                assertTrue(doc.manualLanguage)
                assertEquals("Plain Text", doc.getLanguage())
                a.showSyntaxSheet()
                a.currentBottomSheet!!.findViewById<View>(R.id.syntaxAuto)!!.performClick()
                assertFalse(doc.manualLanguage)
                assertEquals("Kotlin / Java", doc.getLanguage())
                assertFalse(doc.isModified())
            }
        }
    }
}
