package xyz.kalalokia.texto.data

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class SettingsStoreTest {

    private lateinit var store: SettingsStore

    @Before
    fun setUp() {
        val inMemoryStorage = InMemorySettingsStorage()
        store = SettingsStore(inMemoryStorage)
    }

    @Test
    fun testDefaultSettings() {
        assertTrue(store.showLineNumbers)
        assertTrue(store.showStatusBar)
        assertFalse(store.wordWrap)
        assertTrue(store.highlightCurrentLine)
        assertFalse(store.showWhitespace)
        assertEquals(14f, store.fontSizeSp, 0.01f)
        assertEquals("Monospace", store.fontFamily)
        assertEquals("FOLLOW_SYSTEM", store.theme)
        assertFalse(store.fullscreenMode)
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
    fun testKeyRowCustomizerParsing() {
        store.keyRowKeys = listOf("Tab", "Ctrl", "Alt", "←", "→")
        assertEquals(5, store.keyRowKeys.size)
        assertEquals("Tab", store.keyRowKeys[0])
        assertEquals("→", store.keyRowKeys[4])
    }
}
