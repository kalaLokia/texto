package xyz.kalalokia.texto.ui

import android.app.AlertDialog
import android.content.Intent
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import java.lang.ref.WeakReference
import java.util.UUID
import android.view.View
import android.widget.TextView
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.theme.EditorTheme
import xyz.kalalokia.texto.data.DraftStore
import xyz.kalalokia.texto.data.Tab
import java.text.DateFormat
import java.util.Date

/** File actions and private publication have independent lifetimes and retry targets. */
internal class FileFeedback(private val activity: MainActivity, private val drafts: DraftStore) {
    private class Notice(val text: String, val details: String? = null, val retry: (() -> Unit)? = null, val brief: Boolean = false)
    private val notices = mutableMapOf<String, Notice>()
    private val recovery = activity.findViewById<View>(R.id.recoveryFeedback)
    private val file = activity.findViewById<View>(R.id.saveFeedback)
    private val active get() = activity.tabManager.activeTab
    private val observer: (String) -> Unit = { if (it == active?.id) render() }
    private var dialog: AlertDialog? = null

    // Settings can outlive a configuration change. Route it to the launching editor,
    // never to another task or to a tab inferred from the last disk manifest.
    private val session = UUID.randomUUID().toString()
    private val status = MutableLiveData<RecoveryStatus?>()
    val recoveryStatus: LiveData<RecoveryStatus?> get() = status

    companion object {
        const val SESSION = "recoverySession"
        private val editors = mutableMapOf<String, WeakReference<FileFeedback>>()
        fun editor(intent: Intent) = editors[intent.getStringExtra(SESSION)]?.get()
    }

    init {
        editors[session] = WeakReference(this)
        drafts.observe(observer)
    }

    fun settingsIntent() = Intent(activity, SettingsActivity::class.java).putExtra(SESSION, session)

    fun retry(id: String) {
        val tab = active ?: return
        // The writer can clear an older failure before the UI receives its update.
        // Honor the displayed Retry action for this tab and snapshot its current text.
        val shown = status.value ?: return
        if (tab.id == id && shown.id == id && shown.state.failure != null) activity.retryRecovery(tab)
    }

    fun applyPalette(palette: EditorTheme) {
        for (row in listOf(recovery, file)) {
            row.setBackgroundColor(palette.surfacePopup)
            row.findViewById<TextView>(R.id.feedbackText).setTextColor(
                if (row === recovery) palette.warning else palette.textPrimary
            )
            row.findViewById<TextView>(R.id.feedbackDetails).setTextColor(palette.accent)
            row.findViewById<TextView>(R.id.feedbackRetry).setTextColor(palette.accent)
            row.findViewById<TextView>(R.id.feedbackDismiss).setTextColor(palette.textPrimary)
        }
    }

    fun close() {
        editors.remove(session)
        status.value = null
        drafts.stopObserving(observer)
        dialog?.dismiss()
    }

    data class RecoveryStatus(val id: String, val title: String, val state: DraftStore.Recovery) {
        val last get() = if (state.time == null) "No confirmed snapshot" else "Last snapshot${state.stamp()}"
        val details get() = "$title\n$last\n\nEdits since the last private snapshot could be lost if Texto closes. " +
            "Retry updates private recovery only.\n\n${state.failure}"
    }

    fun restored(tab: Tab) {
        val state = drafts.recovery(tab.id)
        val unsaved = tab.isModified || (tab.uri == null && tab.document.getUtf16Length() > 0)
        if (!unsaved && state.failure == null) return
        val label = if (unsaved) "Draft restored · Unsaved" else "Draft restored"
        showBrief(tab, Notice("$label\n${tab.title}${state.stamp()}",
            "Restoring this private draft left the original file unchanged." +
                if (state.failure != null) " The last recovery update failed. Later edits may be missing." else "", brief = true))
    }

    fun saved(tab: Tab, current: Boolean) {
        if (current) clear(tab) else showBrief(tab, Notice("Saved. Newer edits remain unsaved.", brief = true))
    }

    private fun showBrief(tab: Tab, notice: Notice) {
        notices[tab.id] = notice
        if (active === tab) render()
    }

    fun failed(tab: Tab, reason: String, retry: (() -> Unit)?) {
        val full = reason.contains("ENOSPC", true) || reason.contains("no space", true) ||
            reason.contains("disk full", true)
        val summary = if (full) "Storage full" else reason
        val hint = if (full) "Free space before retrying or use ⋮ → Save as to choose another location."
            else "Use ⋮ → Save as to choose another location."
        notices[tab.id] = Notice("Couldn’t save ${tab.title}. $summary. Edits remain open.",
            "${tab.title}\n$reason\n\nYour edits remain open. $hint", retry)
        render()
    }

    fun accessLost(tab: Tab) {
        val message = "Write access lost for ${tab.title}. Use ⋮ → Save a copy."
        notices[tab.id] = Notice(message, "$message Your edits remain open. The original is locked.")
        render()
    }

    fun clear(tab: Tab) {
        notices.remove(tab.id)
        if (active === tab) render()
    }

    fun render() {
        notices.keys.retainAll(activity.tabManager.tabs.map { it.id }.toSet())
        val tab = active
        val current = tab?.let { RecoveryStatus(it.id, it.title, drafts.recovery(it.id)) }
        if (status.value != current) status.value = current
        if (current?.state?.failure != null) {
            bind(recovery, Notice("Recovery failed. Edits at risk.\n${current.last}", current.details,
                retry = { retry(current.id) }), null)
        } else recovery.visibility = View.GONE

        val notice = notices[tab?.id]
        if (notice == null || tab == null) {
            file.visibility = View.GONE
            file.tag = null
            return
        }
        if (file.tag === notice) return
        file.tag = notice
        bind(file, notice) { clear(tab) }
        if (notice.brief) {
            file.postDelayed({ if (file.tag === notice) clear(tab) }, 5000)
        }
    }

    private fun bind(row: View, notice: Notice, dismiss: (() -> Unit)?) {
        row.visibility = View.VISIBLE
        row.findViewById<TextView>(R.id.feedbackText).apply {
            text = notice.text
        }
        fun action(id: Int, callback: (() -> Unit)?) {
            row.findViewById<View>(id).apply {
                visibility = if (callback == null) View.GONE else View.VISIBLE
                setOnClickListener { callback?.invoke() }
            }
        }
        action(R.id.feedbackDetails, notice.details?.let { detail ->
            {
                dialog = AlertDialog.Builder(activity).setMessage(detail)
                    .setPositiveButton(android.R.string.ok, null).show()
            }
        })
        action(R.id.feedbackRetry, notice.retry)
        action(R.id.feedbackDismiss, dismiss)
    }
}

private fun DraftStore.Recovery.stamp() = time?.let {
    " · " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))
}.orEmpty()
