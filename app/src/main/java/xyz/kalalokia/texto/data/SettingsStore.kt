package xyz.kalalokia.texto.data

import android.content.Context
import android.content.SharedPreferences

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
        get() = storage.getBoolean("indent_guides", false)
        set(value) {
            storage.putBoolean("indent_guides", value)
            notifyChanged()
        }

    var highlightTrailingSpaces: Boolean
        get() = storage.getBoolean("highlight_trailing_spaces", false)
        set(value) {
            storage.putBoolean("highlight_trailing_spaces", value)
            notifyChanged()
        }

    var edgeScrubber: Boolean
        get() = storage.getBoolean("edge_scrubber", true)
        set(value) {
            storage.putBoolean("edge_scrubber", value)
            notifyChanged()
        }

    var scrubberLeft: Boolean
        get() = storage.getBoolean("scrubber_left", false)
        set(value) {
            storage.putBoolean("scrubber_left", value)
            notifyChanged()
        }

    var wrappedLines: WrappedLines
        get() {
            val name = storage.getString("wrapped_lines", WrappedLines.AUTOMATIC.name)
            return WrappedLines.entries.firstOrNull { it.name == name } ?: WrappedLines.AUTOMATIC
        }
        set(value) {
            storage.putString("wrapped_lines", value.name)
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
        get() = storage.getBoolean("gridTabs", false)
        set(value) = storage.putBoolean("gridTabs", value)

    var rememberPosition: Boolean
        get() = storage.getBoolean("rememberPosition", true)
        set(value) = storage.putBoolean("rememberPosition", value)

    var rememberRecents: Boolean
        get() = storage.getBoolean("rememberRecents", true)
        set(value) = storage.putBoolean("rememberRecents", value)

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
        get() = storage.getInt("reader_size", 17).coerceIn(12, 28)
        set(value) = storage.putInt("reader_size", value.coerceIn(12, 28))

    var readerSpacing: ReaderSpacing
        get() = ReaderSpacing.entries.firstOrNull { it.name == storage.getString("reader_spacing", "") }
            ?: ReaderSpacing.COMFORTABLE
        set(value) = storage.putString("reader_spacing", value.name)

    var readerWrap: Boolean
        get() = storage.getBoolean("reader_wrap", false)
        set(value) = storage.putBoolean("reader_wrap", value)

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
        get() = storage.getBoolean("extra_keys_enabled", true)
        set(value) {
            storage.putBoolean("extra_keys_enabled", value)
            notifyChanged()
        }

    var secondRowEnabled: Boolean
        get() = storage.getBoolean("second_row_enabled", false)
        set(value) {
            storage.putBoolean("second_row_enabled", value)
            notifyChanged()
        }

    var quickTools: List<String>
        get() = storage.getString("quick_tools", "").split(",").takeIf {
            it.size == 5 && it.distinct().size == 5 && it.all(QUICK_OPTIONS::contains)
        } ?: DEFAULT_TOOLS
        set(value) {
            storage.putString("quick_tools", value.joinToString(","))
            notifyChanged()
        }

    var topRowKeys: List<String>
        get() = storage.getString("top_row_keys", DEFAULT_TOP_ROW.joinToString(","))
            .takeIf { it.isNotEmpty() }?.split(",").orEmpty()
        set(value) {
            storage.putString("top_row_keys", value.joinToString(","))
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

    companion object {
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
        const val KEY_USE_SPACES_FOR_TAB = "use_spaces_for_tab"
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
            "Toggle comment", "Trim line ends", "Change case", "Sort lines", "Remove duplicates", "Tabs and spaces")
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
