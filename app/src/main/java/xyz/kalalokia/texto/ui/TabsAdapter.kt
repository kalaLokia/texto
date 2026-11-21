package xyz.kalalokia.texto.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.data.Tab

class TabsAdapter(
    private var tabs: List<Tab>,
    private var activeTabIndex: Int,
    private val onTabClick: (Tab, Int) -> Unit,
    private val onTabCloseClick: (Tab, Int) -> Unit,
    private val onStartDrag: ((RecyclerView.ViewHolder) -> Unit)? = null
) : RecyclerView.Adapter<TabsAdapter.TabViewHolder>() {

    fun updateData(newTabs: List<Tab>, newActiveIndex: Int) {
        tabs = newTabs
        activeTabIndex = newActiveIndex
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TabViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_tab, parent, false)
        return TabViewHolder(view)
    }

    override fun onBindViewHolder(holder: TabViewHolder, position: Int) {
        val tab = tabs[position]
        val isActive = position == activeTabIndex
        holder.bind(tab, isActive)
    }

    override fun getItemCount(): Int = tabs.size

    inner class TabViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val root: View = itemView.findViewById(R.id.tabItemRoot)
        val ivGripHandle: ImageView = itemView.findViewById(R.id.ivGripHandle)
        val tvTitle: TextView = itemView.findViewById(R.id.tvTabTitle)
        val tvModifiedDot: TextView = itemView.findViewById(R.id.tvTabModifiedDot)
        val tvSubtitle: TextView = itemView.findViewById(R.id.tvTabSubtitle)
        val btnClose: ImageView = itemView.findViewById(R.id.btnTabClose)

        fun bind(tab: Tab, isActive: Boolean) {
            tvTitle.text = tab.title
            tvTitle.isSelected = true
            tvModifiedDot.visibility = if (tab.isModified) View.VISIBLE else View.GONE

            tvSubtitle.text = if (tab.uri != null) {
                formatDisplayPath(itemView.context, tab.uri!!)
            } else {
                "Draft"
            }

            if (isActive) {
                root.setBackgroundResource(R.drawable.bg_tab_item_active)
            } else {
                root.setBackgroundResource(android.R.color.transparent)
            }

            root.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onTabClick(tab, pos)
                }
            }

            btnClose.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onTabCloseClick(tab, pos)
                }
            }

            ivGripHandle.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    onStartDrag?.invoke(this)
                }
                false
            }
        }
    }

    companion object {
        fun formatDisplayPath(context: Context, uri: Uri): String {
            if (uri.scheme == "file") {
                val path = uri.path ?: return uri.toString()
                val file = java.io.File(path)
                val parent = file.parent ?: return "/"
                return parent.replace("/storage/emulated/0/", "")
                    .replace("/storage/emulated/0", "Internal storage")
                    .removePrefix("/")
                    .ifEmpty { "Internal storage" }
            }

            val authority = uri.authority ?: ""

            // 1. Check for Downloads provider
            if (authority == "com.android.providers.downloads.documents" ||
                authority.contains("downloads", ignoreCase = true)
            ) {
                try {
                    if (DocumentsContract.isDocumentUri(context, uri)) {
                        val docId = DocumentsContract.getDocumentId(uri)
                        if (docId != null && docId.startsWith("raw:")) {
                            val rawPath = docId.removePrefix("raw:")
                            val file = java.io.File(rawPath)
                            val parent = file.parent
                            if (!parent.isNullOrEmpty()) {
                                return parent.replace("/storage/emulated/0/", "")
                                    .replace("/storage/emulated/0", "Downloads")
                                    .ifEmpty { "Downloads" }
                            }
                        }
                    }
                } catch (_: Exception) {}
                return "Downloads"
            }

            // 2. Check for External Storage Provider
            try {
                if (DocumentsContract.isDocumentUri(context, uri)) {
                    val docId = DocumentsContract.getDocumentId(uri)
                    if (docId != null) {
                        if (docId.startsWith("primary:")) {
                            val rel = docId.removePrefix("primary:")
                            return if (rel.contains("/")) {
                                rel.substringBeforeLast("/")
                            } else {
                                "Internal storage"
                            }
                        } else if (docId.contains(":") && !docId.startsWith("document:")) {
                            val parts = docId.split(":", limit = 2)
                            val rel = parts[1]
                            return if (rel.contains("/")) {
                                rel.substringBeforeLast("/")
                            } else {
                                parts[0]
                            }
                        }
                    }
                }
            } catch (_: Exception) {}

            // 3. Check MediaStore / media documents provider
            try {
                val projection = arrayOf(MediaStore.MediaColumns.DATA, "relative_path")
                context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val relIdx = cursor.getColumnIndex("relative_path")
                        if (relIdx >= 0) {
                            val rel = cursor.getString(relIdx)
                            if (!rel.isNullOrEmpty()) return rel.trim('/', '\\')
                        }
                        val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                        if (dataIdx >= 0) {
                            val path = cursor.getString(dataIdx)
                            if (!path.isNullOrEmpty()) {
                                val file = java.io.File(path)
                                val parent = file.parent
                                if (!parent.isNullOrEmpty()) {
                                    return parent.replace("/storage/emulated/0/", "")
                                        .replace("/storage/emulated/0", "Internal storage")
                                        .ifEmpty { "Internal storage" }
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {}

            // 4. Fallback: parse path segments, avoiding internal document IDs
            val segments = uri.pathSegments
            if (!segments.isNullOrEmpty()) {
                val last = Uri.decode(segments.last())
                if (segments.size > 1) {
                    val parent = Uri.decode(segments[segments.size - 2])
                    if (parent != "document" && !last.all { it.isDigit() }) {
                        return "$parent / $last"
                    }
                }
                if (!last.all { it.isDigit() } && last != "document") {
                    return last
                }
            }

            return "Documents"
        }
    }
}
