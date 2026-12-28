package xyz.kalalokia.texto.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.WebView
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import org.json.JSONArray
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.theme.EditorTheme

internal class ReaderNavigation(
    private val activity: MainActivity,
    private val focus: (View) -> Unit
) {
    private val bar = activity.readerBar as LinearLayout
    private val dock = activity.findViewById<FrameLayout>(R.id.readerFindDock)
    private val contents = bar.findViewById<ImageView>(R.id.btnReaderContents)
    private val find = bar.findViewById<ImageView>(R.id.btnReaderFind)
    private var page: WebView? = null
    private var headings = false
    private var panel: View? = null
    private var restoreScripts: (() -> Unit)? = null
    private lateinit var theme: EditorTheme

    init {
        contents.setOnClickListener { page?.let(::outline) }
        find.setOnClickListener { page?.let(::search) }
        reset()
    }

    fun applyTheme(value: EditorTheme) {
        theme = value
        contents.setColorFilter(value.textPrimary)
        find.setColorFilter(value.textPrimary)
    }

    fun ready(view: WebView, hasHeadings: Boolean) {
        page = view
        headings = hasHeadings
        find.isEnabled = true
        find.alpha = 1f
        contents.visibility = if (headings) View.VISIBLE else View.GONE
    }

    fun reset() {
        back()
        page = null
        headings = false
        contents.visibility = View.GONE
        find.isEnabled = false
        find.alpha = 0.45f
    }

    fun back(): Boolean {
        val active = panel ?: return false
        panel = null
        restoreScripts?.invoke()
        restoreScripts = null
        if (active.parent === dock) {
            WindowCompat.getInsetsController(activity.window, active).hide(WindowInsetsCompat.Type.ime())
            page?.setFindListener(null)
            page?.clearMatches()
        }
        (active.parent as? ViewGroup)?.removeView(active)
        return true
    }

    private fun search(view: WebView) {
        val alreadyOpen = panel?.parent === dock
        back()
        if (alreadyOpen) return
        val row = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(theme.surface)
            setPaddingRelative(dp(12), 0, 0, 0)
        }
        panel = row
        dock.addView(row, -1, -2)
        val input = EditText(activity).apply {
            hint = "Find in page"
            minHeight = dp(48)
            setPadding(0, 0, 0, 0)
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setTextColor(theme.textPrimary)
            setHintTextColor(theme.textSecondary)
            background = null
        }
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        val count = TextView(activity).apply {
            contentDescription = "Match count"
            maxWidth = dp(88)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setTextColor(theme.textSecondary)
        }
        row.addView(count)
        fun direction(forward: Boolean) = ImageButton(activity).apply {
            contentDescription = if (forward) "Next match" else "Previous match"
            setImageResource(if (forward) R.drawable.ic_chevron_down else R.drawable.ic_chevron_up)
            setColorFilter(theme.textPrimary)
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { view.findNext(forward) }
            row.addView(this, dp(48), dp(48))
        }
        val previous = direction(false)
        val next = direction(true)
        row.addView(closeButton("Close Find"), dp(48), dp(48))
        fun update(index: Int, total: Int) {
            count.text = when {
                input.text.isEmpty() -> ""
                total < 0 -> "…"
                total == 0 -> "0/0"
                else -> "${index + 1}/$total"
            }
            for (button in listOf(previous, next)) {
                button.isEnabled = total > 0
                button.alpha = if (button.isEnabled) 1f else 0.4f
            }
        }
        update(0, 0)
        view.setFindListener { index, total, done ->
            if (panel === row && done && input.text.isNotEmpty()) update(index, total)
        }
        input.doAfterTextChanged {
            update(0, -1)
            if (it.isNullOrEmpty()) view.clearMatches() else view.findAllAsync(it.toString())
        }
        input.setOnEditorActionListener { _, _, _ ->
            if (next.isEnabled) next.performClick()
            true
        }
        focus(input)
    }

    private fun dp(n: Int) = (n * activity.resources.displayMetrics.density).toInt()

    private fun closeButton(label: String) = ImageButton(activity).apply {
        contentDescription = label
        setImageResource(R.drawable.ic_close)
        setColorFilter(theme.textPrimary)
        setBackgroundResource(android.R.drawable.list_selector_background)
        setOnClickListener { back() }
    }

    private fun outline(view: WebView) {
        val alreadyOpen = panel != null && panel?.parent !== dock
        back()
        if (alreadyOpen) return
        val list = ListView(activity).apply { contentDescription = activity.getString(R.string.contents) }
        val header = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(activity).apply {
                setText(R.string.contents)
                textSize = 18f
                setTextColor(theme.textPrimary)
                setPaddingRelative(dp(20), 0, 0, 0)
                ViewCompat.setAccessibilityHeading(this, true)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(closeButton("Close Contents"), dp(48), dp(48))
        }
        // Keep the Reader header interactive and resize with rotation and IME insets.
        val sheet = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                val r = dp(20).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setColor(theme.surface)
            }
            elevation = dp(8).toFloat()
            addView(header, -1, -2)
            addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val overlay = object : FrameLayout(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val h = MeasureSpec.getSize(heightMeasureSpec)
                sheet.layoutParams.height = maxOf(h / 2, dp(192)).coerceAtMost(h)
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }.apply {
            setBackgroundColor(0x33000000)
            setOnClickListener { back() }
            addView(sheet, FrameLayout.LayoutParams(-1, -1, Gravity.BOTTOM))
        }
        panel = overlay
        activity.readerContentContainer.addView(overlay)
        // Only fixed scripts and numeric indices cross into the sandbox. No JS bridge.
        val scripts = view.settings.javaScriptEnabled
        restoreScripts = {
            view.evaluateJavascript("delete window.readerHeadings", null)
            view.settings.javaScriptEnabled = scripts
        }
        view.settings.javaScriptEnabled = true
        val nodes = "document.querySelectorAll('h1,h2,h3,h4,h5,h6')"
        view.evaluateJavascript("""
            (() => {
                const h = window.readerHeadings = $nodes;
                let lo = 0, hi = h.length;
                while (lo < hi) {
                    const mid = (lo + hi) >>> 1;
                    if (h[mid].getBoundingClientRect().top <= 2) lo = mid + 1;
                    else hi = mid;
                }
                return [h.length, Math.max(0, lo - 1)];
            })()
        """.trimIndent()) { result ->
            if (panel !== overlay) return@evaluateJavascript
            if (result == null || result == "null") {
                back()
                return@evaluateJavascript
            }
            val info = JSONArray(result)
            val current = info.getInt(1)
            list.adapter = object : BaseAdapter() {
                override fun getCount() = info.getInt(0)
                override fun getItem(position: Int) = position
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val row = convertView as? TextView ?: TextView(activity).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        minHeight = dp(48)
                        textSize = 16f
                    }
                    if (row.tag == position) return row
                    row.tag = position
                    row.text = ""
                    row.isSelected = position == current
                    row.setTextColor(if (position == current) theme.accent else theme.textPrimary)
                    view.evaluateJavascript("""
                        (() => {
                            const h = window.readerHeadings[$position];
                            return [Number(h.tagName[1]), h.textContent.trim().slice(0, 256)];
                        })()
                    """.trimIndent()) { data ->
                        if (panel === overlay && row.tag == position && data != null && data != "null") {
                            val item = JSONArray(data)
                            row.setPaddingRelative(dp(20 + 14 * (item.getInt(0) - 1)), dp(8), dp(16), dp(8))
                            row.text = item.getString(1).ifBlank { "Untitled section" }
                        }
                    }
                    return row
                }
            }
            list.setSelection(current)
        }
        list.setOnItemClickListener { _, _, position, _ ->
            view.evaluateJavascript("window.readerHeadings[$position].scrollIntoView()") {
                if (panel === overlay) back()
            }
        }
    }
}

// Use textContent so wrapping, syntax punctuation and trailing newlines survive copying.
// Keep the UTF-16 clip below Binder's 1 MiB transaction limit, including parcel overhead.
internal fun WebView.copyReaderCode(index: Int, current: () -> Boolean) {
    evaluateReaderScript("""
        (() => {
            const block = document.getElementById('code-$index');
            const code = block && block.querySelector('code');
            if (!code) return null;
            const text = code.textContent;
            return text.length > 500000 ? false : text;
        })()
    """.trimIndent()) { raw ->
        if (!current() || raw == null || raw == "null") return@evaluateReaderScript
        val message = if (raw == "false") {
            "Code block is too large for the clipboard"
        } else try {
            val text = org.json.JSONTokener(raw).nextValue() as String
            context.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("Code", text))
            if (android.os.Build.VERSION.SDK_INT >= 33) return@evaluateReaderScript
            "Code copied"
        } catch (_: RuntimeException) {
            "Could not copy code"
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
}
