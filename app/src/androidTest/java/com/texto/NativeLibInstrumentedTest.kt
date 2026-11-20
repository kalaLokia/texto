package com.texto

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.texto.core.DocumentWrapper
import com.texto.core.NativeLib
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class NativeLibInstrumentedTest {

    @Test
    fun testNativeStringFromJNI() {
        val result = NativeLib.stringFromJNI()
        assertEquals("Hello from Texto Rust Core!", result)
    }

    @Test
    fun testNativeCoreVersion() {
        val version = NativeLib.coreVersion()
        assertEquals("0.1.0", version)
    }

    @Test
    fun testDocumentWrapperEditingAndUndo() {
        DocumentWrapper.fromText("Hello").use { doc ->
            assertEquals(1, doc.getLineCount())
            assertEquals(5, doc.getUtf16Length())
            assertFalse(doc.isModified())
            assertFalse(doc.canUndo())

            // Insert " World 🚀"
            val newCursor = doc.insert(5, " World 🚀")
            assertEquals(14, newCursor) // "Hello World " (12) + "🚀" (2) = 14
            assertEquals(14, doc.getUtf16Length())
            assertTrue(doc.isModified())
            assertTrue(doc.canUndo())

            // Test line retrieval
            val line = doc.getLine(0, trimNewline = true)
            assertEquals("Hello World 🚀", line)

            // Undo
            val undoCursor = doc.undo()
            assertEquals(5, undoCursor)
            assertEquals(5, doc.getUtf16Length())
            assertEquals("Hello", doc.getLine(0, trimNewline = true))
            assertTrue(doc.canRedo())

            // Redo
            val redoCursor = doc.redo()
            assertEquals(14, redoCursor)
            assertEquals("Hello World 🚀", doc.getLine(0, trimNewline = true))

            // Delete " World 🚀"
            val delCursor = doc.delete(5, 9)
            assertEquals(5, delCursor)
            assertEquals("Hello", doc.getLine(0, trimNewline = true))
        }
    }

    @Test
    fun testDocumentWrapperSaveAndOpenRoundtrip() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val testFile = File(context.filesDir, "test_document_roundtrip.txt")
        if (testFile.exists()) testFile.delete()

        DocumentWrapper.createEmpty().use { doc ->
            doc.insert(0, "First Line\nSecond Line\nThird Line")
            assertEquals(3, doc.getLineCount())

            val saved = doc.save(testFile.absolutePath)
            assertTrue("Save should succeed", saved)
            assertFalse("Document should not be modified right after save", doc.isModified())
        }

        assertTrue("File should exist on disk", testFile.exists())

        DocumentWrapper.openFile(testFile.absolutePath).use { openedDoc ->
            assertEquals(3, openedDoc.getLineCount())
            val lines = openedDoc.getLines(0, 2, trimNewline = true)
            assertEquals(3, lines.size)
            assertEquals("First Line", lines[0])
            assertEquals("Second Line", lines[1])
            assertEquals("Third Line", lines[2])
            assertEquals("UTF-8", openedDoc.getEncoding())
        }

        testFile.delete()
    }

    @Test
    fun testReadOnlyDocumentBlocksEdits() {
        DocumentWrapper.fromText("Immutable Text").use { doc ->
            doc.setReadOnly(true)
            assertTrue(doc.isReadOnly())

            val cursor = doc.insert(0, "prefix ")
            assertEquals(0, cursor)
            assertEquals("Immutable Text", doc.getLine(0, trimNewline = true))

            doc.delete(0, 5)
            assertEquals("Immutable Text", doc.getLine(0, trimNewline = true))
        }
    }

    @Test
    fun testProcSelfFdOpenAndSave() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val testFile = File(context.filesDir, "test_proc_fd.txt")
        testFile.writeText("Line from PFD\nSecond line\n")

        val pfd = android.os.ParcelFileDescriptor.open(
            testFile,
            android.os.ParcelFileDescriptor.MODE_READ_ONLY
        )
        pfd.use {
            DocumentWrapper.openFile("/proc/self/fd/${it.fd}").use { doc ->
                assertEquals(3, doc.getLineCount())
                assertEquals("Line from PFD", doc.getLine(0, trimNewline = true))
                assertEquals("Second line", doc.getLine(1, trimNewline = true))
            }
        }

        testFile.delete()
    }

    @Test
    fun testIsEmptyOrWhitespace() {
        DocumentWrapper.createEmpty().use { doc ->
            assertTrue(doc.isEmptyOrWhitespace())
        }

        DocumentWrapper.fromText("   \t  \n  \r\n ").use { doc ->
            assertTrue(doc.isEmptyOrWhitespace())
        }

        DocumentWrapper.fromText("  hello  ").use { doc ->
            assertFalse(doc.isEmptyOrWhitespace())
        }
    }

    @Test
    fun testExportSnapshotPreservesModifiedState() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val snapshotFile = File(context.filesDir, "test_snapshot.txt")
        if (snapshotFile.exists()) snapshotFile.delete()

        DocumentWrapper.createEmpty().use { doc ->
            doc.insert(0, "Temporary snapshot content")
            assertTrue("Document should be modified after insert", doc.isModified())

            val success = doc.exportSnapshot(snapshotFile.absolutePath)
            assertTrue("Snapshot export should succeed", success)
            assertTrue("Document should REMAIN modified after snapshot export", doc.isModified())
        }

        assertTrue("Snapshot file should exist", snapshotFile.exists())
        assertEquals("Temporary snapshot content", snapshotFile.readText())
        snapshotFile.delete()
    }
}
