package xyz.kalalokia.texto.ui

import android.content.Context
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.bottomsheet.BottomSheetDialog
import xyz.kalalokia.texto.theme.EditorTheme

internal val shortcuts = linkedMapOf(
    "Files and tabs" to listOf(
        "New draft" to "Ctrl+T", "Open" to "Ctrl+O", "Save" to "Ctrl+S", "Save as" to "Ctrl+Shift+S",
        "Close tab" to "Ctrl+W", "Next tab" to "Ctrl+Tab", "Previous tab" to "Ctrl+Shift+Tab"),
    "Search and navigation" to listOf(
        "Find" to "Ctrl+F", "Replace" to "Ctrl+H", "Go to line" to "Ctrl+G",
        "Next match" to "F3", "Previous match" to "Shift+F3", "Move character" to "← / →",
        "Move visual row" to "↑ / ↓", "Move word" to "Ctrl+← / Ctrl+→ / Alt+← / Alt+→",
        "Start or end of line" to "Home / End", "Start or end of file" to "Ctrl+Home / Ctrl+End",
        "Move page" to "Page Up / Page Down"),
    "Selection" to listOf(
        "Select line" to "Ctrl+L", "Select all" to "Ctrl+A", "Select word" to "Ctrl+Shift+← / Ctrl+Shift+→",
        "Extend selection" to "Shift + movement key", "Dismiss or collapse" to "Esc"),
    "Editing" to listOf(
        "Undo" to "Ctrl+Z", "Redo" to "Ctrl+Shift+Z / Ctrl+Y", "Indent" to "Tab",
        "Outdent" to "Shift+Tab", "Delete previous word" to "Ctrl+Backspace",
        "Delete next word" to "Ctrl+Delete"),
    "Clipboard" to listOf("Cut" to "Ctrl+X", "Copy" to "Ctrl+C", "Paste" to "Ctrl+V")
)

internal fun showShortcuts(context: Context, theme: EditorTheme) {
    val dialog = BottomSheetDialog(context)
    val pad = (12 * context.resources.displayMetrics.density).toInt()
    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(theme.surface)
        setPadding(pad, pad, pad, pad)
    }
    val search = EditText(context).apply {
        hint = "Search hardware shortcuts"
        setHintTextColor(theme.textSecondary)
        setTextColor(theme.textPrimary)
        isSingleLine = true
    }
    root.addView(search)
    val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    root.addView(ScrollView(context).apply { addView(list) })
    fun render(query: String) {
        list.removeAllViews()
        for ((name, entries) in shortcuts) {
            val matches = entries.filter { (action, keys) ->
                action.contains(query, true) || keys.replace(" ", "").contains(query.replace(" ", ""), true)
            }
            if (matches.isEmpty()) continue
            list.addView(TextView(context).apply {
                text = name
                setTextColor(theme.accent)
                setPadding(0, pad, 0, pad)
            })
            matches.forEach { (action, keys) ->
                val row = LinearLayout(context)
                row.setPadding(0, pad / 2, 0, pad / 2)
                row.addView(TextView(context).apply {
                    text = action
                    setTextColor(theme.textPrimary)
                }, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(TextView(context).apply {
                    text = keys
                    typeface = android.graphics.Typeface.MONOSPACE
                    setBackgroundColor(theme.accentBg)
                    setTextColor(theme.accent)
                    setPadding(pad / 2, 4, pad / 2, 4)
                    maxWidth = context.resources.displayMetrics.widthPixels / 2
                })
                list.addView(row)
            }
        }
    }
    search.doAfterTextChanged { render(it.toString().trim()) }
    render("")
    dialog.setContentView(root)
    dialog.show()
}
