package xyz.kalalokia.texto

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import android.view.View
import android.view.inspector.WindowInspector
import android.widget.TextView
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.test.filters.SdkSuppress
import xyz.kalalokia.texto.core.inspectSource
import xyz.kalalokia.texto.ui.SaveCoordinator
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

    private fun withOpenFile(test: (ActivityScenario<MainActivity>, File) -> Unit) {
        val file = File.createTempFile("reload", ".txt", context.cacheDir)
        try {
            file.writeText("base")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { it.openUriInTab(Uri.fromFile(file), true) }
                scenario.awaitFileTasks()
                test(scenario, file)
            }
        } finally { file.delete() }
    }

    private fun ActivityScenario<MainActivity>.awaitEditor(condition: (MainActivity) -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 5000
        while (SystemClock.elapsedRealtime() < deadline) {
            var ready = false
            onActivity { ready = condition(it) }
            if (ready) return
            SystemClock.sleep(20)
        }
        fail("Editor did not reconnect")
    }

    @Test fun successfulAccessCheckReconnectsFocusedKeyboard() = withOpenFile { scenario, file ->
        val release = CountDownLatch(1)
        var session = 0L
        try {
            scenario.onActivity { it.switchToEditMode() }
            scenario.awaitEditor { it.editorView.currentInputConnection != null }
            scenario.onActivity { a ->
                a.fileTasks.submit(work = { release.await(10, TimeUnit.SECONDS) }) {}
                a.openUriInTab(Uri.fromFile(file))
                assertNull(a.editorView.onCreateInputConnection(android.view.inputmethod.EditorInfo()))
                session = a.editorView.inputSession
            }
        } finally { release.countDown() }
        scenario.awaitFileTasks()
        scenario.awaitEditor { it.editorView.inputSession > session }
        scenario.onActivity { a ->
            assertTrue(a.editorView.currentInputConnection!!.commitText("typed", 1))
            assertEquals("typedbase", a.tabManager.activeTab!!.document.getLine(0))
        }
    }

    @Test fun rejectedAccessCheckRetriesWithoutPersistingReadOnly() = withOpenFile { scenario, file ->
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            scenario.onActivity { a ->
                a.switchToEditMode()
                a.fileTasks.submit(work = {
                    started.countDown()
                    release.await(10, TimeUnit.SECONDS)
                }) {}
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            scenario.onActivity { a ->
                repeat(32) { assertTrue(a.fileTasks.submit(work = {}) {}) }
                a.openUriInTab(Uri.fromFile(file))
                val tab = a.tabManager.activeTab!!
                assertFalse(tab.isReadOnly)
                assertFalse(tab.document.isReadOnly())
                assertFalse(a.editorView.canEdit)
                assertFalse(a.findViewById<View>(R.id.saveFeedback).isShown)
            }
        } finally { release.countDown() }
        scenario.awaitEditor { it.editorView.canEdit }
        scenario.onActivity { a ->
            assertTrue(a.tabManager.activeTab!!.editable)
            assertFalse(a.tabManager.activeTab!!.isReadOnly)
        }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun retryAfterSuccessfulSaveOnlyRepeatsTheRead() = withOpenFile { scenario, file ->
        fun primary() = WindowInspector.getGlobalWindowViews().mapNotNull {
            it.findViewById<TextView>(R.id.btnConfirmPrimary)
        }.single()
        lateinit var old: DocumentWrapper
        var savedBytes: ByteArray? = null
        scenario.onActivity { a ->
            val tab = a.tabManager.activeTab!!
            old = tab.document
            old.insert(0, "saved ")
            a.requestReload(tab)
        }
        scenario.onActivity { a ->
            primary().performClick()
            // The FIFO worker sees this after the save and before its UI callback can queue reload.
            a.fileTasks.submit(work = {
                val bytes = file.readBytes()
                check(file.delete())
                bytes
            }) { savedBytes = it.getOrThrow() }
        }
        scenario.awaitFileTasks()
        assertArrayEquals("saved base".toByteArray(), savedBytes)
        file.writeText("different")
        scenario.onActivity { a ->
            val tab = a.tabManager.activeTab!!
            assertSame(old, tab.document)
            assertFalse(tab.isModified)
            assertEquals("Retry", primary().text.toString())
            primary().performClick()
        }
        scenario.awaitFileTasks()
        assertEquals("different", file.readText())
        scenario.onActivity { a ->
            assertEquals("different", a.tabManager.activeTab!!.document.getLine(0))
            assertFalse(a.tabManager.activeTab!!.isModified)
        }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun bookmarksOnlyTransferToIdenticalReloads() = withOpenFile { scenario, file ->
        scenario.onActivity { a ->
            val tab = a.tabManager.activeTab!!
            a.editorView.toggleBookmark(0)
            a.requestReload(tab)
        }
        scenario.awaitFileTasks()
        file.writeText("else")
        scenario.onActivity { a ->
            val tab = a.tabManager.activeTab!!
            assertEquals(listOf(0), tab.document.bookmarks())
            a.requestReload(tab)
        }
        scenario.awaitFileTasks()
        scenario.onActivity { a ->
            val doc = a.tabManager.activeTab!!.document
            assertEquals("else", doc.getLine(0))
            assertTrue(doc.bookmarks().isEmpty())
        }
    }

    @Test fun overflowReloadUsesExternalBytesAndKeepsTheTabAndViewMode() = withOpenFile { scenario, file ->
        lateinit var old: DocumentWrapper
        lateinit var id: String
        file.writeText("external 😀")
        scenario.onActivity { a ->
            val tab = a.tabManager.activeTab!!
            id = tab.id
            old = tab.document
            a.findViewById<View>(R.id.btnMore).performClick()
            val reload = a.lastOverflowPopupView!!.findViewById<View>(R.id.menuReload)
            assertEquals(View.VISIBLE, reload.visibility)
            reload.performClick()
        }
        scenario.awaitFileTasks()
        val version = inspectSource(context, Uri.fromFile(file)).version
        scenario.onActivity { a ->
            val tab = a.tabManager.activeTab!!
            assertEquals(id, tab.id)
            assertFalse(old.isValid)
            assertSame(tab.document, a.editorView.document)
            assertFalse(a.editorView.isEditable)
            assertEquals(version, tab.sourceVersion)
            assertEquals("external 😀", tab.document.getLine(0))
            assertFalse(tab.isModified)
        }
    }

    @Test fun editOrFormatChangeWhileReloadIsQueuedPreventsSwap() = withOpenFile { scenario, file ->
        file.writeText("external")
        for (edit in listOf(false, true)) {
            lateinit var old: DocumentWrapper
            scenario.onActivity { a ->
                val tab = a.tabManager.createNewTab("test", "original", Uri.fromFile(file))
                old = tab.document
                a.requestReload(tab)
                if (edit) old.insert(0, "new ") else old.setLineEnding("CRLF")
                a.tabManager.createNewTab("other")
            }
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                assertTrue(old.isValid)
                assertEquals("other", a.tabManager.activeTab!!.title)
                if (edit) assertEquals("new original", old.getLine(0)) else assertEquals("\r\n", old.getLineEnding())
            }
        }
        assertEquals("external", file.readText())
    }

    @Test fun closingDuringReloadCannotReplaceReopenedUri() = withOpenFile { scenario, file ->
        scenario.onActivity { a ->
            val tab = a.tabManager.activeTab!!
            a.requestReload(tab)
            a.tabManager.forceCloseTab(tab)
            a.tabManager.createNewTab("replacement", "keep", Uri.fromFile(file)).document.insert(4, " edits")
        }
        scenario.awaitFileTasks()
        scenario.onActivity { a ->
            assertEquals("keep edits", a.tabManager.activeTab!!.document.getLine(0))
            assertTrue(a.tabManager.activeTab!!.isModified)
        }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun encodingSheetSaveAndReopenWritesOnceThenUsesExplicitDecoder() = withOpenFile { scenario, file ->
        lateinit var old: DocumentWrapper
        scenario.onActivity { a ->
            old = a.tabManager.activeTab!!.document
            old.insert(0, "é")
            a.showEncodingSheet()
            a.currentBottomSheet!!.findViewById<View>(R.id.rowEncLatin1)!!.performClick()
            assertSame(old, a.tabManager.activeTab!!.document)
            a.currentBottomSheet!!.findViewById<View>(R.id.btnApplyEncoding)!!.performClick()
        }
        scenario.onActivity {
            val primary = WindowInspector.getGlobalWindowViews().mapNotNull {
                it.findViewById<TextView>(R.id.btnConfirmPrimary)
            }.single()
            assertEquals("Save and reopen", primary.text.toString())
            primary.performClick()
        }
        scenario.awaitFileTasks()
        assertArrayEquals("ébase".toByteArray(), file.readBytes())
        scenario.onActivity { a ->
            val tab = a.tabManager.activeTab!!
            assertFalse(old.isValid)
            assertFalse(tab.isModified)
            assertEquals("Windows-1252", tab.document.getEncoding())
            assertEquals("Ã©base", tab.document.getLine(0))
        }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun protectedReloadCopyStopsBeforeReopeningOriginal() = withOpenFile { scenario, file ->
        val copy = File.createTempFile("saved-copy", ".txt", context.cacheDir)
        try {
            lateinit var old: DocumentWrapper
            scenario.onActivity { a ->
                val tab = a.tabManager.activeTab!!
                old = tab.document
                old.insert(0, "edit ")
                old.setReadOnly(true)
                tab.isReadOnly = true
                a.saves.launchPicker = {}
                a.requestReload(tab, "Windows-1252")
            }
            scenario.onActivity { a ->
                val primary = WindowInspector.getGlobalWindowViews().mapNotNull {
                    it.findViewById<TextView>(R.id.btnConfirmPrimary)
                }.single()
                assertEquals("Save a copy", primary.text.toString())
                primary.performClick()
                a.saves.picked(Uri.fromFile(copy))
            }
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                val tab = a.tabManager.activeTab!!
                assertSame(old, tab.document)
                assertEquals(Uri.fromFile(copy), tab.uri)
                assertTrue(tab.document.canUndo())
                assertTrue(a.editorView.isEditable)
            }
            assertEquals("edit base", copy.readText())
            assertEquals("base", file.readText())
        } finally { copy.delete() }
    }

    @Test fun copyCannotOverwriteAnAliasOfTheExternallyReplacedSource() {
        val file = File.createTempFile("alias-source", ".txt", context.cacheDir)
        val alias = File(context.cacheDir, file.name + ".link")
        val replacement = File.createTempFile("replacement", ".txt", context.cacheDir)
        try {
            file.writeText("base")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { it.openUriInTab(Uri.fromFile(file), true) }
                scenario.awaitFileTasks()
                replacement.writeText("external")
                assertTrue(replacement.renameTo(file))
                android.system.Os.symlink(file.path, alias.path)
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    tab.document.insert(0, "edited ")
                    a.saves.launchPicker = {}
                    a.saves.request(tab, saveAs = true, requireCopy = true)
                    a.saves.picked(Uri.fromFile(alias))
                }
                scenario.awaitFileTasks()
                assertEquals("external", file.readText())
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    assertTrue(tab.isModified)
                    assertEquals(Uri.fromFile(file), tab.uri)
                    assertEquals("edited base", tab.document.getLine(0))
                }
            }
        } finally { alias.delete(); file.delete(); replacement.delete() }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun conflictCopyRejectsOriginalAndOnlyClosesAfterSuccessfulCopy() {
        val file = File.createTempFile("conflict-copy", ".txt", context.cacheDir)
        val copy = File.createTempFile("separate", ".txt", context.cacheDir)
        val uri = Uri.fromFile(file)
        fun primary() = WindowInspector.getGlobalWindowViews()
            .mapNotNull { it.findViewById<TextView>(R.id.btnConfirmPrimary) }.single()
        try {
            file.writeText("initial")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { it.openUriInTab(uri, true) }
                scenario.awaitFileTasks()
                file.writeText("external")
                scenario.onActivity { a ->
                    a.saves.launchPicker = {}
                    a.tabManager.activeTab!!.document.insert(0, "edited ")
                    a.saveActiveTabOrSaveAs()
                }
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    assertEquals("Save a copy", primary().text.toString())
                    primary().performClick()
                    a.saves.picked(uri)
                    assertEquals(0, a.fileTasks.pending)
                    val tab = a.tabManager.activeTab!!
                    assertTrue(tab.isModified)
                    a.requestCloseTab(tab)
                }
                scenario.onActivity { primary().performClick() }
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    assertEquals("Save a copy", primary().text.toString())
                    primary().performClick()
                    a.saves.picked(Uri.fromFile(copy))
                    assertEquals(uri, a.tabManager.activeTab!!.uri)
                }
                scenario.awaitFileTasks()
                assertEquals("external", file.readText())
                assertEquals("edited initial", copy.readText())
                scenario.onActivity { a ->
                    assertNull(a.tabManager.activeTab!!.uri)
                    assertEquals(0, a.tabManager.activeTab!!.document.getUtf16Length())
                }
            }
        } finally { file.delete(); copy.delete() }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun repeatedConflictAfterRotationRequiresFreshConfirmationAndRefreshesVersion() {
        val file = File.createTempFile("conflict", ".txt", context.cacheDir)
        val uri = Uri.fromFile(file)
        fun button(id: Int) = WindowInspector.getGlobalWindowViews()
            .mapNotNull { it.findViewById<TextView>(id) }.single()
        try {
            file.writeText("base")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { it.openUriInTab(uri, true) }
                scenario.awaitFileTasks()
                val originalTime = file.lastModified()
                val replacement = File.createTempFile("replacement", ".txt", context.cacheDir)
                replacement.writeText("swap")
                replacement.setLastModified(originalTime)
                assertTrue(replacement.renameTo(file))
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    assertNotNull(tab.sourceVersion)
                    tab.document.insert(0, "😀")
                    a.saveActiveTabOrSaveAs()
                }
                scenario.awaitFileTasks()
                var orientation = 0
                scenario.onActivity { a ->
                    assertEquals("File changed elsewhere", button(R.id.tvConfirmTitle).text.toString())
                    orientation = a.resources.configuration.orientation
                    a.requestedOrientation = if (orientation == Configuration.ORIENTATION_PORTRAIT)
                        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
                val deadline = SystemClock.elapsedRealtime() + 5000
                while (context.resources.configuration.orientation == orientation &&
                    SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(25)
                assertNotEquals(orientation, context.resources.configuration.orientation)
                assertEquals("swap", file.readText())
                file.writeText("changed again")
                scenario.onActivity { a ->
                    assertTrue(a.tabManager.activeTab!!.isModified)
                    assertEquals("Overwrite", button(R.id.btnConfirmDiscard).text.toString())
                    button(R.id.btnConfirmDiscard).performClick()
                }
                scenario.awaitFileTasks()
                assertEquals("changed again", file.readText())
                scenario.onActivity {
                    assertEquals("File changed elsewhere", button(R.id.tvConfirmTitle).text.toString())
                    button(R.id.btnConfirmDiscard).performClick()
                }
                scenario.awaitFileTasks()
                assertArrayEquals("😀base".toByteArray(), file.readBytes())
                val saved = inspectSource(context, uri).version
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    assertEquals(saved, tab.sourceVersion)
                    assertFalse(tab.isModified)
                    tab.document.insert(0, "next ")
                    a.saveActiveTabOrSaveAs()
                }
                scenario.awaitFileTasks()
                assertEquals("next 😀base", file.readText())
            }
        } finally { file.delete() }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun missingFileCannotBeRecreatedByOverwriteAndCopyRetainsUndo() {
        val file = File.createTempFile("missing", ".txt", context.cacheDir)
        val copy = File.createTempFile("copy", ".txt", context.cacheDir)
        try {
            file.writeText("base")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { it.openUriInTab(Uri.fromFile(file), true) }
                scenario.awaitFileTasks()
                assertTrue(file.delete())
                scenario.onActivity { a ->
                    a.tabManager.activeTab!!.document.insert(0, "edit ")
                    a.saveActiveTabOrSaveAs()
                }
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    val root = WindowInspector.getGlobalWindowViews().single {
                        it.findViewById<View>(R.id.btnConfirmPrimary) != null
                    }
                    assertEquals(View.GONE, root.findViewById<View>(R.id.btnConfirmDiscard).visibility)
                    assertTrue(a.tabManager.activeTab!!.isModified)
                    a.saves.launchPicker = { }
                    root.findViewById<View>(R.id.btnConfirmPrimary).performClick()
                    a.saves.picked(Uri.fromFile(copy))
                }
                scenario.awaitFileTasks()
                assertFalse(file.exists())
                assertEquals("edit base", copy.readText())
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    assertEquals(Uri.fromFile(copy), tab.uri)
                    tab.document.undo()
                    assertEquals("base", tab.document.getLine(0))
                }
            }
        } finally { file.delete(); copy.delete() }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun staleOverwriteCannotWriteAfterSameUriReopened() {
        val file = File.createTempFile("stale", ".txt", context.cacheDir)
        val uri = Uri.fromFile(file)
        try {
            file.writeText("old")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { it.openUriInTab(uri, true) }
                scenario.awaitFileTasks()
                file.writeText("external")
                scenario.onActivity { a ->
                    a.tabManager.activeTab!!.document.insert(0, "edit")
                    a.saveActiveTabOrSaveAs()
                }
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    a.tabManager.forceCloseTab(a.tabManager.activeTab!!)
                    a.openUriInTab(uri, true)
                }
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    WindowInspector.getGlobalWindowViews().mapNotNull {
                        it.findViewById<View>(R.id.btnConfirmDiscard)
                    }.single().performClick()
                    assertEquals(0, a.fileTasks.pending)
                    assertEquals("external", a.tabManager.activeTab!!.document.getLine(0))
                }
                assertEquals("external", file.readText())
            }
        } finally { file.delete() }
    }

    @Test fun editableSaveNamesUseGenericMimeAndCancellationKeepsDraft() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val launches = mutableListOf<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_CREATE_DOCUMENT) return null
                launches.add(intent)
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            instrumentation.addMonitor(monitor)
            try {
                for (title in listOf("Orchid", "Orchid.md", "Plain.txt")) {
                    scenario.onActivity { a ->
                        val tab = a.tabManager.createNewTab(title)
                        tab.document.insert(0, "# Orchid 🌸\n")
                        a.saveActiveTabOrSaveAs(saveAs = true)
                        val intent = launches.single()
                        assertEquals("application/octet-stream", intent.type)
                        assertEquals(if (title == "Orchid") "Orchid.txt" else title,
                            intent.getStringExtra(Intent.EXTRA_TITLE))
                        launches.clear()
                    }
                    instrumentation.waitForIdleSync()
                    scenario.onActivity { a ->
                        val tab = a.tabManager.activeTab!!
                        assertFalse(a.saves.pendingFor(tab))
                        assertEquals(title, tab.title)
                        assertNull(tab.uri)
                        assertTrue(tab.isModified)
                        assertEquals("# Orchid 🌸\n", tab.document.getLine(0))
                        tab.document.undo()
                        assertEquals(0, tab.document.getUtf16Length())
                    }
                }
            } finally {
                instrumentation.removeMonitor(monitor)
            }
        }
    }

    @Test fun protectedSourceRequiresDifferentDestinationAndKeepsUndo() {
        val source = File.createTempFile("protected", ".md", context.cacheDir)
        val copy = File.createTempFile("copy", ".md", context.cacheDir)
        try {
            source.writeText("original")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    val tab = a.tabManager.createNewTab("source.md", "original", Uri.fromFile(source))
                    tab.document.insert(0, "edit ")
                    tab.document.setReadOnly(true)
                    tab.isReadOnly = true
                    tab.editable = false
                    a.editorView.isEditable = false
                    a.saves.launchPicker = { assertEquals("source.md", it) }
                    a.saveActiveTabOrSaveAs()
                    val panel = a.findViewById<View>(R.id.saveFeedback)
                    assertTrue(panel.findViewById<TextView>(R.id.feedbackText).text.contains("Save a copy"))
                    assertFalse(panel.findViewById<View>(R.id.feedbackRetry).isShown)
                    a.saveActiveTabOrSaveAs(saveAs = true)
                    a.saves.picked(Uri.fromFile(source))
                    assertEquals(0, a.fileTasks.pending)
                    assertTrue(tab.isModified)
                    a.saveActiveTabOrSaveAs(saveAs = true)
                    a.saves.picked(Uri.fromFile(copy))
                }
                scenario.awaitFileTasks()
                assertEquals("original", source.readText())
                assertEquals("edit original", copy.readText())
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    assertEquals(Uri.fromFile(copy), tab.uri)
                    assertTrue(a.editorView.isEditable)
                    assertFalse(tab.isReadOnly)
                    assertFalse(tab.isModified)
                    tab.document.undo()
                    assertEquals("original", tab.document.getLine(0))
                }
            }
        } finally { source.delete(); copy.delete() }
    }

    @Test fun formatChangeDuringSavePreventsCloseEvenWithoutTyping() {
        val file = File.createTempFile("format", ".txt", context.cacheDir)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    tab.document.insert(0, "one\ntwo")
                    a.saves.write(tab, Uri.fromFile(file)) { fail("closed with a newer format") }
                    tab.document.setLineEnding("CRLF")
                }
                scenario.awaitFileTasks()
                assertArrayEquals("one\ntwo".toByteArray(), file.readBytes())
                scenario.onActivity { a ->
                    assertTrue(a.tabManager.activeTab!!.isModified)
                    assertEquals("\r\n", a.tabManager.activeTab!!.document.getLineEnding())
                }
            }
        } finally { file.delete() }
    }

    @Test fun shortcutsShareOnePickerAndOnlyReportCompletedWrites() {
        val source = File.createTempFile("original", ".md", context.cacheDir)
        val copy = File.createTempFile("copy", ".md", context.cacheDir)
        try {
            source.writeText("original")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                val names = mutableListOf<String>()
                scenario.onActivity { a ->
                    a.saves.launchPicker = { names.add(it) }
                    val tab = a.tabManager.createNewTab("draft.md", "original", Uri.fromFile(source))
                    tab.document.insert(0, "😀")
                    val saveAs = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_S, 0,
                        KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)
                    repeat(2) { assertTrue(a.dispatchKeyEvent(saveAs)) }
                    assertEquals(listOf("draft.md"), names)
                    a.tabManager.createNewTab("other")
                    a.saves.picked(Uri.fromFile(copy))
                    a.saves.picked(Uri.fromFile(source))
                    assertEquals(Uri.fromFile(source), tab.uri)
                    assertTrue(tab.isModified)
                }
                scenario.awaitFileTasks()
                assertEquals("original", source.readText())
                assertArrayEquals("😀original".toByteArray(), copy.readBytes())
                scenario.onActivity { a ->
                    assertFalse(a.tabManager.tabs.first { it.uri == Uri.fromFile(copy) }.isModified)
                    assertEquals("other", a.tabManager.activeTab!!.title)
                    a.tabManager.selectTab(a.tabManager.tabs.indexOfFirst { it.uri == Uri.fromFile(copy) })
                    a.tabManager.activeTab!!.document.insert(0, "next")
                    assertTrue(a.editorView.handleShortcutChar('s', true, false))
                    assertTrue(a.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN,
                        KeyEvent.KEYCODE_S, 0, KeyEvent.META_CTRL_ON)))
                    assertEquals(1, a.fileTasks.pending)
                    assertTrue(a.tabManager.activeTab!!.isModified)
                }
                scenario.awaitFileTasks()
                scenario.onActivity { assertFalse(it.tabManager.activeTab!!.isModified) }
                assertEquals("next😀original", copy.readText())
            }
        } finally { source.delete(); copy.delete() }
    }

    @Test fun stalePickerCannotWriteToReopenedSourceOrAnotherOpenTab() {
        val file = File.createTempFile("occupied", ".txt", context.cacheDir)
        try {
            file.writeText("safe")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    val uri = Uri.fromFile(file)
                    val original = a.tabManager.createNewTab("original", "old", uri)
                    var failures = 0
                    val saves = SaveCoordinator(context, a.tabManager, a.fileTasks, { false }, {}) {
                        _, result, _ -> assertTrue(result.isFailure); failures++
                    }
                    saves.request(original, saveAs = true)
                    a.tabManager.forceCloseTab(original)
                    val reopened = a.tabManager.createNewTab("reopened", "new", uri)
                    reopened.document.insert(0, "dirty ")
                    saves.picked(uri)
                    val other = a.tabManager.createNewTab("other", "unrelated")
                    saves.request(other)
                    saves.picked(uri)
                    assertEquals(1, failures)
                    assertEquals(0, a.fileTasks.pending)
                    assertTrue(reopened.isModified)
                    assertNull(other.uri)
                }
                assertEquals("safe", file.readText())
            }
        } finally { file.delete() }
    }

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
                    activity.saves.write(tab, Uri.fromFile(file)) { closed = true }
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
                    a.tabManager.selectTab(tab)
                    val panel = a.findViewById<View>(R.id.saveFeedback)
                    assertTrue(panel.findViewById<TextView>(R.id.feedbackText).text.contains("Newer edits remain unsaved"))
                    assertEquals("●", a.dotModified.text)
                    a.saves.write(tab, Uri.fromFile(file))
                    tab.document.insert(0, "last ")
                    a.saves.write(tab, Uri.fromFile(file))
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
                    a.saves.write(tab, Uri.fromFile(file)) { fail("closed tab received callback") }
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

    @Test fun failedSaveRetryUsesCurrentEditsAndOnlyShowsCheckAfterCompletion() = withOpenFile { scenario, file ->
        scenario.onActivity { a ->
            val tab = a.tabManager.activeTab!!
            tab.document.setEncoding("Windows-1252")
            tab.document.insert(0, "😀")
            a.saves.request(tab) { fail("Retry must not replay a stale close") }
        }
        scenario.awaitFileTasks()
        assertEquals("base", file.readText())
        scenario.onActivity { a ->
            val panel = a.findViewById<View>(R.id.saveFeedback)
            assertTrue(panel.isShown)
            assertTrue(panel.findViewById<TextView>(R.id.feedbackText).text.contains(file.name))
            assertTrue(panel.findViewById<View>(R.id.feedbackDetails).isShown)
            val tab = a.tabManager.activeTab!!
            assertTrue(tab.isModified)
            tab.document.setEncoding("UTF-8")
            tab.document.insert(0, "latest ")
            panel.findViewById<View>(R.id.feedbackRetry).performClick()
            assertNotEquals("✓", a.dotModified.text)
        }
        scenario.awaitFileTasks()
        assertEquals("latest 😀base", file.readText())
        scenario.onActivity { a ->
            assertFalse(a.tabManager.activeTab!!.isModified)
            assertFalse(a.findViewById<View>(R.id.saveFeedback).isShown)
            assertEquals("✓", a.dotModified.text)
        }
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
                    a.saves.write(tab, Uri.fromFile(file))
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
                    a.saves.write(tab, Uri.fromFile(file))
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

    @Test fun infoSeparatesLiveLinesFromStoredBytes() = withOpenFile { scenario, file ->
        scenario.onActivity { a ->
            val tab = a.tabManager.activeTab!!
            tab.document.insert(0, "extra\n")
            a.showFileInfo(tab)
        }
        scenario.awaitFileTasks()
        scenario.onActivity { a ->
            val sheet = a.currentBottomSheet!!
            fun value(id: Int) = sheet.findViewById<TextView>(id)!!.text.toString()
            assertEquals("2", value(R.id.infoLines))
            assertEquals("4 bytes", value(R.id.infoSize))
            assertEquals("Unsaved", value(R.id.infoSummary))
            assertEquals("base", file.readText())
        }
    }
}
