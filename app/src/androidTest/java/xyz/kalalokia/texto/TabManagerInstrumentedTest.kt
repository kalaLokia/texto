package xyz.kalalokia.texto

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.CloseAction
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.data.RecentFilesStore
import xyz.kalalokia.texto.data.Tab
import xyz.kalalokia.texto.data.TabManager
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class TabManagerInstrumentedTest {

    private lateinit var draftStore: DraftStore
    private lateinit var tabManager: TabManager

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        draftStore = DraftStore(context)
        draftStore.clearAllDrafts()
        tabManager = TabManager(draftStore)
    }

    @Test fun numbersReuseGaps() {
        try {
            val first = tabManager.createNewTab()
            val second = tabManager.createNewTab()
            tabManager.createNewTab()
            assertEquals(listOf("Untitled 1", "Untitled 2", "Untitled 3"), tabManager.tabs.map { it.title })
            assertTrue(tabManager.closeTab(second))
            assertEquals("Untitled 2", tabManager.nextUntitledTitle())
            first.document.insert(0, "keep")
            assertFalse(tabManager.closeTab(first))
            assertEquals("Untitled 2", tabManager.createNewTab().title)
            tabManager.forceCloseTab(first)
            assertEquals("Untitled 1", tabManager.nextUntitledTitle())
        } finally {
            tabManager.closeAllTabs()
        }
    }

    @Test
    fun testTabCreationAndSwitching() {
        assertEquals(0, tabManager.tabs.size)
        assertNull(tabManager.activeTab)

        val tab1 = tabManager.createNewTab("Tab 1")
        assertEquals(1, tabManager.tabs.size)
        assertEquals(tab1, tabManager.activeTab)
        assertEquals(0, tabManager.activeTabIndex)

        val tab2 = tabManager.createNewTab("Tab 2")
        assertEquals(2, tabManager.tabs.size)
        assertEquals(tab2, tabManager.activeTab)
        assertEquals(1, tabManager.activeTabIndex)

        // Switch to tab 1
        assertTrue(tabManager.selectTab(0))
        assertEquals(tab1, tabManager.activeTab)

        // Swipe next/prev
        assertTrue(tabManager.nextTab())
        assertEquals(tab2, tabManager.activeTab)

        assertTrue(tabManager.prevTab())
        assertEquals(tab1, tabManager.activeTab)
    }

    @Test
    fun testCloseRule1_UnmodifiedFile_ClosesSilently() {
        val tab = tabManager.createNewTab(
            title = "saved_file.txt",
            initialText = "Persisted content",
            uri = Uri.parse("content://xyz.kalalokia.texto/saved_file.txt")
        )
        assertFalse(tab.isModified)
        assertNotNull(tab.uri)

        val action = tabManager.checkCloseAction(tab)
        assertEquals(CloseAction.CloseSilently, action)

        val closed = tabManager.closeTab(tab, force = false)
        assertTrue("Unmodified file should close without prompt", closed)
        assertEquals(0, tabManager.tabs.size)
    }

    @Test
    fun testCloseRule2_ModifiedFile_PromptsSave() {
        val tab = tabManager.createNewTab(
            title = "modified_file.txt",
            initialText = "Original content",
            uri = Uri.parse("content://xyz.kalalokia.texto/modified_file.txt")
        )
        tab.document.insert(tab.document.getUtf16Length(), " extra edit")
        assertTrue(tab.isModified)
        assertNotNull(tab.uri)

        val action = tabManager.checkCloseAction(tab)
        assertTrue("Modified file must prompt Save", action is CloseAction.PromptSave)

        val closed = tabManager.closeTab(tab, force = false)
        assertFalse("Close without force should not close modified file", closed)
        assertEquals(1, tabManager.tabs.size)

        // Force close
        tabManager.forceCloseTab(tab)
        assertEquals(0, tabManager.tabs.size)
    }

    @Test
    fun testCloseRule3_UntitledBlank_ClosesSilently() {
        val tabBlank = tabManager.createNewTab(title = "Untitled 1")
        assertTrue(tabBlank.isEmptyOrWhitespace)
        assertNull(tabBlank.uri)

        val action = tabManager.checkCloseAction(tabBlank)
        assertEquals(CloseAction.CloseSilently, action)

        val closed = tabManager.closeTab(tabBlank, force = false)
        assertTrue("Blank untitled tab should close silently", closed)
        assertEquals(0, tabManager.tabs.size)
    }

    @Test
    fun editedAndIncomingDraftsStayProtectedAfterRecovery() {
        val untouched = tabManager.createNewTab()
        val erased = tabManager.createNewTab()
        erased.document.insert(0, "😀")
        erased.document.delete(0, 2)
        assertEquals(0, erased.document.getUtf16Length())
        val whitespace = tabManager.createNewTab()
        whitespace.document.insert(0, " \t\n")
        val incoming = tabManager.createNewTab(initialText = " \r\n")
        assertFalse(incoming.isModified)

        fun verify(manager: TabManager) {
            assertEquals(CloseAction.CloseSilently, manager.checkCloseAction(manager.tabs.first()))
            for (tab in manager.tabs.drop(1)) {
                assertTrue(manager.checkCloseAction(tab) is CloseAction.PromptSaveAs)
                assertFalse(manager.closeTab(tab))
                assertTrue(tab.document.isValid)
            }
        }

        val restored = TabManager(draftStore)
        try {
            verify(tabManager)
            tabManager.tabs.forEachIndexed { index, tab -> draftStore.saveDraft(tab, index) }
            draftStore.awaitIdle()
            assertEquals(4, restored.restoreDrafts(draftStore))
            assertEquals(listOf(untouched.id, erased.id, whitespace.id, incoming.id), restored.tabs.map { it.id })
            verify(restored)
        } finally {
            restored.closeAllTabs()
            tabManager.closeAllTabs()
        }
    }

    @Test
    fun testCloseRule4_UntitledWithContent_PromptsSaveAs() {
        val tab = tabManager.createNewTab(title = "Untitled Note", initialText = "My important notes")
        assertFalse(tab.isEmptyOrWhitespace)
        assertNull(tab.uri)

        val action = tabManager.checkCloseAction(tab)
        assertTrue("Untitled tab with content must prompt Save As", action is CloseAction.PromptSaveAs)

        val closed = tabManager.closeTab(tab, force = false)
        assertFalse("Close without force should not close untitled tab with content", closed)
        assertEquals(1, tabManager.tabs.size)

        tabManager.forceCloseTab(tab)
        assertEquals(0, tabManager.tabs.size)
    }

    @Test
    fun testDraftStoreCrashRecovery() {
        val tab1 = tabManager.createNewTab(
            title = "Unsaved Note.txt",
            initialText = "First draft content"
        )
        tab1.cursorOffset = 5
        tab1.scrollY = 120f

        val tab2 = tabManager.createNewTab(
            title = "config.yaml",
            initialText = "debug: true\nport: 8080",
            uri = Uri.parse("content://media/external/files/10")
        )
        tab2.document.insert(tab2.document.getUtf16Length(), "\nmodified: true")
        tab2.cursorOffset = 18

        // Save drafts
        draftStore.saveDraft(tab1, 0)
        draftStore.saveDraft(tab2, 1)
        draftStore.awaitIdle()

        // Simulate crash / app termination: create new TabManager and restore drafts
        val recoveredTabManager = TabManager(draftStore)
        val count = recoveredTabManager.restoreDrafts(draftStore)
        assertEquals(2, count)
        assertEquals(2, recoveredTabManager.tabs.size)

        val recoveredTab1 = recoveredTabManager.tabs[0]
        assertEquals("Unsaved Note.txt", recoveredTab1.title)
        assertEquals(5, recoveredTab1.cursorOffset)
        assertEquals(120f, recoveredTab1.scrollY)
        val content1 = recoveredTab1.document.getTextSlice(0, recoveredTab1.document.getUtf16Length())
        assertEquals("First draft content", content1)

        val recoveredTab2 = recoveredTabManager.tabs[1]
        assertEquals("config.yaml", recoveredTab2.title)
        assertEquals(Uri.parse("content://media/external/files/10"), recoveredTab2.uri)
        assertTrue(recoveredTab2.isModified)
        val content2 = recoveredTab2.document.getTextSlice(0, recoveredTab2.document.getUtf16Length())
        assertTrue(content2.contains("modified: true"))

        // Cleanup
        recoveredTabManager.closeAllTabs()
        draftStore.clearAllDrafts()
    }

    @Test
    fun testRecentFilesStore() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val recents = RecentFilesStore(context)
        recents.clear()

        val uri1 = Uri.parse("content://xyz.kalalokia.texto/doc1.txt")
        val uri2 = Uri.parse("content://xyz.kalalokia.texto/doc2.txt")

        recents.addRecent(uri1, "doc1.txt")
        recents.addRecent(uri2, "doc2.txt")

        var list = recents.getRecentFiles()
        assertEquals(2, list.size)
        assertEquals("doc2.txt", list[0].title)
        assertEquals("doc1.txt", list[1].title)

        // Re-adding doc1 moves it to top
        recents.addRecent(uri1, "doc1.txt")
        list = recents.getRecentFiles()
        assertEquals(2, list.size)
        assertEquals("doc1.txt", list[0].title)
        assertEquals("doc2.txt", list[1].title)

        recents.clear()
        assertEquals(0, recents.getRecentFiles().size)
    }
}
