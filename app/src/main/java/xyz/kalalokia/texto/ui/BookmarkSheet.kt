package xyz.kalalokia.texto.ui

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialog
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.editor.EditorView

/** The list reads excerpts only for bound rows. Never retain document text in the session metadata. */
internal class BookmarkSheet(
    private val context: Context,
    private val editor: EditorView,
    private val doc: DocumentWrapper
) {
    val dialog = BottomSheetDialog(context)
    private val revision = doc.getRevision()
    private val current = doc.offsetToLineCol(editor.selectionManager.cursorOffset).first
    private val theme = editor.theme
    private var lines = doc.bookmarks()
    private var pageStart = 0
    private var excerpts = emptyArray<String>()
    private val toggle = label().apply {
        id = R.id.bookmarkToggle
        setTextColor(theme.accent)
        setOnClickListener { change(current) }
    }
    private val empty = label().apply { setText(R.string.bookmark_empty) }
    private val list = ListView(context).apply { id = R.id.bookmarkList }

    private fun dp(n: Int) = (n * context.resources.displayMetrics.density).toInt()

    private fun label() = TextView(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(48)
        setPadding(dp(16), dp(6), dp(16), dp(6))
        setTextColor(theme.textPrimary)
    }

    private fun valid(): Boolean {
        if (editor.validDocument === doc && doc.getRevision() == revision) return true
        dialog.dismiss()
        return false
    }

    private fun change(line: Int) {
        if (!valid()) return
        editor.toggleBookmark(line)
        lines = doc.bookmarks()
        render()
    }

    private fun render() {
        val action = if (lines.binarySearch(current) >= 0) R.string.bookmark_remove else R.string.bookmark_add
        toggle.text = context.getString(action, current + 1)
        empty.visibility = if (lines.isEmpty()) View.VISIBLE else View.GONE
        list.visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE
        excerpts = emptyArray()
        adapter.notifyDataSetChanged()
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = lines.size
        override fun getItem(position: Int) = lines[position]
        override fun getItemId(position: Int) = lines[position].toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView as? LinearLayout ?: LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(label().apply {
                    id = R.id.bookmarkJump
                    isFocusable = true
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(ImageButton(context).apply {
                    id = R.id.bookmarkRemove
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    setImageResource(R.drawable.ic_close)
                    setColorFilter(theme.textSecondary)
                }, dp(48), dp(48))
            }
            if (position - pageStart !in excerpts.indices) {
                if (!valid()) return row
                pageStart = (position - 12).coerceAtLeast(0)
                excerpts = doc.bookmarkExcerpts(lines.subList(pageStart, minOf(lines.size, pageStart + 48)))
            }
            val line = getItem(position)
            val snippet = excerpts[position - pageStart].ifBlank { context.getString(R.string.bookmark_blank) }
            row.findViewById<TextView>(R.id.bookmarkJump).apply {
                this.text = context.getString(R.string.bookmark_jump, line + 1, snippet)
                setOnClickListener {
                    if (valid()) {
                        dialog.dismiss()
                        editor.commitJump(doc.lineColToOffset(line, 0))
                    }
                }
            }
            row.findViewById<View>(R.id.bookmarkRemove).apply {
                contentDescription = context.getString(R.string.bookmark_remove, line + 1)
                setOnClickListener { change(line) }
            }
            return row
        }
    }

    init {
        dialog.setTitle(R.string.bookmarks)
        list.adapter = adapter
        list.itemsCanFocus = true
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(theme.surfacePopup)
            setPadding(dp(4), dp(8), dp(4), dp(16))
            addView(label().apply {
                setText(R.string.bookmarks)
                textSize = 20f
                setTypeface(typeface, Typeface.BOLD)
            })
            addView(toggle)
            addView(empty)
            addView(list, LinearLayout.LayoutParams(-1, -2, 1f))
        }
        dialog.setContentView(content)
        render()
    }
}
