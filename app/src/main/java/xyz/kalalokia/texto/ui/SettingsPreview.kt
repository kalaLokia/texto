package xyz.kalalokia.texto.ui

import android.content.Context
import android.graphics.Typeface
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.theme.EditorTheme

/** Static tokens keep Settings independent of native documents and syntax workers. */
internal fun Context.editorSample(store: SettingsStore, theme: EditorTheme): LinearLayout {
    val font = when (store.fontFamily.lowercase()) {
        "sans-serif", "sans_serif", "sans" -> Typeface.SANS_SERIF
        "serif" -> Typeface.SERIF
        else -> Typeface.MONOSPACE
    }
    val pad = (8 * resources.displayMetrics.density).toInt()
    val sample = LinearLayout(this).apply {
        id = R.id.editorSample
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(theme.editorBackground)
        setPadding(0, pad, 0, pad)
    }
    fun line(number: Int, code: CharSequence) {
        val row = LinearLayout(this)
        fun cell(value: CharSequence, ink: Int) = TextView(this).apply {
            text = value
            textSize = store.fontSizeSp
            typeface = font
            setTextColor(ink)
            setPadding(pad, 0, pad, 0)
            row.addView(this)
        }
        if (store.showLineNumbers) {
            cell(number.toString(), if (number == 2 && store.highlightCurrentLine) theme.activeLineNumberColor else theme.gutterTextColor)
                .setBackgroundColor(theme.gutterBackgroundColor)
        }
        cell(code, theme.textColor).apply {
            if (store.showWhitespace) text = android.text.SpannableStringBuilder(code).apply {
                for (i in indices) if (get(i) == ' ') replace(i, i + 1, "·")
            }
            if (!store.wordWrap) maxLines = 1
            layoutParams.width = LinearLayout.LayoutParams.MATCH_PARENT
            if (number == 2 && store.highlightCurrentLine) setBackgroundColor(theme.currentLineHighlightColor)
        }
        sample.addView(row)
    }
    line(1, buildSpannedString {
        color(theme.keywordColor) { append("val") }
        append(" trail = ")
        color(theme.stringColor) { append("\"River\"") }
    })
    line(2, buildSpannedString {
        color(theme.functionColor) { append("println") }
        append("(trail)")
    })
    line(3, buildSpannedString { color(theme.commentColor) { append("// Follow the path") } })
    return sample
}
