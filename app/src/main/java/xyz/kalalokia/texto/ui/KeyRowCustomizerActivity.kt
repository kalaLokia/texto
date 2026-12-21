package xyz.kalalokia.texto.ui

import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.*
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.snackbar.Snackbar
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.editor.ExtraKeyRow
import xyz.kalalokia.texto.theme.EditorTheme

class KeyRowCustomizerActivity : AppCompatActivity() {
    companion object {
        const val TOP_ROW = "top_row"
        const val TOOLS = "quick_tools"
        private const val DIVIDER = "Main row"
    }

    private val store by lazy { SettingsStore(this) }
    private val palette by lazy { EditorTheme.resolve(this, store.theme, store.systemDarkAmoled) }
    private val tools by lazy { intent.getBooleanExtra(TOOLS, false) }
    private val both by lazy { !tools && store.secondRowEnabled }
    private val items = mutableListOf<String>()
    private val adapter = OrderAdapter()
    private val divider get() = items.indexOf(DIVIDER)
    private val upper get() = items.take(divider.coerceAtLeast(0))
    private val main get() = items.drop(divider + 1)
    private lateinit var drag: ItemTouchHelper
    private lateinit var list: RecyclerView
    private var undo: Snackbar? = null

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_key_row_customizer)
        val root = findViewById<View>(R.id.keyRowRoot)
        val bar = findViewById<View>(R.id.keyRowTopBar)
        root.setBackgroundColor(palette.pageBackground)
        bar.setBackgroundColor(palette.surface)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        findViewById<ImageButton>(R.id.btnKeyRowBack).apply {
            setColorFilter(palette.textPrimary)
            setOnClickListener { finish() }
        }
        val title = if (tools) "Quick tools" else "Extra keys"
        findViewById<TextView>(R.id.keyRowTitle).apply { text = title; setTextColor(palette.textPrimary) }
        findViewById<Button>(R.id.btnResetKeyRow).apply {
            setTextColor(palette.accent)
            setOnClickListener {
                AlertDialog.Builder(this@KeyRowCustomizerActivity).setTitle("Reset $title to defaults?")
                    .setNegativeButton("Cancel", null).setPositiveButton("Reset") { _, _ ->
                        undo?.dismiss()
                        load(true)
                        save()
                    }.show()
            }
        }
        findViewById<TextView>(R.id.previewLabel).apply {
            text = if (tools) "Preview   ·   More is fixed" else if (both) "Top row" else DIVIDER
            setTextColor(palette.accent)
        }
        for (id in listOf(R.id.upperPreview, R.id.keyPreview)) {
            findViewById<ExtraKeyRow>(id).apply {
                preview = true
                applyPalette(palette)
                isVisible = id == R.id.keyPreview || both
            }
        }
        findViewById<ImageView>(R.id.keyPreviewWrench).apply {
            isVisible = !tools
            setBackgroundColor(palette.surface)
            setColorFilter(palette.accent)
        }
        findViewById<Button>(R.id.addKeys).apply {
            isVisible = !tools
            setOnClickListener { addKeys() }
        }
        list = findViewById(R.id.rvKeyRowSettings)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        drag = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
            override fun isLongPressDragEnabled() = false
            override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) = Unit
            override fun onMove(rv: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder) =
                move(from.bindingAdapterPosition, to.bindingAdapterPosition)
        })
        drag.attachToRecyclerView(list)
        load(false)
        preview()
        if (both && !intent.getBooleanExtra(TOP_ROW, false)) list.scrollToPosition(divider)
    }

    private fun load(reset: Boolean) {
        items.clear()
        if (tools) items += if (reset) SettingsStore.DEFAULT_TOOLS else store.quickTools
        else {
            if (both) {
                items += if (reset) SettingsStore.DEFAULT_TOP_ROW else store.topRowKeys
                items += DIVIDER
            } else if (reset) store.topRowKeys = SettingsStore.DEFAULT_TOP_ROW
            items += if (reset) SettingsStore.DEFAULT_KEY_ROW_KEYS else store.keyRowKeys
        }
    }

    private fun preview() {
        findViewById<ExtraKeyRow>(R.id.upperPreview).configureKeys(upper)
        findViewById<ExtraKeyRow>(R.id.keyPreview).configureKeys(if (tools) main + "More" else main)
    }

    private fun save(refresh: Boolean = true) {
        if (tools) store.quickTools = main else {
            if (both) store.topRowKeys = upper
            store.keyRowKeys = main
        }
        preview()
        if (refresh) adapter.notifyDataSetChanged()
    }

    private fun move(from: Int, to: Int): Boolean {
        if (from !in items.indices || to !in items.indices || from == divider) return false
        val crosses = if (from < divider) to >= divider else to <= divider
        if (both && crosses && items[from] in (if (from < divider) main else upper)) return false
        undo?.dismiss()
        items.add(to, items.removeAt(from))
        adapter.notifyItemMoved(from, to)
        save(false)
        return true
    }

    private fun options(index: Int) {
        if (index !in items.indices || index == divider) return
        val key = items[index]
        if (tools) {
            val names = SettingsStore.QUICK_OPTIONS.filterNot(items::contains)
            val dialog = BottomSheetDialog(this)
            val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            names.forEach { name ->
                column.addView(namedButton(name).apply {
                    setOnClickListener {
                        items[index] = name
                        save()
                        dialog.dismiss()
                    }
                })
            }
            dialog.setContentView(ScrollView(this).apply { addView(column) })
            dialog.show()
            return
        }
        val actions = linkedMapOf<String, Int>()
        if (index > 0 && index - 1 != divider) actions["Move up"] = index - 1
        if (index < items.lastIndex && index + 1 != divider) actions["Move down"] = index + 1
        if (both && key !in (if (index < divider) main else upper)) {
            actions[if (index < divider) "Move to Main row" else "Move to Top row"] =
                if (index < divider) items.lastIndex else divider
        }
        if (actions.isEmpty()) return
        AlertDialog.Builder(this).setTitle(key).setItems(actions.keys.toTypedArray()) { _, i ->
            move(index, actions.values.elementAt(i))
        }.show()
    }

    private fun hide(index: Int) {
        if (index !in items.indices || index == divider) return
        val key = items.removeAt(index)
        save()
        undo = Snackbar.make(list, "Hidden $key", Snackbar.LENGTH_LONG).setAction("Undo") {
            items.add(index, key)
            save()
        }.also { it.show() }
    }

    private fun namedButton(name: String) = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
        isAllCaps = false
        text = name
        setTextColor(palette.textPrimary)
        setBackgroundColor(palette.surface)
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        val icon = ExtraKeyRow.KeyAction.entries.firstOrNull { it.label == name }?.icon ?: 0
        if (icon != 0) {
            setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
            compoundDrawablesRelative[0].mutate().setTint(palette.accent)
            compoundDrawablePadding = dp(10)
        }
    }

    private class Holder(val row: LinearLayout) : RecyclerView.ViewHolder(row)

    private inner class OrderAdapter : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = items.size + if (tools) 1 else 0
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) =
            Holder(LinearLayout(parent.context).apply { layoutParams = RecyclerView.LayoutParams(-1, -2) })

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val key = items.getOrNull(position) ?: "More"
            val row = holder.row
            row.removeAllViews()
            if (key == DIVIDER || key == "More") {
                row.addView(namedButton(key).apply { isEnabled = false; setTextColor(palette.accent) }, -1, -2)
                return
            }
            row.addView(namedButton("☰").apply {
                contentDescription = "Drag $key"
                setOnTouchListener { _, e ->
                    if (e.actionMasked == MotionEvent.ACTION_DOWN) drag.startDrag(holder)
                    false
                }
            }, dp(48), dp(48))
            row.addView(namedButton(key).apply {
                setOnClickListener { options(holder.bindingAdapterPosition) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (!tools) row.addView(namedButton("−").apply {
                contentDescription = "Hide $key"
                setOnClickListener { hide(holder.bindingAdapterPosition) }
            }, dp(48), dp(48))
        }
    }

    private fun addKeys() {
        undo?.dismiss()
        val dialog = BottomSheetDialog(this)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val selected = linkedSetOf<String>()
        val add = Button(this).apply { text = "Add keys"; isEnabled = false }
        var top = both && intent.getBooleanExtra(TOP_ROW, false)
        if (both) {
            val group = RadioGroup(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (name in listOf("Top row", DIVIDER)) {
                group.addView(RadioButton(this).apply {
                    id = View.generateViewId()
                    text = name
                    isChecked = (name != DIVIDER) == top
                    setOnClickListener { top = name != DIVIDER }
                })
            }
            column.addView(group)
        }
        val groups = linkedMapOf(
            "Modifiers" to listOf("Ctrl", "Alt", "Shift"),
            "Editing" to listOf("Tab", "Undo", "Redo", "Del"),
            "Navigation" to listOf("←", "↑", "↓", "→", "Home", "End", "PgUp", "PgDn"),
            "Brackets" to listOf("(", ")", "[", "]", "{", "}", "<", ">"),
            "Symbols" to emptyList(),
            "Actions" to SettingsStore.ACTION_KEYS
        )
        groups["Symbols"] = SettingsStore.ALL_AVAILABLE_KEYS - groups.values.flatten().toSet()
        val options = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for ((title, keys) in groups) {
            options.addView(TextView(this).apply { text = title; setPadding(dp(16), dp(12), 0, dp(4)) })
            for (key in keys) options.addView(CheckBox(this).apply {
                text = key
                isChecked = key in items
                isEnabled = !isChecked
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selected.add(key) else selected.remove(key)
                    add.text = "Add ${selected.size} " + if (selected.size == 1) "key" else "keys"
                    add.isEnabled = selected.isNotEmpty()
                }
            })
        }
        column.addView(ScrollView(this).apply { addView(options) }, LinearLayout.LayoutParams(-1, 0, 1f))
        column.addView(add)
        add.setOnClickListener {
            items.addAll(if (top) divider else items.size, selected)
            save()
            dialog.dismiss()
        }
        dialog.setContentView(column)
        dialog.show()
        dialog.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
    }
}
