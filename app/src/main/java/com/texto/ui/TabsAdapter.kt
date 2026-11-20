package com.texto.ui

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
            tvModifiedDot.visibility = if (tab.isModified) View.VISIBLE else View.GONE

            val subtitle = when {
                tab.uri != null -> {
                    val segments = tab.uri?.pathSegments
                    if (!segments.isNullOrEmpty() && segments.size > 1) {
                        "${segments[segments.size - 2]} / ${segments.last()}"
                    } else {
                        tab.uri?.lastPathSegment ?: tab.uri.toString()
                    }
                }
                tab.isModified -> "Not saved"
                else -> "Draft"
            }
            tvSubtitle.text = subtitle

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
}
