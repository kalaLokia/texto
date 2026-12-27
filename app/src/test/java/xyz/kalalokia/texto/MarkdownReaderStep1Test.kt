package xyz.kalalokia.texto

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.kalalokia.texto.core.isMarkdownEligible
import xyz.kalalokia.texto.data.InMemorySettingsStorage
import xyz.kalalokia.texto.data.SettingsStore

class MarkdownReaderStep1Test {

    @Test
    fun testMarkdownEligibility() {
        assertTrue(isMarkdownEligible("README.md"))
        assertTrue(isMarkdownEligible("notes.markdown"))
        assertTrue(isMarkdownEligible("DOC.MD"))
        assertTrue(isMarkdownEligible("GUIDE.MARKDOWN"))
        assertTrue(isMarkdownEligible("file.name.with.dots.md"))
        assertTrue(isMarkdownEligible("UPPER.CASE.MARKDOWN"))
        assertTrue(isMarkdownEligible("OrchidV4.md (1)"))
        assertTrue(isMarkdownEligible("Notes.MARKDOWN (12)"))
        assertTrue(isMarkdownEligible("Orchid (1).md"))

        assertFalse(isMarkdownEligible("Orchid.md (draft)"))
        assertFalse(isMarkdownEligible("Orchid.md(1)"))
        assertFalse(isMarkdownEligible("Orchid.md (1).txt"))
        assertFalse(isMarkdownEligible("Orchid.md.txt (1)"))
        assertFalse(isMarkdownEligible("md (1)"))

        assertFalse(isMarkdownEligible("document.txt"))
        assertFalse(isMarkdownEligible("main.rs"))
        assertFalse(isMarkdownEligible("MainActivity.kt"))
        assertFalse(isMarkdownEligible("md"))
        assertFalse(isMarkdownEligible("markdown"))
        assertFalse(isMarkdownEligible(".md.bak"))
        assertFalse(isMarkdownEligible("readme.md~"))
        assertFalse(isMarkdownEligible(null))
        assertFalse(isMarkdownEligible(""))
    }

    @Test
    fun testMarkdownHintFlagInSettings() {
        val storage = InMemorySettingsStorage()
        val store = SettingsStore(storage)

        assertFalse("Hint should not be shown initially", store.hasShownMarkdownHint)
        store.hasShownMarkdownHint = true
        assertTrue("Hint flag should persist as true", store.hasShownMarkdownHint)
    }
}
