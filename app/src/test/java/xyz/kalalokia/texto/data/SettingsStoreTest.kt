package xyz.kalalokia.texto.data

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class SettingsStoreTest {

    private lateinit var store: SettingsStore

    @Test fun readerDefaultsBoundsSharedStorageAndIsolatedReset() {
        val storage = InMemorySettingsStorage()
        val settings = SettingsStore(storage)
        val reader = SettingsStore(storage)
        assertEquals(ReaderPreferences(), reader.readerPreferences)
        settings.fontSizeSp = 22f
        settings.wordWrap = true
        settings.readerSize = 5
        assertEquals(12, reader.readerSize)
        settings.readerPreferences = ReaderPreferences("amoled", 40, ReaderSpacing.RELAXED, true)
        assertEquals(ReaderPreferences("amoled", 28, ReaderSpacing.RELAXED, true), reader.readerPreferences)
        reader.readerPreferences = ReaderPreferences()
        assertEquals(ReaderPreferences(), settings.readerPreferences)
        assertEquals(22f, settings.fontSizeSp)
        assertTrue(settings.wordWrap)
    }

    @Before
    fun setUp() {
        val inMemoryStorage = InMemorySettingsStorage()
        store = SettingsStore(inMemoryStorage)
    }

    @Test fun upgradePreservesPopulatedAndIntentionallyEmptyLayouts() {
        val storage = InMemorySettingsStorage()
        val settings = SettingsStore(storage)
        assertTrue(settings.extraKeysEnabled)
        assertFalse(settings.secondRowEnabled)
        assertEquals(listOf("Tab", "Ctrl", "Alt", "Undo", "Redo", "←", "↑", "↓", "→", "Home", "End", "Del"),
            settings.keyRowKeys)
        assertEquals(listOf("{", "}", "[", "]", "(", ")", "/", "#"), settings.topRowKeys)
        storage.putString(SettingsStore.KEY_KEY_ROW_KEYS, "Alt,/,Ctrl,Tab")
        settings.secondRowEnabled = true
        settings.topRowKeys = listOf("Shift", "#")
        settings.extraKeysEnabled = false
        val upgraded = SettingsStore(storage)
        assertFalse(upgraded.extraKeysEnabled)
        assertEquals(listOf("Alt", "/", "Ctrl", "Tab"), upgraded.keyRowKeys)
        upgraded.secondRowEnabled = false
        assertEquals(listOf("Shift", "#"), SettingsStore(storage).topRowKeys)
        storage.putString(SettingsStore.KEY_KEY_ROW_KEYS, "")
        upgraded.topRowKeys = emptyList()
        upgraded.secondRowEnabled = true
        upgraded.extraKeysEnabled = true
        assertEquals(emptyList<String>(), SettingsStore(storage).keyRowKeys)
        assertEquals(emptyList<String>(), SettingsStore(storage).topRowKeys)
    }

    @Test
    fun canvasSettingsAreIndependentAndPersist() {
        val storage = InMemorySettingsStorage()
        val settings = SettingsStore(storage)
        assertTrue(settings.edgeScrubber)
        assertFalse(settings.scrubberLeft)
        settings.edgeScrubber = false
        settings.scrubberLeft = true
        settings.indentGuides = true
        settings.highlightTrailingSpaces = true
        for (style in WrappedLines.entries) {
            settings.wrappedLines = style
            val restored = SettingsStore(storage)
            assertFalse(restored.edgeScrubber)
            assertTrue(restored.scrubberLeft)
            assertTrue(restored.indentGuides)
            assertTrue(restored.highlightTrailingSpaces)
            assertFalse(restored.showWhitespace)
            assertEquals(style, restored.wrappedLines)
        }
    }

    @Test
    fun testDefaultSettings() {
        assertTrue(store.showLineNumbers)
        assertTrue(store.showStatusBar)
        assertFalse(store.wordWrap)
        assertTrue(store.highlightCurrentLine)
        assertFalse(store.showWhitespace)
        assertFalse(store.indentGuides)
        assertFalse(store.highlightTrailingSpaces)
        assertEquals(WrappedLines.AUTOMATIC, store.wrappedLines)
        assertEquals(14f, store.fontSizeSp, 0.01f)
        assertEquals("Monospace", store.fontFamily)
        assertEquals("FOLLOW_SYSTEM", store.theme)
        assertFalse(store.systemDarkAmoled)
        assertFalse(store.fullscreenMode)
        assertTrue(store.tabStripEnabled)
        store.tabStripEnabled = false
        assertFalse(store.tabStripEnabled)
        assertFalse(store.openInViewMode)
        assertEquals(4, store.tabWidth)
        assertTrue(store.useSpacesForTab)
        assertFalse(store.keepScreenOn)
        assertEquals("UTF-8", store.defaultEncoding)
        assertEquals("LF", store.defaultLineEnding)
        assertTrue(store.keyRowKeys.contains("Tab"))
        assertTrue(store.keyRowKeys.contains("Ctrl"))
    }

    @Test
    fun separateScreensReadExistingChoicesWithoutOverwritingThem() {
        val storage = InMemorySettingsStorage().apply {
            putBoolean("tab_strip_enabled", false)
            putBoolean("word_wrap", true)
            putBoolean("show_line_numbers", false)
            putString("theme", "LIGHT")
            putString("reader_theme", "amoled")
        }
        val editor = SettingsStore(storage)
        val settings = SettingsStore(storage)
        assertFalse(settings.tabStripEnabled)
        assertTrue(settings.wordWrap)
        assertFalse(settings.showLineNumbers)
        editor.wordWrap = false
        settings.showLineNumbers = true
        assertFalse(settings.wordWrap)
        assertTrue(editor.showLineNumbers)
        assertEquals("amoled", settings.readerTheme)
        settings.readerTheme = null
        assertNull(editor.readerTheme)
        assertEquals("LIGHT", editor.theme)
        assertFalse(editor.tabStripEnabled)
    }

    @Test
    fun testUpdateSettings() {
        var callbackFired = false
        store.onSettingsChangedListener = { callbackFired = true }

        store.showLineNumbers = false
        assertFalse(store.showLineNumbers)
        assertTrue(callbackFired)

        callbackFired = false
        store.fontSizeSp = 18f
        assertEquals(18f, store.fontSizeSp, 0.01f)
        assertTrue(callbackFired)

        callbackFired = false
        store.theme = "DARK"
        assertEquals("DARK", store.theme)
        assertTrue(callbackFired)

        callbackFired = false
        store.tabWidth = 2
        assertEquals(2, store.tabWidth)
        assertTrue(callbackFired)

        callbackFired = false
        store.keyRowKeys = listOf("Tab", "Ctrl", "/", "{", "}")
        assertEquals(listOf("Tab", "Ctrl", "/", "{", "}"), store.keyRowKeys)
        assertTrue(callbackFired)
    }

    @Test
    fun quickToolsAreIndependentAndRejectInvalidLayouts() {
        store.keyRowKeys = emptyList()
        store.quickTools = SettingsStore.DEFAULT_TOOLS.reversed()
        assertEquals("Duplicate", store.quickTools.first())
        store.quickTools = List(5) { "Move up" }
        assertEquals(SettingsStore.DEFAULT_TOOLS, store.quickTools)
        store.quickTools = SettingsStore.DEFAULT_TOOLS.take(4) + "Delete lines"
        assertEquals(SettingsStore.DEFAULT_TOOLS, store.quickTools)
        assertTrue(store.keyRowKeys.isEmpty())
        assertFalse(SettingsStore.ALL_AVAILABLE_KEYS.any { it.startsWith("Save") })
    }

    @Test
    fun testKeyRowCustomizerParsing() {
        store.keyRowKeys = listOf("Tab", "Ctrl", "Alt", "←", "→")
        assertEquals(5, store.keyRowKeys.size)
        assertEquals("Tab", store.keyRowKeys[0])
        assertEquals("→", store.keyRowKeys[4])
    }
}
