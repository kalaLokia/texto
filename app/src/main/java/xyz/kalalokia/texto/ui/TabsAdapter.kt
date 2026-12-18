package xyz.kalalokia.texto.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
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
            tvModifiedDot.showIndicator(tab)

            tvSubtitle.text = if (tab.uri != null) {
                formatDisplayPath(itemView.context, tab.uri!!)
            } else {
                "[Draft]"
            }
            tvSubtitle.isSelected = true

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
                return if (path.startsWith("/sdcard")) {
                    path.replaceFirst("/sdcard", "/storage/emulated/0")
                } else {
                    path
                }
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
                            return if (rawPath.startsWith("/sdcard")) {
                                rawPath.replaceFirst("/sdcard", "/storage/emulated/0")
                            } else {
                                rawPath
                            }
                        }
                    }
                } catch (_: Exception) {}
                val displayName = queryDisplayName(context, uri)
                return if (displayName != null) "/storage/emulated/0/Download/$displayName" else "/storage/emulated/0/Download"
            }

            // 2. Check for External Storage Provider
            try {
                if (DocumentsContract.isDocumentUri(context, uri)) {
                    val docId = DocumentsContract.getDocumentId(uri)
                    if (docId != null) {
                        if (docId.startsWith("primary:")) {
                            val rel = docId.removePrefix("primary:").trimStart('/')
                            return "/storage/emulated/0/$rel"
                        } else if (docId.contains(":") && !docId.startsWith("document:")) {
                            val parts = docId.split(":", limit = 2)
                            val rel = parts[1].trimStart('/')
                            return "/storage/${parts[0]}/$rel"
                        }
                    }
                }
            } catch (_: Exception) {}

            // 3. Check MediaStore / media documents provider
            try {
                val projection = arrayOf(MediaStore.MediaColumns.DATA, "relative_path", OpenableColumns.DISPLAY_NAME)
                context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                        if (dataIdx >= 0) {
                            val path = cursor.getString(dataIdx)
                            if (!path.isNullOrEmpty()) {
                                return if (path.startsWith("/sdcard")) {
                                    path.replaceFirst("/sdcard", "/storage/emulated/0")
                                } else {
                                    path
                                }
                            }
                        }
                        val relIdx = cursor.getColumnIndex("relative_path")
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (relIdx >= 0 && nameIdx >= 0) {
                            val rel = cursor.getString(relIdx)?.trim('/') ?: ""
                            val name = cursor.getString(nameIdx) ?: ""
                            if (rel.isNotEmpty() && name.isNotEmpty()) {
                                return "/storage/emulated/0/$rel/$name"
                            }
                        }
                    }
                }
            } catch (_: Exception) {}

            // 4. Termux Document Provider
            if (authority == "com.termux.documents") {
                try {
                    val docId = DocumentsContract.getDocumentId(uri)
                    if (!docId.isNullOrEmpty()) {
                        return docId
                    }
                } catch (_: Exception) {}
            }

            // 5. Fallback: parse path segments, avoiding internal document IDs
            val displayName = queryDisplayName(context, uri)
            val segments = uri.pathSegments
            if (!segments.isNullOrEmpty()) {
                val last = Uri.decode(segments.last())
                if (displayName != null) {
                    return "/storage/emulated/0/Documents/$displayName"
                }
                if (!last.all { it.isDigit() } && last != "document") {
                    return "/storage/emulated/0/$last"
                }
            }

            return if (displayName != null) "/storage/emulated/0/$displayName" else "/storage/emulated/0/Documents"
        }

        private fun queryDisplayName(context: Context, uri: Uri): String? {
            return try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                }
            } catch (_: Exception) {
                null
            }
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
