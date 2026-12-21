package xyz.kalalokia.texto.ui

import android.content.res.ColorStateList
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import xyz.kalalokia.texto.R

/** Each message owns its own button. Even a delayed click must still identify that edit. */
internal class ReplacementUndo(private val activity: MainActivity) {
    private val host = activity.findViewById<FrameLayout>(R.id.replacementFeedback)
    private var current: Ticket? = null

    fun dismiss() {
        val ticket = current ?: return
        current = null
        host.removeCallbacks(ticket)
        host.removeAllViews()
    }

    fun validate() {
        if (current?.valid() == false) dismiss()
    }

    fun show(count: Int, deletion: Boolean, undo: () -> Unit) {
        dismiss()
        val label = if (deletion) "Deleted" else "Replaced"
        val message = "$label $count " + if (count == 1) "match" else "matches"
        current = Ticket(message, undo)
        current?.run()
    }

    private inner class Ticket(message: String, undo: () -> Unit) : Runnable {
        private val tab = activity.tabManager.activeTab!!
        private val doc = tab.document
        private val revision = doc.getRevision()
        private val view = activity.layoutInflater.inflate(R.layout.replacement_undo, host, false)
        private val button = view.findViewById<TextView>(R.id.undoReplacement)
        private val progress = view.findViewById<ProgressBar>(R.id.undoCountdown)
        private var touched = false
        private var last = SystemClock.elapsedRealtime()
        private var remaining = if (Build.VERSION.SDK_INT >= 29) {
            activity.getSystemService(AccessibilityManager::class.java).getRecommendedTimeoutMillis(
                5000, AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS
            ).coerceAtLeast(5000)
        } else 5000

        init {
            val theme = activity.editorView.theme
            view.setBackgroundColor(theme.surfacePopup)
            view.findViewById<TextView>(R.id.replacementMessage).apply {
                setTextColor(theme.textPrimary)
                text = message
            }
            progress.max = remaining
            progress.progressTintList = ColorStateList.valueOf(theme.accent)
            button.setTextColor(theme.accent)
            button.setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> touched = true
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touched = false
                }
                false
            }
            button.setOnClickListener {
                if (current !== this) return@setOnClickListener
                val allowed = valid()
                dismiss()
                if (allowed) undo()
            }
            host.addView(view)
        }

        fun valid() = tab === activity.tabManager.activeTab && doc === tab.document &&
            doc === activity.editorView.validDocument && activity.editorView.canEdit &&
            doc.getRevision() == revision && doc.canUndo()

        override fun run() {
            if (current !== this) return
            val now = SystemClock.elapsedRealtime()
            val paused = touched || button.hasFocus() || button.isAccessibilityFocused
            if (!paused) remaining -= (now - last).coerceAtMost(remaining.toLong()).toInt()
            last = now
            if (remaining <= 0 || !valid()) return dismiss()
            progress.progress = remaining
            host.postDelayed(this, 50)
        }
    }
}
