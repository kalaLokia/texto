package xyz.kalalokia.texto.ui

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnNextLayout
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.materialswitch.MaterialSwitch
import kotlin.math.roundToInt
import kotlin.reflect.KMutableProperty0
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.data.WrappedLines
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.data.ReaderPreferences
import xyz.kalalokia.texto.theme.EditorTheme

class SettingsActivity : AppCompatActivity() {

    private enum class Category(val row: Int, val title: Int, val summary: Int, val icon: Int) {
        APPEARANCE(R.id.categoryAppearance, R.string.appearance, R.string.appearance_summary, R.drawable.ic_appearance),
        EDITOR(R.id.categoryEditor, R.string.editor, R.string.editor_summary, R.drawable.ic_editor),
        KEYBOARD(R.id.categoryKeyboard, R.string.keyboard, R.string.keyboard_summary, R.drawable.ic_keyboard),
        TABS(R.id.categoryTabs, R.string.tabs_navigation, R.string.tabs_summary, R.drawable.ic_tabs),
        FILES(R.id.categoryFiles, R.string.files_recovery, R.string.files_summary, R.drawable.ic_files),
        READER(R.id.categoryReader, R.string.markdown_reader, R.string.reader_summary, R.drawable.ic_reader),
        ADVANCED(R.id.categoryAdvanced, R.string.advanced, R.string.advanced_summary, R.drawable.ic_settings),
        ABOUT(R.id.categoryAbout, R.string.about, R.string.about_summary, R.drawable.ic_about)
    }

    private lateinit var settingsStore: SettingsStore
    private lateinit var palette: EditorTheme
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var back: OnBackPressedCallback
    private var category: Category? = null
    private var indexY = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_settings)
        settingsStore = SettingsStore(this)
        scroll = findViewById(R.id.settingsScroll)
        content = findViewById(R.id.settingsContent)
        val root = findViewById<View>(R.id.settingsRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            root.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        findViewById<ImageButton>(R.id.btnSettingsBack).setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        back = onBackPressedDispatcher.addCallback(this, enabled = false) {
            val from = category
            category = null
            render(indexY)
            if (!scroll.isInTouchMode && from != null) findViewById<View>(from.row).requestFocus()
        }
        category = Category.entries.firstOrNull { it.name == savedInstanceState?.getString("category") }
        indexY = savedInstanceState?.getInt("indexY") ?: 0
        render(savedInstanceState?.getInt("pageY") ?: 0)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("category", category?.name)
        outState.putInt("indexY", indexY)
        outState.putInt("pageY", scroll.scrollY)
        super.onSaveInstanceState(outState)
    }

    override fun onRestart() {
        super.onRestart()
        render()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private fun render(y: Int = scroll.scrollY) {
        val page = category
        back.isEnabled = page != null
        palette = EditorTheme.resolve(this, settingsStore.theme, settingsStore.systemDarkAmoled)
        findViewById<View>(R.id.settingsRoot).setBackgroundColor(palette.pageBackground)
        findViewById<View>(R.id.settingsTopBar).setBackgroundColor(palette.surface)
        findViewById<ImageButton>(R.id.btnSettingsBack).setColorFilter(palette.textPrimary)
        findViewById<TextView>(R.id.settingsTitle).apply {
            setText(page?.title ?: R.string.menu_settings)
            setTextColor(palette.textPrimary)
            ViewCompat.setAccessibilityHeading(this, true)
            ViewCompat.setAccessibilityPaneTitle(content, text)
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = palette == EditorTheme.LIGHT
            isAppearanceLightNavigationBars = palette == EditorTheme.LIGHT
        }
        findViewById<ImageButton>(R.id.readerOptions).apply {
            visibility = if (page == Category.READER) View.VISIBLE else View.GONE
            setColorFilter(palette.textPrimary)
            setOnClickListener {
                android.widget.PopupMenu(this@SettingsActivity, it).apply {
                    menu.add(R.string.reader_reset)
                    setOnMenuItemClickListener {
                        settingsStore.readerPreferences = ReaderPreferences()
                        render()
                        true
                    }
                    show()
                }
            }
        }
        content.removeAllViews()
        when (page) {
            null -> Category.entries.chunked(4).forEach { categories ->
                group {
                    for (item in categories) {
                        row(item.row, item.title, item.summary, item.icon) {
                            indexY = scroll.scrollY
                            category = item
                            render(0)
                        }
                    }
                }
            }
            Category.APPEARANCE -> appearance()
            Category.EDITOR -> editor()
            Category.KEYBOARD -> group {
                toggle(R.id.switchExtraKeys, R.string.extra_keys, settingsStore::extraKeysEnabled) { render() }
                val enabled = settingsStore.extraKeysEnabled
                toggle(R.id.switchSecondRow, R.string.second_row, settingsStore::secondRowEnabled) { render() }
                findViewById<View>(R.id.switchSecondRow).isEnabled = enabled
                if (settingsStore.secondRowEnabled) {
                    row(R.id.rowTopKeyCustomizer, R.string.top_keys) {
                        startActivity(Intent(this@SettingsActivity, KeyRowCustomizerActivity::class.java)
                            .putExtra(KeyRowCustomizerActivity.TOP_ROW, true))
                    }.apply {
                        isEnabled = enabled
                        alpha = if (enabled) 1f else 0.45f
                    }
                }
                row(R.id.quickTools, R.string.quickTools) {
                    startActivity(Intent(this@SettingsActivity, KeyRowCustomizerActivity::class.java)
                        .putExtra(KeyRowCustomizerActivity.TOOLS, true))
                }
                row(R.id.hardwareShortcuts, R.string.hardwareShortcuts) {
                    showShortcuts(this@SettingsActivity, palette)
                }
                row(R.id.rowKeyRowCustomizer, R.string.main_keys, R.string.keyboard_modifiers) {
                    startActivity(Intent(this@SettingsActivity, KeyRowCustomizerActivity::class.java))
                }.apply {
                    isEnabled = enabled
                    alpha = if (enabled) 1f else 0.45f
                }
            }
            Category.TABS -> {
                group {
                    toggle(R.id.switchTabStrip, R.string.show_tab_strip, settingsStore::tabStripEnabled)
                    toggle(R.id.switchGrid, R.string.grid_tabs, settingsStore::gridTabs)
                    toggle(R.id.switchEdgeScrubber, R.string.edge_scrubber, settingsStore::edgeScrubber)
                    val sides = resources.getStringArray(R.array.scrubber_sides)
                    val side = if (settingsStore.scrubberLeft) 1 else 0
                    choice(R.id.rowScrubberSide, R.string.scrubber_side, R.id.scrubberSideValue, sides[side]) {
                        AlertDialog.Builder(this@SettingsActivity)
                            .setTitle(R.string.scrubber_side)
                            .setSingleChoiceItems(sides, side) { dialog, which ->
                                settingsStore.scrubberLeft = which == 1
                                dialog.dismiss()
                                render()
                            }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                    }
                    val labels = resources.getStringArray(R.array.wrapped_line_choices)
                    val selected = settingsStore.wrappedLines.ordinal
                    choice(R.id.rowWrappedLines, R.string.wrapped_lines, R.id.wrappedLinesValue, labels[selected]) {
                        AlertDialog.Builder(this@SettingsActivity)
                            .setTitle(R.string.wrapped_lines)
                            .setSingleChoiceItems(labels, selected) { dialog, which ->
                                settingsStore.wrappedLines = WrappedLines.entries[which]
                                dialog.dismiss()
                                render()
                            }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                    }
                }
                note(R.string.swipe_tip)
            }
            Category.FILES -> {
                group { toggle(R.id.switchOpenInViewMode, R.string.open_in_view, settingsStore::openInViewMode) }
                note(R.string.open_explanation)
                group {
                    toggle(R.id.switchPositions, R.string.remember_positions, settingsStore::rememberPosition)
                    toggle(R.id.switchHistory, R.string.remember_history, settingsStore::rememberRecents)
                    row(R.id.clearHistory, R.string.clear_history) {
                        val history = xyz.kalalokia.texto.data.RecentFilesStore(this@SettingsActivity)
                        AlertDialog.Builder(this@SettingsActivity)
                            .setTitle("Clear history (${history.getRecentFiles().size})?")
                            .setMessage("Remove recent files and positions. Source files, open tabs and private drafts are unaffected.")
                            .setPositiveButton("Clear") { _, _ -> history.clear() }
                            .setNegativeButton("Cancel", null).show()
                    }
                }
                group(R.string.new_documents) {
                    choice(R.id.rowDefaultEncoding, R.string.default_encoding, R.id.defaultEncodingValue,
                        settingsStore.defaultEncoding) { chooseDefaultEncoding() }
                    choice(R.id.rowDefaultEnding, R.string.default_ending, R.id.defaultEndingValue,
                        settingsStore.defaultLineEnding) { chooseDefaultEnding() }
                }
                heading(R.string.private_drafts)
                note(R.string.draft_explanation)
            }
            Category.READER -> reader()
            Category.ADVANCED -> {
                group(R.string.display) {
                    toggle(R.id.switchFullscreen, R.string.fullscreen, settingsStore::fullscreenMode)
                    toggle(R.id.switchKeepScreenOn, R.string.keep_screen_on, settingsStore::keepScreenOn)
                }
                note(R.string.battery_notice)
                group(R.string.integration) {
                    row(R.id.rowTerminalCli, R.string.terminal_cli, R.string.terminal_summary, click = ::showTerminalCliDialog)
                }
            }
            Category.ABOUT -> about()
        }
        scroll.doOnNextLayout { scroll.scrollTo(0, y) }
    }

    private fun reader() {
        val appearance = ReaderAppearance(this, settingsStore, palette, palette) { render() }
        val prefs = settingsStore.readerPreferences
        val theme = prefs.theme?.let { EditorTheme.resolve(this, it) } ?: palette
        val sample = LinearLayout(this).apply {
            id = R.id.readerSample
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(12))
            setBackgroundColor(theme.editorBackground)
        }
        fun line(value: String, scale: Float = 1f, color: Int = theme.textPrimary) =
            TextView(this).apply {
                text = value
                textSize = prefs.size * scale
                setTextColor(color)
                setLineSpacing(0f, prefs.spacing.multiplier)
                sample.addView(this)
            }
        line("On the trail", 1.55f).setTypeface(null, android.graphics.Typeface.BOLD)
        line("The path follows the river through a grove of silver birches.")
        line("Trail map", color = theme.accent).paint.isUnderlineText = true
        line("Take the quieter path.", color = theme.textSecondary).apply {
            setPadding(dp(12), 0, 0, 0)
            background = android.graphics.drawable.ClipDrawable(
                theme.outline.toDrawable(), Gravity.START,
                android.graphics.drawable.ClipDrawable.HORIZONTAL
            ).apply { level = 100 }
        }
        content.addView(sample)
        group(R.string.reading) {
            choice(R.id.rowReaderTheme, R.string.theme, R.id.tvReaderThemeValue,
                if (prefs.theme == null) getString(R.string.follow_editor) else theme.displayName) {
                appearance.show(inReader = false)
            }
            addRow(appearance.sizeRow())
            choice(R.id.readerSpacing, R.string.line_spacing, R.id.readerSpacingValue,
                prefs.spacing.label) { appearance.spacing() }
        }
        group(R.string.code_blocks) {
            toggle(R.id.readerWrap, R.string.wrap_long_lines, settingsStore::readerWrap)
        }
    }

    private fun appearance() {
        val follow = settingsStore.theme.uppercase() in setOf("FOLLOW_SYSTEM", "SYSTEM")
        val name = if (follow) getString(R.string.follow_system, palette.displayName) else palette.displayName
        group {
            choice(R.id.rowTheme, R.string.theme, R.id.tvThemeValue, name) { showThemeDialog() }
            if (follow) toggle(R.id.switchSystemDarkAmoled, R.string.system_amoled, settingsStore::systemDarkAmoled) {
                render()
            }
        }
        group {
            choice(R.id.rowFontFamily, R.string.font_family, R.id.tvFontFamilyValue, settingsStore.fontFamily,
                ::showFontFamilyDialog)
            choice(R.id.rowFontSize, R.string.font_size, R.id.tvFontSizeValue,
                getString(R.string.font_sp, settingsStore.fontSizeSp.toInt()), ::showFontSizeDialog)
        }
    }

    private fun editor() {
        group(R.string.display) {
            toggle(R.id.switchLineNumbers, R.string.menu_line_numbers, settingsStore::showLineNumbers)
            toggle(R.id.switchWordWrap, R.string.menu_word_wrap, settingsStore::wordWrap)
            toggle(R.id.switchHighlightCurrentLine, R.string.highlight_line, settingsStore::highlightCurrentLine)
            toggle(R.id.switchShowWhitespace, R.string.whitespace, settingsStore::showWhitespace)
            toggle(R.id.switchTrailingSpaces, R.string.highlight_trailing_spaces, settingsStore::highlightTrailingSpaces)
            toggle(R.id.switchIndentGuides, R.string.indent_guides, settingsStore::indentGuides)
            toggle(R.id.switchStatusBar, R.string.status_bar, settingsStore::showStatusBar)
        }
        group(R.string.indentation) {
            choice(R.id.rowTabWidth, R.string.tab_width, R.id.tvTabWidthValue, settingsStore.tabWidth.toString(),
                ::showTabWidthDialog)
            toggle(R.id.switchUseSpaces, R.string.use_spaces, settingsStore::useSpacesForTab)
        }
    }

    private fun about() {
        val info = packageManager.getPackageInfo(packageName, 0)
        val build = androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info)
        note(R.string.app_name).apply {
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(palette.textPrimary)
        }
        note(R.string.version_build, info.versionName.orEmpty(), build).gravity = Gravity.CENTER
        note(R.string.about_description).setTextColor(palette.textPrimary)
        note(R.string.draft_explanation)
        note(R.string.developer_credit).apply {
            id = R.id.tvSettingsSignature
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.ITALIC)
        }
    }

    private fun note(label: Int, vararg args: Any): TextView = TextView(this).apply {
        text = getString(label, *args)
        textSize = 14f
        setTextColor(palette.textSecondary)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        content.addView(this, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    }

    private fun heading(label: Int) {
        note(label).apply {
            setTextColor(palette.accent)
            ViewCompat.setAccessibilityHeading(this, true)
        }
    }

    private fun group(label: Int? = null, rows: LinearLayout.() -> Unit) {
        if (content.childCount > 0) content.addView(View(this), 1, dp(16))
        if (label != null) heading(label)
        val group = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(palette.surfacePopup)
            }
            clipToOutline = true
            rows()
        }
        content.addView(group)
    }

    private fun LinearLayout.addRow(view: View) {
        if (childCount > 0) {
            val divider = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
            divider.marginStart = dp(if (category == null) 56 else 16)
            divider.marginEnd = dp(16)
            addView(View(context).apply { setBackgroundColor(palette.outline) }, divider)
        }
        addView(view)
    }

    private fun LinearLayout.row(
        id: Int, label: Int, summary: Int? = null, icon: Int? = null, click: () -> Unit
    ): View {
        val view = layoutInflater.inflate(R.layout.settings_row, this, false)
        view.id = id
        view.findViewById<TextView>(R.id.settingName).apply {
            setText(label)
            setTextColor(palette.textPrimary)
        }
        if (summary != null) view.findViewById<TextView>(R.id.settingSummary).apply {
            visibility = View.VISIBLE
            setText(summary)
            setTextColor(palette.textSecondary)
        }
        if (icon != null) view.findViewById<ImageView>(R.id.settingIcon).apply {
            visibility = View.VISIBLE
            setImageResource(icon)
            setColorFilter(palette.textPrimary)
        }
        view.findViewById<ImageView>(R.id.settingChevron).setColorFilter(palette.textSecondary)
        view.setOnClickListener { click() }
        addRow(view)
        return view
    }

    private fun LinearLayout.choice(id: Int, label: Int, valueId: Int, value: String, click: () -> Unit) {
        val row = row(id, label, click = click)
        row.findViewById<View>(R.id.settingChevron).visibility = View.GONE
        row.findViewById<TextView>(R.id.settingValue).apply {
            this.id = valueId
            text = value
            visibility = View.VISIBLE
            setTextColor(palette.textSecondary)
        }
    }

    private fun LinearLayout.toggle(
        id: Int, label: Int, preference: KMutableProperty0<Boolean>, changed: () -> Unit = {}
    ) {
        val toggle = layoutInflater.inflate(R.layout.settings_switch, this, false) as MaterialSwitch
        toggle.id = id
        toggle.setText(label)
        toggle.bindSetting(preference, palette, changed)
        addRow(toggle)
    }

    private fun showTerminalCliDialog() {
        val script = """
INSTALL_PATH="${'$'}{PREFIX:-/data/local/tmp}/bin/texto"
[ ! -d "${'$'}{PREFIX:-/data/local/tmp}/bin" ] && INSTALL_PATH="${'$'}{PREFIX:-/data/local/tmp}/texto"

cat << 'EOF' > "${'$'}INSTALL_PATH"
#!/bin/sh
# 'texto' CLI - Universal launcher for Android terminals & Termux
if [ ${'$'}# -eq 0 ]; then
  am start -n xyz.kalalokia.texto/.ui.MainActivity > /dev/null 2>&1
  exit 0
fi
for arg in "${'$'}@"; do
  if [ "${'$'}arg" = "." ]; then
    am start -a android.intent.action.VIEW -d "file://${'$'}(pwd)" -t "text/*" -n xyz.kalalokia.texto/.ui.MainActivity > /dev/null 2>&1
    continue
  fi
  TARGET=${'$'}(realpath "${'$'}arg" 2>/dev/null || echo "${'$'}(pwd)/${'$'}arg")
  if [ -d "${'$'}TARGET" ]; then
    am start -a android.intent.action.VIEW -d "file://${'$'}TARGET" -t "text/*" -n xyz.kalalokia.texto/.ui.MainActivity > /dev/null 2>&1
  else
    [ ! -e "${'$'}TARGET" ] && touch "${'$'}TARGET" 2>/dev/null
    which termux-open >/dev/null 2>&1 && termux-open --send "${'$'}TARGET" 2>/dev/null || \
    am start -a android.intent.action.VIEW -d "file://${'$'}TARGET" -t "text/*" -n xyz.kalalokia.texto/.ui.MainActivity > /dev/null 2>&1
  fi
done
EOF
chmod +x "${'$'}INSTALL_PATH"
[ -z "${'$'}PREFIX" ] && alias texto="${'$'}INSTALL_PATH"
        """.trimIndent()

        val message = """
Run 'texto' from any terminal (Termux, ADB, or local shell)!

Commands:
• texto <file>     Open or create file
• texto .          Open text files in current directory
• texto            Open Texto app

Installation:
• Termux: Tap 'Copy Script', paste, and hit Enter (installs to ${'$'}PREFIX/bin/texto).
• Standard Terminal / ADB: Tap 'Copy Script', paste, and hit Enter (installs to /data/local/tmp/texto with an alias).
        """.trimIndent()

        AlertDialog.Builder(this)
            .setTitle("Terminal CLI (Termux & ADB)")
            .setMessage(message)
            .setPositiveButton("Copy Script") { _, _ ->
                val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("texto CLI setup", script))
                android.widget.Toast.makeText(this, "CLI setup script copied to clipboard", android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showFontSizeDialog() {
        val sizes = arrayOf(10f, 12f, 14f, 16f, 18f, 20f, 24f)
        val display = sizes.map { "${it.toInt()} sp" }.toTypedArray()
        val currentIdx = sizes.indexOfFirst { it == settingsStore.fontSizeSp }.coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Font size")
            .setSingleChoiceItems(display, currentIdx) { dialog, which ->
                settingsStore.fontSizeSp = sizes[which]
                render()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun chooseDefaultEncoding() {
        val dialog = BottomSheetDialog(this)
        val content = layoutInflater.inflate(R.layout.sheet_encoding, null)
        dialog.setContentView(content)
        content.findViewById<View>(R.id.segEncodingMode).visibility = View.GONE
        content.findViewById<View>(R.id.btnApplyEncoding).visibility = View.GONE
        content.findViewById<TextView>(R.id.tvEncodingHelper).setText(R.string.new_documents)
        for ((name, row, check) in encodingOptions) {
            content.findViewById<View>(check).visibility =
                if (name == settingsStore.defaultEncoding) View.VISIBLE else View.GONE
            content.findViewById<View>(row).setOnClickListener {
                settingsStore.defaultEncoding = name
                dialog.dismiss()
                render()
            }
        }
        dialog.show()
    }

    private fun chooseDefaultEnding() {
        val content = layoutInflater.inflate(R.layout.sheet_line_ending, null)
        val popup = android.widget.PopupWindow(content, dp(252), android.view.ViewGroup.LayoutParams.WRAP_CONTENT, true)
        popup.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        popup.isOutsideTouchable = true
        for ((name, row, check) in endingOptions) {
            content.findViewById<View>(check).visibility =
                if (name == settingsStore.defaultLineEnding) View.VISIBLE else View.GONE
            content.findViewById<View>(row).setOnClickListener {
                settingsStore.defaultLineEnding = name
                popup.dismiss()
                render()
            }
        }
        popup.showAsDropDown(findViewById(R.id.rowDefaultEnding), 0, 0, Gravity.END)
    }

    private fun showFontFamilyDialog() {
        val families = arrayOf("Monospace", "Sans-Serif", "Serif")
        val currentIdx = families.indexOfFirst { it.equals(settingsStore.fontFamily, ignoreCase = true) }.coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Font family")
            .setSingleChoiceItems(families, currentIdx) { dialog, which ->
                settingsStore.fontFamily = families[which]
                render()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showThemeDialog() {
        val follow = "FOLLOW_SYSTEM"
        val current = settingsStore.theme.uppercase().let { if (it == "SYSTEM") follow else it }
        val sheet = BottomSheetDialog(this)
        val options = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.surfacePopup)
        }
        val density = resources.displayMetrics.density
        for (id in listOf(follow, "LIGHT", "DARK", "AMOLED")) {
            val sample = EditorTheme.resolve(this, id, settingsStore.systemDarkAmoled)
            val row = layoutInflater.inflate(R.layout.item_sheet_pick, options, false)
            row.minimumHeight = (52 * density).toInt()
            row.layoutParams.height = LinearLayout.LayoutParams.WRAP_CONTENT
            row.isSelected = current == id
            row.findViewById<TextView>(R.id.tvOptionTitle).apply {
                text = when (id) {
                    "FOLLOW_SYSTEM" -> getString(R.string.follow_system, sample.displayName)
                    else -> sample.displayName
                }
                setTextColor(palette.textPrimary)
                val swatch = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(sample.backgroundColor)
                    setStroke((2 * density).toInt(), sample.accent)
                    setSize((24 * density).toInt(), (24 * density).toInt())
                }
                compoundDrawablePadding = (12 * density).toInt()
                setCompoundDrawablesRelativeWithIntrinsicBounds(swatch, null, null, null)
            }
            row.findViewById<ImageView>(R.id.ivOptionCheck).apply {
                visibility = if (current == id) View.VISIBLE else View.INVISIBLE
                setColorFilter(palette.accent)
            }
            row.setOnClickListener {
                settingsStore.theme = id
                render()
                sheet.dismiss()
            }
            options.addView(row)
        }
        sheet.setContentView(ScrollView(this).apply { addView(options) })
        sheet.setTitle("Theme")
        sheet.show()
    }

    private fun showTabWidthDialog() {
        val widths = arrayOf(2, 4, 8)
        val display = arrayOf("2 spaces", "4 spaces", "8 spaces")
        val currentIdx = widths.indexOfFirst { it == settingsStore.tabWidth }.coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Tab width")
            .setSingleChoiceItems(display, currentIdx) { dialog, which ->
                settingsStore.tabWidth = widths[which]
                render()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
