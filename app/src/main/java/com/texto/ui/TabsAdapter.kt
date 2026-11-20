package com.texto.ui

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.texto.R
import com.texto.data.Tab

class TabsAdapter(
    private var tabs: List<Tab>,
    private var activeTabIndex: Int,
    private val onTabClick: (Tab, Int) -> Unit,
    private val onTabCloseClick: (Tab, Int) -> Unit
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
        private val root: View = itemView.findViewById(R.id.tabItemRoot)
        private val tvTitle: TextView = itemView.findViewById(R.id.tvTabTitle)
        private val tvModifiedDot: TextView = itemView.findViewById(R.id.tvTabModifiedDot)
        private val tvSubtitle: TextView = itemView.findViewById(R.id.tvTabSubtitle)
        private val btnClose: TextView = itemView.findViewById(R.id.btnTabClose)

        fun bind(tab: Tab, isActive: Boolean) {
            tvTitle.text = tab.title
            tvModifiedDot.visibility = if (tab.isModified) View.VISIBLE else View.GONE

            val subtitle = when {
                tab.uri != null -> tab.uri?.lastPathSegment ?: tab.uri.toString()
                tab.isModified -> "Not saved"
                else -> "Draft"
            }
            tvSubtitle.text = subtitle

            if (isActive) {
                root.setBackgroundColor(Color.parseColor("#2A2A2A"))
                tvTitle.setTextColor(Color.parseColor("#03DAC6"))
            } else {
                root.setBackgroundColor(Color.TRANSPARENT)
                tvTitle.setTextColor(Color.parseColor("#FFFFFF"))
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
        }
    }
}
