package xyz.kalalokia.texto.ui

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.EditText
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.core.LatestTask
import xyz.kalalokia.texto.data.ViewportAnchor
import xyz.kalalokia.texto.editor.EditorView
import xyz.kalalokia.texto.theme.EditorTheme

internal class GoToLineController(
    private val bar: View,
    private val editor: EditorView,
    private val dismiss: () -> Unit
) {
    val field = bar.findViewById<EditText>(R.id.etGotoLine)
    private val go = bar.findViewById<TextView>(R.id.btnGotoGo)
    private val helper = bar.findViewById<TextView>(R.id.tvGotoHelper)
    private val colon = bar.findViewById<TextView>(R.id.btnGotoColon)
    private val worker = LatestTask(Handler(Looper.getMainLooper())::post)
    private val syntax = Regex("[0-9]+(:[0-9]+)?")

    private data class Origin(
        val doc: DocumentWrapper, val revision: Long, val anchor: ViewportAnchor?,
        val x: Float, val y: Float, val start: Int, val end: Int
    )

    private var origin: Origin? = null
    private var target: Int? = null

    init {
        // Request a numeric keyboard without silently stripping invalid pasted characters.
        field.setRawInputType(InputType.TYPE_CLASS_NUMBER)
        field.doAfterTextChanged { validate(it.toString()) }
        colon.setOnClickListener {
            val from = minOf(field.selectionStart, field.selectionEnd)
            val to = maxOf(field.selectionStart, field.selectionEnd)
            if (from >= 0) field.text.replace(from, to, ":")
        }
        bar.findViewById<View>(R.id.btnGotoClose).setOnClickListener { dismiss() }
        go.setOnClickListener { commit() }
        field.setOnEditorActionListener { _, action, event ->
            if (action == EditorInfo.IME_ACTION_GO ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                commit()
                true
            } else false
        }
    }

    fun applyPalette(palette: EditorTheme) {
        bar.setBackgroundColor(palette.surface)
        field.setTextColor(palette.textPrimary)
        field.setHintTextColor(palette.textSecondary)
        field.background = GradientDrawable().apply {
            val density = field.resources.displayMetrics.density
            cornerRadius = 8 * density
            setColor(palette.editorBackground)
            setStroke(density.toInt().coerceAtLeast(1), palette.outline)
        }
        helper.setTextColor(if (helper.isActivated) palette.danger else palette.textSecondary)
        colon.setTextColor(palette.textPrimary)
        go.backgroundTintList = ColorStateList.valueOf(palette.accent)
        go.setTextColor(palette.onAccent)
        bar.findViewById<ImageView>(R.id.btnBookmarks).setColorFilter(palette.accent)
        bar.findViewById<ImageView>(R.id.btnGotoClose).setColorFilter(palette.textPrimary)
    }

    fun begin(doc: DocumentWrapper) {
        origin = Origin(doc, doc.getRevision(), editor.viewportAnchor(), editor.scrollXOffset,
            editor.scrollYOffset, editor.selectionManager.start, editor.selectionManager.end)
        field.setText("")
    }

    private fun current(saved: Origin) = editor.validDocument === saved.doc &&
        saved.doc.getRevision() == saved.revision

    private fun restore(saved: Origin) {
        if (saved.anchor != null) editor.restoreViewport(saved.anchor)
        else editor.setScrollOffsets(saved.x, saved.y)
    }

    fun cancel() {
        worker.cancel()
        val saved = origin
        origin = null
        target = null
        editor.previewJump(null)
        if (saved != null && current(saved)) {
            if (editor.selectionManager.start != saved.start || editor.selectionManager.end != saved.end) {
                editor.bindPosition(saved.start, saved.end, saved.anchor, saved.x, saved.y)
            } else {
                restore(saved)
            }
        }
    }

    private fun commit() {
        val saved = origin ?: return
        val offset = target ?: return
        if (!current(saved)) {
            dismiss()
            return
        }
        origin = null
        dismiss()
        editor.commitJump(offset, saved.anchor)
    }

    private fun validate(text: String) {
        val saved = origin ?: return
        if (!current(saved)) {
            dismiss()
            return
        }
        worker.cancel()
        val doc = saved.doc
        val count = doc.getLineCount()
        val total = bar.resources.getQuantityString(R.plurals.goto_lines, count, count)
        colon.isEnabled = ':' !in text
        colon.alpha = if (colon.isEnabled) 1f else 0.45f
        fun render(offset: Int?, error: Int? = null) {
            target = offset
            go.isEnabled = offset != null
            go.alpha = if (go.isEnabled) 1f else 0.45f
            helper.text = if (error == null) total else "${bar.resources.getString(error)}\n$total"
            helper.isActivated = error != null
            helper.setTextColor(if (error == null) editor.theme.textSecondary else editor.theme.danger)
            val wasPreviewing = editor.jumpPreview != null
            editor.previewJump(offset)
            if (wasPreviewing && offset == null) restore(saved)
        }
        if (text.isEmpty()) return render(null)
        if (!syntax.matches(text)) return render(null, R.string.goto_format)
        val line = text.substringBefore(':').toIntOrNull()
        if (line == null || line !in 1..count) return render(null, R.string.goto_invalid_line)
        val column = text.substringAfter(':', "1").toIntOrNull()
        if (column == null || column < 1) return render(null, R.string.goto_invalid_column)
        val start = doc.lineColToOffset(line - 1, 0)
        if (column == 1) return render(start)
        val end = if (line < count) doc.lineColToOffset(line, 0) else doc.getUtf16Length()
        fun resolve() = doc.displayOffset(line - 1, column - 1)
        fun publish(offset: Int?) = render(offset, if (offset == null) R.string.goto_invalid_column else null)
        if (end - start <= 1024) return publish(resolve())
        render(null)
        worker.submit(::resolve) { result ->
            if (origin === saved && current(saved)) publish(result.getOrNull())
        }
    }

    fun close() = worker.close()
}
