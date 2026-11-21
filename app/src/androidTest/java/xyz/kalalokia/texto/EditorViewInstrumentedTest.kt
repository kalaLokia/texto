package xyz.kalalokia.texto

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.editor.EditorView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class EditorViewInstrumentedTest {

    @Test
    fun testEditorViewMetricsAndGutter() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext

        instrumentation.runOnMainSync {
            val editorView = EditorView(context)
            val doc = DocumentWrapper.fromText("Line 1\nLine 2\nLine 3")
            editorView.document = doc

            assertTrue("Line height must be positive", editorView.lineHeight > 0f)
            assertTrue("Char width must be positive", editorView.charWidth > 0f)
            assertTrue("Gutter width must be positive", editorView.gutterRenderer.gutterWidth > 0f)

            // Test pinch/scale font change
            editorView.fontSizeSp = 24f
            assertEquals(24f, editorView.fontSizeSp, 0.01f)

            // Clamping check
            editorView.fontSizeSp = 4f
            assertEquals(8f, editorView.fontSizeSp, 0.01f) // clamped to min 8

            editorView.fontSizeSp = 50f
            assertEquals(36f, editorView.fontSizeSp, 0.01f) // clamped to max 36

            doc.close()
        }
    }

    @Test
    fun testEditorViewScrollToLine() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext

        val sb = StringBuilder()
        for (i in 1..500) {
            sb.append("Line $i: Texto fast editor content\n")
        }

        instrumentation.runOnMainSync {
            val editorView = EditorView(context)
            editorView.layout(0, 0, 1080, 1920)

            val doc = DocumentWrapper.fromText(sb.toString())
            editorView.document = doc

            assertEquals(0f, editorView.scrollYOffset, 0.01f)

            // Scroll to line 50
            editorView.scrollToLine(50)
            val expectedScrollY = 50 * editorView.lineHeight
            assertEquals(expectedScrollY, editorView.scrollYOffset, 0.1f)

            doc.close()
        }
    }

    @Test
    fun testLargeFileViewingPerformance() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val testFile = File(context.cacheDir, "large_editor_test.txt")

        // 10,000 lines
        testFile.bufferedWriter().use { writer ->
            for (i in 1..10_000) {
                writer.write("Row $i: Checking smooth viewport rendering on Android Pixel AVD\n")
            }
        }

        val startTime = System.currentTimeMillis()
        val doc = DocumentWrapper.openFile(testFile.absolutePath)
        val openDuration = System.currentTimeMillis() - startTime
        assertTrue("10k lines must open under 500ms", openDuration < 500)

        instrumentation.runOnMainSync {
            val editorView = EditorView(context)
            editorView.layout(0, 0, 1080, 1920)
            editorView.document = doc

            // Test rapid scroll jumps across large file
            editorView.scrollToLine(100)
            editorView.scrollToLine(5000)
            editorView.scrollToLine(9999)

            assertEquals(10_001, doc.getLineCount())

            doc.close()
        }

        testFile.delete()
    }
}
