package xyz.kalalokia.texto

import android.os.Build
import android.text.InputType
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import xyz.kalalokia.texto.core.DocumentWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.editor.InputConnectionImpl
import xyz.kalalokia.texto.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorPadDeepQAInstrumentedTest {

    @Test
    fun delayedComposingCommitCannotFollowTabSwitchOrReturn() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val first = a.tabManager.createNewTab()
                val view = a.editorView
                val stale = view.onCreateInputConnection(EditorInfo())!!
                assertTrue(stale.setComposingText("😀teh", 1))
                val second = a.tabManager.createNewTab(initialText = "safe")
                assertFalse(stale.commitText("the", 1))
                assertFalse(stale.setSelection(1, 2))
                assertFalse(stale.setComposingText("late", 1))
                assertEquals("safe", second.document.getLine(0))
                a.tabManager.selectTab(first)
                assertFalse(stale.commitText("late", 1))
                assertEquals("😀teh", first.document.getLine(0))
                val fresh = view.onCreateInputConnection(EditorInfo())!!
                assertTrue(fresh.setComposingRegion(2, 5))
                assertTrue(fresh.commitText("the", 1))
                assertEquals("😀the", first.document.getLine(0))
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 34)
    fun testGboardRangeReplacement() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                DocumentWrapper.createEmpty().use { doc ->
                    val view = EditorView(activity)
                    view.document = doc
                    val ic = view.onCreateInputConnection(EditorInfo()) as InputConnectionImpl
                    fun contents() = doc.getTextSlice(0, doc.getUtf16Length())

                    // Gboard keeps the common prefix and replaces only the suffix.
                    for (letter in "devloper") ic.commitText(letter.toString(), 1)
                    assertTrue(ic.replaceText(3, 8, "eloper ", 1, null))
                    assertEquals("developer ", contents())
                    assertEquals(10, view.selectionManager.cursorOffset)
                    assertTrue(view.undo())
                    assertEquals("devloper", contents())
                    assertTrue(view.redo())
                    assertEquals("developer ", contents())
                    assertTrue(ic.commitText("next", 1))
                    assertEquals("developer next", contents())
                }
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 34)
    fun testReplacementUsesExplicitUtf16RangeAndRespectsViewMode() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                DocumentWrapper.createEmpty().use { doc ->
                    val view = EditorView(activity)
                    view.document = doc
                    val ic = view.onCreateInputConnection(EditorInfo()) as InputConnectionImpl
                    val prefix = "😀 café "
                    ic.commitText(prefix + "tehhr, 世界", 1)
                    ic.setComposingRegion(0, 2)
                    ic.setSelection(0, 2)
                    assertTrue(ic.replaceText(prefix.length + 5, prefix.length, "the", 0, null))
                    assertEquals(prefix + "the, 世界", doc.getTextSlice(0, doc.getUtf16Length()))
                    assertEquals(prefix.length, view.selectionManager.cursorOffset)
                    assertFalse(ic.hasComposingText)
                    assertFalse(view.selectionManager.hasSelection)
                    view.isEditable = false
                    assertFalse(ic.replaceText(0, 2, "lost", 1, null))
                    assertEquals(prefix + "the, 世界", doc.getTextSlice(0, doc.getUtf16Length()))
                }
            }
        }
    }

    @Test
    fun testKeyboardSuggestionsInputTypeConfiguration() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val editorView = activity.findViewById<EditorView>(R.id.editorView)
                assertNotNull(editorView)

                val outAttrs = EditorInfo()
                val ic = editorView.onCreateInputConnection(outAttrs)
                assertNotNull(ic)

                // Verify TYPE_TEXT_FLAG_NO_SUGGESTIONS is NOT set so keyboard suggestions work
                val hasNoSuggestions = (outAttrs.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
                assertFalse("Keyboard dictionary suggestions should not be blocked by NO_SUGGESTIONS flag", hasNoSuggestions)

                // Verify multi-line text is enabled
                val isMultiLine = (outAttrs.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
                assertTrue("Multi-line text input must be configured", isMultiLine)
            }
        }
    }

    @Test
    fun testDictionarySuggestionReplacementViaComposingRegion() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val editorView = activity.findViewById<EditorView>(R.id.editorView)
                val doc = activity.tabManager.activeTab?.document
                assertNotNull(doc)
                if (doc!!.getUtf16Length() > 0) {
                    doc.delete(0, doc.getUtf16Length())
                    editorView.onTextOrSelectionChanged()
                }

                val outAttrs = EditorInfo()
                val ic = editorView.onCreateInputConnection(outAttrs) as InputConnectionImpl
                assertNotNull(ic)

                // User types "devloper" (misspelled)
                ic.commitText("devloper", 1)
                assertEquals("devloper", doc.getTextSlice(0, doc.getUtf16Length()))

                // Keyboard dictionary identifies misspelling and sets composing region on "devloper" (0..8)
                val setRegionSuccess = ic.setComposingRegion(0, 8)
                assertTrue(setRegionSuccess)
                assertEquals(0, ic.composingStart)
                assertEquals(8, ic.composingEnd)
                assertTrue(ic.hasComposingText)

                // User taps suggested word "developer" in keyboard candidate strip
                val commitSuccess = ic.commitText("developer", 1)
                assertTrue(commitSuccess)

                // Verify text was cleanly replaced without duplication
                assertEquals("developer", doc.getTextSlice(0, doc.getUtf16Length()))
                assertEquals(9, editorView.selectionManager.cursorOffset)
                assertFalse(ic.hasComposingText)
            }
        }
    }

    @Test
    fun testComposingTextIncrementalAndCommit() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val editorView = activity.findViewById<EditorView>(R.id.editorView)
                val doc = activity.tabManager.activeTab?.document
                assertNotNull(doc)
                if (doc!!.getUtf16Length() > 0) {
                    doc.delete(0, doc.getUtf16Length())
                    editorView.onTextOrSelectionChanged()
                }

                val outAttrs = EditorInfo()
                val ic = editorView.onCreateInputConnection(outAttrs) as InputConnectionImpl

                // Incremental predictive typing: 'd', 'de', 'dev'
                ic.setComposingText("d", 1)
                assertEquals("d", doc.getTextSlice(0, doc.getUtf16Length()))
                assertTrue(ic.hasComposingText)

                ic.setComposingText("de", 1)
                assertEquals("de", doc.getTextSlice(0, doc.getUtf16Length()))

                ic.setComposingText("dev", 1)
                assertEquals("dev", doc.getTextSlice(0, doc.getUtf16Length()))

                // User taps suggested word "device"
                ic.commitText("device", 1)
                assertEquals("device", doc.getTextSlice(0, doc.getUtf16Length()))
                assertEquals(6, editorView.selectionManager.cursorOffset)
                assertFalse(ic.hasComposingText)
            }
        }
    }

    @Test
    fun testComposingTextSurroundingCodePointDeletion() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val editorView = activity.findViewById<EditorView>(R.id.editorView)
                val doc = activity.tabManager.activeTab?.document
                assertNotNull(doc)
                if (doc!!.getUtf16Length() > 0) {
                    doc.delete(0, doc.getUtf16Length())
                    editorView.onTextOrSelectionChanged()
                }

                val outAttrs = EditorInfo()
                val ic = editorView.onCreateInputConnection(outAttrs) as InputConnectionImpl

                // Text with surrogate pairs / emoji: "Text 🚀 test"
                ic.commitText("Text 🚀 test", 1)
                val totalLen = doc.getUtf16Length()

                // Cursor after "Text 🚀" (offset 7, since rocket is 2 UTF-16 code units)
                editorView.selectionManager.setCursor(7, totalLen)

                // Keyboard backspaces 1 Unicode code point (the rocket emoji)
                val deleted = ic.deleteSurroundingTextInCodePoints(1, 0)
                assertTrue(deleted)

                // Rocket emoji should be deleted completely without leftover surrogate halves
                assertEquals("Text  test", doc.getTextSlice(0, doc.getUtf16Length()))
                assertEquals(5, editorView.selectionManager.cursorOffset)
            }
        }
    }

    @Test
    fun testWordWrapBoundaryCursorAlignment() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val editorView = activity.findViewById<EditorView>(R.id.editorView)
                val doc = activity.tabManager.activeTab?.document
                assertNotNull(doc)
                if (doc!!.getUtf16Length() > 0) {
                    doc.delete(0, doc.getUtf16Length())
                    editorView.onTextOrSelectionChanged()
                }

                editorView.wordWrap = true
                val layout = editorView.wrapLayout
                assertNotNull(layout)
                val maxCols = layout!!.maxCols
                assertTrue(maxCols > 5)

                // Create text of exact length equal to maxCols
                val exactText = "A".repeat(maxCols)
                doc.insert(0, exactText)
                editorView.onTextOrSelectionChanged()

                // When cursor is at exact end of line (maxCols)
                editorView.selectionManager.setCursor(maxCols, doc.getUtf16Length())
                val (cx, cy) = editorView.getCoordinatesForOffset(maxCols)

                // Cursor must be on visual row 0, at x = maxCols * charWidth (NOT clamped back to 0 or row 1)
                assertEquals("Cursor Y should be on visual row 0", 0f, cy, 0.01f)
                val expectedX = maxCols * editorView.charWidth
                assertEquals("Cursor X should be at right margin of row 0", expectedX, cx, 0.01f)

                // Now insert 1 more character at the end (total maxCols + 1)
                doc.insert(maxCols, "B")
                editorView.onTextOrSelectionChanged()
                editorView.selectionManager.setCursor(maxCols + 1, doc.getUtf16Length())

                val (cx2, cy2) = editorView.getCoordinatesForOffset(maxCols + 1)
                assertEquals("Cursor Y should advance to row 1", editorView.lineHeight, cy2, 0.01f)
                assertEquals("Cursor X should be at column 1 of row 1", editorView.charWidth, cx2, 0.01f)
            }
        }
    }

    @Test
    fun testWordNavigationAndSeparationOnLongText() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val editorView = activity.findViewById<EditorView>(R.id.editorView)
                val doc = activity.tabManager.activeTab?.document
                assertNotNull(doc)
                if (doc!!.getUtf16Length() > 0) {
                    doc.delete(0, doc.getUtf16Length())
                    editorView.onTextOrSelectionChanged()
                }

                val sampleText = "The quick brown fox jumps over the lazy dog"
                doc.insert(0, sampleText)
                editorView.onTextOrSelectionChanged()

                // Start cursor at offset 0
                editorView.selectionManager.setCursor(0, doc.getUtf16Length())

                // Move word right: lands at end of "The" (index 3)
                editorView.moveCursorWordRight()
                assertEquals(3, editorView.selectionManager.cursorOffset)

                // Move word right again: advances across space to start of "quick" (index 4)
                editorView.moveCursorWordRight()
                assertEquals(4, editorView.selectionManager.cursorOffset)

                // Move word right again: advances to end of "quick" (index 9)
                editorView.moveCursorWordRight()
                assertEquals(9, editorView.selectionManager.cursorOffset)

                // Move word left: should land at start of "quick" (index 4)
                editorView.moveCursorWordLeft()
                assertEquals(4, editorView.selectionManager.cursorOffset)

                // Move word left again: should land at end of "The" / start of space (index 3)
                editorView.moveCursorWordLeft()
                assertEquals(3, editorView.selectionManager.cursorOffset)

                // Move word left again: should land at start of "The" (index 0)
                editorView.moveCursorWordLeft()
                assertEquals(0, editorView.selectionManager.cursorOffset)

                // Test deleteWordForward from index 0: should delete "The"
                editorView.deleteWordForward()
                assertEquals(" quick brown fox jumps over the lazy dog", doc.getTextSlice(0, doc.getUtf16Length()))
            }
        }
    }

    @Test
    fun testExtractedTextAndAnchorInfo() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val editorView = activity.findViewById<EditorView>(R.id.editorView)
                val doc = activity.tabManager.activeTab?.document
                assertNotNull(doc)
                if (doc!!.getUtf16Length() > 0) {
                    doc.delete(0, doc.getUtf16Length())
                    editorView.onTextOrSelectionChanged()
                }

                doc.insert(0, "Line 1\nLine 2")
                editorView.onTextOrSelectionChanged()

                val outAttrs = EditorInfo()
                val ic = editorView.onCreateInputConnection(outAttrs) as InputConnectionImpl

                editorView.selectionManager.setSelection(2, 5, doc.getUtf16Length())
                val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
                assertNotNull(extracted)
                assertEquals("Line 1\nLine 2", extracted!!.text.toString())
                assertEquals(2, extracted.selectionStart)
                assertEquals(5, extracted.selectionEnd)

                // Test cursor anchor info does not crash
                editorView.updateCursorAnchorInfo()
            }
        }
    }

    @Test
    fun testTouchDismissesActiveComposingSpan() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val editorView = activity.findViewById<EditorView>(R.id.editorView)
                val doc = activity.tabManager.activeTab?.document
                assertNotNull(doc)
                if (doc!!.getUtf16Length() > 0) {
                    doc.delete(0, doc.getUtf16Length())
                    editorView.onTextOrSelectionChanged()
                }

                val outAttrs = EditorInfo()
                val ic = editorView.onCreateInputConnection(outAttrs) as InputConnectionImpl

                ic.setComposingText("test", 1)
                assertTrue(ic.hasComposingText)

                // Simulating touch tap on editor
                val downEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 200f, 200f, 0)
                val upEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_UP, 200f, 200f, 0)
                editorView.dispatchTouchEvent(downEvent)
                editorView.dispatchTouchEvent(upEvent)
                downEvent.recycle()
                upEvent.recycle()

                // Composing span should be cleanly dismissed
                assertFalse("Touch tap should finish any active composing span", ic.hasComposingText)
            }
        }
    }
}
