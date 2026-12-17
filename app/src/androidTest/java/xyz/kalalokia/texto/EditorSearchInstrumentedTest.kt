package xyz.kalalokia.texto

import android.view.View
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
            assertEquals("1/3", tvCount.text.toString())
            assertEquals(3, activity.currentMatches.size)
            assertEquals(0, activity.currentMatchIndex)

            // Next match
            activity.findNext()
            assertEquals("2/3", tvCount.text.toString())
            assertEquals(1, activity.currentMatchIndex)

            activity.findNext()
            assertEquals("3/3", tvCount.text.toString())
            assertEquals(2, activity.currentMatchIndex)

            // Wrap around
            activity.findNext()
            assertEquals("1/3", tvCount.text.toString())
            assertEquals(0, activity.currentMatchIndex)

            // Prev match (wrap backwards)
            activity.findPrev()
            assertEquals("3/3", tvCount.text.toString())
            assertEquals(2, activity.currentMatchIndex)
        }

        scenario.close()
    }

    @Test
    fun testFindRegexMatchesAndInlineError() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val tab = activity.tabManager.activeTab!!
            tab.document.delete(0, tab.document.getUtf16Length())
            tab.document.insert(0, "host=10.0.0.1\nhost=10.0.0.2")

            activity.showFindBar(expandReplace = false)
            val btnRegex = activity.findViewById<TextView>(R.id.btnToggleRegex)
            btnRegex.performClick()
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
            assertEquals("0", tvCount.text.toString())

            // Valid regex
            etFind.setText("""\d+\.\d+\.\d+\.\d+""")
        }
        scenario.awaitSearch()
        scenario.onActivity { activity ->
            val tvRegexError = activity.findViewById<TextView>(R.id.tvRegexError)
            val tvCount = activity.findViewById<TextView>(R.id.tvMatchCount)

            assertEquals(View.GONE, tvRegexError.visibility)
            assertEquals("1/2", tvCount.text.toString())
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

            assertEquals("1/3", activity.findViewById<TextView>(R.id.tvMatchCount).text.toString())

            // Replace active match
            activity.replaceActive()
            assertTrue(tab.document.getLine(0)!!.startsWith("item_B item_A item_A"))

            // Replace all remaining
            activity.replaceAllMatches()
        }
        scenario.awaitSearch()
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
