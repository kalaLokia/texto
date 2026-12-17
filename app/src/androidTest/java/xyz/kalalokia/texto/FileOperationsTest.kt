package xyz.kalalokia.texto

import android.net.Uri
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import xyz.kalalokia.texto.core.DocumentFiles
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.data.TabManager
import xyz.kalalokia.texto.ui.MainActivity
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal fun ActivityScenario<MainActivity>.awaitFileTasks() {
    val deadline = SystemClock.elapsedRealtime() + 15000
    var idle = false
    while (SystemClock.elapsedRealtime() < deadline) {
        onActivity { idle = it.fileTasks.pending == 0 }
        if (idle) return
        SystemClock.sleep(10)
    }
    fail("File tasks did not complete")
}

class FileOperationsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = DraftStore(context)

    @Before fun reset() = store.clearAllDrafts()

    @Test fun saveAsDoesNotCloseOrClearNewEditsEvenAfterTabSwitch() {
        val file = File.createTempFile("save-as", ".txt", context.cacheDir)
        val release = CountDownLatch(1)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                var closed = false
                scenario.onActivity { activity ->
                    val tab = activity.tabManager.activeTab!!
                    tab.document.insert(0, "snapshot")
                    activity.fileTasks.submit(work = { release.await(10, TimeUnit.SECONDS) }) {}
                    activity.saveTabToUri(tab, Uri.fromFile(file)) { closed = true }
                    tab.document.insert(8, " newer")
                    activity.tabManager.createNewTab("other")
                }
                release.countDown()
                scenario.awaitFileTasks()
                assertEquals("snapshot", file.readText())
                scenario.onActivity { a ->
                    assertFalse(closed)
                    assertEquals("other", a.tabManager.activeTab!!.title)
                    val tab = a.tabManager.tabs.first()
                    assertEquals(Uri.fromFile(file), tab.uri)
                    assertEquals("snapshot newer", tab.document.getLine(0))
                    assertTrue(tab.isModified)
                    a.saveTabToUri(tab, Uri.fromFile(file))
                    tab.document.insert(0, "last ")
                    a.saveTabToUri(tab, Uri.fromFile(file))
                }
                scenario.awaitFileTasks()
                assertEquals("last snapshot newer", file.readText())
                scenario.onActivity { assertFalse(it.tabManager.tabs.first().isModified) }
            }
        } finally { release.countDown(); file.delete() }
    }

    @Test fun queuedSaveOwnsItsSnapshotAfterTabCloses() {
        val file = File.createTempFile("close", ".txt", context.cacheDir)
        val release = CountDownLatch(1)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    tab.document.insert(0, "owned snapshot")
                    a.fileTasks.submit(work = { release.await(10, TimeUnit.SECONDS) }) {}
                    a.saveTabToUri(tab, Uri.fromFile(file)) { fail("closed tab received callback") }
                    a.tabManager.forceCloseTab(tab)
                    a.tabManager.createNewTab("replacement", "untouched")
                }
                release.countDown()
                scenario.awaitFileTasks()
                assertEquals("owned snapshot", file.readText())
                scenario.onActivity { a ->
                    assertEquals("untouched", a.tabManager.activeTab!!.document.getLine(0))
                    assertNull(a.tabManager.activeTab!!.uri)
                }
            }
        } finally { release.countDown(); file.delete() }
    }

    @Test fun failedEncodingLeavesDestinationAndDraftIntact() {
        val file = File.createTempFile("existing", ".txt", context.cacheDir)
        try {
            file.writeText("safe")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    tab.document.setEncoding("Windows-1252")
                    tab.document.insert(0, "😀")
                    a.saveTabToUri(tab, Uri.fromFile(file))
                }
                scenario.awaitFileTasks()
                store.awaitIdle()
                assertEquals("safe", file.readText())
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    assertTrue(tab.isModified)
                    assertNull(tab.uri)
                    assertTrue(File(store.draftsDir, "${tab.id}.meta").isFile)
                }
            }
        } finally { file.delete() }
    }

    @Test fun duplicateOpenAndFailureRespectCurrentTab() {
        val file = File.createTempFile("duplicate", ".txt", context.cacheDir)
        try {
            file.writeText("test")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    repeat(3) { a.openUriInTab(Uri.fromFile(file), true) }
                    a.tabManager.createNewTab("keep", "my work")
                }
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    assertEquals(1, a.tabManager.tabs.count { it.uri == Uri.fromFile(file) })
                    assertEquals("keep", a.tabManager.activeTab!!.title)
                    a.openUriInTab(Uri.fromFile(context.cacheDir))
                }
                scenario.awaitFileTasks()
                scenario.onActivity { a -> assertEquals("my work", a.tabManager.activeTab!!.document.getLine(0)) }
            }
        } finally { file.delete() }
    }

    @Test fun startupRestoresActiveTabOrderAndBom() {
        val file = File.createTempFile("bom", ".txt", context.cacheDir)
        try {
            file.writeText("\uFEFForiginal")
            val tabs = TabManager(store)
            val old = tabs.createNewTab("one", "first")
            val active = tabs.createNewTab("two")
            active.document.close()
            active.document = DocumentWrapper.openFile(file.path)
            active.document.insert(0, "new ")
            active.cursorOffset = 4
            store.saveDraft(old, 0)
            store.saveDraft(active, 1, true)
            store.awaitIdle()
            tabs.closeAllTabs()
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    assertEquals(listOf("one", "two"), a.tabManager.tabs.map { it.title })
                    val tab = a.tabManager.activeTab!!
                    assertEquals("two", tab.title)
                    assertEquals(4, a.editorView.selectionManager.cursorOffset)
                    assertTrue(tab.isModified)
                    a.saveTabToUri(tab, Uri.fromFile(file))
                }
                scenario.awaitFileTasks()
                assertEquals("\uFEFFnew original", file.readText())
            }
        } finally { file.delete() }
    }

    @Test fun byteExactRoundTrips() {
        val file = File.createTempFile("format", ".txt", context.cacheDir)
        try {
            val samples = listOf(
                byteArrayOf(), "mixed\r\nline\nend\r".toByteArray(), "abc\nxyz".toByteArray(), "a\rb\r".toByteArray(),
                "\uFEFF😀\r\nend".toByteArray(), "\uFEFFनमस्ते\n".toByteArray(Charsets.UTF_16LE),
                "\uFEFF😀\r\n".toByteArray(Charsets.UTF_16BE),
                "€ café".toByteArray(charset("windows-1252")),
                ("x".repeat(65535) + "😀").toByteArray()
            )
            for (bytes in samples) {
                file.writeBytes(bytes)
                DocumentWrapper.openFile(file.path).use { doc ->
                    DocumentFiles.save(context, Uri.fromFile(file), doc)
                }
                assertArrayEquals(bytes, file.readBytes())
            }
        } finally { file.delete() }
    }
}
