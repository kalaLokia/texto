package xyz.kalalokia.texto.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import xyz.kalalokia.texto.core.DocumentFiles
import xyz.kalalokia.texto.core.FileTasks
import xyz.kalalokia.texto.core.SourceConflict
import xyz.kalalokia.texto.core.SourceState
import xyz.kalalokia.texto.core.SourceVersion
import xyz.kalalokia.texto.data.Tab
import xyz.kalalokia.texto.data.TabManager
import java.io.IOException

/** Main-thread requests. Only detached snapshots cross to the file worker. */
internal class SaveCoordinator(
    private val app: Context,
    private val tabs: TabManager,
    private val tasks: FileTasks,
    private val checkingAccess: (Tab) -> Boolean,
    var launchPicker: (String) -> Unit,
    private val completed: (Tab, Result<String>, Boolean) -> Unit
) {
    private class Request(val tab: Tab, var afterSave: (() -> Unit)?) {
        val document = tab.document
        val source = tab.uri
        val version = document.fileVersion()
        val original = tab.sourceVersion
        var written: SourceVersion? = null // Read by subsequent FIFO writes before UI delivery.
        var requireCopy = false
        var reopen = false
    }

    var onProgress: ((Tab) -> Unit)? = null
    var onFailure: ((Tab, Throwable, (() -> Unit)?) -> Unit)? = null

    var onConflict: ((Tab, SourceState, () -> Unit, () -> Unit) -> Unit)? = null

    private fun failed(tab: Tab, error: Throwable, retry: (() -> Unit)? = null) {
        completed(tab, Result.failure(error), false)
        onFailure?.invoke(tab, error, retry)
    }

    private var picking: Request? = null
    private val writes = mutableMapOf<Uri, Request>()

    fun pendingFor(tab: Tab) = picking?.tab === tab || writes.values.any { it.tab === tab }

    private fun live(tab: Tab) = tab.document.isValid && tabs.tabs.any { it === tab }

    fun request(
        tab: Tab,
        saveAs: Boolean = false,
        requireCopy: Boolean = false,
        reopen: Boolean = false,
        afterSave: (() -> Unit)? = null
    ) {
        if (!live(tab) || picking != null) return
        val uri = tab.uri
        if (!saveAs && uri != null) {
            write(tab, uri, reopen = reopen, afterSave = afterSave)
            return
        }
        picking = Request(tab, afterSave).also { it.requireCopy = requireCopy || tab.isReadOnly || tab.sourceMissing }
        try {
            launchPicker(if (tab.title.substringAfterLast('.', "").isEmpty()) "${tab.title}.txt" else tab.title)
        } catch (error: Exception) {
            picking = null
            failed(tab, error)
        }
    }

    fun picked(uri: Uri?) {
        val request = picking ?: return
        picking = null
        val tab = request.tab
        if (uri == null || !live(tab) || tab.document !== request.document || tab.uri != request.source) return
        if (request.requireCopy && uri == request.source) {
            failed(tab, IOException("Choose a different destination"))
            return
        }
        write(tab, uri, copy = request.requireCopy, afterSave = request.afterSave)
    }

    fun write(
        tab: Tab,
        uri: Uri,
        confirmed: SourceVersion? = null,
        reopen: Boolean = false,
        copy: Boolean = false,
        afterSave: (() -> Unit)? = null
    ) {
        if (!live(tab)) return
        val doc = tab.document
        val pending = writes[uri]
        val error = when {
            tab.uri == uri && (tab.isReadOnly || doc.isReadOnly() || checkingAccess(tab)) ->
                "File is read-only or access is still being checked"
            tabs.tabs.any { it !== tab && it.uri == uri } || (pending != null && pending.tab !== tab) ->
                "Destination is in use by another tab"
            writes.any { (target, request) -> request.tab === tab && target != uri } ->
                "Wait for the current save to finish"
            else -> null
        }
        if (error != null) {
            failed(tab, IllegalStateException(error))
            return
        }
        val request = Request(tab, afterSave).also { it.reopen = reopen }
        if (pending?.document === doc && pending.version == request.version) {
            if (afterSave != null) {
                pending.afterSave = afterSave
                pending.reopen = reopen
            }
            return
        }
        val reserved = tabs.tabs.filter { it !== tab || uri != tab.uri }
            .mapNotNull { it.sourceVersion?.identity }.toSet()
        val snapshot = doc.forkDraft()
        val queued = tasks.submit(durable = true, work = {
            snapshot.use {
                DocumentFiles.persist(app, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                val name = DocumentFiles.title(app, uri)
                request.written = DocumentFiles.saveTracked(
                    app, uri, it, request.source == uri || pending?.written != null,
                    confirmed ?: pending?.written ?: request.original, reserved,
                    request.source?.takeIf { source -> source != uri }
                )
                name
            }
        }) { result ->
            val latest = writes[uri] === request
            if (latest) writes.remove(uri)
            if (!live(tab) || tab.document !== doc) return@submit
            if (latest) {
                tab.saving = false
                onProgress?.invoke(tab)
            }
            val conflict = result.exceptionOrNull() as? SourceConflict
            if (conflict != null && onConflict != null) {
                if (!latest) return@submit
                val observed = conflict.observed
                fun valid() = live(tab) && tab.document === doc && tab.uri == request.source &&
                    tab.sourceVersion == request.original && doc.fileVersion() == request.version
                if (valid()) {
                    onConflict?.invoke(tab, observed, {
                        if (valid()) request(tab, saveAs = true, requireCopy = true,
                            afterSave = request.afterSave.takeUnless { request.reopen })
                    }, {
                        if (valid() && !observed.missing && !observed.protected) {
                            write(tab, uri, observed.version, request.reopen, afterSave = request.afterSave)
                        }
                    })
                } else failed(tab, conflict)
                return@submit
            }
            val current = result.isSuccess && latest && doc.fileVersion() == request.version
            result.onSuccess { title ->
                if (tab.uri != uri) {
                    if (copy || tab.isReadOnly || doc.isReadOnly()) tab.editable = true
                    tab.isReadOnly = false
                    doc.setReadOnly(false)
                }
                tab.sourceVersion = request.written
                tab.sourceMissing = false
                tab.uri = uri
                tab.title = title
                doc.setModified(!current)
            }
            result.onFailure { error ->
                if (!latest && writes[uri] !== pending) return@submit
                // A new picker selection is required for a failed Save as. Never
                // reuse overwrite consent or a pending close after a failure.
                val retry: (() -> Unit)? = if (error is SecurityException || (tab.isReadOnly && tab.uri == uri)) null else ({
                    if (live(tab) && tab.document === doc && tab.uri == request.source && !pendingFor(tab)) {
                        request(tab, saveAs = uri != tab.uri, requireCopy = copy)
                    }
                })
                failed(tab, error, retry)
                return@submit
            }
            completed(tab, result, current)
            if (current) request.afterSave?.invoke()
        }
        // Rejection completes synchronously. Keep any previously queued write in that case.
        if (queued) {
            writes[uri] = request
            tab.saved = false
            onProgress?.invoke(tab)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                if (!tasks.closed && writes[uri] === request && live(tab) && tab.document === doc) {
                    tab.saving = true
                    onProgress?.invoke(tab)
                }
            }, 350)
        } else snapshot.close()
    }
}
