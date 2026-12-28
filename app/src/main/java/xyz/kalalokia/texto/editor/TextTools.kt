package xyz.kalalokia.texto.editor

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.*
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.util.concurrent.Executors
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.editor.ExtraKeyRow.KeyAction as Key
import xyz.kalalokia.texto.ui.MainActivity

internal class ToolScope(editor: EditorView) {
    val doc = checkNotNull(editor.validDocument)
    val start = editor.selectionManager.start
    val end = editor.selectionManager.end
    val first = doc.offsetToLineCol(minOf(start, end)).first
    val last = doc.offsetToLineCol(maxOf(start, end)).let { (line, col) ->
        if (line > first && col == 0) line - 1 else line
    }
    val title get() = if (first == last) "Line ${first + 1}" else "Lines ${first + 1}–${last + 1}"
    val comment by lazy {
        when (doc.getLanguage()) {
            "Kotlin / Java", "Rust", "JavaScript", "C / C++" -> "//"
            "Shell", "Python", "YAML / INI" -> "#"
            else -> null
        }
    }

    fun enabled(key: String) = when (key) {
        "Move up" -> first > 0
        "Move down" -> last + 1 < doc.getLineCount()
        "Join lines" -> first != last || last + 1 < doc.getLineCount()
        "Sort lines", "Remove duplicates" -> first != last
        "Toggle comment" -> comment != null
        else -> true
    }
}

internal class TextTools(
    private val activity: MainActivity, private val editor: EditorView,
    private val restoreKeyboard: () -> Unit
) {
    private val worker = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var request = 0L
    // Queue intentions only. Capture the next snapshot and selection after
    // the preceding edit publishes, never against its stale input revision.
    private val pending = ArrayDeque<Pair<Key, Boolean>>()
    private var immediateValid: (() -> Boolean)? = null
    private var sheet: BottomSheetDialog? = null
    private var preview: DocumentWrapper? = null
    private val palette get() = editor.theme
    private val choices = mapOf(
        Key.SORT to listOf("Ascending" to "ASC", "Descending" to "DESC",
            "Ascending · ignore case" to "ASC_FOLD", "Descending · ignore case" to "DESC_FOLD"),
        Key.UNIQUE to listOf("Match case" to "UNIQUE", "Ignore case" to "UNIQUE_FOLD"),
        Key.CASE to listOf("UPPERCASE" to "UPPER", "lowercase" to "LOWER",
            "Title Case" to "TITLE", "camelCase" to "CAMEL", "snake_case" to "SNAKE"),
        Key.CONVERT to listOf("Tabs to spaces" to "SPACES", "Spaces to tabs" to "TABS")
    )

    private fun cancel() {
        request++
        preview?.close()
        preview = null
    }

    fun close() {
        sheet?.dismiss()
        cancel()
        pending.clear()
        immediateValid = null
        worker.shutdown()
    }

    fun run(key: Key, keyboard: Boolean) {
        if (!editor.canEdit) return
        immediateValid?.let { valid ->
            if (valid()) {
                pending.addLast(key to keyboard)
                return
            }
            cancel()
            pending.clear()
            immediateValid = null
        }
        pending.addLast(key to keyboard)
        drain()
    }

    private fun drain() {
        while (pending.isNotEmpty() && immediateValid == null) {
            if (!editor.canEdit || worker.isShutdown) {
                pending.clear()
                return
            }
            val (key, keyboard) = pending.removeFirst()
            val scope = ToolScope(editor)
            if (!scope.enabled(key.label)) continue
            if (key in choices) {
                pending.clear()
                show(scope, key, keyboard)
                return
            }
            execute(scope, key)
        }
    }

    private fun finishImmediate(success: Boolean) {
        immediateValid = null
        if (success) drain() else pending.clear()
    }

    private fun message(text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    private fun execute(scope: ToolScope, key: Key) {
        if (!editor.canEdit || editor.validDocument !== scope.doc) return
        if (key == Key.COPY_LINES) {
            val doc = scope.doc
            val from = doc.lineColToOffset(scope.first, 0)
            val to = if (scope.last + 1 == doc.getLineCount()) doc.getUtf16Length()
                else doc.lineColToOffset(scope.last + 1, 0)
            if (to - from > 400_000) return message("Too much text for the clipboard")
            editor.copyToClipboard(doc.getTextSlice(from, to - from))
            return
        }
        val op = if (key == Key.COMMENT) "COMMENT:${scope.comment ?: return}" else key.name
        prepare(scope, op, immediate = true) { _, apply -> apply?.invoke() }
    }

    private fun prepare(scope: ToolScope, op: String, immediate: Boolean = false, ready: (String, (() -> Unit)?) -> Unit) {
        cancel()
        val id = request
        val doc = scope.doc
        if (editor.validDocument !== doc || !editor.canEdit) return
        val version = doc.fileVersion()
        val language = doc.getLanguage()
        val width = if (editor.useSpacesForTab) editor.tabWidth else -editor.tabWidth
        fun current() = id == request && editor.validDocument === doc && editor.canEdit &&
            doc.fileVersion() == version && doc.getLanguage() == language &&
            editor.selectionManager.start == scope.start && editor.selectionManager.end == scope.end &&
            width == (if (editor.useSpacesForTab) editor.tabWidth else -editor.tabWidth)
        if (immediate) immediateValid = ::current
        val draft = doc.forkDraft()
        worker.execute {
            if (id != request) {
                draft.close()
                return@execute
            }
            val result = runCatching {
                val range = draft.stageTool(op, minOf(scope.start, scope.end), maxOf(scope.start, scope.end), width)
                val offset = draft.lineColToOffset(scope.first, 0)
                val limit = if (scope.start == scope.end) {
                    if (scope.first + 1 < draft.getLineCount()) draft.lineColToOffset(scope.first + 1, 0)
                    else draft.getUtf16Length()
                } else range.lastOrNull() ?: offset
                range to draft.getTextSlice(offset, (limit - offset).coerceIn(0, 400))
            }
            ui.post {
                val pair = result.getOrNull()
                val oversized = pair?.first?.firstOrNull() == -1
                if (!current() || pair == null || pair.first.isEmpty() || oversized) {
                    draft.close()
                    if (id == request) {
                        val unchanged = current() && pair != null && !oversized
                        val reason = when {
                            oversized -> "Range too large for this tool. Select fewer lines."
                            unchanged -> "No changes"
                            else -> "Edit cancelled"
                        }
                        ready(reason, null)
                        if (sheet == null) message(reason)
                        if (immediate) finishImmediate(unchanged)
                    }
                    return@post
                }
                preview = draft
                val (lo, hi) = pair.first
                ready(pair.second) {
                    val applied = current() && doc.publishReplacement(version.revision, draft)
                    if (applied) {
                        if (scope.start > scope.end) editor.selectionManager.setSelection(hi, lo, doc.getUtf16Length())
                        else editor.selectionManager.setSelection(lo, hi, doc.getUtf16Length())
                        editor.onTextOrSelectionChanged()
                        editor.restartInputIfEditable()
                    } else message("Document changed. Edit cancelled.")
                    cancel()
                    if (immediate) finishImmediate(applied)
                }
            }
        }
    }

    private fun show(scope: ToolScope, key: Key, keyboard: Boolean) {
        val doc = scope.doc
        val version = doc.fileVersion()
        val anchor = editor.viewportAnchor()
        val selection = editor.selectionManager
        editor.hideSelectionActionMode()
        val dialog = BottomSheetDialog(activity)
        sheet = dialog
        activity.currentBottomSheet = dialog
        val pad = (12 * editor.resources.displayMetrics.density).toInt()
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(pad, pad, pad, pad)
        }
        val scroll = androidx.core.widget.NestedScrollView(activity).apply { addView(content) }
        dialog.setContentView(scroll)
        fun label(value: String) = TextView(activity).apply {
            text = value
            setTextColor(palette.textPrimary)
            textSize = 16f
            setPadding(pad, pad, pad, pad)
            content.addView(this)
        }
        label(key.label + "   ·   " + scope.title)
        fun valid() = editor.validDocument === doc && editor.canEdit && doc.fileVersion() == version &&
            selection.start == scope.start && selection.end == scope.end
        val options = choices.getValue(key)
        val group = RadioGroup(activity)
        content.addView(group)
        val sample = label("")
        val apply = Button(activity).apply { tag = "applyTool"; setText(R.string.apply_tool); content.addView(this) }
        options.forEach { (name, op) ->
            group.addView(RadioButton(activity).apply {
                id = View.generateViewId()
                text = name
                setTextColor(palette.textPrimary)
                setOnCheckedChangeListener { _, checked ->
                    if (checked && valid()) {
                        apply.isEnabled = false
                        sample.setText(R.string.preparing_preview)
                        prepare(scope, op) { text, publish ->
                            sample.text = text.ifEmpty { "Empty line" }
                            apply.isEnabled = publish != null
                            if (publish != null) apply.setOnClickListener { publish(); dialog.dismiss() }
                        }
                    }
                }
            })
        }
        group.check(group.getChildAt(0).id)
        dialog.setOnKeyListener { _, code, event ->
            if (code != KeyEvent.KEYCODE_ESCAPE) false else {
                if (event.action == KeyEvent.ACTION_UP) dialog.dismiss()
                true
            }
        }
        dialog.setOnDismissListener {
            sheet = null
            if (activity.currentBottomSheet === dialog) activity.currentBottomSheet = null
            cancel()
            if (!activity.isDestroyed && !activity.isFinishing && editor.validDocument === doc) {
                if (keyboard && editor.canEdit) restoreKeyboard()
                if (doc.fileVersion() == version) anchor?.let(editor::restoreViewport)
            }
        }
        dialog.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        dialog.show()
    }
}
