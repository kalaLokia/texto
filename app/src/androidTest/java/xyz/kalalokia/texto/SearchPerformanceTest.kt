package xyz.kalalokia.texto

import android.os.SystemClock.elapsedRealtime
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import xyz.kalalokia.texto.core.DocumentWrapper
import java.io.File

class SearchPerformanceTest {
    @Test fun searchAndUndo() {
        val large = InstrumentationRegistry.getArguments().getString("largeFiles") == "true"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("search", ".txt", context.cacheDir)
        val block = ("x".repeat(999) + "\n").repeat(999) + "target" + "x".repeat(993) + "\n"
        val bytes = block.toByteArray()
        val tail = "rare-end"
        try {
            for (size in if (large) listOf(1, 10, 50, 100) else listOf(1)) {
                file.outputStream().use { out ->
                    repeat(size) { out.write(bytes) }
                    out.write(tail.toByteArray())
                }
                DocumentWrapper.openFile(file.path).use { doc ->
                    repeat(if (large) 6 else 1) { run ->
                        fun measure(action: () -> Unit): Long {
                            val start = elapsedRealtime()
                            action()
                            return elapsedRealtime() - start
                        }
                        val absent = measure { assertTrue(doc.findMatches("absent").isEmpty()) }
                        val rare = measure { assertEquals(size * 1000000, doc.findMatches(tail).single().startUtf16) }
                        val frequent = measure { assertEquals(1000, doc.findMatches("xxx").size) }
                        val multi = measure { assertEquals(size, doc.findMatches("x\ntarget").size) }
                        val scan = measure { assertEquals(size, doc.findMatches("target").size) }
                        val revision = doc.getRevision()
                        val prepare: Long
                        val publishUs: Long
                        doc.forkDraft().use { draft ->
                            prepare = measure {
                                val preview = draft.prepareReplacement("target", "new", false, false, false, null)
                                assertEquals(size, preview.count)
                                assertEquals(minOf(3, size), preview.examples.size)
                            }
                            assertEquals(revision, doc.getRevision())
                            val start = android.os.SystemClock.elapsedRealtimeNanos()
                            assertTrue(doc.publishReplacement(revision, draft))
                            publishUs = (android.os.SystemClock.elapsedRealtimeNanos() - start) / 1000
                        }
                        assertEquals(size * 999997 + tail.length, doc.getUtf16Length())
                        assertEquals("new", doc.getTextSlice(999000, 3))
                        val undo = measure { doc.undo() }
                        assertEquals(size * 1000000 + tail.length, doc.getUtf16Length())
                        assertEquals("target", doc.getTextSlice(999000, 6))
                        val peak = File("/proc/self/status").useLines { lines ->
                            lines.first { it.startsWith("VmHWM:") }.substringAfter(':').trim()
                        }
                        Log.i("SearchBench", "MB=$size run=$run absent=$absent rare=$rare frequent=$frequent multi=$multi scan=$scan prepare=$prepare publishUs=$publishUs undo=$undo peak=$peak")
                    }
                }
            }
        } finally {
            file.delete()
        }
    }
}
