package xyz.kalalokia.texto.editor

import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.core.view.isGone
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.theme.EditorTheme

/** The main row owns the modifiers. Each scroll container keeps its own position. */
internal class KeyDock(
    private val dock: LinearLayout,
    private val editor: EditorView,
    private val optional: (String) -> Boolean
) {
    private val main = dock.findViewById<ExtraKeyRow>(R.id.extraKeyRow)
    private val top = dock.findViewById<ExtraKeyRow>(R.id.topKeyRow)
    private val quick = dock.findViewById<ExtraKeyRow>(R.id.quickKeyRow)
    private val tools = dock.findViewById<ImageButton>(R.id.keyTools)
    private val rows = listOf(main, top, quick)
    private var second = false
    private var enabled = true
    private var palette = EditorTheme.DARK
    private val density = dock.resources.displayMetrics.density

    init {
        top.bindTo(main)
        quick.bindTo(main)

        tools.tooltipText = tools.contentDescription
        tools.setOnClickListener {
            tools.isSelected = !tools.isSelected
            updateRows()
            styleTools()
            updateActions()
        }
        editor.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateRows() }
    }

    fun configure(store: SettingsStore) {
        val keys = store.keyRowKeys
        val upper = store.topRowKeys
        if (keys != main.currentKeys || upper != top.currentKeys ||
            second != store.secondRowEnabled || enabled != store.extraKeysEnabled) {
            main.clearModifiers()
        }
        quick.configureKeys(store.quickTools)
        tools.isVisible = quick.currentKeys.isNotEmpty()
        if (!tools.isVisible) tools.isSelected = false
        styleTools()
        main.configureKeys(keys)
        top.configureKeys(upper)
        second = store.secondRowEnabled
        enabled = store.extraKeysEnabled
        updateRows()
        updateActions()
    }

    fun show(visible: Boolean) {
        val show = visible && enabled
        if (!show && dock.isGone) return
        val wasHidden = dock.isGone
        dock.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) {
            main.clearModifiers()
            if (tools.isSelected) {
                tools.isSelected = false
                styleTools()
            }
        }
        updateRows()
        if (show && wasHidden) updateActions()
    }

    // On very shallow landscape windows a second strip would cover the
    // entire editing area. Split the available width with the main row.
    fun useCompactLayout(compact: Boolean) {
        val orientation = if (compact) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if (dock.orientation == orientation) return
        dock.orientation = orientation
        for (child in listOf(quick, main.parent as View)) {
            val params = child.layoutParams as LinearLayout.LayoutParams
            params.width = if (compact) 0 else LinearLayout.LayoutParams.MATCH_PARENT
            params.weight = if (compact) 1f else 0f
            child.layoutParams = params
        }
        updateRows()
    }

    private fun updateRows() {
        if (dock.visibility != View.VISIBLE) return
        val room = editor.height + (if (top.isVisible) top.height else 0)
        val showTop = second && dock.orientation == LinearLayout.VERTICAL && !tools.isSelected && room >= 48 * density + 3 * editor.lineHeight
        top.visibility = if (showTop) View.VISIBLE else View.GONE
        quick.visibility = if (tools.isSelected) View.VISIBLE else View.GONE
    }

    fun updateActions() {
        if (dock.visibility != View.VISIBLE) return
        val doc = editor.validDocument ?: return
        val undo = doc.canUndo()
        val redo = doc.canRedo()
        val selected = editor.selectionManager.hasSelection
        val delete = selected || editor.selectionManager.end < doc.getUtf16Length()
        if (tools.isSelected) {
            val scope = ToolScope(editor)
            for (key in quick.currentKeys) quick.available(key, scope.enabled(key))
        }
        for (row in rows) {
            if (row !== quick) for (key in row.currentKeys) {
                if (key in SettingsStore.ACTION_KEYS) row.available(key, optional(key))
            }
            row.available("Undo", undo)
            row.available("Redo", redo)
            row.available("Del", delete)
            row.available("Copy", selected)
        }
    }

    fun applyPalette(value: EditorTheme) {
        palette = value
        rows.forEach { it.applyPalette(value) }
        dock.setBackgroundColor(value.surface)
        styleTools()
    }

    private fun styleTools() {
        tools.setColorFilter(if (tools.isSelected) palette.onAccent else palette.accent)
        tools.setBackgroundColor(if (tools.isSelected) palette.accent else palette.surface)
    }
}
