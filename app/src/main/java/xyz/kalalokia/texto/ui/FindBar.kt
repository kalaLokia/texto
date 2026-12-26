package xyz.kalalokia.texto.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import xyz.kalalokia.texto.theme.EditorTheme
import android.text.InputType
import android.util.AttributeSet
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import xyz.kalalokia.texto.R

class FindBar(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private fun dp(value: Int) = (resources.displayMetrics.density * value).toInt()
    private val filters by lazy { findViewById<ImageView>(R.id.findFilters) }
    private val toggle by lazy { findViewById<ImageView>(R.id.toggleReplace) }
    private val expand by lazy { findViewById<ImageView>(R.id.findMultiline) }
    private val query by lazy { findViewById<EditText>(R.id.etFindQuery) }
    private val replacement by lazy { findViewById<EditText>(R.id.etReplaceQuery) }
    private lateinit var palette: EditorTheme
    private var error = false
    private var compact = false
    var multiline = false
        private set
    internal var popup: PopupWindow? = null
        private set

    override fun onFinishInflate() {
        super.onFinishInflate()
        expand.setOnClickListener { setExpanded(!multiline) }
        findViewById<View>(R.id.queryBox).setOnClickListener {
            query.requestFocus()
            context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                .showSoftInput(query, 0)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val count = findViewById<TextView>(R.id.tvMatchCount)
        count.visibility = if (count.text.isEmpty()) GONE else VISIBLE
        val maxCountWidth = (width - dp(3 * 48 + 76)).coerceAtLeast(dp(48))
        if (count.maxWidth != maxCountWidth) count.maxWidth = maxCountWidth
        val fieldWidth = dp((176 * resources.configuration.fontScale).toInt())
        val narrow = width < dp(7 * 48) + fieldWidth
        if (narrow != compact) {
            popup?.dismiss()
            compact = narrow
            val row = findViewById<LinearLayout>(R.id.queryRow)
            val controls = findViewById<LinearLayout>(R.id.findControls)
            val buttons = listOf(filters, expand, findViewById(R.id.btnFindPrev), findViewById(R.id.btnFindNext))
            for (button in buttons) {
                (button.parent as LinearLayout).removeView(button)
                if (narrow) controls.addView(button)
                else row.addView(button, if (button === filters) 1 else row.childCount - 1)
            }
        }
        val actions = findViewById<View>(R.id.replacementActions)
        actions.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        val column = findViewById<View>(R.id.findColumn)
        val replaceWidth = actions.measuredWidth + dp(120) + dp(12)
        val stack = width < replaceWidth
        val row = findViewById<LinearLayout>(R.id.replaceRow)
        // With a landscape IME both rows can otherwise consume the entire editor.
        val beside = row.visibility == VISIBLE && resources.configuration.screenHeightDp < 500 &&
            width >= dp(7 * 48) + fieldWidth + replaceWidth
        orientation = if (beside) HORIZONTAL else VERTICAL
        (column.layoutParams as LayoutParams).apply {
            this.width = if (beside) 0 else LayoutParams.MATCH_PARENT
            weight = if (beside) 1f else 0f
        }
        row.layoutParams.width = if (beside) replaceWidth - dp(4) else LayoutParams.MATCH_PARENT
        row.orientation = if (stack) VERTICAL else HORIZONTAL
        val params = replacement.layoutParams as LayoutParams
        params.width = if (stack) LayoutParams.MATCH_PARENT else 0
        params.weight = if (stack) 0f else 1f
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun ImageView.active(on: Boolean) {
        isSelected = on
        setColorFilter(if (on) palette.accent else palette.textPrimary)
    }

    private fun fieldBackground(invalid: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(8).toFloat()
        setColor(palette.editorBackground)
        setStroke(dp(1), if (invalid) palette.danger else palette.outline)
    }

    fun showError(invalid: Boolean) {
        error = invalid
        findViewById<View>(R.id.regexHelp).visibility = if (invalid) VISIBLE else GONE
        findViewById<View>(R.id.queryBox).background = fieldBackground(invalid)
    }

    fun applyPalette(theme: EditorTheme) {
        palette = theme
        setBackgroundColor(theme.surface)
        for (field in listOf(query, replacement)) {
            field.setTextColor(theme.textPrimary)
            field.setHintTextColor(theme.textSecondary)
        }
        findViewById<Button>(R.id.regexHelp).setTextColor(theme.accent)
        showError(error)
        replacement.background = fieldBackground(false)
        for (id in listOf(R.id.tvMatchCount, R.id.searchLimit)) {
            findViewById<TextView>(id).setTextColor(theme.textSecondary)
        }
        findViewById<TextView>(R.id.tvRegexError).setTextColor(theme.danger)
        for (id in listOf(R.id.btnReplaceSingle, R.id.btnReplaceAll)) {
            findViewById<Button>(id).apply {
                val primary = id == R.id.btnReplaceSingle
                setTextColor(if (primary) theme.onAccent else theme.accent)
                backgroundTintList = android.content.res.ColorStateList.valueOf(
                    if (primary) theme.accent else theme.accentBg)
            }
        }
        for (id in listOf(R.id.btnFindPrev, R.id.btnFindNext, R.id.clearFind, R.id.btnCloseFind)) {
            findViewById<ImageView>(id).active(false)
        }
        toggle.active(toggle.isSelected)
        filters.active(filters.isSelected)
        expand.active(multiline)
    }

    fun update(canEdit: Boolean, replacing: Boolean, filtered: Boolean) {
        toggle.isEnabled = canEdit
        toggle.alpha = if (canEdit) 1f else 0.4f
        toggle.contentDescription = if (replacing) "Hide Replace" else "Show Replace"
        toggle.active(replacing)
        filters.active(filtered)
    }

    fun setExpanded(enabled: Boolean) {
        if (multiline == enabled) return
        multiline = enabled
        expand.active(enabled)
        expand.contentDescription = if (enabled) "Collapse multiline input" else "Expand multiline input"
        for (field in listOf(query, replacement)) {
            val start = field.selectionStart
            val end = field.selectionEnd
            field.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI or when {
                enabled -> EditorInfo.IME_ACTION_NONE
                field === query -> EditorInfo.IME_ACTION_NEXT
                else -> EditorInfo.IME_ACTION_DONE
            }
            field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                (if (enabled) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
            field.isSingleLine = !enabled
            field.minLines = if (enabled) 2 else 1
            field.maxLines = if (enabled) 4 else 1
            if (start >= 0 && end >= 0) field.setSelection(start, end)
        }
    }

    internal fun patternHelp(): View {
        val body = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(28))
            setBackgroundColor(palette.surface)
        }
        fun line(value: String, color: Int, size: Float, code: Boolean = false) = TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (code) typeface = android.graphics.Typeface.MONOSPACE
            setPadding(0, dp(8), 0, dp(8))
            body.addView(this)
        }
        val title = line(context.getString(R.string.pattern_help), palette.textPrimary, 20f)
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true)
        line(context.getString(R.string.menu_find), palette.accent, 14f)
        line("(trail) (fork)", palette.textPrimary, 16f, code = true)
        line(context.getString(R.string.regex_capture), palette.textSecondary, 14f)
        line(context.getString(R.string.regex_replace), palette.accent, 14f)
        line("$2 $1", palette.textPrimary, 16f, code = true)
        line(context.getString(R.string.regex_example), palette.textSecondary, 14f)
        return ScrollView(context).apply { addView(body) }
    }

    fun showFilters(options: Map<String, Boolean>, changed: (String, Boolean) -> Unit) {
        popup?.dismiss()
        val list = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(8), dp(4), dp(12), dp(4))
        }
        options.forEach { (name, checked) ->
            list.addView(CheckBox(context).apply {
                text = name
                setTextColor(palette.textPrimary)
                buttonTintList = android.content.res.ColorStateList.valueOf(palette.accent)
                minHeight = dp(48)
                isChecked = checked
                setOnCheckedChangeListener { _, on -> changed(name, on) }
            })
        }
        list.addView(TextView(context).apply {
            text = "Regex help\n(\\d+) matches digits. Use $1 to insert the captured digits."
            setTextColor(palette.textSecondary)
            setPadding(dp(8), dp(8), 0, dp(8))
        })
        val scroll = ScrollView(context).apply { addView(list) }
        val popupWidth = minOf(width.takeIf { it > 0 } ?: dp(280), dp(280))
        val location = IntArray(2)
        getLocationOnScreen(location)
        val visible = android.graphics.Rect()
        getWindowVisibleDisplayFrame(visible)
        val room = (location[1] - visible.top - dp(4)).coerceAtLeast(dp(48))
        scroll.measure(MeasureSpec.makeMeasureSpec(popupWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST))
        popup = PopupWindow(scroll, popupWidth, scroll.measuredHeight, !isInTouchMode).apply {
            setBackgroundDrawable(GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(palette.surfacePopup)
            })
            elevation = dp(8).toFloat()
            isOutsideTouchable = true
            inputMethodMode = PopupWindow.INPUT_METHOD_NEEDED
            setOnDismissListener { popup = null }
            filters.getLocationOnScreen(location)
            val anchorBottom = location[1] + filters.height
            this@FindBar.getLocationOnScreen(location)
            showAsDropDown(filters, 0, location[1] - anchorBottom - height - dp(4))
        }
    }

    override fun onDetachedFromWindow() {
        popup?.dismiss()
        super.onDetachedFromWindow()
    }
}
