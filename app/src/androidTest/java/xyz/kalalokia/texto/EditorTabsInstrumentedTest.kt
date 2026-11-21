package xyz.kalalokia.texto

import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import xyz.kalalokia.texto.data.CloseAction
import xyz.kalalokia.texto.ui.MainActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorTabsInstrumentedTest {

    @org.junit.Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val draftStore = xyz.kalalokia.texto.data.DraftStore(context)
        draftStore.clearAllDrafts()
    }

    @Test
    fun testTabCounterAndTabSwitcherOpen() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        val instrumentation = InstrumentationRegistry.getInstrumentation()

        scenario.onActivity { activity ->
            val tvActiveTitle = activity.findViewById<TextView>(R.id.tvActiveTitle)
            assertTrue(tvActiveTitle.text.contains("Untitled"))

            activity.findViewById<View>(R.id.pillActive).performClick()
        }
        instrumentation.waitForIdleSync()

        scenario.onActivity { activity ->
            val overlay = activity.findViewById<android.view.View>(R.id.tabDropdownOverlay)
            assertEquals(android.view.View.VISIBLE, overlay.visibility)

            val tvHeader = activity.findViewById<TextView>(R.id.tvTabCountHeader)
            assertEquals("1 tab", tvHeader.text.toString())

            val btnNewTab = activity.findViewById<View>(R.id.btnDropdownNewTab)
            assertNotNull(btnNewTab)
            btnNewTab.performClick()
        }
        instrumentation.waitForIdleSync()

        scenario.onActivity { activity ->
            val tvActiveTitle = activity.findViewById<TextView>(R.id.tvActiveTitle)
            val tvSecondTitle = activity.findViewById<TextView>(R.id.tvSecondTitle)
            assertTrue(tvActiveTitle.text.contains("Untitled 1"))
            assertTrue(tvSecondTitle.text.contains("Untitled"))
        }

        scenario.close()
    }

    @Test
    fun testTabSwitching() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        val instrumentation = InstrumentationRegistry.getInstrumentation()

        scenario.onActivity { activity ->
            // Create second tab
            activity.tabManager.createNewTab("Untitled 1")
            assertEquals(2, activity.tabManager.tabs.size)
            assertEquals(1, activity.tabManager.activeTabIndex)
            assertEquals("Untitled 1", activity.tabManager.activeTab?.title)

            // Switch back to tab 0
            activity.tabManager.selectTab(0)
            assertEquals(0, activity.tabManager.activeTabIndex)
            assertEquals("Untitled", activity.tabManager.activeTab?.title)

            val tvActiveTitle = activity.findViewById<TextView>(R.id.tvActiveTitle)
            assertTrue(tvActiveTitle.text.contains("Untitled"))
        }

        scenario.close()
    }

    @Test
    fun testUntitledWithContentShowsSaveAsPrompt() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val tab = activity.tabManager.createNewTab("Untitled 1")
            tab.document.insert(0, "Important meeting notes")

            val action = activity.tabManager.checkCloseAction(tab)
            assertTrue("Untitled tab with content must prompt Save As", action is CloseAction.PromptSaveAs)

            // Close with force=false must fail
            val closed = activity.tabManager.closeTab(tab, force = false)
            assertFalse(closed)
            assertEquals(2, activity.tabManager.tabs.size)

            // Force close succeeds
            activity.tabManager.forceCloseTab(tab)
            assertEquals(1, activity.tabManager.tabs.size)
            assertEquals("Untitled", activity.tabManager.activeTab?.title)
        }

        scenario.close()
    }

    @Test
    fun testBlankUntitledTabClosesSilently() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            val blankTab = activity.tabManager.createNewTab("Untitled 1")
            assertTrue(blankTab.isEmptyOrWhitespace)

            val action = activity.tabManager.checkCloseAction(blankTab)
            assertEquals(CloseAction.CloseSilently, action)

            val closed = activity.tabManager.closeTab(blankTab, force = false)
            assertTrue("Blank untitled tab must close silently", closed)
            assertEquals(1, activity.tabManager.tabs.size)
            assertEquals("Untitled", activity.tabManager.activeTab?.title)
        }

        scenario.close()
    }

    @Test
    fun testSwipeBetweenTabs() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            activity.tabManager.createNewTab("Untitled 1")
            assertEquals(2, activity.tabManager.tabs.size)
            assertEquals(1, activity.tabManager.activeTabIndex)

            // Next tab wraps around
            assertTrue(activity.tabManager.nextTab())
            assertEquals(0, activity.tabManager.activeTabIndex)
            assertEquals("Untitled", activity.tabManager.activeTab?.title)

            // Prev tab wraps around
            assertTrue(activity.tabManager.prevTab())
            assertEquals(1, activity.tabManager.activeTabIndex)
            assertEquals("Untitled 1", activity.tabManager.activeTab?.title)
        }

        scenario.close()
    }
}
