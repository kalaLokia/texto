package xyz.kalalokia.texto

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.core.NativeLib
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class NativeLibInstrumentedTest {

    @Test
    fun closedNativeHandleCannotReachReplacementDocument() {
        val old = NativeLib.createDocument("previous")
        NativeLib.destroyDocument(old)
        NativeLib.destroyDocument(old)
        val current = NativeLib.createDocument("current")
        try {
            assertNotEquals(old, current)
            for (operation in listOf<() -> Unit>(
                { NativeLib.markdownToHtml(old) },
                { NativeLib.getLines(old, 0, 1, true) },
                { NativeLib.insertText(old, 0, "stale") }
            )) {
                try {
                    operation()
                    fail("Closed handle accepted")
                } catch (expected: RuntimeException) {
                    assertTrue(expected.message.orEmpty().contains("closed document"))
                }
            }
            assertEquals("current", NativeLib.getLine(current, 0, true))
        } finally {
            NativeLib.destroyDocument(current)
        }
    }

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

    @Test
    fun testSearchRegexValidation() {
        val validErr = NativeLib.validateSearchRegex("""\d+\.\d+""", matchCase = false)
        assertNull("Valid regex should return null error", validErr)

        val invalidErr = NativeLib.validateSearchRegex("""(\d+""", matchCase = false)
        assertNotNull("Invalid regex should return error message", invalidErr)
        assertTrue(invalidErr!!.contains("unclosed", ignoreCase = true))
    }

    @Test
    fun testSearchPlainAndRegexFindMatches() {
        DocumentWrapper.fromText("apple banana apple Pineapple apple_pie").use { doc ->
            // Case-insensitive plain
            val allApples = doc.findMatches("apple", matchCase = false, wholeWord = false, isRegex = false)
            assertEquals(4, allApples.size)

            // Whole word plain
            val wholeApples = doc.findMatches("apple", matchCase = false, wholeWord = true, isRegex = false)
            assertEquals(2, wholeApples.size)
            assertEquals(0, wholeApples[0].startUtf16)
            assertEquals(5, wholeApples[0].endUtf16)
            assertEquals(13, wholeApples[1].startUtf16)
            assertEquals(18, wholeApples[1].endUtf16)

            // Regex search
            val regexMatches = doc.findMatches("""\b\w{6}\b""", isRegex = true)
            // "banana" is 6 letters
            assertEquals(1, regexMatches.size)
            assertEquals(6, regexMatches[0].startUtf16)
            assertEquals(12, regexMatches[0].endUtf16)
        }
    }

    @Test
    fun testSearchReplaceAndReplaceAllWithUndo() {
        DocumentWrapper.fromText("host=10.0.0.4\nport=8080\nhost=10.0.0.9").use { doc ->
            // Replace first match with capture groups
            val pattern = """(\d+)\.(\d+)\.(\d+)\.(\d+)"""
            val matches = doc.findMatches(pattern, isRegex = true)
            assertEquals(2, matches.size)

            val replaced = doc.replaceMatch(
                startUtf16 = matches[0].startUtf16,
                endUtf16 = matches[0].endUtf16,
                replacement = "ip-$1-$2",
                query = pattern,
                isRegex = true
            )
            assertEquals("ip-10-0", replaced)
            assertTrue(doc.getLine(0)!!.contains("host=ip-10-0"))

            // Replace all "host=" with "server="
            val replacedCount = doc.replaceAll("host=", "server=", matchCase = true, wholeWord = false, isRegex = false)
            assertEquals(2, replacedCount)
            assertTrue(doc.getLine(0)!!.startsWith("server="))
            assertTrue(doc.getLine(2)!!.startsWith("server="))

            // A single undo should revert Replace All
            doc.undo()
            assertTrue(doc.getLine(0)!!.startsWith("host="))
            assertTrue(doc.getLine(2)!!.startsWith("host="))
        }
    }

    @Test
    fun testSyntaxTokenizationAndLanguageDetection() {
        DocumentWrapper.fromText("fn main() {\n    let count = 42;\n}").use { doc ->
            // Default language is Plain Text
            assertEquals("Plain Text", doc.getLanguage())

            // Auto-detect from file name
            val detected = doc.autoDetectLanguage("main.rs")
            assertEquals("Rust", detected)
            assertEquals("Rust", doc.getLanguage())

            // Fetch visible tokens
            val tokens = doc.getVisibleTokens(0, 1)
            assertTrue(tokens.isNotEmpty())

            val line0Tokens = tokens[0]
            assertNotNull(line0Tokens)
            // fn is keyword
            assertTrue(line0Tokens!!.any { it.tokenType == DocumentWrapper.TokenType.KEYWORD })
            // main is function
            assertTrue(line0Tokens.any { it.tokenType == DocumentWrapper.TokenType.FUNCTION })

            // Set language to JSON
            doc.setLanguage("JSON")
            assertEquals("JSON", doc.getLanguage())
        }
    }

    @Test
    fun testEncodingAndLineEndingSwitching() {
        DocumentWrapper.fromText("line1\r\nline2\r\nline3").use { doc ->
            assertEquals("\r\n", doc.getLineEnding())
            assertEquals("UTF-8", doc.getEncoding())

            // Convert line ending to LF
            val converted = doc.convertLineEndings("LF")
            assertTrue(converted)
            assertEquals("\n", doc.getLineEnding())
            assertEquals("line1\nline2\nline3", doc.getLine(0, true) + "\n" + doc.getLine(1, true) + "\n" + doc.getLine(2, true))

            // Switch encoding
            val encChanged = doc.setEncoding("UTF-16LE")
            assertTrue(encChanged)
            assertEquals("UTF-16LE", doc.getEncoding())
        }
    }
}
