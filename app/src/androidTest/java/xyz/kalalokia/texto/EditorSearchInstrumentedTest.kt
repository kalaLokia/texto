package xyz.kalalokia.texto

import android.view.View
import androidx.core.view.descendants
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.LinearLayoutManager
import xyz.kalalokia.texto.ui.SearchWorkspace
import xyz.kalalokia.texto.ui.SearchWorkspace.Mode
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import xyz.kalalokia.texto.ui.MainActivity
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorSearchInstrumentedTest {

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val draftStore = xyz.kalalokia.texto.data.DraftStore(context)
        draftStore.clearAllDrafts()
    }

    private fun idle() = InstrumentationRegistry.getInstrumentation().waitForIdleSync()

    private fun MainActivity.rows() = findViewById<RecyclerView>(R.id.searchRows)
    private fun MainActivity.mode() = findViewById<SearchWorkspace>(R.id.searchWorkspace).mode

    private fun withResults(text: String, query: String, block: (ActivityScenario<MainActivity>) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.activeTab!!.document.insert(0, text)
                a.showFindBar()
                a.findViewById<EditText>(R.id.etFindQuery).setText(query)
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                assertEquals(Mode.COMPACT, a.mode())
                a.findViewById<View>(R.id.toggleResults).performClick()
            }
            idle()
            block(scenario)
        }
    }

    @Test fun directFindDismissesCaretMenuAndFreezesBackwardEmojiSelection() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            val word = "😀trail"
            val text = "$word $word"
            var revision = 0L
            scenario.onActivity { a ->
                val editor = a.editorView
                val doc = editor.document!!
                doc.insert(0, text)
                revision = doc.getRevision()
                val query = a.findViewById<EditText>(R.id.etFindQuery)
                editor.showCursorActionMode()
                assertNotNull(editor.actionMode)
                a.showFindBar()
                assertNull(editor.actionMode)
                assertEquals("", query.text.toString())
                a.onBackPressedDispatcher.onBackPressed()
                assertFalse(a.isFindBarOpen)

                editor.selectionManager.setSelection(text.length, word.length + 1, text.length)
                editor.showSelectionActionMode()
                assertNotNull(editor.actionMode)
                a.showFindBar()
                assertNull(editor.actionMode)
                assertEquals(word, query.text.toString())
                assertTrue(query.hasFocus())
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                // The first match moved the live selection away from the original range.
                assertEquals(0, a.editorView.selectionManager.minOffset)
                a.toggleFilter("Search within selection")
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                val editor = a.editorView
                val doc = editor.document!!
                assertEquals(word.length + 1, a.currentMatches.single().startUtf16)
                assertNull(editor.actionMode)
                a.onBackPressedDispatcher.onBackPressed()
                assertFalse(a.isFindBarOpen)
                assertEquals(word.length + 1, editor.selectionManager.minOffset)
                assertEquals(text.length, editor.selectionManager.maxOffset)
                assertTrue(editor.copySelection())
                assertEquals(revision, doc.getRevision())
                assertEquals(text, doc.getTextSlice(0, text.length))
            }
        }
    }

    @Test fun splitUsesAvailableWidthAndHandleDragChangesMode() {
        withResults("hit\nhit", "hit") { scenario ->
            scenario.onActivity { a ->
                val workspace = a.findViewById<SearchWorkspace>(R.id.searchWorkspace)
                val header = a.findViewById<View>(R.id.resultsHeader)
                val sideways = workspace.orientation == android.widget.LinearLayout.HORIZONTAL
                val pane = a.findViewById<View>(R.id.resultsPane)
                val ratio = if (sideways) pane.width.toFloat() / workspace.width
                    else pane.height.toFloat() / workspace.height
                assertEquals(0.4f, ratio, 0.01f)
                fun drag(start: Float, end: Float) {
                    fun send(action: Int, coordinate: Float) {
                        val event = android.view.MotionEvent.obtain(0, 0, action, coordinate, coordinate, 0)
                        header.dispatchTouchEvent(event)
                        event.recycle()
                    }
                    send(android.view.MotionEvent.ACTION_DOWN, start)
                    send(android.view.MotionEvent.ACTION_UP, end)
                }
                drag(0f, -500f)
                assertEquals(Mode.EXPANDED, a.mode())
                drag(0f, 500f)
                assertEquals(Mode.SPLIT, a.mode())
                a.findViewById<EditText>(R.id.etFindQuery).setText("absent")
                assertEquals(Mode.COMPACT, a.mode())
                assertEquals(0, a.rows().adapter!!.itemCount)
                assertFalse(a.findViewById<View>(R.id.toggleResults).isEnabled)
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                assertFalse(a.findViewById<View>(R.id.toggleResults).isEnabled)
                assertEquals(Mode.COMPACT, a.mode())
            }
        }
    }

    @Test fun workspaceStacksNarrowWindowsAndSplitsWideWindows() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val workspace = SearchWorkspace(a, null)
                val editor = View(a).apply { id = R.id.editorPane }
                val results = View(a).apply { id = R.id.resultsPane }
                workspace.addView(editor)
                workspace.addView(results)
                workspace.mode = Mode.SPLIT
                fun measure(w: Int, h: Int) {
                    fun exact(dp: Int) = View.MeasureSpec.makeMeasureSpec(
                        (dp * a.resources.displayMetrics.density).toInt(), View.MeasureSpec.EXACTLY)
                    workspace.measure(exact(w), exact(h))
                    workspace.layout(0, 0, workspace.measuredWidth, workspace.measuredHeight)
                }
                measure(900, 360)
                assertEquals(editor.right, results.left)
                assertEquals(0.6f, editor.width.toFloat() / workspace.width, 0.01f)
                measure(410, 700)
                assertEquals(editor.bottom, results.top)
                assertEquals(0.4f, results.height.toFloat() / workspace.height, 0.01f)
                measure(510, 300)
                assertEquals(editor.bottom, results.top)
            }
        }
    }

    @Test fun deleteAllRequiresConfirmationAndUndoRestoresTheBatch() {
        val original = "cat cat cat"
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.tabManager.activeTab!!.document.insert(0, original)
                a.showFindBar(true)
                a.findViewById<EditText>(R.id.etFindQuery).setText("cat")
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                assertEquals("Delete", a.findViewById<TextView>(R.id.btnReplaceSingle).text.toString())
                val all = a.findViewById<TextView>(R.id.btnReplaceAll)
                assertEquals("Delete all", all.text.toString())
                all.performClick()
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                val dialog = checkNotNull(a.replacementDialog)
                assertEquals("Delete all", dialog.getButton(-1).text.toString())
                dialog.getButton(-2).performClick()
            }
            idle()
            scenario.awaitSearch()
            scenario.onActivity { a ->
                assertNull(a.replacementDialog)
                assertEquals(original, a.editorView.document!!.getLine(0))
                assertEquals(3, a.currentMatches.size)
                a.replaceAllMatches()
            }
            scenario.confirmReplacement { a, message ->
                assertTrue(message.contains(a.tabManager.activeTab!!.title))
                assertTrue(message.contains("Entire file"))
                assertTrue(message.contains("3 matches"))
                assertTrue(message.contains("“cat” → (empty)"))
                assertEquals(original, a.editorView.document!!.getLine(0))
            }
            scenario.onActivity { a ->
                assertEquals("  ", a.editorView.document!!.getLine(0))
                assertEquals("Deleted 3 matches", a.findViewById<TextView>(R.id.replacementMessage).text.toString())
                a.findViewById<View>(R.id.undoReplacement).performClick()
                assertEquals(original, a.editorView.document!!.getLine(0))
                assertNull(a.findViewById<View>(R.id.undoReplacement))
            }
            scenario.awaitSearch()
            scenario.onActivity { assertEquals(3, it.currentMatches.size) }
        }
    }

    @Test fun undoCountdownPausesOnTouchAndExpiryLeavesHistoryIntact() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.editorView.document!!.insert(0, "text")
                a.showFindBar(true)
                a.findViewById<EditText>(R.id.etFindQuery).setText("text")
                a.findViewById<EditText>(R.id.etReplaceQuery).setText("new")
                a.replaceAllMatches()
            }
            scenario.confirmReplacement()
            lateinit var button: View
            var remaining = 0
            fun touch(action: Int) {
                val now = android.os.SystemClock.uptimeMillis()
                val event = android.view.MotionEvent.obtain(now, now, action, 4f, 4f, 0)
                button.dispatchTouchEvent(event)
                event.recycle()
            }
            scenario.onActivity { a ->
                button = a.findViewById(R.id.undoReplacement)
                touch(android.view.MotionEvent.ACTION_DOWN)
                val progress = a.findViewById<android.widget.ProgressBar>(R.id.undoCountdown)
                assertTrue(progress.max >= 5000)
                remaining = progress.progress
            }
            android.os.SystemClock.sleep(300)
            scenario.onActivity { a ->
                assertEquals(remaining, a.findViewById<android.widget.ProgressBar>(R.id.undoCountdown).progress)
                touch(android.view.MotionEvent.ACTION_CANCEL)
            }
            android.os.SystemClock.sleep(remaining + 250L)
            scenario.onActivity { a ->
                assertNull(a.findViewById<View>(R.id.undoReplacement))
                button.performClick()
                assertEquals("new", a.editorView.document!!.getLine(0))
                assertTrue(a.editorView.undo())
                assertEquals("text", a.editorView.document!!.getLine(0))
            }
        }
    }

    @Test fun singleCaptureDoesNotTreatTheContextWindowAsEndOfFile() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.editorView.document!!.insert(0, "abc")
                a.showFindBar(true)
                a.toggleFilter("Regular expression")
                a.findViewById<EditText>(R.id.etFindQuery).setText("ab$|(a)")
                a.findViewById<EditText>(R.id.etReplaceQuery).setText("${'$'}{1}x")
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                assertEquals(1, a.currentMatches.single().endUtf16)
                a.findViewById<View>(R.id.btnReplaceSingle).performClick()
                assertEquals("axbc", a.editorView.document!!.getLine(0))
                assertEquals(View.GONE, a.findViewById<View>(R.id.tvRegexError).visibility)
                a.findViewById<View>(R.id.undoReplacement).performClick()
                assertEquals("abc", a.editorView.document!!.getLine(0))
            }
        }
    }

    @Test fun singleReplaceAdvancesPastInsertedMatchesAndOldButtonCannotUndoNewEdit() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.editorView.document!!.insert(0, "a a")
                a.showFindBar(true)
                a.findViewById<EditText>(R.id.etFindQuery).setText("a")
                a.findViewById<EditText>(R.id.etReplaceQuery).setText("aa")
            }
            scenario.awaitSearch()
            lateinit var old: View
            scenario.onActivity { a ->
                a.replaceActive()
                old = a.findViewById(R.id.undoReplacement)
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                assertEquals(3, a.currentMatches[a.currentMatchIndex].startUtf16)
                a.replaceActive()
                old.performClick()
                assertEquals("aa aa", a.editorView.document!!.getLine(0))
                val newer = a.findViewById<View>(R.id.undoReplacement)
                a.editorView.document!!.insert(0, "!")
                newer.performClick()
                assertEquals("!aa aa", a.editorView.document!!.getLine(0))
                assertNull(a.findViewById<View>(R.id.undoReplacement))
            }
        }
    }

    @Test fun groupedRowsNavigateOccurrencesAndBackUnwindsOneLevel() {
        withResults("hit hit\nother\nhit", "hit") { scenario ->
            scenario.onActivity { a ->
                assertEquals(Mode.SPLIT, a.mode())
                assertEquals(2, a.rows().adapter!!.itemCount)
                assertTrue(a.rows().findViewHolderForAdapterPosition(0)!!.itemView.isSelected)
                a.findNext()
                assertEquals(1, a.currentMatchIndex)
                assertEquals(4, a.editorView.selectionManager.minOffset)
                assertEquals("2 of 3", a.findViewById<TextView>(R.id.tvMatchCount).text.toString())
                a.findViewById<View>(R.id.resizeResults).performClick()
            }
            idle()
            scenario.onActivity { a ->
                assertEquals(Mode.EXPANDED, a.mode())
                assertFalse(a.editorView.isShown)
                a.rows().findViewHolderForAdapterPosition(1)!!.itemView.performClick()
                assertEquals(Mode.SPLIT, a.mode())
                assertEquals(2, a.currentMatchIndex)
                assertEquals(2, a.editorView.activeSearchMatchIndex)
                assertEquals(14, a.editorView.selectionManager.minOffset)
                a.findViewById<View>(R.id.resizeResults).performClick()
                a.onBackPressedDispatcher.onBackPressed()
                assertEquals(Mode.SPLIT, a.mode())
                a.onBackPressedDispatcher.onBackPressed()
                assertEquals(Mode.COMPACT, a.mode())
                assertTrue(a.isFindBarOpen)
                assertEquals("hit", a.findViewById<EditText>(R.id.etFindQuery).text.toString())
                a.onBackPressedDispatcher.onBackPressed()
                assertFalse(a.isFindBarOpen)
            }
        }
    }

    @Test fun virtualizedResultsKeepScrollAndSynchronizeOffscreenNavigation() {
        withResults("hit\n".repeat(1001), "hit") { scenario ->
            scenario.onActivity { a ->
                val list = a.rows()
                assertEquals(1000, list.adapter!!.itemCount)
                assertTrue(list.childCount in 1..40)
                (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(420, 0)
            }
            idle()
            scenario.onActivity { a ->
                a.findViewById<View>(R.id.closeResults).performClick()
                assertEquals(Mode.COMPACT, a.mode())
                a.findViewById<View>(R.id.toggleResults).performClick()
            }
            idle()
            scenario.onActivity { a ->
                assertNotNull(a.rows().findViewHolderForAdapterPosition(420))
                a.findPrev()
            }
            idle()
            scenario.onActivity { a ->
                assertTrue(a.rows().findViewHolderForAdapterPosition(999)!!.itemView.isSelected)
                assertEquals(999, a.currentMatchIndex)
                a.findViewById<View>(R.id.etFindQuery).performClick()
                assertEquals(Mode.COMPACT, a.mode())
                a.findViewById<View>(R.id.toggleResults).performClick()
                a.findViewById<View>(R.id.btnCloseFind).performClick()
                assertFalse(a.isFindBarOpen)
                assertEquals(0, a.rows().adapter!!.itemCount)
            }
        }
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun longPressActionsUseOriginalTextAndActiveHit() {
        val line = "one " + "😀".repeat(2000) + " ONE"
        withResults("before\r\n$line\r\nafter", "one") { scenario ->
            scenario.onActivity { it.findNext() }
            fun action(index: Int) {
                idle()
                scenario.onActivity { a ->
                    val row = a.rows().findViewHolderForAdapterPosition(0)!!.itemView as android.view.ViewGroup
                    assertTrue((row.getChildAt(2) as TextView).text.length < 110)
                    assertTrue(row.performLongClick())
                }
                idle()
                scenario.onActivity {
                    val menu = android.view.inspector.WindowInspector.getGlobalWindowViews()
                        .mapNotNull { root -> root.findViewById<android.widget.ListView>(android.R.id.list) }
                        .lastOrNull() ?: android.view.inspector.WindowInspector.getGlobalWindowViews()
                        .flatMap { root -> (root as android.view.ViewGroup).descendants.toList() }
                        .filterIsInstance<android.widget.ListView>().last()
                    menu.performItemClick(menu.getChildAt(index), index, menu.getItemIdAtPosition(index))
                }
                idle()
            }
            fun clipboard(expected: String) = scenario.onActivity { a ->
                val clipboard = a.getSystemService(android.content.ClipboardManager::class.java)
                assertEquals(expected, clipboard.primaryClip!!.getItemAt(0).text.toString())
            }
            action(0)
            clipboard(line)
            action(1)
            clipboard("ONE")
            action(3)
            action(3)
            scenario.onActivity { a -> assertEquals(listOf(1), a.tabManager.activeTab!!.document.bookmarks()) }
            action(2)
            scenario.onActivity { a ->
                assertEquals(8, a.editorView.selectionManager.minOffset)
                assertEquals(line.length + 2, a.editorView.selectionManager.length)
            }
        }
    }

    @Test fun inlineOptionsKeepQueryFocusAndExposeNames() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { it.showFindBar() }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { a ->
                for (id in listOf(
                    R.id.toggleReplace, R.id.findScope, R.id.clearFind, R.id.findMultiline,
                    R.id.toggleResults, R.id.btnFindPrev, R.id.btnFindNext, R.id.btnCloseFind,
                    R.id.regexHelp, R.id.resizeResults, R.id.closeResults
                )) {
                    val action = a.findViewById<View>(id)
                    assertEquals(action.contentDescription, action.tooltipText)
                }
                for (id in listOf(R.id.findMatchCase, R.id.findWholeWord, R.id.findRegex)) {
                    val button = a.findViewById<View>(id)
                    assertTrue(button.isShown && button.width > 0)
                    assertEquals(button.contentDescription, button.tooltipText)
                    button.performClick()
                    assertTrue(button.isSelected)
                    assertTrue(a.findViewById<View>(R.id.etFindQuery).hasFocus())
                }
            }
        }
    }

    @Test fun compactFiltersAndReplacePreserveFieldsAndRespectViewMode() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val doc = a.tabManager.activeTab!!.document
                doc.insert(0, "cat Cat cats cat")
                a.editorView.selectionManager.setSelection(0, 3, doc.getUtf16Length())
                a.showFindBar()
                assertEquals("cat", a.findViewById<EditText>(R.id.etFindQuery).text.toString())
                a.toggleFilter("Match case")
                a.toggleFilter("Whole word")
                val toggle = a.findViewById<View>(R.id.toggleReplace)
                toggle.performClick()
                assertEquals("Hide Replace", toggle.contentDescription)
                assertEquals("Hide Replace", toggle.tooltipText)
                val single = a.findViewById<View>(R.id.btnReplaceSingle)
                val all = a.findViewById<View>(R.id.btnReplaceAll)
                assertEquals("Delete", single.tooltipText.toString())
                assertEquals("Delete all", all.tooltipText.toString())
                val replacement = a.findViewById<EditText>(R.id.etReplaceQuery)
                replacement.setText("dog")
                assertEquals("Replace", single.tooltipText.toString())
                assertEquals("Replace all", all.tooltipText.toString())
                toggle.performClick()
                toggle.performClick()
                assertEquals("dog", replacement.text.toString())
                assertTrue(a.findViewById<View>(R.id.findMatchCase).isSelected)
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                assertEquals(listOf(0, 13), a.currentMatches.map { it.startUtf16 })
                val field = a.findViewById<EditText>(R.id.etFindQuery)
                field.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT)
                assertEquals(1, a.currentMatchIndex)
                val enter = android.view.KeyEvent.KEYCODE_ENTER
                val shift = android.view.KeyEvent.META_SHIFT_ON
                field.dispatchKeyEvent(android.view.KeyEvent(0, 0, 0, enter, 0, shift))
                field.dispatchKeyEvent(android.view.KeyEvent(0, 0, 1, enter, 0, shift))
                assertEquals(0, a.currentMatchIndex)
                a.findViewById<View>(R.id.clearFind).performClick()
                assertTrue(field.text.isEmpty())
                assertTrue(a.currentMatches.isEmpty())
                a.switchToViewMode()
                assertFalse(a.isReplaceModeExpanded)
                assertFalse(a.findViewById<View>(R.id.toggleReplace).isEnabled)
            }
        }
    }

    @Test fun multilineFieldsPreserveLiteralBreaksAndReplaceAcrossLines() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val doc = a.tabManager.activeTab!!.document
                doc.insert(0, "a\nb a\nb")
                a.editorView.selectionManager.setSelection(0, 3, doc.getUtf16Length())
                a.showFindBar(true)
                val query = a.findViewById<EditText>(R.id.etFindQuery)
                assertTrue(query.text.isEmpty())
                val expand = a.findViewById<View>(R.id.findMultiline)
                expand.performClick()
                val replacement = a.findViewById<EditText>(R.id.etReplaceQuery)
                for (field in listOf(query, replacement)) {
                    assertTrue(field.maxLines > 1)
                    field.requestFocus()
                    field.setText("a")
                    field.setSelection(1)
                    field.dispatchKeyEvent(android.view.KeyEvent(0, android.view.KeyEvent.KEYCODE_ENTER))
                    field.dispatchKeyEvent(android.view.KeyEvent(1, android.view.KeyEvent.KEYCODE_ENTER))
                    field.append(if (field === query) "b" else "c")
                }
                expand.performClick()
                assertEquals("a\nb", query.text.toString())
                assertEquals("a\nc", replacement.text.toString())
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                assertEquals(2, a.currentMatches.size)
                a.replaceActive()
                assertEquals("a\nc a\nb", a.tabManager.activeTab!!.document.getTextSlice(0, 7))
            }
        }
    }

    @Test
    fun testFindBarOpenAndClose() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        val instrumentation = InstrumentationRegistry.getInstrumentation()

        scenario.onActivity { activity ->
            val findBar = activity.findViewById<View>(R.id.findReplaceBar)
            assertEquals(View.GONE, findBar.visibility)

            activity.showFindBar(expandReplace = false)
            assertEquals(View.VISIBLE, findBar.visibility)

            val replaceRow = activity.findViewById<View>(R.id.replaceRow)
            assertEquals(View.GONE, replaceRow.visibility)

            activity.hideFindBar()
            assertEquals(View.GONE, findBar.visibility)
        }

        scenario.close()
    }

    @Test
    fun testFindPlainMatchesAndNextPrevNavigation() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        val instrumentation = InstrumentationRegistry.getInstrumentation()

        scenario.onActivity { activity ->
            val tab = activity.tabManager.activeTab!!
            tab.document.delete(0, tab.document.getUtf16Length())
            tab.document.insert(0, "alpha beta alpha gamma alpha")

            activity.showFindBar(expandReplace = false)
            val etFind = activity.findViewById<EditText>(R.id.etFindQuery)
            etFind.setText("alpha")

        }
        scenario.awaitSearch()
        scenario.onActivity { activity ->

            val tvCount = activity.findViewById<TextView>(R.id.tvMatchCount)
            assertEquals("1 of 3", tvCount.text.toString())
            assertEquals(3, activity.currentMatches.size)
            assertEquals(0, activity.currentMatchIndex)

            // Next match
            activity.findNext()
            assertEquals("2 of 3", tvCount.text.toString())
            assertEquals(1, activity.currentMatchIndex)

            activity.findNext()
            assertEquals("3 of 3", tvCount.text.toString())
            assertEquals(2, activity.currentMatchIndex)

            // Wrap around
            activity.findNext()
            assertEquals("1 of 3", tvCount.text.toString())
            assertEquals(0, activity.currentMatchIndex)

            // Prev match (wrap backwards)
            activity.findPrev()
            assertEquals("3 of 3", tvCount.text.toString())
            assertEquals(2, activity.currentMatchIndex)
        }

        scenario.close()
    }

    @Test
    fun scopedRegexHelpReturnsToUnchangedQuery() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                a.editorView.insertTextAtCursor("trail fork trail fork")
                a.editorView.selectionManager.setSelection(10, 0, 10)
                a.showFindBar(true)
                a.toggleFilter("Regular expression")
                a.toggleFilter("Search within selection")
                a.findViewById<EditText>(R.id.etFindQuery).setText("(trail")
            }
            scenario.awaitSearch()
            scenario.onActivity { a ->
                assertFalse(a.findViewById<View>(R.id.btnReplaceAll).isEnabled)
                val help = a.findViewById<View>(R.id.regexHelp)
                assertTrue(help.isShown)
                help.performClick()
                val root = a.currentBottomSheet!!.window!!.decorView as android.view.ViewGroup
                val lines = root.descendants.filterIsInstance<TextView>().map { it.text.toString() }.toList()
                assertTrue(lines.containsAll(listOf("(trail) (fork)", "$2 $1", "“trail fork” becomes “fork trail”.")))
            }
            fun awaitSheet(open: Boolean) {
                repeat(100) {
                    var ready = false
                    scenario.onActivity { a ->
                        val sheet = a.currentBottomSheet
                        ready = if (open) {
                            val view = sheet?.window?.decorView
                            view != null && view.hasWindowFocus() &&
                                androidx.core.view.ViewCompat.getRootWindowInsets(view)
                                    ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == false
                        } else sheet == null
                    }
                    if (ready) return
                    Thread.sleep(30)
                }
                fail("Pattern help did not reach open=$open")
            }
            awaitSheet(true)
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            awaitSheet(false)
            scenario.onActivity { a ->
                assertNull(a.currentBottomSheet)
                assertTrue(a.isFindBarOpen && a.searchIsRegex)
                assertFalse(a.findViewById<View>(R.id.btnReplaceSingle).isEnabled)
                val field = a.findViewById<EditText>(R.id.etFindQuery)
                assertEquals("(trail", field.text.toString())
                field.setText("(trail) (fork)")
                assertFalse(a.findViewById<View>(R.id.regexHelp).isShown)
            }
            scenario.awaitSearch()
            scenario.onActivity { assertEquals(1, it.currentMatches.size) }
        }
    }

    @Test
    fun testFindRegexMatchesAndInlineError() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val tab = activity.tabManager.activeTab!!
            tab.document.delete(0, tab.document.getUtf16Length())
            tab.document.insert(0, "host=10.0.0.1\nhost=10.0.0.2")

            activity.showFindBar(expandReplace = false)
            activity.toggleFilter("Regular expression")
            assertTrue(activity.searchIsRegex)

            val etFind = activity.findViewById<EditText>(R.id.etFindQuery)
            // Invalid regex
            etFind.setText("""(\d+""")
        }
        scenario.awaitSearch()
        scenario.onActivity { activity ->
            val tvRegexError = activity.findViewById<TextView>(R.id.tvRegexError)
            val tvCount = activity.findViewById<TextView>(R.id.tvMatchCount)
            val etFind = activity.findViewById<EditText>(R.id.etFindQuery)

            assertEquals(View.VISIBLE, tvRegexError.visibility)
            assertTrue(tvRegexError.text.toString().contains("unclosed", ignoreCase = true))
            assertEquals("", tvCount.text.toString())
            assertFalse(activity.findViewById<View>(R.id.btnFindNext).isEnabled)
            assertFalse(activity.findViewById<View>(R.id.btnReplaceAll).isEnabled)

            // Valid regex
            etFind.setText("""\d+\.\d+\.\d+\.\d+""")
        }
        scenario.awaitSearch()
        scenario.onActivity { activity ->
            val tvRegexError = activity.findViewById<TextView>(R.id.tvRegexError)
            val tvCount = activity.findViewById<TextView>(R.id.tvMatchCount)

            assertEquals(View.GONE, tvRegexError.visibility)
            assertEquals("1 of 2", tvCount.text.toString())
            assertEquals(2, activity.currentMatches.size)
        }

        scenario.close()
    }

    @Test
    fun testReplaceSingleAndReplaceAllWithUndo() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val tab = activity.tabManager.activeTab!!
            tab.document.delete(0, tab.document.getUtf16Length())
            tab.document.insert(0, "item_A item_A item_A")

            activity.showFindBar(expandReplace = true)
            val etFind = activity.findViewById<EditText>(R.id.etFindQuery)
            val etReplace = activity.findViewById<EditText>(R.id.etReplaceQuery)

            etFind.setText("item_A")
            etReplace.setText("item_B")
        }
        scenario.awaitSearch()
        scenario.onActivity { activity ->
            val tab = activity.tabManager.activeTab!!

            assertEquals("1 of 3", activity.findViewById<TextView>(R.id.tvMatchCount).text.toString())

            // Replace active match
            activity.replaceActive()
            assertTrue(tab.document.getLine(0)!!.startsWith("item_B item_A item_A"))

            // Replace all remaining
            activity.replaceAllMatches()
        }
        scenario.confirmReplacement()
        scenario.onActivity { activity ->
            val tab = activity.tabManager.activeTab!!
            assertEquals("item_B item_B item_B", tab.document.getLine(0)!!)

            // Undo Replace All
            tab.document.undo()
            assertEquals("item_B item_A item_A", tab.document.getLine(0)!!)

            // Undo single replace
            tab.document.undo()
            assertEquals("item_A item_A item_A", tab.document.getLine(0)!!)
        }

        scenario.close()
    }

    @Test
    fun testGotoLineNavigation() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val tab = activity.tabManager.activeTab!!
            val sb = StringBuilder()
            for (i in 1..100) {
                sb.append("Line $i content\n")
            }
            tab.document.delete(0, tab.document.getUtf16Length())
            tab.document.insert(0, sb.toString())

            val editorView = activity.findViewById<xyz.kalalokia.texto.editor.EditorView>(R.id.editorView)

            // Goto line 42
            editorView.gotoLine(42)
            val (line, col) = tab.document.offsetToLineCol(editorView.selectionManager.cursorOffset)
            assertEquals(41, line) // 0-based
            assertEquals(0, col)

            // Goto line 50:6
            editorView.gotoLine(50, 6)
            val (line2, col2) = tab.document.offsetToLineCol(editorView.selectionManager.cursorOffset)
            assertEquals(49, line2)
            assertEquals(5, col2)
        }

        scenario.close()
    }
}

internal fun ActivityScenario<MainActivity>.awaitSearch() {
    val deadline = android.os.SystemClock.elapsedRealtime() + 30000
    while (android.os.SystemClock.elapsedRealtime() < deadline) {
        var done = false
        onActivity { done = !it.searchPending }
        if (done) return
        android.os.SystemClock.sleep(5)
    }
    fail("Search did not complete")
}

internal fun MainActivity.toggleFilter(name: String) {
    val bar = findViewById<xyz.kalalokia.texto.ui.FindBar>(R.id.findReplaceBar)
    listOf(R.id.findMatchCase, R.id.findWholeWord, R.id.findRegex, R.id.findScope)
        .map { bar.findViewById<View>(it) }
        .single { it.contentDescription == name && it.visibility == View.VISIBLE }.performClick()
}

internal fun ActivityScenario<MainActivity>.confirmReplacement(
    checkPreview: (MainActivity, String) -> Unit = { _, _ -> }
) {
    awaitSearch()
    onActivity { a ->
        val dialog = checkNotNull(a.replacementDialog)
        checkPreview(a, dialog.findViewById<TextView>(android.R.id.message)!!.text.toString())
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
    }
    InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    awaitSearch()
}
