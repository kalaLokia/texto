package xyz.kalalokia.texto.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

enum class ReaderSpacing(val label: String, val multiplier: Float) {
    COMPACT("Compact", 1.4f), COMFORTABLE("Comfortable", 1.6f), RELAXED("Relaxed", 1.8f)
}

data class ReaderPreferences(
    val theme: String? = null,
    val size: Int = 17,
    val spacing: ReaderSpacing = ReaderSpacing.COMFORTABLE,
    val wrap: Boolean = false
)

enum class WrappedLines { AUTOMATIC, PLAIN, BANDS, ARROWS }

interface SettingsStorage {
    fun remove(keys: Set<String>)
    fun getBoolean(key: String, defValue: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun getFloat(key: String, defValue: Float): Float
    fun putFloat(key: String, value: Float)
    fun getInt(key: String, defValue: Int): Int
    fun putInt(key: String, value: Int)
    fun getString(key: String, defValue: String): String
    fun putString(key: String, value: String)
}

class SharedPrefsSettingsStorage(context: Context) : SettingsStorage {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("texto_settings", Context.MODE_PRIVATE)

    override fun remove(keys: Set<String>) {
        prefs.edit { keys.forEach { remove(it) } }
    }

    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        prefs.getBoolean(key, defValue)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    override fun getFloat(key: String, defValue: Float): Float =
        prefs.getFloat(key, defValue)

    override fun putFloat(key: String, value: Float) {
        prefs.edit().putFloat(key, value).apply()
    }

    override fun getInt(key: String, defValue: Int): Int =
        prefs.getInt(key, defValue)

    override fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    override fun getString(key: String, defValue: String): String =
        prefs.getString(key, defValue) ?: defValue

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
}

class InMemorySettingsStorage : SettingsStorage {
    private val data = mutableMapOf<String, Any>()

    override fun remove(keys: Set<String>) {
        data.keys.removeAll(keys)
    }

    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        data[key] as? Boolean ?: defValue

    override fun putBoolean(key: String, value: Boolean) {
        data[key] = value
    }

    override fun getFloat(key: String, defValue: Float): Float =
        data[key] as? Float ?: defValue

    override fun putFloat(key: String, value: Float) {
        data[key] = value
    }

    override fun getInt(key: String, defValue: Int): Int =
        data[key] as? Int ?: defValue

    override fun putInt(key: String, value: Int) {
        data[key] = value
    }

    override fun getString(key: String, defValue: String): String =
        data[key] as? String ?: defValue

    override fun putString(key: String, value: String) {
        data[key] = value
    }
}

class SettingsStore(private val storage: SettingsStorage) {

    constructor(context: Context) : this(SharedPrefsSettingsStorage(context))

    var onSettingsChangedListener: (() -> Unit)? = null

    // Display settings
    var showLineNumbers: Boolean
        get() = storage.getBoolean(KEY_SHOW_LINE_NUMBERS, true)
        set(value) {
            storage.putBoolean(KEY_SHOW_LINE_NUMBERS, value)
            notifyChanged()
        }

    var showStatusBar: Boolean
        get() = storage.getBoolean(KEY_SHOW_STATUS_BAR, true)
        set(value) {
            storage.putBoolean(KEY_SHOW_STATUS_BAR, value)
            notifyChanged()
        }

    var wordWrap: Boolean
        get() = storage.getBoolean(KEY_WORD_WRAP, false)
        set(value) {
            storage.putBoolean(KEY_WORD_WRAP, value)
            notifyChanged()
        }

    var highlightCurrentLine: Boolean
        get() = storage.getBoolean(KEY_HIGHLIGHT_CURRENT_LINE, true)
        set(value) {
            storage.putBoolean(KEY_HIGHLIGHT_CURRENT_LINE, value)
            notifyChanged()
        }

    var indentGuides: Boolean
        get() = storage.getBoolean(KEY_INDENT_GUIDES, false)
        set(value) {
            storage.putBoolean(KEY_INDENT_GUIDES, value)
            notifyChanged()
        }

    var highlightTrailingSpaces: Boolean
        get() = storage.getBoolean(KEY_HIGHLIGHT_TRAILING_SPACES, false)
        set(value) {
            storage.putBoolean(KEY_HIGHLIGHT_TRAILING_SPACES, value)
            notifyChanged()
        }

    var edgeScrubber: Boolean
        get() = storage.getBoolean(KEY_EDGE_SCRUBBER, true)
        set(value) {
            storage.putBoolean(KEY_EDGE_SCRUBBER, value)
            notifyChanged()
        }

    var scrubberLeft: Boolean
        get() = storage.getBoolean(KEY_SCRUBBER_LEFT, false)
        set(value) {
            storage.putBoolean(KEY_SCRUBBER_LEFT, value)
            notifyChanged()
        }

    var wrappedLines: WrappedLines
        get() {
            val name = storage.getString(KEY_WRAPPED_LINES, WrappedLines.AUTOMATIC.name)
            return WrappedLines.entries.firstOrNull { it.name == name } ?: WrappedLines.AUTOMATIC
        }
        set(value) {
            storage.putString(KEY_WRAPPED_LINES, value.name)
            notifyChanged()
        }

    var showWhitespace: Boolean
        get() = storage.getBoolean(KEY_SHOW_WHITESPACE, false)
        set(value) {
            storage.putBoolean(KEY_SHOW_WHITESPACE, value)
            notifyChanged()
        }

    var fontSizeSp: Float
        get() = storage.getFloat(KEY_FONT_SIZE_SP, 14f)
        set(value) {
            storage.putFloat(KEY_FONT_SIZE_SP, value)
            notifyChanged()
        }

    var fontFamily: String
        get() = storage.getString(KEY_FONT_FAMILY, "Monospace")
        set(value) {
            storage.putString(KEY_FONT_FAMILY, value)
            notifyChanged()
        }

    var theme: String
        get() = storage.getString(KEY_THEME, "FOLLOW_SYSTEM")
        set(value) {
            storage.putString(KEY_THEME, value)
            notifyChanged()
        }

    var systemDarkAmoled: Boolean
        get() = storage.getBoolean(KEY_SYSTEM_DARK_AMOLED, false)
        set(value) {
            storage.putBoolean(KEY_SYSTEM_DARK_AMOLED, value)
            notifyChanged()
        }

    var fullscreenMode: Boolean
        get() = storage.getBoolean(KEY_FULLSCREEN_MODE, false)
        set(value) {
            storage.putBoolean(KEY_FULLSCREEN_MODE, value)
            notifyChanged()
        }

    var gridTabs: Boolean
        get() = storage.getBoolean(KEY_GRID_TABS, false)
        set(value) = storage.putBoolean(KEY_GRID_TABS, value)

    var rememberPosition: Boolean
        get() = storage.getBoolean(KEY_REMEMBER_POSITION, true)
        set(value) = storage.putBoolean(KEY_REMEMBER_POSITION, value)

    var rememberRecents: Boolean
        get() = storage.getBoolean(KEY_REMEMBER_RECENTS, true)
        set(value) = storage.putBoolean(KEY_REMEMBER_RECENTS, value)

    var tabStripEnabled: Boolean
        get() = storage.getBoolean(KEY_TAB_STRIP_ENABLED, true)
        set(value) {
            storage.putBoolean(KEY_TAB_STRIP_ENABLED, value)
            notifyChanged()
        }

    // Editing settings
    var openInViewMode: Boolean
        get() = storage.getBoolean(KEY_OPEN_IN_VIEW_MODE, false)
        set(value) {
            storage.putBoolean(KEY_OPEN_IN_VIEW_MODE, value)
            notifyChanged()
        }

    var hasShownEditHint: Boolean
        get() = storage.getBoolean(KEY_HAS_SHOWN_EDIT_HINT, false)
        set(value) {
            storage.putBoolean(KEY_HAS_SHOWN_EDIT_HINT, value)
        }

    var hasShownMarkdownHint: Boolean
        get() = storage.getBoolean(KEY_HAS_SHOWN_MARKDOWN_HINT, false)
        set(value) {
            storage.putBoolean(KEY_HAS_SHOWN_MARKDOWN_HINT, value)
        }

    var readerTheme: String?
        get() {
            val v = storage.getString(KEY_READER_THEME, "")
            return if (v.isEmpty()) null else v
        }
        set(value) {
            storage.putString(KEY_READER_THEME, value ?: "")
        }

    var readerSize: Int
        get() = storage.getInt(KEY_READER_SIZE, 17).coerceIn(12, 28)
        set(value) = storage.putInt(KEY_READER_SIZE, value.coerceIn(12, 28))

    var readerSpacing: ReaderSpacing
        get() = ReaderSpacing.entries.firstOrNull { it.name == storage.getString(KEY_READER_SPACING, "") }
            ?: ReaderSpacing.COMFORTABLE
        set(value) = storage.putString(KEY_READER_SPACING, value.name)

    var readerWrap: Boolean
        get() = storage.getBoolean(KEY_READER_WRAP, false)
        set(value) = storage.putBoolean(KEY_READER_WRAP, value)

    var readerPreferences: ReaderPreferences
        get() = ReaderPreferences(readerTheme, readerSize, readerSpacing, readerWrap)
        set(value) {
            readerTheme = value.theme
            readerSize = value.size
            readerSpacing = value.spacing
            readerWrap = value.wrap
        }

    var tabWidth: Int
        get() = storage.getInt(KEY_TAB_WIDTH, 4)
        set(value) {
            storage.putInt(KEY_TAB_WIDTH, value)
            notifyChanged()
        }

    var useSpacesForTab: Boolean
        get() = storage.getBoolean(KEY_USE_SPACES_FOR_TAB, true)
        set(value) {
            storage.putBoolean(KEY_USE_SPACES_FOR_TAB, value)
            notifyChanged()
        }

    var smartTab: Boolean
        get() = storage.getBoolean(KEY_SMART_TAB, false)
        set(value) {
            storage.putBoolean(KEY_SMART_TAB, value)
            notifyChanged()
        }

    var smartBackspace: Boolean
        get() = storage.getBoolean(KEY_SMART_BACKSPACE, false)
        set(value) {
            storage.putBoolean(KEY_SMART_BACKSPACE, value)
            notifyChanged()
        }

    var autoIndent: Boolean
        get() = storage.getBoolean(KEY_AUTO_INDENT, false)
        set(value) {
            storage.putBoolean(KEY_AUTO_INDENT, value)
            notifyChanged()
        }

    var continueLists: Boolean
        get() = storage.getBoolean(KEY_CONTINUE_LISTS, false)
        set(value) {
            storage.putBoolean(KEY_CONTINUE_LISTS, value)
            notifyChanged()
        }

    var closeBrackets: Boolean
        get() = storage.getBoolean(KEY_CLOSE_BRACKETS, false)
        set(value) {
            storage.putBoolean(KEY_CLOSE_BRACKETS, value)
            notifyChanged()
        }

    var closeQuotes: Boolean
        get() = storage.getBoolean(KEY_CLOSE_QUOTES, false)
        set(value) {
            storage.putBoolean(KEY_CLOSE_QUOTES, value)
            notifyChanged()
        }

    var smartLists: Boolean
        get() = storage.getBoolean(KEY_SMART_LISTS, false)
        set(value) {
            storage.putBoolean(KEY_SMART_LISTS, value)
            notifyChanged()
        }

    var outdentBlank: Boolean
        get() = storage.getBoolean(KEY_OUTDENT_BLANK, false)
        set(value) {
            storage.putBoolean(KEY_OUTDENT_BLANK, value)
            notifyChanged()
        }

    var alignContinuation: Boolean
        get() = storage.getBoolean(KEY_ALIGN_CONTINUATION, false)
        set(value) {
            storage.putBoolean(KEY_ALIGN_CONTINUATION, value)
            notifyChanged()
        }

    var deletePairs: Boolean
        get() = storage.getBoolean(KEY_DELETE_PAIRS, false)
        set(value) {
            storage.putBoolean(KEY_DELETE_PAIRS, value)
            notifyChanged()
        }

    var surroundSelection: Boolean
        get() = storage.getBoolean(KEY_SURROUND_SELECTION, false)
        set(value) {
            storage.putBoolean(KEY_SURROUND_SELECTION, value)
            notifyChanged()
        }

    var alignClosing: Boolean
        get() = storage.getBoolean(KEY_ALIGN_CLOSING, false)
        set(value) {
            storage.putBoolean(KEY_ALIGN_CLOSING, value)
            notifyChanged()
        }

    var adbInstructions: Boolean
        get() = storage.getBoolean(KEY_ADB_INSTRUCTIONS, false)
        set(value) = storage.putBoolean(KEY_ADB_INSTRUCTIONS, value)

    var keepScreenOn: Boolean
        get() = storage.getBoolean(KEY_KEEP_SCREEN_ON, false)
        set(value) {
            storage.putBoolean(KEY_KEEP_SCREEN_ON, value)
            notifyChanged()
        }

    var defaultEncoding: String
        get() = storage.getString(KEY_DEFAULT_ENCODING, "UTF-8")
        set(value) {
            storage.putString(KEY_DEFAULT_ENCODING, value)
            notifyChanged()
        }

    var defaultLineEnding: String
        get() = storage.getString(KEY_DEFAULT_LINE_ENDING, "LF")
        set(value) {
            storage.putString(KEY_DEFAULT_LINE_ENDING, value)
            notifyChanged()
        }

    var extraKeysEnabled: Boolean
        get() = storage.getBoolean(KEY_EXTRA_KEYS_ENABLED, true)
        set(value) {
            storage.putBoolean(KEY_EXTRA_KEYS_ENABLED, value)
            notifyChanged()
        }

    var secondRowEnabled: Boolean
        get() = storage.getBoolean(KEY_SECOND_ROW_ENABLED, false)
        set(value) {
            storage.putBoolean(KEY_SECOND_ROW_ENABLED, value)
            notifyChanged()
        }

    var quickTools: List<String>
        get() = storage.getString(KEY_QUICK_TOOLS, DEFAULT_TOOLS.joinToString(",")).split(",").filter(String::isNotEmpty).takeIf {
            it.distinct().size == it.size && it.all(QUICK_OPTIONS::contains)
        } ?: DEFAULT_TOOLS
        set(value) {
            storage.putString(KEY_QUICK_TOOLS, value.joinToString(","))
            notifyChanged()
        }

    var topRowKeys: List<String>
        get() = storage.getString(KEY_TOP_ROW_KEYS, DEFAULT_TOP_ROW.joinToString(","))
            .takeIf { it.isNotEmpty() }?.split(",").orEmpty()
        set(value) {
            storage.putString(KEY_TOP_ROW_KEYS, value.joinToString(","))
            notifyChanged()
        }

    var keyRowKeys: List<String>
        get() {
            val raw = storage.getString(KEY_KEY_ROW_KEYS, DEFAULT_KEY_ROW_KEYS_JOINED)
            return if (raw.isEmpty()) emptyList() else raw.split(",")
        }
        set(value) {
            storage.putString(KEY_KEY_ROW_KEYS, value.joinToString(","))
            notifyChanged()
        }

    private fun notifyChanged() {
        onSettingsChangedListener?.invoke()
    }

    enum class ResetScope(vararg keys: String) {
        APPEARANCE(KEY_THEME, KEY_SYSTEM_DARK_AMOLED, KEY_FONT_FAMILY, KEY_FONT_SIZE_SP),
        EDITOR(KEY_SHOW_LINE_NUMBERS, KEY_SHOW_STATUS_BAR, KEY_WORD_WRAP, KEY_HIGHLIGHT_CURRENT_LINE,
            KEY_SHOW_WHITESPACE, KEY_HIGHLIGHT_TRAILING_SPACES, KEY_INDENT_GUIDES, KEY_TAB_WIDTH, KEY_USE_SPACES_FOR_TAB,
            KEY_SMART_TAB, KEY_SMART_BACKSPACE, KEY_AUTO_INDENT, KEY_CONTINUE_LISTS, KEY_CLOSE_BRACKETS, KEY_CLOSE_QUOTES,
            KEY_SMART_LISTS, KEY_OUTDENT_BLANK, KEY_ALIGN_CONTINUATION, KEY_DELETE_PAIRS, KEY_SURROUND_SELECTION, KEY_ALIGN_CLOSING),
        KEYBOARD(KEY_EXTRA_KEYS_ENABLED, KEY_SECOND_ROW_ENABLED, KEY_KEY_ROW_KEYS, KEY_TOP_ROW_KEYS, KEY_QUICK_TOOLS),
        TABS(KEY_TAB_STRIP_ENABLED, KEY_GRID_TABS, KEY_EDGE_SCRUBBER, KEY_SCRUBBER_LEFT, KEY_WRAPPED_LINES),
        FILES(KEY_OPEN_IN_VIEW_MODE, KEY_REMEMBER_POSITION, KEY_REMEMBER_RECENTS, KEY_DEFAULT_ENCODING, KEY_DEFAULT_LINE_ENDING),
        READER(KEY_READER_THEME, KEY_READER_SIZE, KEY_READER_SPACING, KEY_READER_WRAP),
        ADVANCED(KEY_FULLSCREEN_MODE, KEY_KEEP_SCREEN_ON, KEY_ADB_INSTRUCTIONS);

        val ownedKeys = keys.toSet()
    }

    fun reset(scope: ResetScope) {
        storage.remove(scope.ownedKeys)
        notifyChanged()
    }

    companion object {
        private const val KEY_INDENT_GUIDES = "indent_guides"
        private const val KEY_HIGHLIGHT_TRAILING_SPACES = "highlight_trailing_spaces"
        private const val KEY_EDGE_SCRUBBER = "edge_scrubber"
        private const val KEY_SCRUBBER_LEFT = "scrubber_left"
        private const val KEY_WRAPPED_LINES = "wrapped_lines"
        private const val KEY_GRID_TABS = "gridTabs"
        private const val KEY_REMEMBER_POSITION = "rememberPosition"
        private const val KEY_REMEMBER_RECENTS = "rememberRecents"
        private const val KEY_READER_SIZE = "reader_size"
        private const val KEY_READER_SPACING = "reader_spacing"
        private const val KEY_READER_WRAP = "reader_wrap"
        private const val KEY_EXTRA_KEYS_ENABLED = "extra_keys_enabled"
        private const val KEY_SECOND_ROW_ENABLED = "second_row_enabled"
        private const val KEY_QUICK_TOOLS = "quick_tools"
        private const val KEY_TOP_ROW_KEYS = "top_row_keys"
        const val KEY_SHOW_LINE_NUMBERS = "show_line_numbers"
        const val KEY_SHOW_STATUS_BAR = "show_status_bar"
        const val KEY_WORD_WRAP = "word_wrap"
        const val KEY_HIGHLIGHT_CURRENT_LINE = "highlight_current_line"
        const val KEY_SHOW_WHITESPACE = "show_whitespace"
        const val KEY_FONT_SIZE_SP = "font_size_sp"
        const val KEY_FONT_FAMILY = "font_family"
        const val KEY_SYSTEM_DARK_AMOLED = "system_dark_amoled"
        const val KEY_THEME = "theme"
        const val KEY_FULLSCREEN_MODE = "fullscreen_mode"
        const val KEY_TAB_STRIP_ENABLED = "tab_strip_enabled"

        const val KEY_OPEN_IN_VIEW_MODE = "open_in_view_mode"
        const val KEY_HAS_SHOWN_EDIT_HINT = "has_shown_edit_hint"
        const val KEY_HAS_SHOWN_MARKDOWN_HINT = "has_shown_markdown_hint"
        const val KEY_READER_THEME = "reader_theme"
        const val KEY_TAB_WIDTH = "tab_width"
        private const val KEY_SMART_TAB = "smart_tab"
        private const val KEY_SMART_BACKSPACE = "smart_backspace"
        private const val KEY_AUTO_INDENT = "auto_indent"
        private const val KEY_CONTINUE_LISTS = "continue_lists"
        private const val KEY_CLOSE_BRACKETS = "close_brackets"
        private const val KEY_CLOSE_QUOTES = "close_quotes"
        private const val KEY_SMART_LISTS = "smart_lists"
        private const val KEY_OUTDENT_BLANK = "outdent_blank"
        private const val KEY_ALIGN_CONTINUATION = "align_continuation"
        private const val KEY_DELETE_PAIRS = "delete_pairs"
        private const val KEY_SURROUND_SELECTION = "surround_selection"
        private const val KEY_ALIGN_CLOSING = "align_closing"
        const val KEY_USE_SPACES_FOR_TAB = "use_spaces_for_tab"
        private const val KEY_ADB_INSTRUCTIONS = "adb_instructions"
        const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        const val KEY_DEFAULT_ENCODING = "default_encoding"
        const val KEY_DEFAULT_LINE_ENDING = "default_line_ending"
        const val KEY_KEY_ROW_KEYS = "key_row_keys"

        val DEFAULT_KEY_ROW_KEYS = listOf(
            "Tab", "Ctrl", "Alt", "Undo", "Redo", "←", "↑", "↓", "→", "Home", "End", "Del"
        )
        val DEFAULT_KEY_ROW_KEYS_JOINED = DEFAULT_KEY_ROW_KEYS.joinToString(",")

        val DEFAULT_TOOLS = listOf("Move up", "Move down", "Indent", "Outdent", "Duplicate")
        val QUICK_OPTIONS = DEFAULT_TOOLS + listOf("Copy lines", "Insert above", "Insert below", "Join lines",
            "Toggle comment", "Trim line ends", "Change case", "Sort lines", "Remove duplicates", "Tabs and spaces", "Delete lines")
        val ACTION_KEYS = listOf("Find", "Replace", "Go to line", "Markdown Reader", "Toggle word wrap",
            "Toggle bookmark", "Previous tab", "Next tab", "Tab manager")
        val DEFAULT_TOP_ROW = listOf("{", "}", "[", "]", "(", ")", "/", "#")

        val ALL_AVAILABLE_KEYS = listOf(
            "Tab", "Ctrl", "Alt", "Shift", "PgUp", "PgDn", "Undo", "Redo",
            "←", "↑", "↓", "→", "Home", "End", "Del",
            "/", "\\", "|", "{", "}", "[", "]", "(", ")",
            ";", ":", "\"", "'", "<", ">", "=", "+", "-", "_", "*", "&", "!", "?", "#", "$", "%", "@", "~", "`"
        ) + ACTION_KEYS
    }
}
