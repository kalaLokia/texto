package xyz.kalalokia.texto

import android.view.inputmethod.EditorInfo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import xyz.kalalokia.texto.ui.MainActivity
import androidx.test.platform.app.InstrumentationRegistry
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.editor.changeListLevel
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.editor.ExtraKeyRow
import xyz.kalalokia.texto.editor.InputConnectionImpl
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorEditingInstrumentedTest {

    private fun typing(initial: String, test: EditorView.(InputConnectionImpl, DocumentWrapper) -> Unit) {
        val inst = InstrumentationRegistry.getInstrumentation()
        inst.runOnMainSync {
            DocumentWrapper.fromText(initial).use { doc ->
                val view = EditorView(inst.targetContext)
                view.document = doc
                view.selectionManager.setCursor(initial.length, initial.length)
                val input = view.onCreateInputConnection(EditorInfo()) as InputConnectionImpl
                view.test(input, doc)
            }
        }
    }

    @Test fun staleToolbarCannotCutANewSelection() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val doc = a.tabManager.createNewTab("selection.txt", "abcdef").document
                val editor = a.editorView
                editor.selectionManager.setSelection(0, 2, 6)
                editor.showSelectionActionMode()
                val oldMenu = requireNotNull(editor.actionMode).menu
                assertNotNull(oldMenu.findItem(EditorView.ID_CUT))
                editor.hideSelectionActionMode()
                editor.selectionManager.setSelection(3, 6, 6)
                editor.showSelectionActionMode()
                val current = requireNotNull(editor.actionMode)
                oldMenu.performIdentifierAction(EditorView.ID_CUT, 0)
                assertEquals("abcdef", doc.getTextSlice(0, doc.getUtf16Length()))
                assertSame(current, editor.actionMode)
                assertTrue(current.menu.performIdentifierAction(EditorView.ID_CUT, 0))
                assertEquals("abc", doc.getTextSlice(0, doc.getUtf16Length()))
                assertNull(editor.actionMode)
            }
        }
    }

    @Test fun cutRequiresTheSelectionAndRevisionThatBuiltTheMenu() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val doc = a.tabManager.createNewTab("selection.txt", "abcdef").document
                val editor = a.editorView
                editor.selectionManager.setSelection(0, 2, 6)
                editor.showSelectionActionMode()
                val oldSelection = requireNotNull(editor.actionMode).menu
                editor.selectionManager.setSelection(3, 6, 6)
                oldSelection.performIdentifierAction(EditorView.ID_CUT, 0)
                assertEquals("abcdef", doc.getTextSlice(0, doc.getUtf16Length()))

                editor.showSelectionActionMode()
                val oldRevision = requireNotNull(editor.actionMode).menu
                doc.insert(0, "!")
                oldRevision.performIdentifierAction(EditorView.ID_CUT, 0)
                assertEquals("!abcdef", doc.getTextSlice(0, doc.getUtf16Length()))
                assertNull(editor.actionMode)
            }
        }
    }

    @Test fun pauseDismissesToolbarWithoutLosingSelection() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.createNewTab("selection.txt", "abcdef")
                a.editorView.selectionManager.setSelection(5, 1, 6)
                a.editorView.showSelectionActionMode()
                assertNotNull(a.editorView.actionMode)
            }
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.onActivity { a ->
                assertNull(a.editorView.actionMode)
                a.editorView.showSelectionActionMode()
                assertNull(a.editorView.actionMode)
            }
            scenario.moveToState(Lifecycle.State.RESUMED)
            scenario.onActivity { a ->
                assertEquals(5, a.editorView.selectionManager.start)
                assertEquals(1, a.editorView.selectionManager.end)
                a.editorView.showSelectionActionMode()
                assertNotNull(a.editorView.actionMode)
                a.editorView.hideSelectionActionMode()
            }
        }
    }

    @Test fun typingDismissesStaleCursorAndSelectionMenus() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val doc = a.tabManager.createNewTab("typing.txt", "abc").document
                val editor = a.editorView
                val input = editor.onCreateInputConnection(EditorInfo())!!
                editor.selectionManager.setCursor(3, 3)
                editor.showCursorActionMode()
                assertNotNull(editor.actionMode)
                assertTrue(input.commitText("d", 1))
                assertNull(editor.actionMode)
                editor.selectionManager.setSelection(4, 0, 4)
                editor.showSelectionActionMode()
                assertNotNull(editor.actionMode)
                assertTrue(input.commitText("done", 1))
                assertNull(editor.actionMode)
                assertEquals("done", doc.getTextSlice(0, doc.getUtf16Length()))
            }
        }
    }

    @Test fun enterWalksUpParentsWithoutAddingBlankLines() {
        typing("009) Shopping\r\n  - Fruits\r\n  \t• Apple") { input, doc ->
            smartLists = true
            autoIndent = true
            doc.setLineEnding("CRLF")
            val base = doc.getTextSlice(0, doc.getUtf16Length()) + "\r\n"
            for (suffix in listOf("  \t• ", "  - ", "010) ", "", "\r\n")) {
                input.commitText("\n", 1)
                assertEquals(base + suffix, doc.getTextSlice(0, doc.getUtf16Length()))
                assertEquals(doc.getUtf16Length(), selectionManager.end)
            }
            assertTrue(undo())
            assertTrue(undo())
            assertEquals("010) ", doc.getLine(3, true))
            assertTrue(redo())
            assertEquals("", doc.getLine(3, true))
        }
    }

    @Test fun tabAndBackspaceUseParentStyleAndKeepTaskContent() {
        typing("1. Parent\n  * [x] Done\n2. ") { input, doc ->
            smartLists = true
            input.commitText("\t", 1)
            assertEquals("  * [ ] ", doc.getLine(2, true))
            input.commitText("   ", 1)
            input.deleteSurroundingText(1, 0)
            assertEquals("2. ", doc.getLine(2, true))
            input.commitText("\t", 1)
            input.commitText("😀 apple", 1)
            assertTrue(changeListLevel(true))
            assertEquals("2. [ ] 😀 apple", doc.getLine(2, true))
            assertEquals(doc.getUtf16Length(), selectionManager.end)
            assertTrue(undo())
            assertEquals("  * [ ] 😀 apple", doc.getLine(2, true))
        }
    }

    @Test fun blankLineStopsListLookupAndMiddleOfItemSplits() {
        typing("7. Old\n\n    - hello world") { input, doc ->
            smartLists = true
            val split = doc.getUtf16Length() - 5
            input.setSelection(split, split)
            input.commitText("\n", 1)
            assertEquals("    - world", doc.getLine(3, true))
            input.setSelection(split + 7, doc.getUtf16Length())
            input.commitText("", 1)
            input.commitText("\n", 1)
            assertEquals("- ", doc.getLine(3, true))
            input.deleteSurroundingTextInCodePoints(1, 0)
            assertEquals("", doc.getLine(3, true))
        }
    }

    @Test fun plainOutdentUsesActualLevelsAndMixedTabStops() {
        typing("root\n  parent\n  \t    child") { input, doc ->
            autoIndent = true
            outdentBlank = true
            smartBackspace = true
            input.commitText("\n", 1)
            assertEquals("  \t    ", doc.getLine(3, true))
            input.deleteSurroundingText(1, 0)
            assertEquals("  \t", doc.getLine(3, true))
            input.commitText("\n", 1)
            assertEquals("  ", doc.getLine(3, true))
            input.commitText("\n", 1)
            assertEquals("", doc.getLine(3, true))
            assertEquals(4, doc.getLineCount())
        }
    }

    @Test fun pairFollowsListNestingAndOrdinaryPrefixChanges() {
        typing("- ") { input, doc ->
            smartLists = true
            closeBrackets = true
            deletePairs = true
            input.commitText("(", 1)
            input.commitText("\t", 1)
            assertEquals("    - ()", doc.getLine(0, true))
            input.deleteSurroundingText(1, 0)
            assertEquals("    - ", doc.getLine(0, true))
            input.commitText("[", 1)
            assertTrue(changeListLevel(true))
            assertEquals("- []", doc.getLine(0, true))
            input.setSelection(0, 0)
            input.commitText("😀", 1)
            input.setSelection(5, 5)
            input.deleteSurroundingTextInCodePoints(1, 0)
            assertEquals("😀- ", doc.getLine(0, true))
        }
    }

    @Test fun overwritingEitherDelimiterRetiresPair() {
        for (index in 0..1) typing("") { input, doc ->
            closeBrackets = true
            deletePairs = true
            input.commitText("(", 1)
            input.setSelection(index, index + 1)
            input.commitText("()"[index].toString(), 1)
            input.setSelection(1, 1)
            input.deleteSurroundingText(1, 0)
            assertEquals(")", doc.getLine(0, true))
        }
    }

    @Test fun onlyGeneratedEmptyPairsDeleteTogether() {
        typing("()") { input, doc ->
            closeBrackets = true
            deletePairs = true
            input.commitText("[", 1)
            input.deleteSurroundingText(1, 0)
            assertEquals("()", doc.getLine(0, true))
            assertTrue(undo())
            assertEquals("()[]", doc.getLine(0, true))
            input.setSelection(1, 1)
            input.deleteSurroundingText(1, 0)
            assertEquals(")[]", doc.getLine(0, true))
        }
    }

    @Test fun wrapReversedSelectionWithoutChangingItsText() {
        typing("x😀\r\ny") { input, doc ->
            surroundSelection = true
            input.setSelection(5, 1)
            input.commitText("\"", 1)
            assertEquals("x\"😀\r\n\"y", doc.getTextSlice(0, doc.getUtf16Length()))
            assertEquals(6, selectionManager.start)
            assertEquals(2, selectionManager.end)
            assertTrue(undo())
            assertEquals("x😀\r\ny", doc.getTextSlice(0, doc.getUtf16Length()))
        }
    }

    @Test fun manualBracesIndentAndAlignWithoutAutoClosing() {
        typing("  if (ok) {") { input, doc ->
            autoIndent = true
            alignClosing = true
            input.commitText("\n", 1)
            assertEquals("      ", doc.getLine(1, true))
            input.commitText("}", 1)
            assertEquals("  }", doc.getLine(1, true))
            assertTrue(undo())
            assertEquals("      ", doc.getLine(1, true))
        }
        typing("{}") { input, doc ->
            autoIndent = true
            input.setSelection(1, 1)
            input.commitText("\n", 1)
            assertEquals("{\n    \n}", doc.getTextSlice(0, doc.getUtf16Length()))
        }
    }

    @Test fun shiftEnterCanAlignUnderTaskText() {
        typing("  - [ ] note") { input, doc ->
            alignContinuation = true
            smartLists = true
            input.sendKeyEvent(android.view.KeyEvent(0, 0, 0, android.view.KeyEvent.KEYCODE_ENTER,
                0, android.view.KeyEvent.META_SHIFT_ON))
            assertEquals("        ", doc.getLine(1, true))
        }
    }

    @Test fun noSmartEditsDuringCompositionOrAfterLosingWriteAccess() {
        typing("- draft") { input, doc ->
            smartLists = true
            surroundSelection = true
            closeQuotes = true
            input.setComposingRegion(2, 7)
            input.commitText("\"", 1)
            assertEquals("- \"", doc.getLine(0, true))
            input.setSelection(0, 3)
            doc.setReadOnly(true)
            assertFalse(input.commitText("(", 1))
            assertFalse(input.deleteSurroundingText(1, 0))
            assertEquals("- \"", doc.getLine(0, true))
        }
    }

    @Test fun explicitTabPreservesCheckedMarkerWithoutDescription() {
        typing("- Parent\n- [X] ") { input, doc ->
            smartLists = true
            input.commitText("\t", 1)
            assertEquals("    - [X] ", doc.getLine(1, true))
            assertTrue(changeListLevel(true))
            assertEquals("- [X] ", doc.getLine(1, true))
            assertTrue(changeListLevel(true))
            assertEquals("- [X] ", doc.getLine(1, true))
            input.commitText("\n", 1)
            assertEquals("- [X] ", doc.getLine(1, true))
            assertEquals("- [ ] ", doc.getLine(2, true))
        }
    }

    @Test fun parentLookupSkipsAlignedContinuationButStopsAtProse() {
        for ((middle, expected) in listOf("   more info" to "2. ", "new section" to "- ")) {
            typing("1. Shopping\n$middle\n    - Fruits\n    - ") { input, doc ->
                smartLists = true
                input.commitText("\n", 1)
                assertEquals(expected, doc.getLine(3, true))
            }
        }
    }

    @Test fun movingCheckedTaskKeepsStateAndTabKeyOutdents() {
        typing("008) Parent\n009) [x] Task") { input, doc ->
            smartLists = true
            fun tab(meta: Int) = input.sendKeyEvent(android.view.KeyEvent(0, 0, 0,
                android.view.KeyEvent.KEYCODE_TAB, 0, meta))
            assertTrue(tab(0))
            assertEquals("    001) [x] Task", doc.getLine(1, true))
            assertTrue(tab(android.view.KeyEvent.META_SHIFT_ON))
            assertEquals("009) [x] Task", doc.getLine(1, true))
            assertTrue(tab(android.view.KeyEvent.META_SHIFT_ON))
            assertEquals("009) [x] Task", doc.getLine(1, true))
        }
    }

    @Test fun blankCodeLineKeepsIndentAndClosingKeyUsesGeneratedDelimiter() {
        typing("  if (ok) ") { input, doc ->
            outdentBlank = true
            autoIndent = true
            closeBrackets = true
            alignClosing = true
            input.commitText("{", 1)
            input.commitText("\n", 1)
            input.commitText("\n", 1)
            assertEquals("      ", doc.getLine(2, true))
            input.commitText("\n", 1)
            assertEquals("      ", doc.getLine(3, true))
            val end = doc.lineColToOffset(4, Int.MAX_VALUE) - 1
            input.setSelection(end, end)
            input.commitText("}", 1)
            assertEquals("  }", doc.getLine(4, true))
        }
    }

    @Test fun listsContinueAndEmptyItemsExitInOneUndo() {
        for ((item, next) in listOf("  - item" to "  - ", "* [x] done" to "* [ ] ",
            "009) 😀" to "010) ", "9. nine" to "10. ", "• note" to "• ")) {
            typing(item) { input, doc ->
                continueLists = true
                input.commitText("\n", 1)
                val expected = item + doc.getLineEnding() + next
                assertEquals(expected, doc.getTextSlice(0, doc.getUtf16Length()))
                input.commitText("\n", 1)
                assertEquals(next.takeWhile { it == ' ' }, doc.getLine(1, true))
                assertTrue(undo())
                assertEquals(expected, doc.getTextSlice(0, doc.getUtf16Length()))
            }
        }
    }

    @Test fun smartStopsAndIndentOnlyAffectLeadingSpacesOnDeletion() {
        typing("  ") { input, doc ->
            smartTab = true
            smartBackspace = true
            autoIndent = true
            indentSelection()
            assertEquals("    ", doc.getLine(0, true))
            input.commitText("word  ", 1)
            input.deleteSurroundingText(1, 0)
            assertEquals("    word ", doc.getLine(0, true))
            input.commitText("\n", 1)
            assertEquals("    ", doc.getLine(1, true))
            input.deleteSurroundingTextInCodePoints(1, 0)
            assertEquals("", doc.getLine(1, true))
            assertTrue(undo())
            assertEquals("    ", doc.getLine(1, true))
        }
    }

    @Test fun pairedKeysRespectCompositionUndoAndReadOnly() {
        typing("😀 ") { input, doc ->
            closeBrackets = true
            closeQuotes = true
            input.commitText("(", 1)
            assertEquals("😀 ()", doc.getLine(0, true))
            assertEquals(4, selectionManager.end)
            input.commitText(")", 1)
            assertEquals(5, selectionManager.end)
            assertTrue(undo())
            assertEquals("😀 ", doc.getLine(0, true))
            input.setSelection(3, 3)
            input.commitText("\"", 1)
            assertEquals("😀 \"\"", doc.getLine(0, true))
            input.commitText("\"", 1)
            input.commitText(" don", 1)
            input.commitText("'", 1)
            input.commitText("t", 1)
            input.setComposingText("[", 1)
            input.commitText("[", 1)
            assertEquals("😀 \"\" don't[", doc.getLine(0, true))
            doc.setReadOnly(true)
            assertFalse(input.commitText("{", 1))
        }
    }

    @Test fun skipOnlyGeneratedClosersAndKeepNestedPairsThroughComposition() {
        typing("(a(b)") { input, doc ->
            closeBrackets = true
            input.setSelection(4, 4)
            input.commitText(")", 1)
            assertEquals("(a(b))", doc.getLine(0, true))
        }
        typing("") { input, doc ->
            closeBrackets = true
            input.commitText("(", 1)
            input.commitText("[", 1)
            input.setComposingText("a", 1)
            input.commitText("abc", 1)
            input.deleteSurroundingText(1, 0)
            input.commitText("]", 1)
            input.commitText(")", 1)
            assertEquals("([ab])", doc.getLine(0, true))
            assertEquals(6, selectionManager.end)
        }
    }

    @Test fun repeatedForwardDeleteConsumesWholeCharactersAndLineEndings() {
        typing("a😀\r\ne\u0301b") { input, doc ->
            input.setSelection(0, 0)
            for (expected in listOf("😀\r\ne\u0301b", "\r\ne\u0301b", "e\u0301b", "b")) {
                deleteForward()
                assertEquals(expected, doc.getTextSlice(0, doc.getUtf16Length()))
            }
        }
    }

    @Test fun pairedEnterTakesPrecedenceInsideNumberedItem() {
        typing("2. ") { input, doc ->
            autoIndent = true
            continueLists = true
            closeBrackets = true
            input.commitText("{", 1)
            input.commitText("\n", 1)
            assertEquals("    ", doc.getLine(1, true))
            assertEquals("}", doc.getLine(2, true))
        }
    }

    @Test fun smartEnterInsideBracesUsesFileEnding() {
        typing("a\r\n  ") { input, doc ->
            autoIndent = true
            closeBrackets = true
            input.commitText("{", 1)
            input.commitText("\n", 1)
            val eol = doc.getLineEnding()
            assertEquals("a\r\n  {$eol      $eol  }", doc.getTextSlice(0, doc.getUtf16Length()))
            assertEquals(6 + eol.length + 6, selectionManager.end)
        }
    }


    @Test
    fun caretMovesDoNotNotifyTextChangesAndModeChangesExpireTheConnection() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            DocumentWrapper.fromText("😀note").use { doc ->
                val view = EditorView(instrumentation.targetContext)
                view.document = doc
                var changes = 0
                view.onDocumentModifiedListener = { changes++ }
                val input = view.onCreateInputConnection(EditorInfo())!!
                assertTrue(input.setSelection(6, 2))
                view.moveCursorLeft()
                assertEquals(0, changes)
                assertTrue(input.commitText("a", 1))
                assertEquals(1, changes)
                view.isEditable = false
                view.isEditable = true
                assertFalse(input.commitText("stale", 1))
                assertFalse(input.deleteSurroundingText(1, 0))
                assertEquals(1, changes)
            }
        }
    }

    @Test
    fun testInputConnectionCommitAndDelete() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext

        instrumentation.runOnMainSync {
            val editorView = EditorView(context)
            val doc = DocumentWrapper.fromText("Hello")
            editorView.document = doc

            val ic = editorView.onCreateInputConnection(EditorInfo()) as InputConnectionImpl
            assertNotNull(ic)

            // Cursor starts at 0 -> commit "Start: "
            ic.commitText("Start: ", 1)
            assertEquals("Start: Hello", doc.getLine(0, trimNewline = true))
            assertEquals(7, editorView.selectionManager.cursorOffset)

            // Backspace 2 chars (": ")
            ic.deleteSurroundingText(2, 0)
            assertEquals("StartHello", doc.getLine(0, trimNewline = true))
            assertEquals(5, editorView.selectionManager.cursorOffset)

            // Forward delete 1 char ('H')
            ic.deleteSurroundingText(0, 1)
            assertEquals("Startello", doc.getLine(0, trimNewline = true))

            // Test text before/after cursor
            assertEquals("Start", ic.getTextBeforeCursor(10, 0).toString())
            assertEquals("ello", ic.getTextAfterCursor(10, 0).toString())

            doc.close()
        }
    }

    @Test
    fun testExtraKeyRowNavigationAndActions() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext

        instrumentation.runOnMainSync {
            val editorView = EditorView(context)
            val doc = DocumentWrapper.fromText("Line 1\nLine 2")
            editorView.document = doc

            // Cursor at 0
            assertEquals(0, editorView.selectionManager.cursorOffset)

            // Insert Tab
            editorView.insertTextAtCursor("    ")
            assertEquals("    Line 1", doc.getLine(0, trimNewline = true))
            assertEquals(4, editorView.selectionManager.cursorOffset)

            // Move Home
            editorView.moveCursorHome()
            assertEquals(0, editorView.selectionManager.cursorOffset)

            // Move End
            editorView.moveCursorEnd()
            assertEquals(10, editorView.selectionManager.cursorOffset)

            // Move Down
            editorView.moveCursorDown()
            val (line, _) = doc.offsetToLineCol(editorView.selectionManager.cursorOffset)
            assertEquals(1, line)

            // Undo restores initial text
            editorView.undo()
            assertEquals("Line 1", doc.getLine(0, trimNewline = true))

            // Redo restores tab
            editorView.redo()
            assertEquals("    Line 1", doc.getLine(0, trimNewline = true))

            doc.close()
        }
    }

    @Test
    fun testViewModeAndReadOnlyGuards() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext

        instrumentation.runOnMainSync {
            val editorView = EditorView(context)
            val doc = DocumentWrapper.fromText("Content")
            editorView.document = doc

            // Normal edit mode
            assertTrue(editorView.isEditable)
            assertNotNull(editorView.onCreateInputConnection(EditorInfo()))

            // Toggle view mode
            editorView.isEditable = false
            assertFalse(editorView.isEditable)
            assertNull(editorView.onCreateInputConnection(EditorInfo()))

            // Insertion blocked in view mode
            editorView.insertTextAtCursor("New ")
            assertEquals("Content", doc.getLine(0, trimNewline = true))

            // Read-only document permanently blocks editing
            doc.setReadOnly(true)
            editorView.isEditable = true
            assertFalse("Read-only document cannot be made editable", editorView.isEditable)

            doc.close()
        }
    }
}
