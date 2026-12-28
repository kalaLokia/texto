package xyz.kalalokia.texto.ui

import androidx.core.net.toUri
import android.content.Context
import android.icu.text.RelativeDateTimeFormatter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import android.graphics.Typeface
import android.net.Uri
import android.provider.DocumentsContract
import android.text.TextUtils
import android.view.*
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import xyz.kalalokia.texto.core.isMarkdownEligible
import xyz.kalalokia.texto.data.*
import xyz.kalalokia.texto.R

internal fun recentDayLabel(context: Context, date: LocalDate, today: LocalDate): String {
    val locale = context.resources.configuration.locales[0]
    if (date == today || date == today.minusDays(1)) {
        val formatter = RelativeDateTimeFormatter.getInstance(locale)
        val direction = if (date == today) RelativeDateTimeFormatter.Direction.THIS
            else RelativeDateTimeFormatter.Direction.LAST
        return formatter.format(direction, RelativeDateTimeFormatter.AbsoluteUnit.DAY)
            .replaceFirstChar { it.titlecase(locale) }
    }
    val instant = date.atStartOfDay(ZoneId.systemDefault()).toInstant()
    return android.text.format.DateFormat.getMediumDateFormat(context).format(java.util.Date.from(instant))
}

internal class TabsAdapter(private val page: TabPage) : RecyclerView.Adapter<TabsAdapter.Holder>() {
    private data class Row(val name: String, val path: String = "", val tab: Tab? = null,
                           val recent: RecentFile? = null, var folder: String = "")
    private val rows = mutableListOf<Row>()
    private val providers = mutableMapOf<String, String>()
    private val resolver = xyz.kalalokia.texto.core.LatestTask { page.host.runOnUiThread(it) }
    fun close() = resolver.close()

    private fun resolveLocations(files: List<RecentFile>) {
        val authorities = (page.model.tabs.mapNotNull { it.uri } + files.map { it.uriString.toUri() })
            .filter { it.scheme == "content" }.mapNotNull { it.authority }.toSet()
        providers.keys.retainAll(authorities)
        val pending = authorities - providers.keys
        if (pending.isEmpty()) return resolver.cancel()
        val app = page.host.applicationContext
        resolver.submit({ pending.associateWith { providerLabel(app, it) } }) { result ->
            providers.putAll(result.getOrNull() ?: return@submit)
            page.refresh()
        }
    }

    private fun path(uri: Uri) = formatDisplayPath(page.host, uri)

    fun update(recent: Boolean, query: String) {
        rows.clear()
        val history = if (recent || page.searching) page.history.getRecentFiles() else emptyList()
        resolveLocations(history)
        fun section(label: String, items: List<Row>) {
            val matches = items.filter { it.name.contains(query, true) || it.path.contains(query, true) ||
                it.folder.contains(query, true) }
            if (matches.isEmpty()) return
            if (page.searching || recent) rows.add(Row(label))
            rows.addAll(matches)
        }
        fun locations(items: List<Row>): List<Row> {
            for (item in items) {
                val authority = item.path.toUri().authority
                item.folder = location(item.path, providers[authority])
            }
            return items
        }
        if (!recent || page.searching) section("Open files", locations(page.model.tabs.map {
            Row(it.title, it.uri?.let(::path).orEmpty(), tab = it)
        }))
        if (recent || page.searching) {
            val files = locations(history.map { Row(it.title, path(it.uriString.toUri()), recent = it) })
            if (page.searching) section("Recent files", files)
            else {
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now(zone)
                files.groupBy { Instant.ofEpochMilli(it.recent!!.lastOpened).atZone(zone).toLocalDate() }
                    .forEach { (date, items) -> section(recentDayLabel(page.host, date, today), items) }
            }
        }
        if (rows.isEmpty() && page.searching) rows.add(Row("No matching files"))
        notifyDataSetChanged()
    }

    fun move(from: Int, to: Int) {
        rows.add(to, rows.removeAt(from))
        notifyItemMoved(from, to)
    }

    override fun getItemViewType(position: Int) = if (page.grid) 1 else 0
    override fun getItemCount() = rows.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(LinearLayout(parent.context), viewType == 1)
    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(position)
    override fun onViewAttachedToWindow(holder: Holder) = holder.preview()

    inner class Holder(private val box: LinearLayout, private val grid: Boolean) : RecyclerView.ViewHolder(box) {
        private val line = LinearLayout(page.host).apply { gravity = Gravity.CENTER_VERTICAL }
        private val handle = page.button("≡", "Reorder") {}
        private val title = TextView(page.host).apply {
            textSize = if (grid) 14f else 16f
            if (grid) {
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                minHeight = page.dp(48)
                gravity = Gravity.CENTER_VERTICAL
            }
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        private val dot = TextView(page.host).apply { textSize = 11f }
        private val file = ImageView(page.host)
        private val end = page.button("", "Close") {}
        private val detail = TextView(page.host).apply { ellipsize = TextUtils.TruncateAt.MIDDLE }
        private val sample = TextView(page.host).apply {
            setLines(3)
            ellipsize = TextUtils.TruncateAt.END
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setPadding(page.dp(10), 0, page.dp(10), 0)
        }
        private var current: Tab? = null
        private var reorderAction: Int? = null
        init {
            box.layoutParams = RecyclerView.LayoutParams(-1, -2).apply { setMargins(page.dp(8),page.dp(4),page.dp(8),page.dp(4)) }
            box.orientation = LinearLayout.VERTICAL
            box.setPadding(0, page.dp(4), 0, page.dp(4))
            box.addView(line)
            if (!grid) line.addView(handle, page.dp(48), page.dp(48))
            line.addView(file, page.dp(30), page.dp(22))
            val labels = LinearLayout(page.host).apply { orientation = LinearLayout.VERTICAL }
            line.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            val heading = LinearLayout(page.host).apply { gravity = Gravity.CENTER_VERTICAL }
            labels.addView(heading)
            heading.addView(dot, page.dp(14), -2)
            heading.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            line.addView(end, page.dp(48), page.dp(48))
            if (grid) {
                line.addView(handle, page.dp(48), page.dp(48))
                box.addView(sample)
                box.addView(detail)
                title.setOnClickListener { box.performClick() }
                val slop = ViewConfiguration.get(page.host).scaledTouchSlop
                var downX = 0f
                var downY = 0f
                title.setOnTouchListener { view, event ->
                    if (page.selecting) return@setOnTouchListener false
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downX = event.x
                            downY = event.y
                            // Keep vertical drags on the title while distinguishing them from taps.
                            view.parent.requestDisallowInterceptTouchEvent(true)
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (kotlin.math.hypot(event.x - downX, event.y - downY) > slop) {
                                view.parent.requestDisallowInterceptTouchEvent(false)
                                view.cancelPendingInputEvents()
                                view.isPressed = false
                                page.drag.startDrag(this)
                            }
                        }
                        MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP ->
                            view.parent.requestDisallowInterceptTouchEvent(false)
                    }
                    false
                }
            } else {
                labels.addView(detail)
                handle.setOnTouchListener { _, event ->
                    if (!page.selecting && event.actionMasked == MotionEvent.ACTION_DOWN) page.drag.startDrag(this)
                    false
                }
            }
            box.isFocusable = true
        }

        private fun reorder(anchor: View, tab: Tab) {
            page.popup(anchor) {
                val index = page.model.tabs.indexOf(tab)
                for (delta in listOf(-1, 1)) {
                    if (page.model.tabs.getOrNull(index + delta)?.pinned != tab.pinned) continue
                    menu.add(if (delta < 0) "Move earlier" else "Move later").setOnMenuItemClickListener {
                        val from = page.model.tabs.indexOf(tab)
                        page.model.moveTab(from, from + delta)
                    }
                }
            }
        }

        fun preview() {
            val tab = current ?: return
            if (grid && tab.document.isValid) sample.text = tab.document.getTextSlice(0, 160).trim()
        }

        private fun TextView.icon(resource: Int, tint: Int) {
            background = if (resource == 0) null else android.graphics.drawable.InsetDrawable(
                page.host.getDrawable(resource)!!.mutate().apply { setTint(tint) }, page.dp(13))
        }

        fun bind(position: Int) {
            val item = rows[position]
            val tab = item.tab
            current = tab
            val recent = item.recent
            val normal = tab != null && !page.searching
            val c = page.colors
            val selected = tab != null && if (page.selecting) tab.id in page.checked else tab === page.model.activeTab
            box.background = page.shape(if (selected) c.managerSelected else if (page.grid) c.surface else c.pageBackground)
            box.isSelected = selected
            box.isFocusable = tab != null || recent != null
            title.text = (if (tab?.pinned == true) "⚑ " else "") + item.name
            file.isVisible = tab != null || recent != null
            file.setImageResource(if (isMarkdownEligible(item.name)) R.drawable.ic_reader else R.drawable.ic_files)
            file.setColorFilter(c.textMuted)
            title.setTextColor(if (selected) c.managerSelectedTitle else c.textPrimary)
            title.setPadding(0, page.dp(4), 0, page.dp(4))
            handle.icon(if (page.selecting) 0 else R.drawable.ic_grip, c.textSecondary)
            handle.isVisible = normal && (!grid || page.selecting)
            handle.text = when {
                !page.selecting -> ""
                selected -> "☑"
                else -> "☐"
            }
            handle.setTextColor(c.textSecondary)
            handle.contentDescription = if (page.selecting) {
                if (selected) "Deselect ${item.name}" else "Select ${item.name}"
            } else "Reorder ${item.name}"
            handle.isSelected = page.selecting && selected
            if (grid) {
                reorderAction?.let { ViewCompat.removeAccessibilityAction(title, it) }
                reorderAction = if (page.selecting || tab == null) null else
                    ViewCompat.addAccessibilityAction(title, "Reorder") { _, _ ->
                        reorder(title, tab)
                        true
                    }
            }
            handle.setOnClickListener {
                if (tab == null) return@setOnClickListener
                if (page.selecting) page.select(tab) else reorder(handle, tab)
            }
            dot.visibility = View.GONE
            dot.setTextColor(c.modified)
            if (tab != null) dot.showIndicator(tab)
            if (!grid && normal && !dot.isVisible) dot.visibility = View.INVISIBLE
            end.isVisible = !page.searching && !page.selecting && (normal || recent != null)
            end.icon(if (normal) R.drawable.ic_close else 0, c.textSecondary)
            end.text = if (normal) "" else "⋮"
            end.contentDescription = if (normal) "Close ${item.name}" else "Options for ${item.name}"
            end.setTextColor(c.textSecondary)
            end.setOnClickListener {
                if (tab != null && page.model.tabs.any { it === tab }) page.host.requestCloseTab(tab)
                else if (recent != null) page.recentMenu(end, recent, item.path)
            }
            sample.isVisible = grid
            sample.text = ""
            sample.setTextColor(c.textSecondary)
            detail.isVisible = tab != null || recent != null
            detail.setTextColor(c.textSecondary)
            detail.textSize = if (grid) 11f else 13f
            detail.maxLines = if (!grid && page.host.resources.configuration.fontScale > 1f) 3 else 1
            detail.ellipsize = if (detail.maxLines == 1) TextUtils.TruncateAt.MIDDLE else TextUtils.TruncateAt.END
            if (grid) detail.setPadding(page.dp(10), page.dp(8), page.dp(10), page.dp(6))
            else detail.setPadding(if (dot.visibility != View.GONE) page.dp(14) else 0, 0, page.dp(4), page.dp(4))
            val time = recent?.let { android.text.format.DateFormat.getTimeFormat(page.host).format(java.util.Date(it.lastOpened)) }
            detail.text = listOfNotNull(item.folder, time).joinToString(" · ")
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
        fun providerLabel(context: Context, authority: String): String = runCatching {
            val pm = context.packageManager
            pm.resolveContentProvider(authority, 0)?.loadLabel(pm)?.toString()?.trim()
                ?.takeIf { it.isNotEmpty() && "://" !in it }
        }.getOrNull() ?: "External file"

        fun location(path: String, provider: String?): String {
            if (path.isEmpty()) return "Unsaved draft"
            if (path.startsWith('/')) return path.substringBeforeLast('/').ifEmpty { "/" }
            // The external storage provider defines volume:relative/path. A USB
            // document need not have a filesystem mount accessible to this app.
            val uri = path.toUri()
            if (uri.scheme == "content" && uri.authority == "com.android.externalstorage.documents") {
                val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull().orEmpty()
                val volume = id.substringBefore(':', "")
                if (volume.isNotEmpty() && '/' !in volume) {
                    val parent = id.substringAfter(':').substringBeforeLast('/', "")
                    return "$volume:/$parent"
                }
            }
            return provider ?: "External file"
        }

        @Suppress("DEPRECATION")
        private val primaryRoot by lazy { android.os.Environment.getExternalStorageDirectory().absolutePath }

        @Suppress("UNUSED_PARAMETER")
        fun formatDisplayPath(context: Context, uri: Uri): String {
            val id = if (uri.scheme == "content") runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull().orEmpty() else ""
            val path = when {
                uri.scheme == "file" -> uri.path
                uri.authority == "com.android.externalstorage.documents" && id.startsWith("primary:") ->
                    "$primaryRoot/" + id.removePrefix("primary:")
                uri.authority == "com.android.providers.downloads.documents" && id.startsWith("raw:/") -> id.removePrefix("raw:")
                else -> null
            } ?: return uri.toString()
            return if (path.startsWith("/sdcard/")) "$primaryRoot/" + path.removePrefix("/sdcard/") else path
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
