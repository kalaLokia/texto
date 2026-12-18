package xyz.kalalokia.texto

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.ContextWrapper
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import xyz.kalalokia.texto.core.DocumentFiles
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.ui.MainActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.io.File
import java.io.IOException

@SdkSuppress(minSdkVersion = 29)
class ProviderIoTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val uri = Uri.parse("content://texto.test/file")
    private fun contextWith(open: (String) -> ParcelFileDescriptor): ContextWrapper {
        val provider = object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri) = "text/plain"
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                               selectionArgs: Array<out String>?, sortOrder: String?) = null
            override fun insert(uri: Uri, values: ContentValues?) = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun openFile(uri: Uri, mode: String) = open(mode)
        }
        val resolver = ContentResolver.wrap(provider)
        return object : ContextWrapper(base) {
            override fun getContentResolver() = resolver
        }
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
}
