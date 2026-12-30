package xyz.kalalokia.texto.data

import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.ui.SettingsSearch
import xyz.kalalokia.texto.ui.isPrerelease
import xyz.kalalokia.texto.ui.TerminalSetup
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class SettingsStoreTest {

    private lateinit var store: SettingsStore

    @Test fun betaBadgeUsesVersionNotBuildMetadata() {
        listOf("1.0.0", "1.0.0+build-42", "1.2.3+beta").forEach { assertFalse(it, isPrerelease(it)) }
        listOf("0.1.0", "0.2.0+build", "1.0.0-beta.2", "1.1.0-alpha01+build", "1.2.0RC1").forEach { assertTrue(it, isPrerelease(it)) }
    }

    @Test fun advancedRemembersEnvironmentAndResetsOnlyItsOwnPreferences() {
        val storage = InMemorySettingsStorage()
        val initial = SettingsStore(storage)
        assertFalse(initial.adbInstructions)
        initial.adbInstructions = true
        initial.keepScreenOn = true
        initial.fullscreenMode = true
        initial.wordWrap = true
        val reopened = SettingsStore(storage)
        reopened.reset(SettingsStore.ResetScope.APPEARANCE)
        assertTrue(reopened.adbInstructions)
        reopened.reset(SettingsStore.ResetScope.ADVANCED)
        assertFalse(initial.adbInstructions)
        assertFalse(initial.fullscreenMode)
        assertFalse(initial.keepScreenOn)
        assertTrue(initial.wordWrap)
    }

    @Test fun terminalInstructionsKeepShellPathsExamplesAndAliasSeparate() {
        val termux = TerminalSetup.TERMUX
        val adb = TerminalSetup.ADB
        assertEquals("\$PREFIX/bin/texto", termux.destination)
        assertEquals("/data/local/tmp/texto", adb.destination)
        val launcher = "#!/system/bin/sh\n# example"
        val local = termux.script(launcher)
        assertTrue(local.contains("dir=\"\$PREFIX/bin\""))
        assertTrue(local.contains("|| dir=\"\$PREFIX\""))
        assertFalse(local.contains("alias texto"))
        val remote = adb.script(launcher)
        assertFalse(remote.contains("PREFIX"))
        assertTrue(remote.contains("dir=/data/local/tmp"))
        assertTrue(remote.endsWith("alias texto='/data/local/tmp/texto'"))
        for (script in listOf(local, remote)) {
            assertTrue(script.contains("dest=\"\$dir/texto\""))
            assertTrue(script.contains("\n$launcher\nTEXTO_LAUNCHER\n"))
        }
        assertEquals(listOf("texto", "texto notes.txt", "texto .", "texto a.txt b.txt", "texto \"My Notes.txt\""),
            TerminalSetup.examples.map { it.first })
    }

    @Test fun searchSuggestionsAliasesAndRanking() {
        fun matches(query: String) = SettingsSearch.results(query) {
            when (it) {
                R.string.theme -> "Theme"
                R.string.font_size -> "Font size"
                R.string.font_family -> "Font family"
                R.string.use_spaces -> "Use spaces"
                R.string.indentation -> "Indentation"
                R.string.appearance -> "Appearance"
                else -> ""
            }
        }.map { it.target }
        assertEquals(listOf(R.id.rowFontSize, R.id.switchWordWrap, R.id.switchExtraKeys, R.id.switchPositions),
            matches(" "))
        for ((query, expected) in listOf(
            "night" to R.id.rowTheme, "BLACK" to R.id.rowTheme, "zoom" to R.id.rowFontSize,
            "resume" to R.id.switchPositions, "spaces" to R.id.switchUseSpaces,
            "windows" to R.id.rowDefaultEnding, " CRLF " to R.id.rowDefaultEnding,
            "gestures" to R.id.rowTips, "bookmark" to R.id.rowTips,
            "termux" to R.id.rowTerminalCli, "adb" to R.id.rowTerminalCli,
            "physical keyboard" to R.id.hardwareShortcuts, "version" to R.id.aboutVersion,
            "license" to R.id.aboutLicenses, "autosave" to R.id.privateDrafts, "backup" to R.id.privateDrafts
        )) assertEquals(query, expected, matches(query).first())
        assertEquals(4, matches("appearance").size)
        assertEquals(2, matches("font").size)
        assertTrue(matches("nothing here").isEmpty())
    }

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

    @Test fun keyboardResetIncludesBothRowsAndToolsButReaderResetDoesNot() {
        val tools = SettingsStore.DEFAULT_TOOLS.reversed()
        store.quickTools = tools
        store.secondRowEnabled = true
        store.extraKeysEnabled = false
        store.topRowKeys = listOf("#")
        store.keyRowKeys = listOf("Find")
        store.readerSize = 23
        store.reset(SettingsStore.ResetScope.READER)
        assertEquals(17, store.readerSize)
        assertEquals(tools, store.quickTools)
        assertEquals(listOf("#"), store.topRowKeys)
        assertEquals(listOf("Find"), store.keyRowKeys)
        assertTrue(store.secondRowEnabled)
        assertFalse(store.extraKeysEnabled)
        store.reset(SettingsStore.ResetScope.KEYBOARD)
        assertEquals(SettingsStore.DEFAULT_TOOLS, store.quickTools)
        assertEquals(SettingsStore.DEFAULT_TOP_ROW, store.topRowKeys)
        assertEquals(SettingsStore.DEFAULT_KEY_ROW_KEYS, store.keyRowKeys)
        assertFalse(store.secondRowEnabled)
        assertTrue(store.extraKeysEnabled)
    }

    @Test fun typingAssistanceIsOptInAndResetsWithEditor() {
        val storage = InMemorySettingsStorage()
        val prefs = SettingsStore(storage)
        fun values() = SettingsStore(storage).run {
            listOf(smartTab, smartBackspace, autoIndent, continueLists, closeBrackets, closeQuotes,
                smartLists, outdentBlank, alignContinuation, deletePairs, surroundSelection, alignClosing)
        }
        assertTrue(values().none { it })
        prefs.smartTab = true
        prefs.smartBackspace = true
        prefs.autoIndent = true
        prefs.continueLists = true
        prefs.closeBrackets = true
        prefs.closeQuotes = true
        prefs.smartLists = true
        prefs.outdentBlank = true
        prefs.alignContinuation = true
        prefs.deletePairs = true
        prefs.surroundSelection = true
        prefs.alignClosing = true

        prefs.reset(SettingsStore.ResetScope.KEYBOARD)
        assertTrue(values().all { it })
        prefs.reset(SettingsStore.ResetScope.EDITOR)
        assertTrue(values().none { it })
    }

    @Test fun categoryResetsOnlyRemoveOwnedChoices() {
        val storage = InMemorySettingsStorage()
        val updated = SettingsStore(storage)
        updated.theme = "LIGHT"
        updated.wordWrap = true
        updated.keyRowKeys = emptyList()
        updated.tabStripEnabled = false
        updated.rememberRecents = false
        updated.readerWrap = true
        updated.fullscreenMode = true
        updated.hasShownEditHint = true
        val observer = SettingsStore(storage)
        fun changed() = listOf(
            observer.theme == "LIGHT", observer.wordWrap, observer.keyRowKeys.isEmpty(),
            !observer.tabStripEnabled, !observer.rememberRecents, observer.readerWrap, observer.fullscreenMode
        )
        val expected = MutableList(7) { true }
        assertEquals(expected, changed())
        SettingsStore.ResetScope.entries.forEachIndexed { index, scope ->
            updated.reset(scope)
            expected[index] = false
            assertEquals(scope.name, expected, changed())
            assertTrue(observer.hasShownEditHint)
        }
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
        store.quickTools = listOf("Delete lines")
        assertEquals(listOf("Delete lines"), store.quickTools)
        store.quickTools = SettingsStore.QUICK_OPTIONS
        assertEquals(SettingsStore.QUICK_OPTIONS, store.quickTools)
        store.quickTools = emptyList()
        assertTrue(store.quickTools.isEmpty())
        store.quickTools = listOf("Invalid")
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
