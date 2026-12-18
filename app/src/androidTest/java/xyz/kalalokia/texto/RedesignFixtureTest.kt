package xyz.kalalokia.texto

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import xyz.kalalokia.texto.core.DocumentWrapper
import java.io.File

class RedesignFixtureTest {
    // Synthetic stand-in matching the gallery's documented line and match counts.
    private val orchid = listOf(
        "# Orchid", "", "## Field notes", "Take the east trail.",
        "Cross the stream.", "Follow the trail uphill.", "",
        "## Checklist", "- Map the trail", "- Check trail signs", "- Pack water",
        "", "## Observations", "Pink petals beside the trail.", "Two new buds.",
        "", "## Return", "West trail closed.", "Stay on the marked trail.",
        "", "## Notes", "Photograph the trail junction.", "", "## Next visit",
        "Bring a lens.", "", "End of log."
    ).joinToString("\n", postfix = "\n")

    @Test fun roundTrips() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val dir = File(cache, "redesign-fixtures")
        assertTrue(dir.mkdirs() || dir.isDirectory)
        val fixtures = mapOf(
            "note.txt" to "Café e\u0301 नमस्ते 👩🏽‍💻\n",
            "rows.csv" to ("1," + "orchid,".repeat(80) + "end\n").repeat(1000),
            "single.txt" to "x".repeat(1_000_000),
            "mixed.txt" to "one\r\ntwo\nthree\rfour",
            "Orchid.md" to orchid
        )
        try {
            for ((name, text) in fixtures) {
                val source = File(dir, name).apply { writeText(text) }
                val copy = File(dir, "$name.copy")
                DocumentWrapper.openFile(source.path).use { doc ->
                    if (name == "Orchid.md") {
                        assertEquals(28, doc.getLineCount())
                        assertEquals(8, doc.findMatches("trail").size)
                        assertEquals(2, doc.findMatches("trail").count {
                            doc.offsetToLineCol(it.startUtf16).first in 3..5
                        })
                        assertTrue(doc.toMarkdownHtml().contains("Orchid"))
                    }
                    if (name == "rows.csv") {
                        assertTrue(doc.getWrappedLineCounts(40).take(1000).all { it > 1 })
                    }
                    assertTrue(doc.save(copy.path))
                }
                assertArrayEquals(name, text.toByteArray(), copy.readBytes())
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
