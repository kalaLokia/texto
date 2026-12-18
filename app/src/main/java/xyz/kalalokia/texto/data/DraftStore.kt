package xyz.kalalokia.texto.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.system.Os
import android.system.OsConstants
import android.util.Log
import android.widget.Toast
import org.json.JSONObject
import xyz.kalalokia.texto.core.DocumentWrapper
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal data class DraftMetadata(
    val id: String,
    val title: String,
    val uriString: String?,
    val cursorOffset: Int,
    val scrollY: Float,
    val scrollX: Float,
    val isModified: Boolean,
    val isReadOnly: Boolean,
    val orderIndex: Int,
    val active: Boolean,
    val encoding: String?,
    val ending: String?,
    val style: Int,
    val language: String?,
    val editable: Boolean,
    val selectionAnchor: Int,
    val viewport: ViewportAnchor?
) {
    fun encode(content: String) = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("uri", uriString)
        put("cursorOffset", cursorOffset)
        put("scrollY", scrollY.toDouble())
        put("scrollX", scrollX.toDouble())
        put("isModified", isModified)
        put("isReadOnly", isReadOnly)
        put("orderIndex", orderIndex)
        put("active", active)
        put("encoding", encoding)
        put("ending", ending)
        put("style", style)
        put("language", language)
        put("editable", editable)
        put("selectionAnchor", selectionAnchor)
        viewport?.let {
            put("topLine", it.line)
            put("topColumn", it.column.toDouble())
            put("rowFraction", it.rowFraction.toDouble())
        }
        put("content", content)
        put("timestamp", System.currentTimeMillis())
    }.toString().toByteArray()

    companion object {
        fun decode(json: JSONObject) = DraftMetadata(
            json.getString("id"), json.optString("title", "Untitled"),
            if (json.isNull("uri")) null else json.getString("uri"),
            json.optInt("cursorOffset"), json.optDouble("scrollY", 0.0).toFloat(),
            json.optDouble("scrollX", 0.0).toFloat(), json.optBoolean("isModified"),
            json.optBoolean("isReadOnly"), json.optInt("orderIndex"), json.optBoolean("active"),
            json.optString("encoding").ifEmpty { null }, json.optString("ending").ifEmpty { null },
            json.optInt("style"), json.optString("language").ifEmpty { null },
            json.optBoolean("editable", json.isNull("uri") && !json.optBoolean("isReadOnly")),
            json.optInt("selectionAnchor", json.optInt("cursorOffset")),
            if (json.has("topLine")) ViewportAnchor(
                json.optInt("topLine"), json.optDouble("topColumn", 0.0).toFloat(),
                json.optDouble("rowFraction", 0.0).toFloat()
            ) else null
        )
    }
}

class DraftStore internal constructor(
    context: Context,
    private val beforePublish: () -> Unit = {}
) {
    private val app = context.applicationContext
    val draftsDir = File(app.filesDir, "drafts").apply { mkdirs() }

    private data class Version(val generation: Long, val revision: Long)
    private data class State(val version: Version, val meta: DraftMetadata)
    private data class Published(val state: State, val file: File)
    private class Request(val state: State, val copy: DocumentWrapper)
    private class Slot {
        var published: Published? = null
        var running: Request? = null
        var pending: Request? = null
    }

    // Process scope lets a detached snapshot finish after Activity.onDestroy.
    // Only the final manifest rename competes with discard. No export or fsync
    // holds the monitor. The executor has at most one queued job per open tab.
    companion object {
        private val writer = Executors.newSingleThreadExecutor()
        private val slots = mutableMapOf<String, Slot>()
        private var cleanupScheduled = false
    }

    init {
        synchronized(slots) {
            if (!cleanupScheduled) {
                cleanupScheduled = true
                writer.execute { cleanupInterruptedWrites() }
            }
        }
    }

    private fun manifest(id: String) = File(draftsDir, "$id.meta")

    private fun cleanupInterruptedWrites() {
        for (file in draftsDir.listFiles().orEmpty()) {
            if (file.extension == "part") {
                file.delete()
            } else if (file.extension == "draft") {
                val meta = manifest(file.name.substringBeforeLast('.').substringBeforeLast('.'))
                try {
                    if (!meta.exists() || JSONObject(meta.readText()).optString("content") != file.name) {
                        file.delete()
                    }
                } catch (_: Exception) {
                    // Keep the payload if its manifest cannot be inspected.
                }
            }
        }
    }

    fun saveDraft(tab: Tab, orderIndex: Int = 0, active: Boolean = false) {
        val doc = tab.document
        if (!doc.isValid) return
        val ending = when (doc.getLineEnding()) {
            "\r" -> "CR"
            "\r\n" -> "CRLF"
            else -> "LF"
        }
        val state = State(Version(doc.generation, doc.getRevision()), DraftMetadata(
            tab.id, tab.title, tab.uri?.toString(), tab.cursorOffset, tab.scrollY, tab.scrollX,
            tab.isModified, tab.isReadOnly, orderIndex, active, doc.getEncoding(), ending, doc.fileStyle, doc.getLanguage(),
            tab.editable, tab.selectionAnchor ?: tab.cursorOffset, tab.viewport
        ))
        synchronized(slots) {
            val slot = slots.getOrPut(tab.id) { Slot() }
            val latest = slot.pending ?: slot.running
            if ((latest?.state ?: slot.published?.state) == state) return
            val previous = slot.pending
            slot.pending = Request(state, doc.forkDraft())
            if (previous != null) previous.copy.close()
            else writer.execute { writeNext(tab.id, slot) }
        }
    }

    private fun writeNext(id: String, slot: Slot) {
        val request = synchronized(slots) {
            val next = slot.pending ?: return
            slot.pending = null
            slot.running = next
            next
        }
        try {
            val previous = synchronized(slots) { slot.published }
            val state = request.state
            val uuid = UUID.randomUUID()
            val content = if (previous?.state?.version == state.version) previous.file
                else File(draftsDir, "$id.$uuid.draft")
            val part = File(draftsDir, "$id.$uuid.part")
            var published = false
            try {
                if (content != previous?.file) {
                    // An immutable, uniquely named payload is invisible until the manifest points to it.
                    request.copy.writeDraft(content.absolutePath)
                    syncDirectory()
                }
                FileOutputStream(part).use {
                    it.write(state.meta.encode(content.name))
                    it.fd.sync()
                }
                beforePublish()
                synchronized(slots) {
                    if (slots[id] !== slot) return
                    Os.rename(part.absolutePath, manifest(id).absolutePath)
                    published = true
                    slot.published = Published(state, content)
                }
                syncDirectory()
                if (previous?.file != content) {
                    (previous?.file ?: File(draftsDir, "$id.txt")).delete()
                }
            } finally {
                part.delete()
                if (!published && content != previous?.file) content.delete()
            }
        } catch (error: Exception) {
            if (synchronized(slots) { slots[id] === slot }) {
                Log.e("DraftStore", "Draft write failed", error)
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(app, "Could not update recovery draft. Save your work.", Toast.LENGTH_LONG).show()
                }
            }
        } finally {
            synchronized(slots) { slot.running = null }
            request.copy.close()
        }
    }

    private fun syncDirectory() {
        val fd = Os.open(draftsDir.absolutePath, OsConstants.O_RDONLY, 0)
        try { Os.fsync(fd) } finally { Os.close(fd) }
    }

    // Activity recreation can race a queued export. Fork the latest pending
    // state directly instead of waiting on disk or restoring an older revision.
    private data class Source(
        val meta: DraftMetadata,
        val pending: DocumentWrapper? = null,
        val file: File? = null,
        val legacy: Boolean = false
    )

    internal fun restoreEach(cancelled: () -> Boolean = { false }, accept: (DraftMetadata, Tab) -> Unit) {
        val sources = synchronized(slots) {
            slots.mapNotNull { (_, slot) ->
                val request = slot.pending ?: slot.running ?: return@mapNotNull null
                Source(request.state.meta, pending = request.copy.forkDraft())
            }.toMutableList()
        }
        val pending = sources.map { it.meta.id }.toSet()
        val files = draftsDir.listFiles { f -> f.extension == "meta" }.orEmpty()
        for (file in files.sortedBy { it.lastModified() }) {
            if (file.nameWithoutExtension in pending) continue
            try {
                val json = JSONObject(file.readText())
                val meta = DraftMetadata.decode(json)
                require(meta.id == file.nameWithoutExtension)
                val name = json.optString("content", "${meta.id}.txt")
                require('/' !in name && (name == "${meta.id}.txt" ||
                    (name.startsWith("${meta.id}.") && name.endsWith(".draft"))))
                sources.add(Source(meta, file = File(draftsDir, name), legacy = !json.has("content")))
            } catch (error: Exception) {
                Log.w("DraftStore", "Could not read draft metadata", error)
            }
        }

        // Publish the active document before decoding any inactive tab.
        sources.sortWith(compareByDescending<Source> { it.meta.active }.thenBy { it.meta.orderIndex })
        for (source in sources) {
            var owned = source.pending
            try {
                if (cancelled()) continue
                val meta = source.meta
                val doc = source.pending ?: if (source.legacy) DocumentWrapper.openFile(source.file!!.path)
                    else DocumentWrapper.openDraft(source.file!!.path)
                owned = doc
                meta.encoding?.let {
                    doc.setEncoding(it)
                    doc.restoreFileStyle(meta.style)
                }
                meta.ending?.let { doc.setLineEnding(it) }
                if (meta.language == null) doc.autoDetectLanguage(meta.title)
                else doc.setLanguage(meta.language.replace(" / ", "/"))
                doc.setModified(meta.isModified)
                doc.setReadOnly(meta.isReadOnly)
                if (cancelled()) continue
                if (source.file != null && !source.legacy) {
                    synchronized(slots) {
                        val version = Version(doc.generation, doc.getRevision())
                        slots.getOrPut(meta.id) { Slot() }.published = Published(State(version, meta), source.file)
                    }
                }
                accept(meta, Tab(meta.id, doc, meta.title, meta.uriString?.let(android.net.Uri::parse),
                    meta.cursorOffset, meta.scrollY, meta.scrollX, meta.isReadOnly,
                    meta.editable && !meta.isReadOnly, meta.selectionAnchor, meta.viewport))
                owned = null
            } catch (error: Exception) {
                Log.w("DraftStore", "Could not restore draft", error)
            } finally {
                owned?.close()
            }
        }
    }

    fun deleteDraft(id: String) {
        synchronized(slots) {
            val slot = slots.remove(id)
            slot?.pending?.copy?.close()
            slot?.pending = null
            // Unlink the manifest before returning so immediate process death
            // cannot resurrect a discarded tab. Reclaim the payload off-thread.
            val meta = manifest(id)
            if (meta.exists() && !meta.delete()) {
                Log.e("DraftStore", "Could not remove recovery manifest")
                return
            }
            val payload = slot?.published?.file ?: File(draftsDir, "$id.txt")
            writer.execute { payload.delete() }
        }
    }

    internal fun awaitIdle() {
        writer.submit {}.get(30, TimeUnit.SECONDS)
    }

    fun clearAllDrafts() {
        awaitIdle()
        synchronized(slots) {
            slots.clear()
            draftsDir.listFiles()?.forEach { it.delete() }
        }
    }
}
