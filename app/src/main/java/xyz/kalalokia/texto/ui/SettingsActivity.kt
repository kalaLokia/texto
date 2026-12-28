package xyz.kalalokia.texto.ui

import androidx.core.graphics.drawable.toDrawable
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.EditText
import androidx.core.animation.doOnEnd
import androidx.core.view.isNotEmpty
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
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
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnNextLayout
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.materialswitch.MaterialSwitch
import kotlin.math.roundToInt
import kotlin.reflect.KMutableProperty0
import xyz.kalalokia.texto.editor.ExtraKeyRow
import xyz.kalalokia.texto.data.SettingsStore.ResetScope
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.data.WrappedLines
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.ui.SettingsCategory as Category
import xyz.kalalokia.texto.theme.EditorTheme

class SettingsActivity : AppCompatActivity() {

    private lateinit var settingsStore: SettingsStore
    private lateinit var palette: EditorTheme
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var back: OnBackPressedCallback
    private var category: Category? = null
    private var indexY = 0

    private lateinit var pane: ScrollView
    private lateinit var field: EditText
    private val wide get() = resources.configuration.screenWidthDp >= 720
    private var searching = false
    private var resultsY = 0
    private var searchOrigin: Category? = null
    private var originY = 0
    private var generation = 0

    internal var choiceDialog: AlertDialog? = null
        private set
    internal var endingPopup: android.widget.PopupWindow? = null
        private set

    private fun AlertDialog.Builder.showChoice() {
        choiceDialog?.dismiss()
        val dialog = create()
        choiceDialog = dialog
        dialog.setOnDismissListener { if (choiceDialog === dialog) choiceDialog = null }
        dialog.show()
    }

    private var draftDialog: AlertDialog? = null
    internal var currentSheet: BottomSheetDialog? = null
        private set
    private val recovery get() = FileFeedback.editor(intent)?.recoveryStatus?.value

    private fun bindRecovery(row: View) {
        val current = recovery
        val failed = current?.state?.failure != null
        val unavailable = current == null && intent.hasExtra(FileFeedback.SESSION)
        row.findViewById<TextView>(R.id.settingSummary).apply {
            isVisible = failed
            setText(R.string.draft_details)
            setTextColor(palette.accent)
        }
        row.findViewById<TextView>(R.id.settingValue).apply {
            isVisible = true
            setText(when {
                unavailable -> R.string.draft_unavailable
                failed -> R.string.draft_warning
                else -> R.string.draft_automatic
            })
            setTextColor(if (failed) palette.warning else palette.textSecondary)
        }
    }

    private fun showRecovery() {
        val current = recovery
        val builder = AlertDialog.Builder(this).setTitle(R.string.private_drafts)
        if (current?.state?.failure != null) {
            builder.setMessage(current.details)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.draft_retry) { _, _ ->
                    FileFeedback.editor(intent)?.retry(current.id)
                }
        } else {
            val last = current?.let { "\n\n${it.title}\n${it.last}" }.orEmpty()
            builder.setMessage(getString(R.string.draft_help) + last)
                .setPositiveButton(android.R.string.ok, null)
        }
        draftDialog = builder.show()
    }

    private fun newSheet(): BottomSheetDialog {
        currentSheet?.dismiss()
        val sheet = BottomSheetDialog(this)
        currentSheet = sheet
        sheet.setOnDismissListener { if (currentSheet === sheet) currentSheet = null }
        return sheet
    }

    override fun onDestroy() {
        choiceDialog?.dismiss()
        endingPopup?.dismiss()
        currentSheet?.dismiss()
        draftDialog?.dismiss()
        super.onDestroy()
    }

    private fun indexPosition() = when {
        searching -> indexY
        wide -> pane.scrollY
        category == null -> scroll.scrollY
        else -> indexY
    }

    private fun setupSearch(state: Bundle?) {
        pane = findViewById(R.id.categoryPane)
        field = findViewById(R.id.settingsQuery)
        searching = state?.getBoolean("search") == true
        resultsY = state?.getInt("resultsY") ?: 0
        originY = state?.getInt("originY") ?: 0
        searchOrigin = Category.entries.firstOrNull { it.name == state?.getString("origin") }
        field.setText(state?.getString("query").orEmpty())
        field.setSelection(field.length())
        field.doAfterTextChanged {
            if (searching && category == null) {
                generation++
                findViewById<View>(R.id.settingsClear).isVisible = field.length() > 0
                content.removeAllViews()
                showResults()
                scroll.scrollTo(0, 0)
            }
        }
        findViewById<View>(R.id.settingsClear).setOnClickListener {
            field.text.clear()
            focusSearch()
        }
        findViewById<View>(R.id.settingsSearch).setOnClickListener {
            indexY = indexPosition()
            searchOrigin = category
            originY = scroll.scrollY
            category = null
            searching = true
            render(0)
            focusSearch()
        }
        field.setOnEditorActionListener { _, _, _ ->
            hideKeyboard()
            true
        }
    }

    private fun focusSearch() {
        field.requestFocus()
        field.post {
            if (field.isShown) WindowCompat.getInsetsController(window, field).show(WindowInsetsCompat.Type.ime())
        }
    }

    private fun hideKeyboard() {
        WindowCompat.getInsetsController(window, field).hide(WindowInsetsCompat.Type.ime())
    }

    private fun renderSearchBar(results: Boolean) {
        val box = findViewById<View>(R.id.settingsSearchBox)
        box.isVisible = results
        findViewById<View>(R.id.settingsTitle).isVisible = !results
        findViewById<ImageButton>(R.id.settingsSearch).apply {
            isVisible = !searching && (wide || category == null)
            setColorFilter(palette.textPrimary)
        }
        val clear = findViewById<ImageButton>(R.id.settingsClear)
        clear.isVisible = results && field.length() > 0
        if (!results) return
        field.setTextColor(palette.textPrimary)
        field.setHintTextColor(palette.textSecondary)
        box.background = GradientDrawable().apply {
            cornerRadius = dp(24).toFloat()
            setColor(palette.surfacePopup)
        }
        clear.background = android.graphics.drawable.InsetDrawable(GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(palette.textSecondary)
        }, dp(11))
        clear.setColorFilter(palette.surface)
    }

    private fun showResults() {
        val matches = SettingsSearch.results(field.text.toString()) { getString(it) }
        if (matches.isEmpty()) {
            heading(R.string.settings_empty)
            note(R.string.settings_retry)
            return
        }
        group {
            matches.forEach { entry ->
                val result = row(View.NO_ID, entry.label) {
                    resultsY = scroll.scrollY
                    hideKeyboard()
                    field.clearFocus()
                    category = entry.category
                    render(0, entry.target)
                }
                result.tag = entry.target
                result.findViewById<TextView>(R.id.settingSummary).apply {
                    isVisible = true
                    setTextColor(palette.textSecondary)
                    val path = listOfNotNull(entry.category.title, entry.section)
                        .joinToString(" › ") { getString(it) }
                    text = listOfNotNull(path, currentValue(entry)).joinToString(" · ")
                }
            }
        }
    }

    private fun currentValue(entry: SettingEntry): String? {
        val value = entry.value(settingsStore)
        return when (entry.target) {
            R.id.rowTheme -> if (settingsStore.theme.uppercase() in setOf("FOLLOW_SYSTEM", "SYSTEM"))
                getString(R.string.follow_system, palette.displayName) else palette.displayName
            R.id.rowReaderTheme -> settingsStore.readerTheme?.let { EditorTheme.resolve(this, it).displayName }
                ?: getString(R.string.follow_editor)
            R.id.privateDrafts -> getString(R.string.draft_explanation)
            R.id.rowWrappedLines -> resources.getStringArray(R.array.wrapped_line_choices)[settingsStore.wrappedLines.ordinal]
            else -> if (value is Boolean) getString(if (value) R.string.setting_on else R.string.setting_off)
                else value?.toString()
        }
    }

    private fun reveal(id: Int) {
        val target = content.findViewById<View>(id) ?: return
        val rect = android.graphics.Rect()
        target.getDrawingRect(rect)
        content.offsetDescendantRectToMyCoords(target, rect)
        scroll.scrollTo(0, (rect.centerY() - scroll.height / 2).coerceAtLeast(0))
        val glow = 0x44B39DDB.toInt().toDrawable()
        glow.setBounds(0, 0, target.width, target.height)
        target.overlay.add(glow)
        android.animation.ObjectAnimator.ofInt(glow, "alpha", 68, 0).apply {
            duration = 1500
            doOnEnd { target.overlay.remove(glow) }
            start()
        }
    }

    private fun index(list: LinearLayout, selected: Category?) {
        Category.entries.chunked(4).forEach { categories ->
            group(parent = list) {
                for (item in categories) {
                    val control = row(item.row, item.title, item.summary, item.icon) {
                        indexY = indexPosition()
                        category = item
                        render(0)
                    }
                    if (item == selected) {
                        control.isSelected = true
                        control.setBackgroundColor(palette.accentBg)
                    }
                }
            }
        }
    }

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
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            root.setPadding(bars.left, bars.top, bars.right, maxOf(ime.bottom, bars.bottom))
            insets
        }
        findViewById<ImageButton>(R.id.btnSettingsBack).setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        back = onBackPressedDispatcher.addCallback(this, enabled = false) {
            if (searching) {
                if (category != null) {
                    category = null
                    render(resultsY)
                } else {
                    hideKeyboard()
                    searching = false
                    field.text.clear()
                    category = searchOrigin
                    render(if (wide) originY else indexY)
                }
                return@addCallback
            }
            val from = category
            category = null
            render(if (wide) 0 else indexY)
            if (!scroll.isInTouchMode && from != null) findViewById<View>(from.row).requestFocus()
        }
        category = Category.entries.firstOrNull { it.name == savedInstanceState?.getString("category") }
        indexY = savedInstanceState?.getInt("indexY") ?: 0
        setupSearch(savedInstanceState)
        val savedPage = savedInstanceState?.getInt("pageY") ?: 0
        render(if (!wide && category == null && !searching) indexY else savedPage)
        FileFeedback.editor(intent)?.recoveryStatus?.observe(this) {
            draftDialog?.dismiss()
            content.findViewById<View>(R.id.privateDrafts)?.let(::bindRecovery)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("category", category?.name)
        outState.putInt("indexY", indexPosition())
        outState.putBoolean("search", searching)
        outState.putString("query", field.text.toString())
        outState.putInt("resultsY", resultsY)
        outState.putString("origin", searchOrigin?.name)
        outState.putInt("originY", originY)
        outState.putInt("pageY", scroll.scrollY)
        super.onSaveInstanceState(outState)
    }

    override fun onRestart() {
        super.onRestart()
        render()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private fun render(y: Int = scroll.scrollY, target: Int? = null) {
        val request = ++generation
        val results = searching && category == null
        val split = wide && !searching
        val page = category ?: if (split) Category.APPEARANCE else null
        back.isEnabled = category != null || searching
        palette = EditorTheme.resolve(this, settingsStore.theme, settingsStore.systemDarkAmoled)
        findViewById<View>(R.id.settingsRoot).setBackgroundColor(palette.pageBackground)
        findViewById<View>(R.id.settingsTopBar).setBackgroundColor(palette.surface)
        findViewById<ImageButton>(R.id.btnSettingsBack).setColorFilter(palette.textPrimary)
        findViewById<TextView>(R.id.settingsTitle).apply {
            setText(if (results) R.string.settings_search else page?.title ?: R.string.menu_settings)
            setTextColor(palette.textPrimary)
            ViewCompat.setAccessibilityHeading(this, true)
            ViewCompat.setAccessibilityPaneTitle(content, text)
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = palette == EditorTheme.LIGHT
            isAppearanceLightNavigationBars = palette == EditorTheme.LIGHT
        }
        findViewById<ImageButton>(R.id.settingsOptions).apply {
            val scope = page?.reset
            visibility = if (scope != null) View.VISIBLE else View.GONE
            if (scope == null) return@apply
            contentDescription = getString(R.string.category_options, getString(page.title))
            setColorFilter(palette.textPrimary)
            setOnClickListener {
                android.widget.PopupMenu(this@SettingsActivity, it).apply {
                    menu.add(R.string.settings_reset)
                    setOnMenuItemClickListener {
                        AlertDialog.Builder(this@SettingsActivity)
                            .setTitle(getString(R.string.reset_category, getString(page.title)))
                            .setMessage(when (scope) {
                                ResetScope.APPEARANCE -> R.string.reset_appearance
                                ResetScope.EDITOR -> R.string.reset_editor
                                ResetScope.KEYBOARD -> R.string.reset_keyboard
                                ResetScope.TABS -> R.string.reset_tabs
                                ResetScope.FILES -> R.string.reset_files
                                ResetScope.READER -> R.string.reset_reader
                                ResetScope.ADVANCED -> R.string.reset_advanced
                            })
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.reset_confirm) { _, _ ->
                                settingsStore.reset(scope)
                                render()
                            }
                            .showChoice()
                        true
                    }
                    show()
                }
            }
        }
        renderSearchBar(results)
        val list = findViewById<LinearLayout>(R.id.categoryList)
        val paneY = if (pane.isVisible && split) pane.scrollY else indexY
        pane.isVisible = split
        list.removeAllViews()
        content.removeAllViews()
        scroll.isFillViewport = page == Category.ABOUT
        if (split) {
            index(list, page)
            pane.doOnNextLayout { if (generation == request) pane.scrollTo(0, paneY) }
        }
        when (page) {
            null -> if (results) showResults() else index(content, null)
            Category.APPEARANCE -> appearance()
            Category.EDITOR -> editor()
            Category.KEYBOARD -> keyboard()
            Category.TABS -> {
                group {
                    toggle(R.id.switchTabStrip, R.string.show_tab_strip, settingsStore::tabStripEnabled)
                    addRow(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(TextView(context).apply {
                            setText(R.string.grid_tabs)
                            setTextColor(palette.textPrimary)
                            textSize = 16f
                            setPadding(dp(16), dp(12), dp(16), 0)
                        })
                        addView(layoutChoices())
                    })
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
                            .showChoice()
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
                            .showChoice()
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
                            .setNegativeButton("Cancel", null).showChoice()
                    }
                }
                group(R.string.new_documents) {
                    choice(R.id.rowDefaultEncoding, R.string.default_encoding, R.id.defaultEncodingValue,
                        settingsStore.defaultEncoding) { chooseDefaultEncoding() }
                    choice(R.id.rowDefaultEnding, R.string.default_ending, R.id.defaultEndingValue,
                        settingsStore.defaultLineEnding) { chooseDefaultEnding() }
                }
                group(R.string.draft_recovery) {
                    bindRecovery(row(R.id.privateDrafts, R.string.private_drafts, click = ::showRecovery))
                }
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
                    row(R.id.rowTerminalCli, R.string.terminal_cli, R.string.terminal_summary) {
                        startActivity(Intent(this@SettingsActivity, OfflineHelpActivity::class.java))
                    }
                }
                group {
                    row(R.id.rowTips, R.string.tips_title, R.string.tips_summary) {
                        startActivity(Intent(this@SettingsActivity, OfflineHelpActivity::class.java)
                            .putExtra(OfflineHelpActivity.TIPS, true))
                    }
                }
            }
            Category.ABOUT -> about()
        }
        scroll.doOnNextLayout {
            if (generation != request) return@doOnNextLayout
            if (target != null) reveal(target) else scroll.scrollTo(0, y)
        }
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
        val sample = editorSample(settingsStore, palette)
        content.addView(sample)
        group { addRow(editorSizeRow(settingsStore, palette, sample)) }
        val follow = settingsStore.theme.uppercase() in setOf("FOLLOW_SYSTEM", "SYSTEM")
        val name = if (follow) getString(R.string.follow_system, palette.displayName) else palette.displayName
        group {
            choice(R.id.rowTheme, R.string.theme, R.id.tvThemeValue, name) { showThemeDialog() }
            if (follow || searching) toggle(R.id.switchSystemDarkAmoled, R.string.system_amoled, settingsStore::systemDarkAmoled) {
                render()
            }
            if (!follow && searching) findViewById<View>(R.id.switchSystemDarkAmoled).isEnabled = false
        }
        group {
            choice(R.id.rowFontFamily, R.string.font_family, R.id.tvFontFamilyValue, settingsStore.fontFamily,
                ::showFontFamilyDialog)
        }
    }

    private fun keyboard() {
        val enabled = settingsStore.extraKeysEnabled
        fun previewRow(rowId: Int, keys: List<String>, label: Int) {
            content.addView(ExtraKeyRow(this).apply {
                id = rowId
                preview = true
                contentDescription = getString(label) + ", " + keys.joinToString()
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                // Announce the row once. Its buttons are illustrations, not actions.
                descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                getChildAt(0).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                configureKeys(keys)
                applyPalette(palette)
                alpha = if (enabled) 1f else 0.45f
            }, -1, dp(48))
        }
        if (settingsStore.secondRowEnabled) previewRow(R.id.upperPreview, settingsStore.topRowKeys, R.string.top_keys)
        previewRow(R.id.keyPreview, settingsStore.keyRowKeys, R.string.main_keys)
        group(R.string.key_layout) {
            toggle(R.id.switchExtraKeys, R.string.extra_keys, settingsStore::extraKeysEnabled) { render() }
            toggle(R.id.switchSecondRow, R.string.second_row, settingsStore::secondRowEnabled) { render() }
            row(R.id.rowKeyRowCustomizer, R.string.key_order, R.string.keyboard_modifiers) {
                startActivity(Intent(this@SettingsActivity, KeyRowCustomizerActivity::class.java))
            }
            row(R.id.addKeys, R.string.add_keys) {
                showAddKeys(settingsStore, palette) { render() }
            }
            for (id in listOf(R.id.switchSecondRow, R.id.rowKeyRowCustomizer, R.id.addKeys)) {
                findViewById<View>(id).apply {
                    isEnabled = enabled
                    alpha = if (enabled) 1f else 0.45f
                }
            }
        }
        group(R.string.tools_shortcuts) {
            row(R.id.quickTools, R.string.quickTools) {
                startActivity(Intent(this@SettingsActivity, KeyRowCustomizerActivity::class.java)
                    .putExtra(KeyRowCustomizerActivity.TOOLS, true))
            }
            row(R.id.hardwareShortcuts, R.string.hardwareShortcuts) {
                showShortcuts(newSheet(), palette)
            }
        }
    }

    private fun editor() {
        content.addView(editorSample(settingsStore, palette))
        group(R.string.display) {
            toggle(R.id.switchLineNumbers, R.string.menu_line_numbers, settingsStore::showLineNumbers) { render() }
            toggle(R.id.switchWordWrap, R.string.menu_word_wrap, settingsStore::wordWrap) { render() }
            toggle(R.id.switchHighlightCurrentLine, R.string.highlight_line, settingsStore::highlightCurrentLine) { render() }
            toggle(R.id.switchShowWhitespace, R.string.whitespace, settingsStore::showWhitespace) { render() }
            toggle(R.id.switchTrailingSpaces, R.string.highlight_trailing_spaces, settingsStore::highlightTrailingSpaces)
            toggle(R.id.switchIndentGuides, R.string.indent_guides, settingsStore::indentGuides) { render() }
            toggle(R.id.switchStatusBar, R.string.status_bar, settingsStore::showStatusBar)
        }
        group(R.string.indentation) {
            choice(R.id.rowTabWidth, R.string.tab_width, R.id.tvTabWidthValue, settingsStore.tabWidth.toString(),
                ::showTabWidthDialog)
            toggle(R.id.switchUseSpaces, R.string.use_spaces, settingsStore::useSpacesForTab)
        }
        group(R.string.typing_assistance) {
            toggle(R.id.switchSmartTab, R.string.smart_tab, settingsStore::smartTab)
            toggle(R.id.switchSmartBackspace, R.string.smart_backspace, settingsStore::smartBackspace)
            toggle(R.id.switchAutoIndent, R.string.auto_indent, settingsStore::autoIndent)
            toggle(R.id.switchOutdentBlank, R.string.outdent_blank, settingsStore::outdentBlank)
        }
        group(R.string.list_editing) {
            toggle(R.id.switchContinueLists, R.string.continue_lists, settingsStore::continueLists)
            toggle(R.id.switchSmartLists, R.string.smart_lists, settingsStore::smartLists)
            toggle(R.id.switchAlignContinuation, R.string.align_continuation, settingsStore::alignContinuation)
        }
        group(R.string.pair_editing) {
            toggle(R.id.switchCloseBrackets, R.string.close_brackets, settingsStore::closeBrackets)
            toggle(R.id.switchCloseQuotes, R.string.close_quotes, settingsStore::closeQuotes)
            toggle(R.id.switchDeletePairs, R.string.delete_pairs, settingsStore::deletePairs)
            toggle(R.id.switchSurroundSelection, R.string.surround_selection, settingsStore::surroundSelection)
            toggle(R.id.switchAlignClosing, R.string.align_closing, settingsStore::alignClosing)
        }
    }

    private fun about() {
        val info = packageManager.getPackageInfo(packageName, 0)
        val build = androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info)
        content.addView(ImageView(this).apply {
            setImageDrawable(applicationInfo.loadIcon(packageManager))
            setColorFilter(0xFF30204A.toInt())
            setPadding(dp(15), dp(15), dp(15), dp(15))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFFCFBAFF.toInt())
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(80), dp(80)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(20)
        })
        note(R.string.app_name).apply {
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(palette.textPrimary)
        }
        note(R.string.version_build, info.versionName.orEmpty(), build).apply {
            id = R.id.aboutVersion
            val copy = {
                copyHelpText(getString(R.string.copy_version), text.toString())
                android.widget.Toast.makeText(context, R.string.help_copied, android.widget.Toast.LENGTH_SHORT).show()
                true
            }
            setOnLongClickListener { copy() }
            ViewCompat.addAccessibilityAction(this, getString(R.string.copy_version)) { _, _ -> copy() }
            gravity = Gravity.CENTER
        }
        if (isPrerelease(info.versionName.orEmpty())) {
            note(R.string.about_beta).apply {
                id = R.id.aboutBeta
                setTextColor(palette.onAccent)
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(palette.accent)
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { gravity = Gravity.CENTER_HORIZONTAL }
            }
        }
        note(R.string.about_description).apply {
            setPadding(dp(12), dp(28), dp(12), dp(4))
            textSize = 18f
            setTextColor(palette.textPrimary)
        }
        note(R.string.about_summary_text)
        fun line(label: Int, icon: Int) = note(label).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(56)
            compoundDrawablePadding = dp(14)
            val image = requireNotNull(androidx.appcompat.content.res.AppCompatResources.getDrawable(context, icon)).mutate()
            image.setTint(palette.accent)
            setCompoundDrawablesRelativeWithIntrinsicBounds(image, null, null, null)
        }
        line(R.string.about_recovery, R.drawable.ic_lock)
        fun link(key: Int, label: Int, icon: Int, open: () -> Unit) {
            line(label, icon).apply {
                id = key
                textSize = 16f
                setTextColor(palette.textPrimary)
                isFocusable = true
                setBackgroundResource(android.R.drawable.list_selector_background)
                setOnClickListener { open() }
            }
        }
        link(R.id.aboutGitHub, R.string.about_github, R.drawable.ic_repository) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/kalaLokia/texto".toUri()))
            } catch (_: android.content.ActivityNotFoundException) {
                android.widget.Toast.makeText(this, R.string.about_no_browser, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        link(R.id.aboutLicenses, R.string.licenses_title, R.drawable.ic_file_info) {
            startActivity(Intent(this, OfflineHelpActivity::class.java).putExtra(OfflineHelpActivity.LICENSES, true))
        }
        content.addView(View(this), LinearLayout.LayoutParams(1, dp(24), 1f))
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

    private fun heading(label: Int) = note(label).apply {
        setTextColor(palette.accent)
        ViewCompat.setAccessibilityHeading(this, true)
    }

    private fun group(label: Int? = null, parent: LinearLayout = content, rows: LinearLayout.() -> Unit) {
        if (parent.isNotEmpty()) parent.addView(View(this), 1, dp(16))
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
        parent.addView(group)
    }

    private fun LinearLayout.addRow(view: View) {
        if (isNotEmpty()) {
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

    private fun layoutChoices() = android.widget.RadioGroup(this).apply {
        id = R.id.switchGrid
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(12), dp(12), dp(12), dp(12))
        fun option(key: Int, label: Int, icon: Int) {
            addView(android.widget.RadioButton(context).apply {
                id = key
                setText(label)
                gravity = Gravity.CENTER
                setTextColor(palette.textPrimary)
                setCompoundDrawablesWithIntrinsicBounds(0, icon, 0, 0)
                buttonTintList = android.content.res.ColorStateList.valueOf(palette.accent)
                androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(this, buttonTintList)
                compoundDrawablePadding = dp(4)
                minHeight = dp(56)
                isSaveEnabled = false
            }, android.widget.RadioGroup.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        option(R.id.layoutGrid, R.string.layout_grid, R.drawable.ic_layout_grid)
        option(R.id.layoutList, R.string.layout_list, R.drawable.ic_layout_list)
        check(if (settingsStore.gridTabs) R.id.layoutGrid else R.id.layoutList)
        setOnCheckedChangeListener { _, key -> settingsStore.gridTabs = key == R.id.layoutGrid }
    }

    private fun chooseDefaultEncoding() {
        val dialog = newSheet()
        val content = layoutInflater.inflate(R.layout.sheet_encoding, null)
        dialog.setContentView(content)
        content.findViewById<View>(R.id.segEncodingMode).visibility = View.GONE
        content.findViewById<View>(R.id.btnApplyEncoding).visibility = View.GONE
        content.findViewById<TextView>(R.id.tvEncodingHelper).setText(R.string.new_documents)
        for ((name, row, check) in encodingOptions) {
            content.findViewById<View>(row).isSelected = name == settingsStore.defaultEncoding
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
        endingPopup?.dismiss()
        endingPopup = popup
        popup.setOnDismissListener { if (endingPopup === popup) endingPopup = null }
        popup.setBackgroundDrawable(android.graphics.Color.TRANSPARENT.toDrawable())
        popup.isOutsideTouchable = true
        for ((name, row, check) in endingOptions) {
            content.findViewById<View>(row).isSelected = name == settingsStore.defaultLineEnding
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
            .showChoice()
    }

    private fun showThemeDialog() {
        val follow = "FOLLOW_SYSTEM"
        val current = settingsStore.theme.uppercase().let { if (it == "SYSTEM") follow else it }
        val sheet = newSheet()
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
            .showChoice()
    }
}
