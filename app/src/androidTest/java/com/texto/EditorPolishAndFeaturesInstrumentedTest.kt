package com.texto

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.texto.core.DocumentWrapper
import com.texto.data.DraftStore
import com.texto.editor.EditorView
import com.texto.ui.MainActivity
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class EditorPolishAndFeaturesInstrumentedTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        DraftStore(context).clearAllDrafts()
    }

    @Test
    fun testSelectionLongPressAndMultiLine() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val sampleText = """
                fun calculateTotal() {
                    val x = 10
                    val y = 20
                    return x + y
                }
            """.trimIndent()

            val doc = DocumentWrapper.fromText(sampleText)
            val editorView = EditorView(context)
            editorView.document = doc

            // 1. Initial state
            assertFalse(editorView.selectionManager.hasSelection)
            assertEquals(0, editorView.selectionManager.cursorOffset)

            // 2. Select All
            editorView.selectAll()
            assertTrue(editorView.selectionManager.hasSelection)
            assertEquals(0, editorView.selectionManager.minOffset)
            assertEquals(doc.getUtf16Length(), editorView.selectionManager.maxOffset)

            // 3. Clear Selection
            editorView.clearSelection()
            assertFalse(editorView.selectionManager.hasSelection)

            // 4. Multi-line selection spanning lines 1 to 3
            val line1Start = doc.lineColToOffset(1, 4) // "val x = 10"
            val line3End = doc.lineColToOffset(3, 16)   // "return x + y"
            editorView.selectionManager.setSelection(line1Start, line3End, doc.getUtf16Length())

            assertTrue(editorView.selectionManager.hasSelection)
            assertEquals(line1Start, editorView.selectionManager.minOffset)
            assertEquals(line3End, editorView.selectionManager.maxOffset)

            val selectedText = doc.getTextSlice(
                editorView.selectionManager.minOffset,
                editorView.selectionManager.length
            )
            assertTrue(selectedText.contains("val x = 10"))
            assertTrue(selectedText.contains("val y = 20"))
            assertTrue(selectedText.contains("return x + y"))

            doc.close()
        }
    }

    @Test
    fun testTopBarLayoutAndDotModified() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val titleContainer = activity.findViewById<View>(R.id.titleContainer)
                val titleText = activity.findViewById<TextView>(R.id.titleText)
                val dotModified = activity.findViewById<TextView>(R.id.dotModified)
                val btnModeToggle = activity.findViewById<ImageButton>(R.id.btnModeToggle)
                val btnTabs = activity.findViewById<TextView>(R.id.btnTabs)
                val btnMore = activity.findViewById<ImageButton>(R.id.btnMore)

                assertNotNull(titleContainer)
                assertNotNull(titleText)
                assertNotNull(dotModified)
                assertNotNull(btnModeToggle)
                assertNotNull(btnTabs)
                assertNotNull(btnMore)

                // Clean doc: dotModified must be GONE
                assertEquals(View.GONE, dotModified.visibility)

                // In edit mode: btnModeToggle is visible
                assertEquals(View.VISIBLE, btnModeToggle.visibility)

                // Modify document -> dotModified must become VISIBLE
                val activeTab = activity.tabManager.activeTab
                assertNotNull(activeTab)
                activeTab!!.document.insert(0, "// modified\n")

                activity.findViewById<EditorView>(R.id.editorView).onTextOrSelectionChanged()
                assertEquals(View.VISIBLE, dotModified.visibility)

                // Mode toggle to view mode
                btnModeToggle.performClick()
                assertFalse(activity.findViewById<EditorView>(R.id.editorView).isEditable)

                // Mode toggle back to edit mode
                btnModeToggle.performClick()
                assertTrue(activity.findViewById<EditorView>(R.id.editorView).isEditable)
            }
        }
    }

    @Test
    fun testStatusBarCleanLayout() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val tvStatusPos = activity.findViewById<TextView>(R.id.tvStatusPos)
                val tvStatusEncoding = activity.findViewById<TextView>(R.id.tvStatusEncoding)
                val tvStatusLineEnding = activity.findViewById<TextView>(R.id.tvStatusLineEnding)
                val tvStatusLanguage = activity.findViewById<TextView>(R.id.tvStatusLanguage)

                assertNotNull(tvStatusPos)
                assertNotNull(tvStatusEncoding)
                assertNotNull(tvStatusLineEnding)
                assertNotNull(tvStatusLanguage)

                assertEquals(View.VISIBLE, tvStatusPos.visibility)
                assertEquals(View.VISIBLE, tvStatusEncoding.visibility)
                assertEquals(View.VISIBLE, tvStatusLineEnding.visibility)
                assertEquals(View.VISIBLE, tvStatusLanguage.visibility)

                // Verify status bar text
                assertTrue(tvStatusPos.text.toString().startsWith("Ln 1, Col 1"))
                assertEquals("UTF-8", tvStatusEncoding.text.toString())
            }
        }
    }

    @Test
    fun testOpenUriAndDisplayNameResolution() {
        // Create temporary test file with Markdown syntax
        val tempFile = File(context.cacheDir, "sample_guide.md")
        tempFile.writeText("# Sample Guide\n\nThis is a test document.\n- Item 1\n- Item 2\n")

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.openUriInTab(Uri.fromFile(tempFile))

                val activeTab = activity.tabManager.activeTab
                assertNotNull(activeTab)
                assertEquals("sample_guide.md", activeTab!!.title)
                assertEquals("Markdown", activeTab.document.getLanguage())
                assertEquals(6, activeTab.document.getLineCount())
            }
        }

        tempFile.delete()
    }

    @Test
    fun testOverflowMenuCopyPasteDisabledAndEnabledStates() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))

                val editorView = activity.findViewById<EditorView>(R.id.editorView)
                val btnMore = activity.findViewById<ImageButton>(R.id.btnMore)

                // 1. No selection and empty clipboard -> Copy, Cut, Paste must be disabled and greyed out
                editorView.clearSelection()
                btnMore.performClick()

                val popup1 = activity.lastOverflowPopupView
                assertNotNull(popup1)
                val menuCopy1 = popup1!!.findViewById<View>(R.id.menuCopy)
                val menuCut1 = popup1.findViewById<View>(R.id.menuCut)
                val menuPaste1 = popup1.findViewById<View>(R.id.menuPaste)
                val tvCopyTitle1 = popup1.findViewById<TextView>(R.id.tvMenuCopyTitle)
                val tvCutTitle1 = popup1.findViewById<TextView>(R.id.tvMenuCutTitle)
                val tvPasteTitle1 = popup1.findViewById<TextView>(R.id.tvMenuPasteTitle)

                assertFalse("Copy should be disabled without selection", menuCopy1.isClickable)
                assertFalse("Cut should be disabled without selection", menuCut1.isClickable)
                assertFalse("Paste should be disabled without clipboard text", menuPaste1.isClickable)
                assertEquals(Color.parseColor("#555555"), tvCopyTitle1.currentTextColor)
                assertEquals(Color.parseColor("#555555"), tvCutTitle1.currentTextColor)
                assertEquals(Color.parseColor("#555555"), tvPasteTitle1.currentTextColor)

                // 2. Select text -> Copy and Cut should become enabled
                val docLen = editorView.document?.getUtf16Length() ?: 0
                assertTrue(docLen > 5)
                editorView.selectionManager.setSelection(0, 5, docLen)
                btnMore.performClick()

                val popup2 = activity.lastOverflowPopupView
                assertNotNull(popup2)
                val menuCopy2 = popup2!!.findViewById<View>(R.id.menuCopy)
                val menuCut2 = popup2.findViewById<View>(R.id.menuCut)
                val tvCopyTitle2 = popup2.findViewById<TextView>(R.id.tvMenuCopyTitle)
                val tvCutTitle2 = popup2.findViewById<TextView>(R.id.tvMenuCutTitle)

                assertTrue("Copy should be enabled with selection", menuCopy2.isClickable)
                assertTrue("Cut should be enabled with selection", menuCut2.isClickable)
                assertEquals(Color.parseColor("#E0E0E0"), tvCopyTitle2.currentTextColor)
                assertEquals(Color.parseColor("#E0E0E0"), tvCutTitle2.currentTextColor)

                // 3. Put text into clipboard -> Paste should become enabled
                clipboard.setPrimaryClip(ClipData.newPlainText("text", "Sample Clipboard"))
                btnMore.performClick()

                val popup3 = activity.lastOverflowPopupView
                assertNotNull(popup3)
                val menuPaste3 = popup3!!.findViewById<View>(R.id.menuPaste)
                val tvPasteTitle3 = popup3.findViewById<TextView>(R.id.tvMenuPasteTitle)

                assertTrue("Paste should be enabled with clipboard text", menuPaste3.isClickable)
                assertEquals(Color.parseColor("#E0E0E0"), tvPasteTitle3.currentTextColor)
            }
        }
    }
}
