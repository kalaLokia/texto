package com.texto.ui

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
import com.texto.R
import com.texto.data.Tab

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
                return uri.path ?: uri.toString()
            }
            try {
                if (DocumentsContract.isDocumentUri(context, uri)) {
                    val docId = DocumentsContract.getDocumentId(uri)
                    if (docId != null) {
                        if (docId.startsWith("primary:")) {
                            return "/storage/emulated/0/${docId.removePrefix("primary:")}"
                        } else if (docId.contains(":") && !docId.startsWith("document:")) {
                            val parts = docId.split(":", limit = 2)
                            return "/storage/${parts[0]}/${parts[1]}"
                        }
                    }
                }
            } catch (_: Exception) {}

            try {
                context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                        if (idx >= 0) {
                            val path = cursor.getString(idx)
                            if (!path.isNullOrEmpty()) return path
                        }
                    }
                }
            } catch (_: Exception) {}

            val segments = uri.pathSegments
            return if (!segments.isNullOrEmpty() && segments.size > 1) {
                val last = Uri.decode(segments.last())
                val parent = Uri.decode(segments[segments.size - 2])
                if (last.contains(":") && !last.startsWith("document:")) {
                    last.replace("primary:", "/storage/emulated/0/")
                } else {
                    "$parent / $last"
                }
            } else {
                uri.lastPathSegment?.let { Uri.decode(it) } ?: uri.toString()
            }
        }
    }
}
