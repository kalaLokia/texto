package xyz.kalalokia.texto.ui

import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.data.SettingsStore.ResetScope

internal enum class SettingsCategory(val row: Int, val title: Int, val summary: Int, val icon: Int, val reset: ResetScope?) {
    APPEARANCE(R.id.categoryAppearance, R.string.appearance, R.string.appearance_summary, R.drawable.ic_appearance, ResetScope.APPEARANCE),
    EDITOR(R.id.categoryEditor, R.string.editor, R.string.editor_summary, R.drawable.ic_editor, ResetScope.EDITOR),
    KEYBOARD(R.id.categoryKeyboard, R.string.keyboard, R.string.keyboard_summary, R.drawable.ic_keyboard, ResetScope.KEYBOARD),
    TABS(R.id.categoryTabs, R.string.tabs_navigation, R.string.tabs_summary, R.drawable.ic_tabs, ResetScope.TABS),
    FILES(R.id.categoryFiles, R.string.files_recovery, R.string.files_summary, R.drawable.ic_files, ResetScope.FILES),
    READER(R.id.categoryReader, R.string.markdown_reader, R.string.reader_summary, R.drawable.ic_reader, ResetScope.READER),
    ADVANCED(R.id.categoryAdvanced, R.string.advanced, R.string.advanced_summary, R.drawable.ic_settings, ResetScope.ADVANCED),
    ABOUT(R.id.categoryAbout, R.string.about, R.string.about_summary, R.drawable.ic_about, null)
}

internal data class SettingEntry(
    val category: SettingsCategory,
    val target: Int,
    val label: Int,
    val keywords: String = "",
    val section: Int? = null,
    val value: SettingsStore.() -> Any? = { null }
)

internal object SettingsSearch {
    private val entries = buildList {
        fun SettingsCategory.item(target: Int, label: Int, keywords: String = "", section: Int? = null,
                                  value: SettingsStore.() -> Any? = { null }) {
            add(SettingEntry(this, target, label, keywords, section, value))
        }
        with(SettingsCategory.APPEARANCE) {
            item(R.id.rowTheme, R.string.theme, "night black dark light colors amoled") { theme }
            item(R.id.switchSystemDarkAmoled, R.string.system_amoled, "black") { systemDarkAmoled }
            item(R.id.rowFontSize, R.string.font_size, "zoom text size") { "${fontSizeSp.toString().removeSuffix(".0")} sp" }
            item(R.id.rowFontFamily, R.string.font_family, "typeface monospace serif") { fontFamily }
        }
        with(SettingsCategory.EDITOR) {
            item(R.id.switchLineNumbers, R.string.menu_line_numbers, "gutter", R.string.display) { showLineNumbers }
            item(R.id.switchWordWrap, R.string.menu_word_wrap, "soft wrap", R.string.display) { wordWrap }
            item(R.id.switchHighlightCurrentLine, R.string.highlight_line, section = R.string.display) { highlightCurrentLine }
            item(R.id.switchShowWhitespace, R.string.whitespace, section = R.string.display) { showWhitespace }
            item(R.id.switchTrailingSpaces, R.string.highlight_trailing_spaces, section = R.string.display) { highlightTrailingSpaces }
            item(R.id.switchIndentGuides, R.string.indent_guides, section = R.string.display) { indentGuides }
            item(R.id.switchStatusBar, R.string.status_bar, section = R.string.display) { showStatusBar }
            item(R.id.rowTabWidth, R.string.tab_width, "spaces", R.string.indentation) { tabWidth }
            item(R.id.switchUseSpaces, R.string.use_spaces, "spaces indentation", R.string.indentation) { useSpacesForTab }
            item(R.id.switchSmartTab, R.string.smart_tab, "align spaces to next tab stop", R.string.typing_assistance) { smartTab }
            item(R.id.switchSmartBackspace, R.string.smart_backspace, "remove indentation spaces", R.string.typing_assistance) { smartBackspace }
            item(R.id.switchAutoIndent, R.string.auto_indent, "continue indentation on enter", R.string.typing_assistance) { autoIndent }
            item(R.id.switchOutdentBlank, R.string.outdent_blank, "indent whitespace return", R.string.typing_assistance) { outdentBlank }
            item(R.id.switchContinueLists, R.string.continue_lists, "markdown checklist task enter", R.string.list_editing) { continueLists }
            item(R.id.switchSmartLists, R.string.smart_lists, "tab bullets numbering outdent backspace", R.string.list_editing) { smartLists }
            item(R.id.switchAlignContinuation, R.string.align_continuation, "list continuation newline", R.string.list_editing) { alignContinuation }
            item(R.id.switchCloseBrackets, R.string.close_brackets, "parentheses braces pairs", R.string.pair_editing) { closeBrackets }
            item(R.id.switchCloseQuotes, R.string.close_quotes, "double single backtick pairs", R.string.pair_editing) { closeQuotes }
            item(R.id.switchDeletePairs, R.string.delete_pairs, "brackets quotes backspace", R.string.pair_editing) { deletePairs }
            item(R.id.switchSurroundSelection, R.string.surround_selection, "wrap selected text", R.string.pair_editing) { surroundSelection }
            item(R.id.switchAlignClosing, R.string.align_closing, "outdent braces parentheses", R.string.pair_editing) { alignClosing }
        }
        with(SettingsCategory.KEYBOARD) {
            item(R.id.switchExtraKeys, R.string.extra_keys) { extraKeysEnabled }
            item(R.id.switchSecondRow, R.string.second_row) { secondRowEnabled }
            item(R.id.rowKeyRowCustomizer, R.string.key_order, "customize keys top row main row")
            item(R.id.addKeys, R.string.add_keys)
            item(R.id.quickTools, R.string.quickTools)
            item(R.id.hardwareShortcuts, R.string.hardwareShortcuts, "physical keyboard hotkeys")
        }
        with(SettingsCategory.TABS) {
            item(R.id.switchTabStrip, R.string.show_tab_strip, "swipe") { tabStripEnabled }
            item(R.id.switchGrid, R.string.grid_tabs, "grid list") { if (gridTabs) "Grid" else "List" }
            item(R.id.switchEdgeScrubber, R.string.edge_scrubber) { edgeScrubber }
            item(R.id.rowScrubberSide, R.string.scrubber_side, "left right") { if (scrubberLeft) "Left" else "Right" }
            item(R.id.rowWrappedLines, R.string.wrapped_lines, "bands arrows") { wrappedLines }
        }
        with(SettingsCategory.FILES) {
            item(R.id.switchOpenInViewMode, R.string.open_in_view) { openInViewMode }
            item(R.id.switchPositions, R.string.remember_positions, "resume") { rememberPosition }
            item(R.id.switchHistory, R.string.remember_history, "history") { rememberRecents }
            item(R.id.clearHistory, R.string.clear_history)
            item(R.id.rowDefaultEncoding, R.string.default_encoding, "utf", R.string.new_documents) { defaultEncoding }
            item(R.id.rowDefaultEnding, R.string.default_ending, "windows crlf lf", R.string.new_documents) { defaultLineEnding }
            item(R.id.privateDrafts, R.string.private_drafts, "autosave backup recovery")
        }
        with(SettingsCategory.READER) {
            item(R.id.rowReaderTheme, R.string.theme, "night black dark light", R.string.reading) { readerTheme }
            item(R.id.readerSizeValue, R.string.reader_text_size, "zoom", R.string.reading) { "$readerSize sp" }
            item(R.id.readerSpacing, R.string.line_spacing, section = R.string.reading) { readerSpacing.label }
            item(R.id.readerWrap, R.string.wrap_long_lines, section = R.string.code_blocks) { readerWrap }
        }
        with(SettingsCategory.ADVANCED) {
            item(R.id.switchFullscreen, R.string.fullscreen, section = R.string.display) { fullscreenMode }
            item(R.id.switchKeepScreenOn, R.string.keep_screen_on, "timeout", R.string.display) { keepScreenOn }
            item(R.id.rowTips, R.string.tips_title, "gestures tips swipe bookmark modifiers help")
            item(R.id.rowTerminalCli, R.string.terminal_cli, "termux adb shell", R.string.integration)
        }
        with(SettingsCategory.ABOUT) {
            item(R.id.aboutVersion, R.string.about, "version build developer")
            item(R.id.aboutGitHub, R.string.about_github, "repository source code")
            item(R.id.aboutLicenses, R.string.licenses_title, "license licence notices libraries open source")
        }
    }

    private val suggestions = listOf(R.id.rowFontSize, R.id.switchWordWrap, R.id.switchExtraKeys, R.id.switchPositions)
        .map { id -> entries.first { it.target == id } }

    fun results(query: String, label: (Int) -> String): List<SettingEntry> {
        val term = query.trim()
        if (term.isEmpty()) return suggestions
        return entries.mapNotNull { entry ->
            val name = label(entry.label)
            val rank = when {
                name.equals(term, true) -> 0
                name.contains(term, true) -> 1
                entry.keywords.contains(term, true) -> 2
                label(entry.category.title).contains(term, true) ||
                    entry.section?.let { label(it).contains(term, true) } == true -> 3
                else -> return@mapNotNull null
            }
            rank to entry
        }.sortedBy { it.first }.map { it.second }
    }
}
