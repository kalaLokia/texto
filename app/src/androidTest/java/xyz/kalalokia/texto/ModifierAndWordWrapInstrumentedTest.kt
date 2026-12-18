package xyz.kalalokia.texto

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.ImageView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.editor.ExtraKeyRow
import xyz.kalalokia.texto.editor.ModifierState
import xyz.kalalokia.texto.ui.MainActivity
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ModifierAndWordWrapInstrumentedTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        DraftStore(context).clearAllDrafts()
    }

    @Test
    fun testModifierToggleClickActiveInactive() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val extraKeyRow = ExtraKeyRow(context)
            assertFalse(extraKeyRow.isCtrlActive())
            assertFalse(extraKeyRow.isAltActive())
            assertEquals(ModifierState.OFF, extraKeyRow.ctrlState)
            assertEquals(ModifierState.OFF, extraKeyRow.altState)

            // Find Ctrl and Alt buttons
            var btnCtrl: Button? = null
            var btnAlt: Button? = null
            val container = extraKeyRow.getChildAt(0) as android.view.ViewGroup
            for (i in 0 until container.childCount) {
                val child = container.getChildAt(i)
                if (child is Button) {
                    if (child.text == "Ctrl") btnCtrl = child
                    if (child.text == "Alt") btnAlt = child
                }
            }
            assertNotNull(btnCtrl)
            assertNotNull(btnAlt)

            // 1. Click Ctrl once -> ONCE (Active)
            btnCtrl!!.performClick()
            assertTrue(extraKeyRow.isCtrlActive())
            assertEquals(ModifierState.ONCE, extraKeyRow.ctrlState)

            // 2. Double-tap Ctrl (click again within timeout) -> LOCKED (Active)
            btnCtrl.performClick()
            assertTrue(extraKeyRow.isCtrlActive())
            assertEquals(ModifierState.LOCKED, extraKeyRow.ctrlState)

            // 3. Click Ctrl third time -> OFF (Inactive)
            btnCtrl.performClick()
            assertFalse(extraKeyRow.isCtrlActive())
            assertEquals(ModifierState.OFF, extraKeyRow.ctrlState)

            // 4. Click Alt once -> ONCE (Active)
            btnAlt!!.performClick()
            assertTrue(extraKeyRow.isAltActive())
            assertEquals(ModifierState.ONCE, extraKeyRow.altState)

            // 5. Double-tap Alt (click again within timeout) -> LOCKED (Active)
            btnAlt.performClick()
            assertTrue(extraKeyRow.isAltActive())
            assertEquals(ModifierState.LOCKED, extraKeyRow.altState)

            // 6. Click Alt third time -> OFF (Inactive)
            btnAlt.performClick()
            assertFalse(extraKeyRow.isAltActive())
            assertEquals(ModifierState.OFF, extraKeyRow.altState)
        }
    }

    @Test
    fun testModifierShortcutConsumptionAndTip() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val editorView = activity.findViewById<EditorView>(R.id.editorView)
                val extraKeyRow = activity.findViewById<ExtraKeyRow>(R.id.extraKeyRow)

                val doc = activity.tabManager.createNewTab(initialText = "Hello world testing modifiers").document
                assertSame(doc, editorView.document)

                var lastTip: String? = null
                editorView.onShowTipListener = { msg -> lastTip = msg }

                // Select "world" (offsets 6 to 11)
                editorView.selectionManager.setSelection(6, 11, doc.getUtf16Length())
                assertTrue(editorView.selectionManager.hasSelection)

                // Activate Ctrl
                extraKeyRow.setCtrlState(ModifierState.ONCE)
                assertTrue(editorView.isCtrlModifierActive())

                // InputConnection commits "c" with Ctrl active
                val ic = editorView.onCreateInputConnection(android.view.inputmethod.EditorInfo())
                assertNotNull(ic)

                val handled = ic!!.commitText("c", 1)
                assertTrue(handled)

                // Verify shortcut executed: Copied tip shown
                assertEquals("Copied", lastTip)

                // Verify Ctrl modifier automatically deactivated back to OFF!
                assertFalse(extraKeyRow.isCtrlActive())
                assertEquals(ModifierState.OFF, extraKeyRow.ctrlState)

                // Test Paste: activate Ctrl again
                extraKeyRow.setCtrlState(ModifierState.ONCE)
                assertTrue(extraKeyRow.isCtrlActive())

                // Place cursor at end and commit "v"
                editorView.selectionManager.setCursor(doc.getUtf16Length(), doc.getUtf16Length())
                val pasteHandled = ic.commitText("v", 1)
                assertTrue(pasteHandled)

                assertEquals("Pasted", lastTip)
                val fullText = doc.getTextSlice(0, doc.getUtf16Length())
                assertTrue(fullText.endsWith("world"))
                assertFalse(extraKeyRow.isCtrlActive())
                assertEquals(ModifierState.OFF, extraKeyRow.ctrlState)
            }
        }
    }

    @Test
    fun testWordWrapCalculationAndScrollClamping() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            // Create a long single line of 200 characters
            val longLine = "A".repeat(200)
            val doc = DocumentWrapper.fromText(longLine)
            val editorView = EditorView(context)
            editorView.document = doc

            // Measure & layout with fixed width 400px
            editorView.measure(
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
            )
            editorView.layout(0, 0, 400, 800)

            // Without word wrap: exactly 1 visual row
            editorView.wordWrap = false
            assertEquals(1, editorView.totalVisualRows)

            // Enable word wrap
            editorView.wordWrap = true
            assertTrue(editorView.wordWrap)
            assertNotNull(editorView.wrapLayout)

            // With word wrap: 200 chars in ~300px available width wraps into multiple visual rows (> 1)
            val wrapRows = editorView.totalVisualRows
            assertTrue("Expected totalVisualRows > 1, got $wrapRows", wrapRows > 1)

            // Horizontal scroll must be clamped to 0 in word wrap mode
            editorView.setScrollOffsets(150f, 0f)
            assertEquals(0f, editorView.scrollXOffset, 0.001f)

            // Test visual cursor navigation up/down
            editorView.selectionManager.setCursor(0, doc.getUtf16Length())
            val initialRow = (editorView.selectionManager.cursorOffset / (editorView.wrapLayout?.maxCols ?: 1))
            assertEquals(0, initialRow)

            editorView.moveCursorDown()
            val afterDownOffset = editorView.selectionManager.cursorOffset
            assertTrue("Cursor should move to next visual sub-row", afterDownOffset > 0)

            editorView.moveCursorUp()
            assertEquals(0, editorView.selectionManager.cursorOffset)

            doc.close()
        }
    }

    @Test
    fun testMoreMenuEightItemsAndNewTabWiring() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val btnMore = activity.findViewById<View>(R.id.btnMore)
                val initialTabCount = activity.tabManager.tabs.size

                // 1. Click More button to show overflow popup
                btnMore.performClick()
                val popup = activity.lastOverflowPopupView
                assertNotNull("Overflow popup view should be inflated", popup)

                // 2. Prohibited items must NOT exist in the 8-item More menu (BUG-03)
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

                // 3. Exactly 8 prescribed items must exist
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

                // 4. Test menuNewTab click listener works and creates a new tab (BUG-06)
                menuNewTab.performClick()
                assertEquals(initialTabCount + 1, activity.tabManager.tabs.size)
            }
        }
    }

    @Test
    fun testReopenWithEncodingNativeLib() {
        val testFile = File(context.cacheDir, "test_encoding_reopen.txt")
        testFile.writeText("Texto encoding roundtrip test", Charsets.UTF_8)

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val doc = DocumentWrapper.openFile(testFile.absolutePath, "UTF-8")
            assertEquals("UTF-8", doc.getEncoding())
            assertEquals("Texto encoding roundtrip test", doc.getTextSlice(0, doc.getUtf16Length()))

            // Reopen with explicit encoding parameter
            val reopenedDoc = DocumentWrapper.openFile(testFile.absolutePath, "Windows-1252")
            assertEquals("Windows-1252", reopenedDoc.getEncoding())
            assertEquals("Texto encoding roundtrip test", reopenedDoc.getTextSlice(0, reopenedDoc.getUtf16Length()))

            doc.close()
            reopenedDoc.close()
            testFile.delete()
        }
    }
}
