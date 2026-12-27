package xyz.kalalokia.texto.ui

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import androidx.core.view.descendants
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
        val indent = " ".repeat(store.tabWidth)
        if (store.indentGuides) color(theme.textSecondary) { append("│" + indent.drop(1)) }
        else append(indent)
        color(theme.functionColor) { append("println") }
        append("(trail)")
    })
    line(3, buildSpannedString { color(theme.commentColor) { append("// Follow the path") } })
    return sample
}

internal fun Context.editorSizeRow(store: SettingsStore, theme: EditorTheme, sample: LinearLayout) =
    LinearLayout(this).apply {
        id = R.id.rowFontSize
        gravity = Gravity.CENTER_VERTICAL
        val pad = (8 * resources.displayMetrics.density).toInt()
        val target = (48 * resources.displayMetrics.density).toInt()
        setPadding(2 * pad, pad, pad, pad)
        val sizes = listOf(10f, 12f, 14f, 16f, 18f, 20f, 24f)
        addView(TextView(context).apply {
            setText(R.string.font_size)
            setTextColor(theme.textPrimary)
            textSize = 16f
        }, LinearLayout.LayoutParams(0, -2, 1f))
        fun step(key: Int, symbol: String, description: Int) = TextView(context).apply {
            id = key
            text = symbol
            contentDescription = getString(description)
            textSize = 20f
            gravity = Gravity.CENTER
            minWidth = target
            minHeight = target
            isFocusable = true
            setTextColor(theme.accent)
            setBackgroundResource(android.R.drawable.list_selector_background)
            addView(this)
        }
        val minus = step(R.id.fontMinus, "−", R.string.font_minus)
        val value = TextView(context).apply {
            id = R.id.tvFontSizeValue
            setTextColor(theme.textPrimary)
            accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
            addView(this)
        }
        val plus = step(R.id.fontPlus, "+", R.string.font_plus)
        fun refresh() {
            val size = store.fontSizeSp
            value.text = getString(R.string.font_sp, size.toString().removeSuffix(".0"))
            minus.isEnabled = size > sizes.first()
            plus.isEnabled = size < sizes.last()
            for (button in listOf(minus, plus)) button.alpha = if (button.isEnabled) 1f else 0.35f
        }
        fun change(size: Float?) {
            if (size == null) return
            store.fontSizeSp = size
            sample.descendants.filterIsInstance<TextView>().forEach { it.textSize = size }
            refresh()
        }
        minus.setOnClickListener { change(sizes.lastOrNull { it < store.fontSizeSp }) }
        plus.setOnClickListener { change(sizes.firstOrNull { it > store.fontSizeSp }) }
        refresh()
    }
