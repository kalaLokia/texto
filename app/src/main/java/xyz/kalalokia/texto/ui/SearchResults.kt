package xyz.kalalokia.texto.ui

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.content.res.AppCompatResources
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.core.DocumentWrapper.Match
import xyz.kalalokia.texto.editor.TextWindow
import xyz.kalalokia.texto.ui.SearchWorkspace.Mode

internal data class ResultLine(val line: Int, val first: Int, val last: Int)

/** Built on the search worker. Only indices cross into the list, never whole lines. */
internal fun groupMatches(doc: DocumentWrapper, matches: List<Match>): List<ResultLine> {
    val rows = mutableListOf<ResultLine>()
    var line = -1
    var first = 0
    matches.forEachIndexed { index, match ->
        val next = doc.offsetToLineCol(match.startUtf16).first
        if (next != line) {
            if (index > 0) rows.add(ResultLine(line, first, index - 1))
            first = index
            line = next
        }
    }
    if (matches.isNotEmpty()) rows.add(ResultLine(line, first, matches.lastIndex))
    return rows
}

internal class SearchResults(
    private val activity: MainActivity,
    private val select: (Int) -> Unit
) {
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
    private val editor = activity.editorView
    private val workspace = activity.findViewById<SearchWorkspace>(R.id.searchWorkspace)
    private val list = workspace.findViewById<RecyclerView>(R.id.searchRows)
    private val layout = LinearLayoutManager(activity)
    private val count = activity.findViewById<TextView>(R.id.tvMatchCount)
    private val resize = workspace.findViewById<ImageView>(R.id.resizeResults)
    private val close = workspace.findViewById<ImageView>(R.id.closeResults)
    private var rows = emptyList<ResultLine>()
    private var document: DocumentWrapper? = null
    private var revision = -1L
    private var active = -1
    private var pendingRow = -1
    private val adapter = Rows()
    private val expanded get() = workspace.mode == Mode.EXPANDED

    init {
        list.layoutManager = layout
        list.adapter = adapter
        list.itemAnimator = null
        count.setOnClickListener {
            if (workspace.mode == Mode.COMPACT) show(Mode.SPLIT) else compact()
        }
        close.setOnClickListener { compact() }
        resize.setOnClickListener { show(if (expanded) Mode.SPLIT else Mode.EXPANDED) }
        val header = workspace.findViewById<View>(R.id.resultsHeader)
        var origin = 0f
        header.setOnTouchListener { view, event ->
            val horizontal = workspace.orientation == LinearLayout.HORIZONTAL
            val point = if (horizontal) event.rawX else event.rawY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> origin = point
                MotionEvent.ACTION_UP -> {
                    val delta = point - origin
                    if (delta < -dp(32)) show(Mode.EXPANDED)
                    else if (delta > dp(32)) show(Mode.SPLIT)
                    else view.performClick()
                }
            }
            true
        }
    }

    fun applyPalette() {
        val theme = editor.theme
        workspace.findViewById<View>(R.id.resultsPane).setBackgroundColor(theme.surface)
        workspace.findViewById<TextView>(R.id.resultsTitle).setTextColor(theme.textPrimary)
        workspace.findViewById<View>(R.id.resultsGrip).setBackgroundColor(theme.textMuted)
        close.setColorFilter(theme.textPrimary)
        resize.setColorFilter(theme.textPrimary)
        updateToggle()
        adapter.notifyItemRangeChanged(0, rows.size)
    }

    fun back(): Boolean {
        if (workspace.mode == Mode.COMPACT) return false
        show(if (expanded) Mode.SPLIT else Mode.COMPACT)
        return true
    }

    fun compact() {
        if (workspace.mode != Mode.COMPACT) show(Mode.COMPACT)
    }

    private fun show(mode: Mode) {
        if (mode == workspace.mode) return
        if (mode != Mode.COMPACT) {
            if (!valid()) return
            editor.hideKeyboard()
        }
        val wasExpanded = expanded
        workspace.mode = mode
        resize.setImageResource(if (expanded) R.drawable.ic_chevron_down else R.drawable.ic_chevron_up)
        resize.contentDescription = activity.getString(if (expanded) R.string.shrink_results else R.string.expand_results)
        if (wasExpanded != expanded) adapter.notifyItemRangeChanged(0, rows.size)
        updateToggle()
        if (mode != Mode.COMPACT && pendingRow >= 0) reveal(pendingRow)
    }

    private fun updateToggle() {
        val open = workspace.mode != Mode.COMPACT
        count.isEnabled = rows.isNotEmpty()
        val icon = if (open) R.drawable.ic_chevron_down else R.drawable.ic_chevron_up
        val arrow = if (count.isEnabled) AppCompatResources.getDrawable(activity, icon)?.mutate() else null
        arrow?.setTint(editor.theme.accent)
        count.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, arrow, null)
        count.contentDescription = if (!count.isEnabled) null
            else "${count.text}, " + if (open) "Hide results" else "Show results"
    }

    fun reset() {
        compact()
        document = null
        val previousSize = rows.size
        rows = emptyList()
        active = -1
        pendingRow = -1
        adapter.notifyItemRangeRemoved(0, previousSize)
        layout.scrollToPositionWithOffset(0, 0)
        updateToggle()
    }

    fun bind(doc: DocumentWrapper, version: Long, lines: List<ResultLine>) {
        document = doc
        revision = version
        rows = lines
        adapter.notifyItemRangeInserted(0, rows.size)
        updateToggle()
    }

    private fun valid() = document != null && document === editor.validDocument &&
        document?.getRevision() == revision && rows.isNotEmpty()

    fun sync(index: Int) {
        updateToggle()
        val old = active
        active = rows.binarySearch { row ->
            when {
                row.last < index -> -1
                row.first > index -> 1
                else -> 0
            }
        }
        if (old >= 0 && old != active) adapter.notifyItemChanged(old)
        if (active >= 0) {
            adapter.notifyItemChanged(active)
            if (workspace.mode == Mode.COMPACT) pendingRow = active else reveal(active)
        }
    }

    private fun reveal(position: Int) {
        pendingRow = -1
        if (position !in layout.findFirstCompletelyVisibleItemPosition()..layout.findLastCompletelyVisibleItemPosition()) {
            layout.scrollToPositionWithOffset(position, 0)
        }
    }

    private fun occurrence(row: ResultLine) =
        activity.currentMatchIndex.takeIf { it in row.first..row.last } ?: row.first

    private fun jump(index: Int) {
        if (!valid()) return
        if (expanded) show(Mode.SPLIT)
        select(index)
    }

    private fun actions(row: ResultLine) {
        if (!valid()) return
        val source = rows
        val index = occurrence(row)
        val match = activity.currentMatches[index]
        val labels = arrayOf("Copy matching line", "Copy matched text", "Select line", "Bookmark line")
        MaterialAlertDialogBuilder(activity).setTitle("Line ${row.line + 1}")
            .setItems(labels) { _, action ->
                if (source !== rows || !valid()) return@setItems
                val doc = document ?: return@setItems
                when (action) {
                    0 -> copy(doc, doc.lineColToOffset(row.line, 0), doc.lineColToOffset(row.line, Int.MAX_VALUE))
                    1 -> copy(doc, match.startUtf16, match.endUtf16)
                    2 -> {
                        jump(index)
                        editor.selectLine(row.line)
                    }
                    3 -> if (doc.bookmarks().binarySearch(row.line) < 0) editor.toggleBookmark(row.line)
                }
            }.show()
    }

    private fun copy(doc: DocumentWrapper, start: Int, end: Int) {
        // Leave headroom in Android's Binder transaction for clipboard metadata.
        if (end - start > 400_000 || runCatching {
                editor.copyToClipboard(doc.getTextSlice(start, end - start))
            }.isFailure) {
            Toast.makeText(activity, "Could not copy this much text to the clipboard", Toast.LENGTH_SHORT).show()
        }
    }

    private inner class Holder(val row: LinearLayout) : RecyclerView.ViewHolder(row) {
        val marker = View(activity)
        val number = TextView(activity)
        val snippet = TextView(activity)
        val badge = TextView(activity)

        init {
            row.gravity = Gravity.CENTER_VERTICAL
            row.minimumHeight = dp(48)
            row.isFocusable = true
            row.layoutParams = RecyclerView.LayoutParams(-1, -2)
            row.addView(marker, dp(3), dp(32))
            number.gravity = Gravity.END
            number.textSize = 12f
            number.minWidth = dp(40)
            number.setPadding(dp(4), 0, dp(8), 0)
            row.addView(number, -2, -2)
            snippet.typeface = Typeface.MONOSPACE
            snippet.textSize = 14f
            snippet.setPadding(0, dp(8), dp(6), dp(8))
            row.addView(snippet, LinearLayout.LayoutParams(0, -2, 1f))
            badge.textSize = 12f
            badge.setPadding(0, 0, dp(8), 0)
            row.addView(badge, -2, -2)
            row.setOnClickListener {
                rows.getOrNull(bindingAdapterPosition)?.let { jump(occurrence(it)) }
            }
            row.setOnLongClickListener {
                rows.getOrNull(bindingAdapterPosition)?.let { actions(it) }
                true
            }
        }
    }

    private inner class Rows : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = rows.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(LinearLayout(activity))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            if (!valid()) return
            val row = rows[position]
            val theme = editor.theme
            holder.row.isSelected = position == active
            holder.marker.setBackgroundColor(if (position == active) theme.accent else 0)
            holder.number.text = (row.line + 1).toString()
            holder.number.setTextColor(theme.textSecondary)
            holder.badge.text = if (row.last > row.first) "×${row.last - row.first + 1}" else ""
            holder.badge.setTextColor(theme.textSecondary)
            holder.snippet.setTextColor(theme.textPrimary)
            holder.snippet.text = excerpt(document!!, row, occurrence(row))
        }
    }

    private fun excerpt(doc: DocumentWrapper, row: ResultLine, index: Int): CharSequence {
        val matches = activity.currentMatches
        val focus = matches[index].startUtf16
        val radius = if (expanded) 96 else 24
        val start = if (expanded) 0 else doc.lineColToOffset(row.line, 0)
        val end = if (expanded) doc.getUtf16Length() else doc.lineColToOffset(row.line, Int.MAX_VALUE)
        val window = TextWindow.read(doc, focus, focus, minOf(radius, focus - start),
            minOf(radius, (end - focus).coerceAtLeast(0))) ?: return ""
        val base = window.offset
        val text = SpannableStringBuilder(window.text.replace('\r', ' ').replace('\n', '↵'))
        for (i in row.first..row.last) {
            val hit = matches[i]
            val left = (hit.startUtf16 - base).coerceAtLeast(0)
            if (left > text.length) break
            val right = (hit.endUtf16 - base).coerceAtMost(text.length)
            val current = i == activity.currentMatchIndex
            if (left < right) {
                val color = if (current) 0xffffb74d.toInt() else 0x66ffb74d
                text.setSpan(BackgroundColorSpan(color), left, right, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (current) text.setSpan(ForegroundColorSpan(0xff201809.toInt()), left, right, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        if (matches[index].endUtf16 == focus) {
            val offset = focus - base
            text.insert(offset, "│")
            if (index == activity.currentMatchIndex) text.setSpan(
                BackgroundColorSpan(0xffffb74d.toInt()), offset, offset + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (base > start) text.insert(0, "…")
        if (base + window.text.length < end) text.append("…")
        return text
    }
}
