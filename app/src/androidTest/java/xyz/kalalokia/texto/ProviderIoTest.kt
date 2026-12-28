package xyz.kalalokia.texto

import android.content.Intent
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.ContextWrapper
import android.net.Uri
import android.database.Cursor
import android.database.MatrixCursor
import android.provider.DocumentsContract.Document
import android.content.pm.PackageManager
import xyz.kalalokia.texto.core.inspectSource
import android.os.ParcelFileDescriptor
import androidx.core.view.descendants
import android.view.View
import android.view.inspector.WindowInspector
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import xyz.kalalokia.texto.core.DocumentFiles
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.ui.MainActivity
import xyz.kalalokia.texto.ui.SaveCoordinator
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.io.File
import java.io.IOException

@SdkSuppress(minSdkVersion = 29)
class ProviderIoTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val uri = Uri.parse("content://texto.test/file")
    private fun contextWith(
        metadata: () -> Cursor? = { null },
        writable: () -> Boolean = { false },
        readable: () -> Boolean = writable,
        open: (String) -> ParcelFileDescriptor
    ): ContextWrapper {
        val provider = object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri) = "text/plain"
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                               selectionArgs: Array<out String>?, sortOrder: String?) = metadata()
            override fun insert(uri: Uri, values: ContentValues?) = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun openFile(uri: Uri, mode: String) = open(mode)
        }
        val resolver = ContentResolver.wrap(provider)
        return object : ContextWrapper(base) {
            override fun getContentResolver() = resolver
            override fun checkUriPermission(uri: Uri, pid: Int, uid: Int, modeFlags: Int): Int {
                val granted = if (modeFlags == Intent.FLAG_GRANT_READ_URI_PERMISSION) readable() else writable()
                return if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
            }
        }
    }

    @Test fun writeOnlyDownloadsSaveDoesNotRequestReadback() {
        val downloads = Uri.parse("content://com.android.providers.downloads.documents/document/14")
        val file = File.createTempFile("write-only", ".txt", base.cacheDir)
        try {
            val ctx = contextWith(metadata = {
                MatrixCursor(arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_SIZE)).apply {
                    addRow(arrayOf("14", file.length()))
                }
            }, writable = { true }, readable = { false }) { mode ->
                assertEquals("wt", mode)
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
            }
            DocumentWrapper.fromText("saved").use {
                DocumentFiles.saveTracked(ctx, downloads, it, false, null, emptySet(), null)
            }
            assertEquals("saved", file.readText())
        } finally { file.delete() }
    }

    @Test fun downloadsDelayedMetadataRequiresMatchingBytesBeforeAdoption() {
        checkDelayedMetadata(Uri.parse("content://com.android.providers.downloads.documents/document/13"))
    }

    @Test fun driveSaveAsDelayedMetadataRequiresMatchingBytesBeforeAdoption() {
        checkDelayedMetadata(Uri.parse("content://com.google.android.apps.docs.storage/document/13"))
    }

    @Test fun driveFirstOverwriteRequiresSavedBytesEvenAfterMetadataFinishesPublishing() {
        val drive = Uri.parse("content://com.google.android.apps.docs.storage/document/13")
        val file = File.createTempFile("drive-publishing", ".txt", base.cacheDir)
        try {
            for (competingRead in 0..2) {
                file.writeText("")
                var modified = 100L
                var writes = 0
                var reads = 0
                val ctx = contextWith(metadata = {
                    MatrixCursor(arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_SIZE,
                        Document.COLUMN_LAST_MODIFIED)).apply {
                        addRow(arrayOf("13", file.length(), modified))
                    }
                }, writable = { true }) { mode ->
                    if (mode == "r") {
                        reads++
                        if (reads == competingRead + 1 && competingRead != 0) file.writeText("peer")
                    } else {
                        writes++
                        modified++
                    }
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
                }
                val prior = DocumentWrapper.fromText("mine").use {
                    DocumentFiles.saveTracked(ctx, drive, it, false, null, emptySet(), null)
                }
                // Drive can advance its timestamp again after reporting the full size.
                modified++
                DocumentWrapper.fromText("next").use {
                    if (competingRead == 0) {
                        DocumentFiles.saveTracked(ctx, drive, it, true, prior, emptySet(), null)
                    } else {
                        try {
                            DocumentFiles.saveTracked(ctx, drive, it, true, prior, emptySet(), null)
                            fail("A same-length competing write was overwritten")
                        } catch (_: xyz.kalalokia.texto.core.SourceConflict) {
                            assertEquals("peer", file.readText())
                        }
                    }
                }
                assertEquals(if (competingRead == 0) 2 else 1, writes)
                assertEquals(if (competingRead == 0) "next" else "peer", file.readText())
            }
        } finally { file.delete() }
    }

    private fun checkDelayedMetadata(destination: Uri) {
        val file = File.createTempFile("provider-save", ".txt", base.cacheDir)
        try {
            for (externalAt in listOf(0, 3, 4, 5)) {
                file.writeText("old")
                var queries = 0
                var writes = 0
                val ctx = contextWith(metadata = {
                    queries++
                    if (queries == externalAt) file.writeText("other")
                    val stale = queries <= 3 && queries != externalAt
                    MatrixCursor(arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_SIZE,
                        Document.COLUMN_LAST_MODIFIED)).apply {
                        addRow(arrayOf("13", if (stale) 3L else file.length(), if (stale) 100L else if (queries == 5 && externalAt == 5) 300L else 200L))
                    }
                }, writable = { true }) { mode ->
                    if (mode != "r") writes++
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
                }
                val external = externalAt != 0
                try {
                    val prior = DocumentWrapper.fromText(if (external) "mine!" else "").use {
                        DocumentFiles.saveTracked(ctx, destination, it, false, null, emptySet(), null)
                    }
                    assertFalse("a competing write must not be confirmed", external)
                    DocumentWrapper.fromText("next").use {
                        DocumentFiles.saveTracked(ctx, destination, it, true, prior, emptySet(), null)
                    }
                } catch (failure: IOException) {
                    if (!external) throw failure
                    assertEquals("File changed during save", failure.message)
                }
                assertEquals(if (external) "other" else "next", file.readText())
                assertEquals(if (external) 1 else 2, writes)
            }
        } finally { file.delete() }
    }

    @Test fun largeDownloadsWaitForMetadataAndCheckTheLastPartialBlock() {
        val downloads = Uri.parse("content://com.android.providers.downloads.documents/document/15")
        val file = File.createTempFile("large-download", ".log", base.cacheDir)
        val text = "0123456789".repeat(100000) + "end"
        try {
            for (competing in listOf(false, true)) {
                file.writeText("old")
                var queries = 0
                val ctx = contextWith(metadata = {
                    queries++
                    val stale = queries <= 5
                    MatrixCursor(arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_SIZE,
                        Document.COLUMN_LAST_MODIFIED)).apply {
                        addRow(arrayOf("15", if (stale) 3L else file.length(), if (stale) 1L else 2L))
                    }
                }, writable = { true }) { mode ->
                    if (competing && mode == "r") file.writeText(text.dropLast(1) + "!")
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
                }
                DocumentWrapper.fromText(text).use { doc ->
                    try {
                        val version = DocumentFiles.saveTracked(ctx, downloads, doc, false, null, emptySet(), null)
                        assertFalse(competing)
                        assertEquals(text.length.toLong(), version?.size)
                        DocumentFiles.saveTracked(ctx, downloads, doc, true, version, emptySet(), null)
                    } catch (failure: IOException) {
                        if (!competing) throw failure
                        assertEquals("File changed during save", failure.message)
                    }
                }
                assertEquals(if (competing) text.dropLast(1) + "!" else text, file.readText())
            }
        } finally { file.delete() }
    }

    @Test fun emptyMetadataBeforeAndAfterReadableStreamIsUnknown() {
        var queries = 0
        val ctx = contextWith(metadata = {
            queries++
            MatrixCursor(arrayOf(Document.COLUMN_SIZE))
        }) {
            val pipe = ParcelFileDescriptor.createPipe()
            ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { it.write("stream".toByteArray()) }
            pipe[0]
        }
        val (doc, state) = DocumentFiles.openTracked(ctx, uri)
        doc.use {
            assertEquals(2, queries)
            assertEquals("stream", it.getLine(0))
            assertTrue(it.isReadOnly())
            assertFalse(state.missing)
            assertNull(state.version)
        }
    }

    @Test fun losingWriteAccessDuringStagedReadAbandonsReplacement() {
        var granted = true
        var opens = 0
        val ctx = contextWith(writable = { granted }) { mode ->
            assertEquals("r", mode)
            opens++
            granted = false
            val pipe = ParcelFileDescriptor.createPipe()
            ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { it.write("new".toByteArray()) }
            pipe[0]
        }
        try {
            DocumentFiles.stageReload(ctx, uri, null, wasReadOnly = false).first.use {
                fail("lost access must not replace writable edits")
            }
        } catch (_: SecurityException) { }
        assertEquals(1, opens)
        DocumentFiles.stageReload(ctx, uri, null, wasReadOnly = true).first.use {
            assertTrue(it.isReadOnly())
            assertEquals("new", it.getLine(0))
        }
    }

    @Test fun providerChangesAtCommitAndGrantLossOnConfirmationPreventTruncation() {
        DraftStore(base).clearAllDrafts()
        var writes = 0
        var observations = 0
        var granted = true
        val ctx = contextWith(metadata = {
            assertNotSame(android.os.Looper.getMainLooper(), android.os.Looper.myLooper())
            val version = if (++observations < 4) 100L else 200L
            MatrixCursor(arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_SIZE,
                Document.COLUMN_LAST_MODIFIED)).apply { addRow(arrayOf("stable", 4L, version)) }
        }, writable = { granted }) {
            writes++
            throw IOException("unexpected provider write")
        }
        val original = inspectSource(ctx, uri).version
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            var confirm: (() -> Unit)? = null
            var conflicts = 0
            scenario.onActivity { a ->
                val tab = a.tabManager.createNewTab("base.txt", "base", uri)
                tab.sourceVersion = original
                tab.document.insert(0, "edit")
                val saves = SaveCoordinator(ctx, a.tabManager, a.fileTasks, { false }, {}) {
                    _, _, _ -> fail("unexpected completion")
                }
                saves.onConflict = { _, state, _, overwrite ->
                    conflicts++
                    assertEquals(conflicts == 2, state.protected)
                    confirm = overwrite
                }
                saves.request(tab) { fail("closed on conflict") }
            }
            scenario.awaitFileTasks()
            scenario.onActivity {
                assertEquals(1, conflicts)
                granted = false
                confirm!!.invoke()
            }
            scenario.awaitFileTasks()
            scenario.onActivity { a ->
                assertEquals(2, conflicts)
                assertEquals(0, writes)
                assertTrue(a.tabManager.activeTab!!.isModified)
            }
        }
    }

    @Test fun unsupportedProviderMetadataDoesNotManufactureVersionChanges() {
        val ctx = contextWith(metadata = {
            MatrixCursor(arrayOf(Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)).apply {
                addRow(arrayOf(-1L, 0L))
            }
        }) { throw IOException("metadata must not open a descriptor") }
        val version = inspectSource(ctx, uri).version!!
        assertNull(version.size)
        assertNull(version.modified)
        assertFalse(version.differs(xyz.kalalokia.texto.core.SourceVersion("other", 5, "123")))
    }

    @Test fun failedProtectedCopyPreservesSourceAndRetryNeedsAnotherPicker() {
        DraftStore(base).clearAllDrafts()
        val source = File.createTempFile("protected", ".md", base.cacheDir)
        val ctx = contextWith { throw IOException("Could not create destination") }
        try {
            source.writeText("original")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                val titles = mutableListOf<String>()
                var retry: (() -> Unit)? = null
                scenario.onActivity { a ->
                    val tab = a.tabManager.createNewTab("Orchid.md", "original", Uri.fromFile(source))
                    tab.document.insert(0, "edit ")
                    tab.document.setReadOnly(true)
                    tab.isReadOnly = true
                    val saves = SaveCoordinator(ctx, a.tabManager, a.fileTasks, { false }, { titles.add(it) }) {
                        _, result, current ->
                        assertTrue(result.isFailure)
                        assertFalse(current)
                    }
                    saves.onFailure = { _, _, action -> retry = action }
                    saves.request(tab, saveAs = true) { fail("closed after failed copy") }
                    saves.picked(uri)
                }
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    assertEquals(Uri.fromFile(source), tab.uri)
                    assertEquals("Orchid.md", tab.title)
                    assertTrue(tab.isReadOnly && tab.document.isReadOnly())
                    assertTrue(tab.isModified)
                    assertEquals("edit original", tab.document.getLine(0))
                    checkNotNull(retry).invoke()
                    assertEquals(listOf("Orchid.md", "Orchid.md"), titles)
                }
                assertEquals("original", source.readText())
            }
        } finally { source.delete() }
    }

    @Test fun failedProviderWritesNeverCloseOrChangeDestination() {
        DraftStore(base).clearAllDrafts()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            var attempts = 0
            var failures = 0
            val ctx = contextWith {
                when (++attempts) {
                    1 -> throw IOException("ENOSPC: No space left on device")
                    2 -> throw SecurityException("revoked")
                    else -> ParcelFileDescriptor.createPipe().also { it[0].close() }[1]
                }
            }
            scenario.onActivity { it.tabManager.activeTab!!.document.insert(0, "unsaved") }
            repeat(3) { index ->
                scenario.onActivity { a ->
                    val saves = SaveCoordinator(ctx, a.tabManager, a.fileTasks, { false }, {}) {
                        _, result, current ->
                        assertTrue(result.isFailure)
                        assertFalse(current)
                        failures++
                    }
                    saves.onFailure = a.saves.onFailure
                    saves.write(a.tabManager.activeTab!!, uri) { fail("closed after failed write") }
                }
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    assertEquals(index + 1, attempts)
                    assertEquals(attempts, failures)
                    val panel = a.findViewById<View>(R.id.saveFeedback)
                    assertTrue(panel.isShown)
                    assertEquals(index != 1, panel.findViewById<View>(R.id.feedbackRetry).isShown)
                    if (index == 0) {
                        assertTrue(panel.findViewById<TextView>(R.id.feedbackText).text.contains("Storage full"))
                        panel.findViewById<View>(R.id.feedbackDetails).performClick()
                        val details = WindowInspector.getGlobalWindowViews().mapNotNull {
                            it.findViewById<TextView>(android.R.id.message)
                        }.single().text
                        assertTrue(details.contains("Free space"))
                        assertTrue(details.contains("Save as"))
                        WindowInspector.getGlobalWindowViews().mapNotNull {
                            it.findViewById<View>(android.R.id.button1)
                        }.single().performClick()
                    }
                    panel.findViewById<View>(R.id.feedbackDismiss).performClick()
                    assertFalse(panel.isShown)
                    val tab = a.tabManager.activeTab!!
                    assertNull(tab.uri)
                    assertTrue(tab.isModified)
                    assertEquals("unsaved", tab.document.getLine(0))
                }
            }
        }
    }

    @Test fun stalledWriteRetainsNewEditsAndNeverSignalsAnEarlyClose() {
        DraftStore(base).clearAllDrafts()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val file = File.createTempFile("slow-save", ".txt", base.cacheDir)
        val ctx = contextWith(metadata = {
            MatrixCursor(arrayOf(Document.COLUMN_DISPLAY_NAME)).apply { addRow(arrayOf("Orchid copy.md")) }
        }) { mode ->
            started.countDown()
            check(release.await(10, TimeUnit.SECONDS))
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.awaitFileTasks()
                var completions = 0
                scenario.onActivity { a ->
                    val tab = a.tabManager.activeTab!!
                    tab.document.insert(0, "snapshot")
                    val saves = SaveCoordinator(ctx, a.tabManager, a.fileTasks, { false }, {}) {
                        _, result, current ->
                        result.getOrThrow()
                        assertFalse(current)
                        completions++
                    }
                    saves.onProgress = { a.updateHeaderUI() }
                    saves.request(tab, saveAs = true) { fail("closed a newer revision") }
                    saves.picked(uri)
                }
                try {
                    assertTrue(started.await(5, TimeUnit.SECONDS))
                    android.os.SystemClock.sleep(450)
                    scenario.onActivity { a ->
                        assertEquals("Saving", a.dotModified.contentDescription)
                        assertEquals(0, completions)
                        val tab = a.tabManager.activeTab!!
                        assertTrue(tab.isModified)
                        assertNull(tab.uri)
                        tab.document.insert(8, " newer")
                        a.editorView.onTextOrSelectionChanged()
                    }
                } finally { release.countDown() }
                scenario.awaitFileTasks()
                scenario.onActivity { a ->
                    assertEquals(1, completions)
                    val tab = a.tabManager.activeTab!!
                    assertTrue(tab.isModified)
                    assertEquals(uri, tab.uri)
                    assertEquals("Orchid copy.md", tab.title)
                    assertEquals("snapshot newer", tab.document.getLine(0))
                }
                assertArrayEquals("snapshot".toByteArray(), file.readBytes())
            }
        } finally { release.countDown(); file.delete() }
    }

    @Test fun slowReadOnlyProvider() {
        DraftStore(base).clearAllDrafts()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val ctx = contextWith {
            started.countDown()
            check(release.await(10, TimeUnit.SECONDS))
            val pipe = ParcelFileDescriptor.createPipe()
            ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use {
                it.write("slow 🌿".toByteArray())
            }
            pipe[0]
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitFileTasks()
            var result: Result<String?>? = null
            scenario.onActivity { activity ->
                activity.fileTasks.submit(work = {
                    DocumentWrapper.openUri(ctx, uri).use {
                        check(it.isReadOnly())
                        it.getLine(0)
                    }
                }) { result = it }
            }
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS))
                scenario.onActivity {
                    val editor = it.editorView
                    editor.document!!.insert(0, "still editing")
                    editor.onTextOrSelectionChanged()
                    assertNull(result)
                }
            } finally {
                release.countDown()
            }
            scenario.awaitFileTasks()
            scenario.onActivity {
                assertEquals("slow 🌿", result!!.getOrThrow())
                assertEquals("still editing", it.editorView.document!!.getLine(0))
            }
        }
    }

    @Test fun nonSeekableInputUsesNativeDecoderAndRespectsReadOnlyAccess() {
        val ctx = contextWith {
            val pipe = ParcelFileDescriptor.createPipe()
            ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use {
                it.write("\uFEFFhello 😀".toByteArray(Charsets.UTF_16LE))
            }
            pipe[0]
        }
        DocumentWrapper.openUri(ctx, uri).use {
            assertEquals("hello 😀", it.getLine(0))
            assertEquals("UTF-16LE", it.getEncoding())
            assertTrue(it.isReadOnly())
        }
    }

    @Test fun providerIgnoringTruncationCannotReportCleanSave() {
        val file = File.createTempFile("no-truncate", ".txt", base.cacheDir)
        try {
            file.writeText("old text with trailing data")
            val ctx = contextWith { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_WRITE_ONLY) }
            DocumentWrapper.createEmpty().use { doc ->
                doc.insert(0, "new")
                try {
                    DocumentFiles.save(ctx, uri, doc)
                    fail("Provider left stale bytes")
                } catch (error: IOException) {
                    assertTrue(error.message.orEmpty().contains("length mismatch"))
                }
                assertTrue(doc.isModified())
            }
        } finally { file.delete() }
    }

    @Test fun providerTruncatesAndDoesNotRetryOnRevocationOrBrokenPipe() {
        val file = File.createTempFile("provider", ".txt", base.cacheDir)
        try {
            file.writeText("old text with trailing data")
            val ctx = contextWith { mode ->
                assertEquals("wt", mode)
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
            }
            DocumentWrapper.createEmpty().use { doc ->
                doc.insert(0, "new")
                DocumentFiles.save(ctx, uri, doc)
                assertEquals("new", file.readText())
                var attempts = 0
                val denied = contextWith { attempts++; throw SecurityException("revoked") }
                try {
                    DocumentFiles.save(denied, uri, doc)
                    fail("revoked grant accepted")
                } catch (_: SecurityException) { }
                assertEquals(1, attempts)
                val broken = contextWith {
                    attempts++
                    val pipe = ParcelFileDescriptor.createPipe()
                    pipe[0].close()
                    pipe[1]
                }
                try {
                    DocumentFiles.save(broken, uri, doc)
                    fail("broken output reported success")
                } catch (_: IOException) { }
                assertEquals(2, attempts)
                assertTrue(doc.isModified())
            }
        } finally { file.delete() }
    }
    @Test fun lostMetadataStopsSaveBeforeTruncation() {
        for (failure in listOf("null", "exception")) {
            for (original in listOf(true, false)) {
                var queries = 0
                var opens = 0
                val ctx = contextWith(metadata = {
                    when {
                        ++queries == 1 -> MatrixCursor(arrayOf(Document.COLUMN_SIZE)).apply {
                            addRow(arrayOf<Any>(7L))
                        }
                        failure == "exception" -> throw IllegalStateException("Provider offline")
                        else -> null
                    }
                }, writable = { true }) {
                    opens++
                    throw IOException("Unexpected output")
                }
                DocumentWrapper.fromText("edited").use { doc ->
                    try {
                        DocumentFiles.saveTracked(ctx, uri, doc, original, null, emptySet(), null)
                        fail("Save succeeded after losing metadata")
                    } catch (_: IOException) {
                        assertEquals(2, queries)
                        assertEquals(0, opens)
                    }
                }
            }
        }
    }

    @Test fun writableEmptyMetadataSurvivesRecheckAndSaveButNotDeletion() {
        val file = File.createTempFile("empty-metadata", ".txt", base.cacheDir)
        var writes = 0
        var revoked = false
        val ctx = contextWith(metadata = { MatrixCursor(arrayOf(Document.COLUMN_SIZE)) },
            writable = { true }) { mode ->
            if (revoked) throw SecurityException("revoked")
            if (mode != "r") writes++
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
        }
        try {
            val (doc, state) = DocumentFiles.openTracked(ctx, uri)
            doc.use {
                assertFalse(doc.isReadOnly())
                assertFalse(DocumentFiles.inspectReadableSource(ctx, uri).missing)
                assertEquals(0, writes)
                doc.insert(0, "saved")
                fun save() = doc.forkDraft().use { snapshot ->
                    DocumentFiles.saveTracked(ctx, uri, snapshot, true, state.version, emptySet(), null)
                }
                assertNull(save())
                assertEquals("saved", file.readText())
                revoked = true
                assertTrue(DocumentFiles.inspectReadableSource(ctx, uri).protected)
                revoked = false
                assertTrue(file.delete())
                try {
                    save()
                    fail("Deleted source was recreated")
                } catch (error: xyz.kalalokia.texto.core.SourceConflict) {
                    assertTrue(error.observed.missing)
                }
                assertEquals(1, writes)
                assertFalse(file.exists())
            }
        } finally { file.delete() }
    }

    @Test fun opaqueTwinsKeepIdentifiersSearchableButOutOfSummaries() {
        DraftStore(base).clearAllDrafts()
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.awaitFileTasks()
            s.onActivity { a ->
                for (token in listOf("alpha", "beta"))
                    a.tabManager.createNewTab("same.txt", uri = Uri.parse("content://texto.unknown/$token"))
                xyz.kalalokia.texto.data.RecentFilesStore(base).clear()
                a.showTabSwitcher()
                a.manager.search()
                val overlay = a.findViewById<android.view.ViewGroup>(R.id.tabDropdownOverlay)
                overlay.descendants.filterIsInstance<android.widget.EditText>().single().setText("beta")
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            s.onActivity { a ->
                val list = a.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rvDropdownTabs)
                assertEquals(2, list.adapter!!.itemCount)
                val labels = list.descendants.filterIsInstance<TextView>().map { it.text.toString() }.toList()
                assertTrue(labels.toString(), "External file" in labels)
                assertFalse(labels.any { it.contains("content://") })
                a.showFileInfo(a.tabManager.tabs[1])
                a.currentBottomSheet!!.dismiss()
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            s.onActivity { a ->
                a.showFileInfo(a.tabManager.tabs.first())
            }
            s.awaitFileTasks()
            s.onActivity { a ->
                assertNull(a.currentBottomSheet!!.findViewById<View>(R.id.infoLocation))
                assertEquals("beta", a.tabManager.activeTab!!.uri!!.lastPathSegment)
            }
        }
    }
}
