package xyz.kalalokia.texto.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.bottomsheet.BottomSheetDialog
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.data.ReaderSpacing
import xyz.kalalokia.texto.data.SettingsStore
import xyz.kalalokia.texto.theme.EditorTheme

internal class ReaderAppearance(
    private val context: Context,
    private val store: SettingsStore,
    private val editor: EditorTheme,
    private val palette: EditorTheme,
    private val changed: () -> Unit
) {
    private fun dp(n: Int) = (n * context.resources.displayMetrics.density).toInt()

    private fun label(value: String) = TextView(context).apply {
        text = value
        textSize = 16f
        gravity = Gravity.CENTER_VERTICAL
        setTextColor(palette.textPrimary)
    }

    private fun row() = LinearLayout(context).apply {
        setPadding(dp(16), dp(4), dp(16), dp(4))
        minimumHeight = dp(56)
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun LinearLayout.title(value: String) {
        addView(label(value), LinearLayout.LayoutParams(0, -2, 1f))
    }

    fun sizeRow() = row().apply {
        title("Text size")
        val value = label("").apply { id = R.id.readerSizeValue }
        fun step(delta: Int) = label(if (delta < 0) "−" else "+").apply {
            id = if (delta < 0) R.id.readerSizeMinus else R.id.readerSizePlus
            contentDescription = if (delta < 0) "Decrease text size" else "Increase text size"
            gravity = Gravity.CENTER
            textSize = 24f
            setBackgroundResource(android.R.drawable.list_selector_background)
        }
        val minus = step(-1)
        val plus = step(1)
        fun refresh() {
            value.text = context.getString(R.string.reader_size_value, store.readerSize)
            minus.isEnabled = store.readerSize > 12
            plus.isEnabled = store.readerSize < 28
            for (button in listOf(minus, plus)) button.alpha = if (button.isEnabled) 1f else 0.35f
        }
        fun change(delta: Int) {
            store.readerSize += delta
            refresh()
            changed()
        }
        minus.setOnClickListener { change(-1) }
        plus.setOnClickListener { change(1) }
        addView(minus, dp(48), dp(48))
        addView(value)
        addView(plus, dp(48), dp(48))
        refresh()
    }

    fun spacing(after: () -> Unit = {}) {
        AlertDialog.Builder(context).setTitle(R.string.line_spacing)
            .setSingleChoiceItems(ReaderSpacing.entries.map { it.label }.toTypedArray(), store.readerSpacing.ordinal) { dialog, index ->
                store.readerSpacing = ReaderSpacing.entries[index]
                dialog.dismiss()
                after()
                changed()
            }.show()
    }

    fun show(inReader: Boolean) {
        val sheet = BottomSheetDialog(context)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.surfacePopup)
        }
        for (option in listOf(null, EditorTheme.LIGHT, EditorTheme.DARK, EditorTheme.AMOLED)) {
            val sample = option ?: editor
            column.addView(row().apply {
                isSelected = store.readerTheme == option?.id
                addView(label("Aa").apply {
                    gravity = Gravity.CENTER
                    setTextColor(sample.textPrimary)
                    setBackgroundColor(sample.editorBackground)
                }, dp(40), dp(40))
                addView(View(context), dp(12), 1)
                title(option?.displayName ?: context.getString(R.string.follow_editor))
                if (isSelected) addView(label("✓").apply { setTextColor(palette.accent) })
                setOnClickListener {
                    store.readerTheme = option?.id
                    sheet.dismiss()
                    changed()
                }
            })
        }
        if (inReader) {
            column.addView(sizeRow())
            column.addView(row().apply {
                title(context.getString(R.string.line_spacing))
                val value = label(store.readerSpacing.label)
                addView(value)
                setOnClickListener { spacing { value.text = store.readerSpacing.label } }
            })
            column.addView((sheet.layoutInflater.inflate(R.layout.settings_switch, column, false)
                as com.google.android.material.materialswitch.MaterialSwitch).apply {
                setText(R.string.wrap_long_lines)
                bindSetting(store::readerWrap, palette, changed)
            })
        }
        sheet.setContentView(ScrollView(context).apply { addView(column) })
        sheet.setTitle("Reader appearance")
        sheet.show()
        sheet.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
    }
}
