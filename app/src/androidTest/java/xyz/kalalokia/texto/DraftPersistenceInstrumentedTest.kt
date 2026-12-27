package xyz.kalalokia.texto

import android.net.Uri
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import android.widget.TextView
import android.view.View
import android.view.inspector.WindowInspector
import androidx.test.filters.SdkSuppress
import androidx.test.ext.junit.runners.AndroidJUnit4
import xyz.kalalokia.texto.ui.MainActivity
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.data.TabManager

@RunWith(AndroidJUnit4::class)
class DraftPersistenceInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = DraftStore(context)
    private val manager = TabManager(store)
    private val restored = TabManager(store)
    private val dir = store.draftsDir

    @Before fun setup() = store.clearAllDrafts()

    @After fun cleanup() {
        manager.closeAllTabs()
        restored.closeAllTabs()
        store.clearAllDrafts()
    }

    @Test fun startupAndLastCloseReuseOne() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                repeat(3) {
                    val only = a.tabManager.tabs.single()
                    assertEquals("Untitled 1", only.title)
                    a.requestCloseTab(only)
                }
                val saved = a.tabManager.tabs.single()
                saved.uri = Uri.parse("file:///example.txt")
                saved.title = "example.txt"
                a.requestCloseTab(saved)
                assertEquals("Untitled 1", a.tabManager.tabs.single().title)
            }
        }
    }

    @Test fun restoredNumbersLeaveLowestFreeNames() {
        for (n in listOf(2, 4)) {
            val tab = manager.createNewTab("Untitled $n")
            tab.document.insert(0, "draft $n")
            store.saveDraft(tab, n / 2 - 1, n == 4)
        }
        store.awaitIdle()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val tabs = a.tabManager
                assertEquals(listOf("Untitled 2", "Untitled 4"), tabs.tabs.map { it.title })
                assertEquals("draft 4", tabs.activeTab!!.document.getTextSlice(0, 7))
                assertEquals("Untitled 1", tabs.createNewTab().title)
                assertEquals("Untitled 3", tabs.createNewTab().title)
            }
        }
    }

    @Test fun pinDuringRestoreKeepsPinnedPrefixAndSavedOrder() {
        listOf("A", "B").forEachIndexed { index, title ->
            val tab = manager.createNewTab(title)
            tab.document.insert(0, title)
            store.saveDraft(tab, index, index == 0)
        }
        store.awaitIdle()
        val order = mutableMapOf<String, Int>()
        val provisional = mutableSetOf<String>()
        lateinit var live: xyz.kalalokia.texto.data.Tab
        store.restoreEach { meta, tab ->
            order[tab.id] = meta.orderIndex
            restored.insertRestored(tab, order, provisional)
            if (order.size == 1) {
                live = restored.createNewTab()
                provisional.add(live.id)
                restored.setPinned(provisional, true)
            }
        }
        assertEquals(listOf("Untitled 1", "A", "B"), restored.tabs.map { it.title })
        assertTrue(restored.tabs.first().pinned)
        assertSame(live, restored.activeTab)
    }

    @Test fun newDuringRestoreKeepsActiveContentAndYieldsToRestoredNames() {
        val typing = restored.createNewTab()
        typing.document.insert(0, "hello")
        val names = listOf("Untitled 1", "middle", "Untitled 3")
        names.forEachIndexed { index, name ->
            val incoming = manager.createNewTab(name)
            incoming.document.insert(0, "saved $index")
            store.saveDraft(incoming, index, index == 1)
        }
        store.awaitIdle()
        val order = mutableMapOf<String, Int>()
        store.restoreEach { meta, tab ->
            order[tab.id] = meta.orderIndex
            restored.insertRestored(tab, order, setOf(typing.id))
        }
        assertSame(typing, restored.activeTab)
        assertEquals(names + "Untitled 2", restored.tabs.map { it.title })
        assertEquals("hello", typing.document.getTextSlice(0, 5))
        assertEquals("saved 1", restored.tabs[1].document.getTextSlice(0, 7))
    }

    private fun payloads() = dir.listFiles()!!.filter { it.extension == "draft" }.toSet()

    @SdkSuppress(minSdkVersion = 29)
    @Test fun failedDiscardAndReopenKeepsUndoAndRecoveryUntilRetrySucceeds() {
        val file = File.createTempFile("discard", ".txt", context.cacheDir)
        fun button(id: Int) = WindowInspector.getGlobalWindowViews().mapNotNull {
            it.findViewById<android.widget.TextView>(id)
        }.single()
        try {
            file.writeText("base")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { it.openUriInTab(Uri.fromFile(file), true) }
                scenario.awaitFileTasks()
                lateinit var tab: xyz.kalalokia.texto.data.Tab
                scenario.onActivity { a ->
                    tab = a.tabManager.activeTab!!
                    tab.document.insert(0, "unsaved ")
                    store.saveDraft(tab, 0, true)
                    a.requestReload(tab)
                }
                store.awaitIdle()
                val old = tab.document
                val meta = File(dir, "${tab.id}.meta")
                val payload = JSONObject(meta.readText()).getString("content")
                assertTrue(file.delete())
                scenario.onActivity {
                    val discard = button(R.id.btnConfirmDiscard)
                    assertEquals("Discard and reopen", discard.text.toString())
                    discard.performClick()
                }
                scenario.awaitFileTasks()
                store.awaitIdle()
                assertEquals(payload, JSONObject(meta.readText()).getString("content"))
                file.writeText("recovered source")
                scenario.onActivity {
                    assertSame(old, tab.document)
                    assertTrue(tab.isModified)
                    assertTrue(old.canUndo())
                    assertEquals("unsaved base", old.getLine(0))
                    val retry = button(R.id.btnConfirmPrimary)
                    assertEquals("Retry", retry.text.toString())
                    retry.performClick()
                }
                scenario.awaitFileTasks()
                store.awaitIdle()
                scenario.onActivity {
                    assertFalse(old.isValid)
                    assertFalse(tab.isModified)
                    assertEquals("recovered source", tab.document.getLine(0))
                }
                assertNotEquals(payload, JSONObject(meta.readText()).getString("content"))
            }
            store.awaitIdle()
            restored.restoreDrafts(store)
            assertEquals("recovered source", restored.activeTab!!.document.getLine(0))
            assertFalse(restored.activeTab!!.isModified)
        } finally { file.delete() }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun recoveredDraftUsesOriginalVersionAndCancelKeepsRecovery() {
        val file = File.createTempFile("recovered", ".txt", context.cacheDir)
        val uri = Uri.fromFile(file)
        try {
            file.writeText("base")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { it.openUriInTab(uri, true) }
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    tab.document.insert(0, "edit ")
                    store.saveDraft(tab, 0, true)
                }
            }
            store.awaitIdle()
            file.writeText("external change")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    assertNotNull(a.tabManager.activeTab!!.sourceVersion)
                    a.saveActiveTabOrSaveAs()
                }
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    WindowInspector.getGlobalWindowViews().mapNotNull {
                        it.findViewById<View>(R.id.btnConfirmCancel)
                    }.single().performClick()
                    val tab = a.tabManager.activeTab!!
                    assertTrue(tab.isModified)
                    assertEquals("edit base", tab.document.getLine(0))
                    assertTrue(File(dir, "${tab.id}.meta").exists())
                }
                assertEquals("external change", file.readText())
            }
        } finally { file.delete() }
    }

    @Test fun lifecycleFlushesBeforeDebounceAndDoesNotRewriteOnStopOrDestroy() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val tab = activity.tabManager.activeTab!!
            tab.document.insert(0, "pause now")
            activity.editorView.selectionManager.setCursor(5, 9)
            activity.editorView.onTextOrSelectionChanged()
        }
        scenario.moveToState(Lifecycle.State.STARTED)
        store.awaitIdle()
        assertEquals("pause now", payloads().single().readText())
        val manifest = dir.listFiles()!!.single { it.extension == "meta" }
        val paused = manifest.readText()
        assertEquals(5, JSONObject(paused).getInt("cursorOffset"))
        scenario.moveToState(Lifecycle.State.CREATED)
        scenario.close()
        store.awaitIdle()
        assertEquals(paused, manifest.readText())
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun cancelClosePickerKeepsDraftAndDoesNotCloseOnNextSave() {
        val file = File.createTempFile("cancel", ".txt", context.cacheDir)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                var launches = 0
                scenario.onActivity { a ->
                    a.saves.launchPicker = { launches++ }
                    val tab = a.tabManager.activeTab!!
                    tab.document.insert(0, "keep")
                    store.saveDraft(tab, 0, true)
                    a.requestCloseTab(tab)
                }
                store.awaitIdle()
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    WindowInspector.getGlobalWindowViews().mapNotNull {
                        it.findViewById<View>(R.id.btnConfirmPrimary)
                    }.single().performClick()
                    assertEquals(1, launches)
                    a.saves.picked(null)
                    a.saves.picked(Uri.fromFile(file))
                    assertEquals(0, a.fileTasks.pending)
                    assertTrue(tab.isModified)
                    assertTrue(File(dir, "${tab.id}.meta").isFile)
                    assertEquals("keep", tab.document.getLine(0))
                    a.saveActiveTabOrSaveAs()
                    assertEquals(2, launches)
                    a.saves.picked(Uri.fromFile(file))
                }
                scenario.awaitFileTasks()
                assertEquals("keep", file.readText())
                scenario.onActivity { assertEquals(Uri.fromFile(file), it.tabManager.activeTab!!.uri) }
            }
        } finally { file.delete() }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun failedSaveOnCloseRetainsTabAndRecoveryData() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                // A directory cannot be overwritten as a regular file.
                val tab = activity.tabManager.createNewTab("failure.txt", "base", Uri.fromFile(context.cacheDir))
                tab.document.insert(4, " changed")
                store.saveDraft(tab, 1, true)
                activity.requestCloseTab(tab)
            }
            store.awaitIdle()
            scenario.onActivity { activity ->
                val save = WindowInspector.getGlobalWindowViews()
                    .mapNotNull { it.findViewById<View>(R.id.btnConfirmPrimary) }.single()
                assertTrue(save.performClick())
            }
            scenario.awaitFileTasks()
            scenario.onActivity { activity ->
                val tab = activity.tabManager.activeTab!!
                assertEquals("failure.txt", tab.title)
                assertTrue(tab.isModified)
                assertTrue(File(dir, "${tab.id}.meta").exists())
                assertEquals("base changed", tab.document.getLine(0))
            }
        }
    }

    @Test fun fiveTabsWriteOnceAndMetadataChangesReuseContent() {
        val published = AtomicInteger()
        val counting = DraftStore(context) {
            assertNotSame(Looper.getMainLooper(), Looper.myLooper())
            published.incrementAndGet()
        }
        repeat(5) { manager.createNewTab("note$it", "body$it") }
        fun flush() = manager.tabs.forEachIndexed { i, tab ->
            counting.saveDraft(tab, i, tab === manager.activeTab)
        }
        repeat(3) { flush() }
        store.awaitIdle()
        assertEquals(5, published.get())
        val original = payloads()
        assertEquals(5, original.size)
        val active = manager.activeTab!!
        active.scrollX = 14f
        active.cursorOffset = 4
        active.selectionAnchor = 1
        active.editable = false
        active.viewport = xyz.kalalokia.texto.data.ViewportAnchor(0, 2f, 0.25f)
        manager.moveTab(4, 2)
        manager.setPinned(setOf(active.id), true)
        flush()
        store.awaitIdle()
        assertEquals(original, payloads())
        assertEquals(5, restored.restoreDrafts(store))
        assertEquals(manager.tabs.map { it.id }, restored.tabs.map { it.id })
        assertEquals(active.id, restored.activeTab!!.id)
        assertTrue(restored.activeTab!!.pinned)
        assertEquals(14f, restored.activeTab!!.scrollX)
        assertEquals(4, restored.activeTab!!.cursorOffset)
        assertEquals(1, restored.activeTab!!.selectionAnchor)
        assertFalse(restored.activeTab!!.editable)
        assertEquals(active.viewport, restored.activeTab!!.viewport)
        restored.tabs.forEachIndexed { index, tab ->
            store.saveDraft(tab, index, tab === restored.activeTab)
        }
        store.awaitIdle()
        assertEquals(original, payloads())
    }

    @Test fun recoveryPreservesExactTextAndNeverWritesSource() {
        val source = File.createTempFile("source", ".kt", context.cacheDir)
        try {
            source.writeText("untouched")
            val text = "\uFEFFक😀\r\nline\rmixed\n"
            val tab = manager.createNewTab("test.kt", text, Uri.fromFile(source))
            tab.document.setLanguage("kotlin")
            tab.document.setEncoding("Windows-1252")
            tab.document.setLineEnding("CRLF")
            store.saveDraft(tab)
            val locked = manager.createNewTab("locked", "read only", isReadOnly = true)
            store.saveDraft(locked, 1)
            manager.closeAllTabs()
            store.awaitIdle()
            assertEquals(2, restored.restoreDrafts(store))
            val doc = restored.tabs.first().document
            assertEquals(text, doc.getTextSlice(0, doc.getUtf16Length()))
            assertEquals("Windows-1252", doc.getEncoding())
            assertEquals("\r\n", doc.getLineEnding())
            assertEquals("Kotlin / Java", doc.getLanguage())
            assertTrue(doc.isModified())
            assertTrue(restored.tabs.last().document.isReadOnly())
            assertFalse(restored.tabs.last().isModified)
            assertEquals("untouched", source.readText())
        } finally {
            source.delete()
        }
    }

    @Test fun bookmarksRestoreFromMetadataWithoutRepublishingText() {
        val tab = manager.createNewTab("book", "one\r\ntwo\nthree")
        store.saveDraft(tab)
        store.awaitIdle()
        val payload = payloads().single()
        val time = store.recovery(tab.id).time
        tab.document.toggleBookmark(2)
        tab.document.toggleBookmark(0)
        store.saveDraft(tab, active = true)
        store.awaitIdle()
        assertFalse(tab.isModified)
        assertEquals(setOf(payload), payloads())
        assertEquals(time, store.recovery(tab.id).time)
        assertEquals(1, restored.restoreDrafts(store))
        val doc = restored.activeTab!!.document
        assertEquals(listOf(0, 2), doc.bookmarks())
        assertFalse(doc.isModified())
        doc.insert(0, "above\n")
        assertEquals(listOf(1, 3), doc.bookmarks())
        doc.undo()
        assertEquals(listOf(0, 2), doc.bookmarks())
    }

    @Test fun privatePublicationTimeSurvivesMetadataUpdatesAndRestart() {
        val tab = manager.createNewTab("clock", "one")
        store.saveDraft(tab)
        store.awaitIdle()
        val payload = payloads().single()
        val manifest = File(dir, "${tab.id}.meta")
        val first = JSONObject(manifest.readText()).getLong("textPublishedAt")
        tab.cursorOffset = 2
        store.saveDraft(tab, active = true)
        store.awaitIdle()
        assertEquals(first, JSONObject(manifest.readText()).getLong("textPublishedAt"))
        assertEquals(setOf(payload), payloads())
        assertEquals(1, restored.restoreDrafts(store))
        assertEquals(first, store.recovery(tab.id).time)
        val reopened = restored.activeTab!!
        reopened.document.insert(3, " two")
        store.saveDraft(reopened)
        store.awaitIdle()
        assertTrue(store.recovery(tab.id).time!! > first)
        assertEquals("one two", payloads().single().readText())
    }

    @Test fun failedFirstSnapshotStaysUnconfirmedUntilPrivateRetryPublishes() {
        val source = File.createTempFile("draft", ".txt", context.cacheDir)
        try {
            source.writeText("source")
            val tab = manager.createNewTab("draft.txt", "source", Uri.fromFile(source))
            tab.document.insert(0, "unsaved ")
            store.beforePublish = { throw IOException("storage unavailable") }
            repeat(2) { attempt ->
                store.saveDraft(tab, active = true, retry = attempt > 0)
                store.awaitIdle()
                assertNull(store.recovery(tab.id).time)
                assertEquals("storage unavailable", store.recovery(tab.id).failure)
                assertFalse(File(dir, "${tab.id}.meta").exists())
                assertTrue(payloads().isEmpty())
                assertTrue(tab.isModified)
            }
            store.beforePublish = {}
            store.saveDraft(tab, active = true, retry = true)
            store.awaitIdle()
            assertNull(store.recovery(tab.id).failure)
            assertNotNull(store.recovery(tab.id).time)
            assertEquals("unsaved source", payloads().single().readText())
            assertTrue(tab.isModified)
            assertEquals("source", source.readText())
        } finally { source.delete() }
    }

    @Test fun privateRetryPublishesLatestTextWithoutSavingSource() = checkPrivateRetry(false)

    @Test fun visibleRetryCapturesEditsAfterEarlierWriteSucceeds() = checkPrivateRetry(true)

    private fun checkPrivateRetry(finishOlderWrite: Boolean) {
        val source = File.createTempFile("private", ".txt", context.cacheDir)
        try {
            source.writeText("original")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                lateinit var id: String
                scenario.onActivity { a ->
                    val tab = a.tabManager.createNewTab("note", "safe", Uri.fromFile(source))
                    id = tab.id
                    a.retryRecovery(tab)
                }
                store.awaitIdle()
                val time = store.recovery(id).time
                scenario.onActivity { a ->
                    a.draftStore.beforePublish = { throw IOException("ENOSPC") }
                    val tab = a.tabManager.activeTab!!
                    tab.document.insert(4, " edit")
                    a.retryRecovery(tab)
                }
                store.awaitIdle()
                assertEquals(time, store.recovery(id).time)
                assertTrue(File(dir, "$id.failed").exists())
                scenario.onActivity { a ->
                    val panel = a.findViewById<View>(R.id.recoveryFeedback)
                    assertTrue(panel.isShown)
                    assertTrue(panel.findViewById<TextView>(R.id.feedbackText).text.contains("Last snapshot"))
                    assertFalse(panel.findViewById<View>(R.id.feedbackDismiss).isShown)
                    val tab = a.tabManager.activeTab!!
                    a.tabManager.createNewTab()
                    assertFalse(panel.isShown)
                    a.tabManager.selectTab(tab)
                    assertTrue(panel.isShown)
                    // Finish a write of the previous edit while the warning is still
                    // displayed. Its UI notification cannot run until this callback returns.
                    a.draftStore.beforePublish = {}
                    if (finishOlderWrite) a.retryRecovery(tab)
                    tab.document.insert(9, " latest")
                    if (finishOlderWrite) {
                        store.awaitIdle()
                        assertNull(store.recovery(id).failure)
                        assertTrue(panel.isShown)
                    }
                    panel.findViewById<View>(R.id.feedbackRetry).performClick()
                }
                store.awaitIdle()
                scenario.onActivity { a ->
                    assertFalse(a.findViewById<View>(R.id.recoveryFeedback).isShown)
                    assertTrue(a.tabManager.activeTab!!.isModified)
                }
                assertFalse(File(dir, "$id.failed").exists())
                assertEquals("safe edit latest", payloads().single { it.name.startsWith(id) }.readText())
                assertEquals("original", source.readText())
            }
        } finally { source.delete() }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun interruptedUpdateShowsLastGoodDraftAndDetailsOnRestart() {
        val tab = manager.createNewTab("recovered.txt", "safe")
        tab.document.insert(4, " edit")
        store.saveDraft(tab, active = true)
        store.awaitIdle()
        File(dir, "${tab.id}.failed").createNewFile()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val panel = a.findViewById<View>(R.id.saveFeedback)
                val text = panel.findViewById<TextView>(R.id.feedbackText).text
                assertTrue(panel.isShown)
                assertTrue(text.contains("Draft restored · Unsaved"))
                assertTrue(text.contains("recovered.txt · "))
                assertTrue(a.tabManager.activeTab!!.isModified)
                assertTrue(a.findViewById<View>(R.id.recoveryFeedback).isShown)
                panel.findViewById<View>(R.id.feedbackDetails).performClick()
                val message = WindowInspector.getGlobalWindowViews().mapNotNull {
                    it.findViewById<TextView>(android.R.id.message)
                }.single().text
                assertTrue(message.contains("Later edits may be missing"))
                assertTrue(message.contains("original file unchanged"))
                panel.findViewById<View>(R.id.feedbackDismiss).performClick()
                assertTrue(a.findViewById<View>(R.id.recoveryFeedback).isShown)
            }
        }
    }

    @Test fun failedPublicationKeepsPreviousPairAndRetryWorks() {
        val tab = manager.createNewTab("note", "safe")
        store.saveDraft(tab)
        store.awaitIdle()
        val previous = payloads().single()
        val meta = File(dir, "${tab.id}.meta")
        val original = meta.readText()
        tab.document.insert(4, " newer")
        DraftStore(context) {
            check(File(dir, "${tab.id}.failed").exists())
            throw IOException("simulated full disk")
        }.saveDraft(tab)
        store.awaitIdle()
        assertEquals(original, meta.readText())
        assertEquals(setOf(previous), payloads())
        assertEquals("safe", previous.readText())
        assertEquals(1, restored.restoreDrafts(store))
        assertEquals("safe newer", restored.activeTab!!.document.getLine(0))
        assertEquals("simulated full disk", store.recovery(tab.id).failure)
        store.saveDraft(tab)
        store.awaitIdle()
        assertEquals("safe newer", payloads().single().readText())
        assertFalse(previous.exists())
    }

    @Test fun inFlightWritesCannotResurrectSavedOrDiscardedTabs() {
        val entered = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val slow = DraftStore(context) {
            entered.countDown()
            check(resume.await(10, TimeUnit.SECONDS))
        }
        val saved = manager.createNewTab("saving", "original")
        val discarded = manager.createNewTab("discarding", "gone")
        val target = File.createTempFile("saved", ".txt", context.cacheDir)
        try {
            slow.saveDraft(saved)
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            slow.saveDraft(discarded)
            saved.document.insert(8, " edited")
            slow.saveDraft(saved)
            manager.forceCloseTab(discarded)
            assertTrue(saved.document.save(target.absolutePath))
            store.deleteDraft(saved.id)
            resume.countDown()
            store.awaitIdle()
            assertEquals("original edited", target.readText())
            assertEquals(0, restored.restoreDrafts(store))
            assertTrue(dir.listFiles()!!.isEmpty())
        } finally {
            resume.countDown()
            target.delete()
        }
    }

    @Test fun recreationSeesLatestEditWhileOlderExportIsBlocked() {
        val entered = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val writes = AtomicInteger()
        val slow = DraftStore(context) {
            writes.incrementAndGet()
            entered.countDown()
            check(resume.await(10, TimeUnit.SECONDS))
        }
        val tab = manager.createNewTab("editing", "base")
        try {
            slow.saveDraft(tab)
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            repeat(20) {
                tab.document.insert(0, "x")
                slow.saveDraft(tab)
            }
            manager.closeAllTabs()
            assertEquals(1, restored.restoreDrafts(store))
            assertEquals("x".repeat(20) + "base", restored.activeTab!!.document.getLine(0))
        } finally {
            resume.countDown()
        }
        store.awaitIdle()
        assertEquals(2, writes.get())
        assertEquals("x".repeat(20) + "base", payloads().single().readText())
    }

    @Test fun legacyRecoveryAndInterruptedPublication() {
        File(dir, "legacy.txt").writeText("old text")
        File(dir, "legacy.meta").writeText(JSONObject().put("id", "legacy")
            .put("title", "old.txt").put("cursorOffset", 3).put("isModified", true).toString())
        File(dir, "legacy.interrupted.part").writeText("{")
        File(dir, "legacy.interrupted.draft").writeText("partial")
        assertEquals(1, restored.restoreDrafts(store))
        val tab = restored.activeTab!!
        assertTrue(tab.isModified)
        assertTrue(tab.editable)
        assertEquals(3, tab.selectionAnchor)
        assertNull(tab.viewport)
        assertNull(store.recovery(tab.id).time)
        assertEquals("old text", tab.document.getLine(0))
        store.saveDraft(tab)
        store.awaitIdle()
        assertFalse(File(dir, "legacy.txt").exists())
        assertEquals(1, manager.restoreDrafts(store))
        assertEquals("old text", manager.activeTab!!.document.getLine(0))
    }
}
