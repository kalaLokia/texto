package xyz.kalalokia.texto.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.DocumentsContract
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.core.DocumentWrapper
import xyz.kalalokia.texto.core.LatestTask
import xyz.kalalokia.texto.core.SourceVersion
import xyz.kalalokia.texto.core.inspectSource
import xyz.kalalokia.texto.data.Tab
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

// Only the external storage provider defines a hierarchical volume:path id.
// Other providers may use opaque ids, including ids containing slashes.
internal fun folderIntent(uri: Uri): Intent? {
    if (uri.scheme != "content" || uri.authority != "com.android.externalstorage.documents") return null
    val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
    if (':' !in id) return null
    val parent = id.substringBeforeLast('/', id.substringBefore(':') + ":")
    val folder = DocumentsContract.buildDocumentUri(uri.authority!!, parent)
    return Intent(Intent.ACTION_VIEW).setDataAndType(folder, DocumentsContract.Document.MIME_TYPE_DIR)
}

internal fun MainActivity.openSourceFolder(intent: Intent) {
    runCatching { startActivity(intent) }.onFailure {
        Toast.makeText(this, "Folder unavailable", Toast.LENGTH_SHORT).show()
    }
}

/** The target can be an inactive tab. Never switch tabs or change the save conflict baseline. */
internal class FileInfoSheet(
    private val host: MainActivity,
    private val tab: Tab,
    private val worker: LatestTask
) {
    val dialog = BottomSheetDialog(host)
    private val doc = tab.document
    private val uri = tab.uri
    private val palette = host.editorView.theme
    private val numbers = NumberFormat.getIntegerInstance()
    private val dates = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM)
    private fun dp(n: Int) = (n * host.resources.displayMetrics.density + 0.5f).toInt()
    private fun column() = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(host).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun label(value: String = "", size: Float = 14f, color: Int = palette.textPrimary) =
        TextView(host).apply {
            text = value
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
    private val summary = column()
    private val details = column()
    private val facts = column()
    private val state = value("State", R.id.infoSummary, facts)
    private val lines = value("Logical lines", R.id.infoLines, facts)
    private val size = value("Stored size", R.id.infoSize, facts)
    private val encoding = value("Encoding", View.NO_ID, facts)
    private val endings = value("Line endings", R.id.infoEndings, facts)
    private val syntax = value("Syntax", View.NO_ID, facts)
    private val recovery = value("Private snapshot", R.id.infoRecovery, facts)
    private val access = value("Access", View.NO_ID, facts)
    private val exact = uri?.let { if (it.scheme == "file") it.path ?: it.toString() else it.toString() }
    private val path = uri?.let { TabsAdapter.formatDisplayPath(host, it) }
    private var provider: String? = null
    private var location: TextView? = null
    private fun folderLabel() = TabsAdapter.location(path.orEmpty(), provider)

    private val toggle = label(color = palette.accent).apply {
        id = R.id.infoToggle
        minHeight = dp(48)
        gravity = Gravity.CENTER
    }
    private val metrics = row()
    private val words = metric("Words", R.id.infoWords)
    private val characters = metric("Characters", R.id.infoCharacters)
    private val modified = value("Source modified", R.id.infoModified)
    private val bom = value("Byte order mark", R.id.infoBom)
    private val newline = value("Final newline", R.id.infoFinalNewline)
    private val folder = label("Open folder", color = palette.accent).apply {
        visibility = View.GONE
        minHeight = dp(48)
    }
    private var expanded = false
    private var source = tab.sourceVersion
    private var protected = false
    private var missing = tab.sourceMissing
    private var requested: Long? = null
    private val observer: (String) -> Unit = { if (it == tab.id && live()) showRecovery() }

    private fun metric(title: String, key: Int): TextView {
        val cell = column()
        val count = label("…", 16f).apply {
            id = key
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
        }
        cell.addView(count, MATCH_PARENT, WRAP_CONTENT)
        cell.addView(label(title, 12f, palette.textSecondary).apply { gravity = Gravity.CENTER }, MATCH_PARENT, WRAP_CONTENT)
        metrics.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        return count
    }

    private fun value(title: String, key: Int, parent: LinearLayout = details): TextView {
        val row = row()
        row.minimumHeight = dp(36)
        val text = label(size = 13f).apply { id = key; gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        row.addView(label(title, 13f, palette.textSecondary), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(text, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.3f))
        parent.addView(row, MATCH_PARENT, WRAP_CONTENT)
        return text
    }

    private fun copyRow(title: String, text: String, key: Int, button: Int) {
        val row = row()
        val name = key == R.id.infoName
        val display = label(text, if (name) 18f else 13f, if (name) palette.textPrimary else palette.textSecondary)
        if (!name) {
            location = display
            display.text = folderLabel()
        }
        display.minHeight = dp(48)
        display.id = key
        display.maxLines = if (name) 1 else 3
        display.ellipsize = if (name) TextUtils.TruncateAt.MIDDLE else TextUtils.TruncateAt.END
        if (name) display.setTypeface(display.typeface, Typeface.BOLD)
        display.setOnClickListener {
            val reveal = display.maxLines != Int.MAX_VALUE
            if (!name) {
                display.text = if (reveal || expanded) text else folderLabel()
            }
            display.ellipsize = when {
                reveal -> null
                name -> TextUtils.TruncateAt.MIDDLE
                else -> TextUtils.TruncateAt.END
            }
            display.maxLines = if (reveal) Int.MAX_VALUE else if (name) 1 else 3
        }
        row.addView(display, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(ImageButton(host).apply {
            id = button
            contentDescription = "Copy $title"
            setImageResource(R.drawable.ic_copy_value)
            setColorFilter(palette.accent)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setOnClickListener {
                host.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(title, text))
            }
        }, dp(48), dp(48))
        summary.addView(row, MATCH_PARENT, WRAP_CONTENT)
    }

    fun show(onDismiss: () -> Unit) {
        val scroll = NestedScrollView(host)
        val content = column().apply { setPadding(dp(20), 0, dp(20), dp(16)) }
        scroll.addView(content, MATCH_PARENT, WRAP_CONTENT)
        content.addView(summary, MATCH_PARENT, WRAP_CONTENT)
        summary.addView(View(host).apply {
            background = GradientDrawable().apply { setColor(palette.outline); cornerRadius = dp(2).toFloat() }
        }, LinearLayout.LayoutParams(dp(36), dp(4)).apply { gravity = Gravity.CENTER; topMargin = dp(10) })
        copyRow("filename", tab.title, R.id.infoName, R.id.infoCopyName)
        if (uri == null) summary.addView(label(host.getString(R.string.info_draft), 13f, palette.textSecondary))
        else copyRow("location", checkNotNull(exact), R.id.infoLocation, R.id.infoCopyLocation)
        summary.addView(facts, MATCH_PARENT, WRAP_CONTENT)
        summary.addView(toggle, MATCH_PARENT, WRAP_CONTENT)
        details.addView(metrics, 0, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(12) })
        details.addView(folder, MATCH_PARENT, WRAP_CONTENT)
        content.addView(details, MATCH_PARENT, WRAP_CONTENT)
        dialog.setContentView(scroll)
        dialog.setTitle(R.string.file_info)
        scroll.setBackgroundColor(palette.surfacePopup)
        val behavior = dialog.behavior
        behavior.isFitToContents = true
        summary.addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, _ ->
            behavior.peekHeight = minOf(bottom, (host.resources.displayMetrics.heightPixels * 0.65f).toInt())
        }
        behavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
            override fun onSlide(bottomSheet: View, slideOffset: Float) {
                if (slideOffset > 0f) details.visibility = View.VISIBLE
            }
            override fun onStateChanged(bottomSheet: View, newState: Int) {
                when (newState) {
                    BottomSheetBehavior.STATE_EXPANDED -> setExpanded(true)
                    BottomSheetBehavior.STATE_COLLAPSED -> setExpanded(false)
                }
            }
        })
        toggle.setOnClickListener {
            if (expanded) scroll.scrollTo(0, 0)
            behavior.state = if (expanded) BottomSheetBehavior.STATE_COLLAPSED else BottomSheetBehavior.STATE_EXPANDED
        }
        dialog.setOnDismissListener {
            host.draftStore.stopObserving(observer)
            worker.cancel()
            onDismiss()
        }
        host.draftStore.observe(observer)
        setExpanded(false)
        render()
        dialog.show()
        if (uri != null) loadSource(uri)
    }

    private fun setExpanded(show: Boolean) {
        expanded = show
        location?.let { it.text = if (show || it.maxLines == Int.MAX_VALUE) exact else folderLabel() }
        toggle.setText(if (show) R.string.info_hide else R.string.info_show)
        val icon = if (show) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down
        toggle.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, icon, 0)
        toggle.compoundDrawablesRelative[2]?.setTint(palette.accent)
        // Keep the measured height for drag gestures without showing the first
        // statistic behind the navigation inset in the collapsed state.
        details.visibility = if (show) View.VISIBLE else View.INVISIBLE
        details.importantForAccessibility = if (show) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        if (show && live()) count()
        if (!show) {
            worker.cancel()
            requested = null
        }
    }

    private fun live() = dialog.isShowing && tab.document === doc && doc.isValid &&
        tab.uri == uri && host.tabManager.tabs.any { it === tab }

    fun refresh() {
        if (!live()) dialog.dismiss() else render()
    }

    fun refreshSource() {
        source = tab.sourceVersion
        refresh()
        if (live() && uri != null) loadSource(uri)
    }

    private fun loadSource(uri: Uri) {
        val app = host.applicationContext
        val baseline = tab.sourceVersion
        host.fileTasks.submit(work = {
            val intent = folderIntent(uri)?.takeIf { it.resolveActivity(app.packageManager) != null }
            val label = uri.authority?.takeIf { uri.scheme == "content" }?.let { TabsAdapter.providerLabel(app, it) }
            Triple(inspectSource(app, uri), intent, label)
        }) { result ->
            if (!live() || tab.sourceVersion != baseline) return@submit
            result.onSuccess { (observed, intent, label) ->
                provider = label
                location?.let { if (!expanded && it.maxLines != Int.MAX_VALUE) it.text = folderLabel() }
                missing = observed.missing
                protected = observed.protected
                source = observed.version
                if (intent != null && !missing) {
                    folder.visibility = View.VISIBLE
                    folder.setOnClickListener { host.openSourceFolder(intent) }
                }
                render()
            }
        }
    }

    private fun showRecovery() {
        val snapshot = host.draftStore.recovery(tab.id)
        val time = snapshot.time?.let { dates.format(Date(it)) } ?: host.getString(R.string.info_no_snapshot)
        recovery.text = if (snapshot.failure == null) time else host.getString(R.string.info_recovery_failed, time)
        recovery.setTextColor(if (snapshot.failure == null) palette.textSecondary else palette.warning)
    }

    private fun render() {
        val n = doc.getLineCount()
        val count = numbers.format(n)
        val saved = when {
            tab.restoredUnsaved -> "Recovered edits · Unsaved"
            tab.isModified || uri == null -> "Unsaved"
            else -> "Saved"
        }
        val bytes = source?.size.takeIf { uri != null && !missing }
        state.text = saved
        encoding.text = doc.getEncoding()
        syntax.text = doc.getLanguage()
        endings.setTextColor(if (doc.mixedEndings) palette.warning else palette.textPrimary)
        val locked = tab.isReadOnly || doc.isReadOnly() || protected
        (access.parent as View).visibility = if (uri != null || locked) View.VISIBLE else View.GONE
        access.text = when {
            missing -> "Source unavailable"
            locked -> "Read-only · The original cannot be changed"
            else -> "Read and write"
        }
        access.setCompoundDrawablesRelativeWithIntrinsicBounds(if (locked) R.drawable.ic_lock else 0, 0, 0, 0)
        access.compoundDrawablePadding = dp(6)
        access.compoundDrawablesRelative[0]?.setTint(palette.textSecondary)
        showRecovery()
        lines.text = count
        val time = source?.modifiedMillis.takeIf { uri != null && !missing }
        (modified.parent as View).visibility = if (time == null) View.GONE else View.VISIBLE
        (size.parent as View).visibility = if (bytes == null) View.GONE else View.VISIBLE
        modified.text = time?.let { dates.format(Date(it)) }
        size.text = bytes?.let { if (it == 1L) "1 byte" else "${numbers.format(it)} bytes" }
        bom.text = if (doc.fileStyle and 1 != 0) "Yes" else "No"
        val ends = doc.endingSummary()
        newline.text = if (ends.finalNewline) "Yes" else "No"
        endings.text = if (doc.mixedEndings)
            "LF ${ends.lf} · CRLF ${ends.crlf} · CR ${ends.cr}" else doc.endingLabel
        if (expanded) {
            count()
        } else {
            // Keep the values revealed during a drag current without starting work.
            val cached = doc.cachedStatistics()
            if (cached != null) display(cached) else {
                words.text = "…"
                characters.text = "…"
            }
        }
    }

    private fun count() {
        val revision = doc.getRevision()
        val cached = doc.cachedStatistics()
        if (cached != null) return display(cached)
        if (requested == revision) return
        words.text = "…"
        characters.text = "…"
        requested = revision
        worker.submit({ doc.textStatistics() }) { result ->
            if (!live() || !expanded) return@submit
            requested = null
            if (doc.getRevision() != revision) return@submit render()
            val counts = result.getOrNull()
            if (counts == null) {
                words.setText(R.string.info_unavailable)
                characters.setText(R.string.info_unavailable)
            } else if (doc.cacheStatistics(revision, counts)) display(counts)
        }
    }

    private fun display(counts: DocumentWrapper.Statistics) {
        words.text = numbers.format(counts.words)
        characters.text = numbers.format(counts.characters)
    }
}
