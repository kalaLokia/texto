package xyz.kalalokia.texto.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.text.TextUtils
import android.view.*
import android.widget.*
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import xyz.kalalokia.texto.data.*

internal class TabsAdapter(private val page: TabPage) : RecyclerView.Adapter<TabsAdapter.Holder>() {
    private data class Row(val name: String, val path: String = "", val tab: Tab? = null,
                           val recent: RecentFile? = null, var folder: String = "")
    private val rows = mutableListOf<Row>()
    private val paths = object : android.util.LruCache<Uri, String>(80) {}
    private val resolver = xyz.kalalokia.texto.core.LatestTask { page.host.runOnUiThread(it) }
    fun close() = resolver.close()
    private fun path(uri: Uri) = paths.get(uri) ?: if (uri.scheme == "file")
        formatDisplayPath(page.host, uri) else uri.toString()

    private fun resolveLocations(files: List<RecentFile>) {
        val pending = (page.model.tabs.mapNotNull { it.uri } + files.map { Uri.parse(it.uriString) })
            .distinct().filter { it.scheme == "content" && paths.get(it) == null }
        if (pending.isEmpty()) return
        val app = page.host.applicationContext
        resolver.submit({ pending.associateWith { formatDisplayPath(app, it) } }) { result ->
            val resolved = result.getOrNull() ?: return@submit
            resolved.forEach { (uri, location) -> paths.put(uri, location) }
            if (resolved.any { it.key.toString() != it.value }) page.refresh()
        }
    }

    fun update(recent: Boolean, query: String) {
        rows.clear()
        val history = if (recent || page.searching) page.history.getRecentFiles() else emptyList()
        resolveLocations(history)
        fun section(label: String, items: List<Row>) {
            val matches = items.filter { it.name.contains(query, true) || it.path.contains(query, true) }
            if (matches.isEmpty()) return
            if (page.searching || recent) rows.add(Row(label))
            val groups = matches.groupBy { it.name }
            for (item in matches) {
                val parent = item.path.substringBeforeLast('/', "")
                val peers = groups.getValue(item.name)
                item.folder = if (item.path.startsWith("/")) {
                    val parts = parent.split('/')
                    (1..parts.size).map { parts.takeLast(it).joinToString("/") }.firstOrNull { suffix ->
                        peers.none { it !== item && it.path.substringBeforeLast('/').endsWith("/$suffix") }
                    } ?: parent
                } else Uri.parse(item.path).authority.orEmpty().let {
                    if (peers.size > 1) item.path else it
                }
                rows.add(item)
            }
        }
        if (!recent || page.searching) section("Open files", page.model.tabs.map {
            Row(it.title, it.uri?.let(::path).orEmpty(), tab = it)
        })
        if (recent || page.searching) {
            val files = history.map { Row(it.title, path(Uri.parse(it.uriString)), recent = it) }
            if (page.searching) section("Recent files", files)
            else files.groupBy { android.text.format.DateFormat.getMediumDateFormat(page.host).format(java.util.Date(it.recent!!.lastOpened)) }
                .forEach { (date, items) -> section(date, items) }
        }
        if (rows.isEmpty()) rows.add(Row(if (page.searching) "No matching files" else "No recent files"))
        notifyDataSetChanged()
    }

    fun move(from: Int, to: Int) {
        rows.add(to, rows.removeAt(from))
        notifyItemMoved(from, to)
    }

    override fun getItemCount() = rows.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(LinearLayout(parent.context))
    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(position)
    override fun onViewAttachedToWindow(holder: Holder) = holder.preview()

    inner class Holder(private val box: LinearLayout) : RecyclerView.ViewHolder(box) {
        private val line = LinearLayout(page.host).apply { gravity = Gravity.CENTER_VERTICAL }
        private val handle = page.button("≡", "Reorder") {}
        private val title = TextView(page.host).apply {
            textSize = 16f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        private val dot = TextView(page.host)
        private val end = page.button("×", "Close") {}
        private val detail = TextView(page.host).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.START }
        private val sample = TextView(page.host).apply { maxLines = 3 }
        private var current: Tab? = null
        init {
            box.layoutParams = RecyclerView.LayoutParams(-1, -2).apply { setMargins(page.dp(4),page.dp(4),page.dp(4),page.dp(4)) }
            box.orientation = LinearLayout.VERTICAL
            box.setPadding(0, 0, 0, page.dp(8))
            box.addView(line)
            line.addView(handle, page.dp(48), -2)
            line.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            line.addView(dot)
            line.addView(end, page.dp(48), -2)
            box.addView(sample)
            box.addView(detail)
            box.isFocusable = true
        }

        fun preview() {
            val tab = current ?: return
            if (!tab.document.isValid || (!page.grid && tab.uri != null)) return
            val text = tab.document.getTextSlice(0, 160).trim()
            if (page.grid) sample.text = text
            else detail.text = text.replace('\n', ' ').ifEmpty { "Draft" }
        }

        fun bind(position: Int) {
            val item = rows[position]
            val tab = item.tab
            current = tab
            val recent = item.recent
            val normal = tab != null && !page.searching
            val c = page.colors
            val selected = tab != null && if (page.selecting) tab.id in page.checked else tab === page.model.activeTab
            box.background = page.shape(if (selected) c.accentBg else if (page.grid) c.surface else c.pageBackground)
            box.isSelected = selected
            box.isFocusable = tab != null || recent != null
            title.text = (if (tab?.pinned == true) "⚑ " else "") + item.name
            title.setCompoundDrawablesWithIntrinsicBounds(
                if (page.grid || (tab == null && recent == null)) 0
                else if (item.name.endsWith(".md", true)) xyz.kalalokia.texto.R.drawable.ic_reader
                else xyz.kalalokia.texto.R.drawable.ic_files, 0, 0, 0)
            title.compoundDrawablePadding = page.dp(6)
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(title, android.content.res.ColorStateList.valueOf(c.textMuted))
            title.setTextColor(if (selected) c.accent else c.textPrimary)
            title.setPadding(page.dp(6), page.dp(8), 0, page.dp(8))
            handle.isVisible = normal
            handle.text = when {
                !page.selecting -> "≡"
                selected -> "☑"
                else -> "☐"
            }
            handle.setTextColor(c.textSecondary)
            handle.contentDescription = if (page.selecting) {
                if (selected) "Deselect ${item.name}" else "Select ${item.name}"
            } else "Reorder ${item.name}"
            handle.isSelected = page.selecting && selected
            handle.setOnTouchListener { _, event ->
                if (!page.selecting && event.actionMasked == MotionEvent.ACTION_DOWN) page.drag.startDrag(this)
                false
            }
            handle.setOnClickListener {
                if (tab == null) return@setOnClickListener
                if (page.selecting) page.select(tab)
                else PopupMenu(page.host, handle).apply {
                    val index = page.model.tabs.indexOf(tab)
                    for (delta in listOf(-1, 1)) {
                        if (page.model.tabs.getOrNull(index + delta)?.pinned == tab.pinned)
                            menu.add(if (delta < 0) "Move earlier" else "Move later").setOnMenuItemClickListener {
                                page.model.moveTab(index, index + delta)
                            }
                    }
                    show()
                }
            }
            dot.isVisible = false
            dot.setTextColor(c.modified)
            if (tab != null) dot.showIndicator(tab)
            end.isVisible = !page.searching && !page.selecting && (normal || recent != null)
            end.text = if (normal) "×" else "⋮"
            end.contentDescription = if (normal) "Close ${item.name}" else "Options for ${item.name}"
            end.setTextColor(c.textSecondary)
            end.setOnClickListener {
                if (tab != null && page.model.tabs.any { it === tab }) page.host.requestCloseTab(tab)
                else if (recent != null) page.recentMenu(end, recent, item.path)
            }
            sample.isVisible = page.grid
            sample.text = ""
            sample.setPadding(page.dp(12),0,page.dp(12),0)
            sample.setTextColor(c.textSecondary)
            detail.isVisible = tab != null || recent != null
            detail.setTextColor(c.textSecondary)
            detail.setPadding(page.dp(if (normal && !page.grid) 54 else 12),0,page.dp(8),0)
            val time = recent?.let { android.text.format.DateFormat.getTimeFormat(page.host).format(java.util.Date(it.lastOpened)) }
            detail.text = listOfNotNull(item.folder.ifEmpty { "Draft" }, time).joinToString(" · ")
            box.setOnClickListener {
                if (tab != null) page.activate(tab) else if (recent != null) page.open(recent)
            }
            box.setOnLongClickListener {
                if (tab == null || !normal || page.selecting) false
                else { page.menu(box, tab); true }
            }
            if (box.isAttachedToWindow) preview()
        }
    }

    companion object {
        @Suppress("UNUSED_PARAMETER")
        fun formatDisplayPath(context: Context, uri: Uri): String {
            val id = if (uri.scheme == "content") runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull().orEmpty() else ""
            val path = when {
                uri.scheme == "file" -> uri.path
                uri.authority == "com.android.externalstorage.documents" && id.startsWith("primary:") ->
                    "/storage/emulated/0/" + id.removePrefix("primary:")
                uri.authority == "com.android.providers.downloads.documents" && id.startsWith("raw:/") -> id.removePrefix("raw:")
                else -> null
            } ?: return uri.toString()
            return if (path.startsWith("/sdcard/")) "/storage/emulated/0/" + path.removePrefix("/sdcard/") else path
        }
    }
}

internal fun TextView.showIndicator(tab: Tab) {
    val modified = tab.isModified
    if (modified) tab.saved = false
    val label = when {
        tab.saving -> (if (modified) "●…" else "…") to "Saving"
        modified -> "●" to "Unsaved"
        tab.saved -> "✓" to "Saved"
        else -> null
    }
    visibility = if (label == null) View.GONE else View.VISIBLE
    text = label?.first
    contentDescription = label?.second
}
