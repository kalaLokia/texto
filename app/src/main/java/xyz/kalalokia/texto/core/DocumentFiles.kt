package xyz.kalalokia.texto.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/** Blocking storage operations. Call only from the file worker. */
internal object DocumentFiles {
    fun title(context: Context, uri: Uri): String {
        if (uri.scheme == "content") {
            try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0)?.takeIf(String::isNotBlank)?.let { name -> return name }
                }
            } catch (_: Exception) {
                // Display names are optional for stream providers.
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf(String::isNotBlank) ?: "Document.txt"
    }

    fun persist(context: Context, uri: Uri, flags: Int) {
        if (uri.scheme != "content") return
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            when (flags and (read or write)) {
                read or write -> context.contentResolver.takePersistableUriPermission(uri, read or write)
                read -> context.contentResolver.takePersistableUriPermission(uri, read)
                write -> context.contentResolver.takePersistableUriPermission(uri, write)
            }
        } catch (_: SecurityException) {
            // Some pickers only grant read access.
            if (flags and read != 0 && flags and write != 0) persist(context, uri, read)
        }
    }

    fun hasWriteAccess(context: Context, uri: Uri): Boolean = try {
        when (uri.scheme) {
            "file" -> uri.path?.let { File(it).canWrite() } == true
            "content" -> context.checkUriPermission(uri, Process.myPid(), Process.myUid(),
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
            else -> false
        }
    } catch (_: SecurityException) {
        false
    }

    fun open(context: Context, uri: Uri, encoding: String?): DocumentWrapper {
        if (uri.scheme == "file") {
            val file = File(requireNotNull(uri.path))
            return DocumentWrapper.openFile(file.path, encoding).also {
                if (!file.canWrite()) it.setReadOnly(true)
            }
        }
        val resolver = context.contentResolver
        val writable = hasWriteAccess(context, uri)
        val descriptor = try {
            resolver.openFileDescriptor(uri, "r")
        } catch (_: java.io.FileNotFoundException) { null }
        var opened: DocumentWrapper? = null
        try {
            if (descriptor != null && descriptor.statSize >= 0) {
                // Some providers permit reads but disallow reopening their fd through procfs.
                try {
                    opened = DocumentWrapper.openFile("/proc/self/fd/${descriptor.fd}", encoding)
                } catch (_: RuntimeException) {
                    // Decode from the still-owned stream below.
                }
            }
            if (opened != null) {
                descriptor?.close()
            } else {
                val input = descriptor?.let { ParcelFileDescriptor.AutoCloseInputStream(it) }
                    ?: resolver.openInputStream(uri) ?: throw IOException("Provider returned no input")
                input.use {
                    val temp = File.createTempFile("incoming", ".tmp", context.cacheDir)
                    try {
                        temp.outputStream().use { out -> input.copyTo(out, 65536) }
                        descriptor?.checkError()
                        opened = DocumentWrapper.openFile(temp.path, encoding)
                    } finally { temp.delete() }
                }
            }
            val doc = checkNotNull(opened)
            if (!writable) doc.setReadOnly(true)
            return doc
        } catch (failure: Exception) {
            opened?.close()
            descriptor?.close()
            throw failure
        }
    }

    fun openTracked(context: Context, uri: Uri, encoding: String? = null): Pair<DocumentWrapper, SourceState> {
        val before = inspectSource(context, uri)
        val doc = open(context, uri, encoding)
        try {
            val after = inspectSource(context, uri)
            // Some stream providers never expose a metadata row. A successful read
            // between two empty queries establishes readability, but no version.
            if (before.emptyCursor && after.emptyCursor) return doc to SourceState()
            if (after.missing || after.version?.let { before.version?.differs(it) } == true) {
                throw IOException("File changed while opening. Please retry.")
            }
            if (after.protected) doc.setReadOnly(true)
            return doc to after
        } catch (error: Exception) {
            doc.close()
            throw error
        }
    }

    /** Empty query results are ambiguous for stream providers. Never probe with a write. */
    fun inspectReadableSource(context: Context, uri: Uri): SourceState {
        val state = inspectSource(context, uri)
        if (!state.emptyCursor) return state
        return try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Provider returned no input")
            input.use { it.read() } // EOF is also a valid, readable document.
            state.copy(missing = false)
        } catch (_: java.io.FileNotFoundException) {
            state
        } catch (_: SecurityException) {
            SourceState(protected = true)
        }
    }

    /** A reload must not silently replace writable edits with a newly protected buffer. */
    fun stageReload(
        context: Context, uri: Uri, encoding: String?, wasReadOnly: Boolean
    ): Pair<DocumentWrapper, SourceState> {
        val staged = openTracked(context, uri, encoding)
        val doc = staged.first
        try {
            if (wasReadOnly) {
                doc.setReadOnly(true)
            } else if (doc.isReadOnly() || !hasWriteAccess(context, uri)) {
                throw SecurityException("Write access was lost.")
            }
            return staged
        } catch (error: Exception) {
            doc.close()
            throw error
        }
    }

    /** Check before encoding and again immediately before rename or opening a truncating stream.
     * Providers have no general atomic compare-and-write operation.
     */
    fun saveTracked(
        context: Context,
        uri: Uri,
        snapshot: DocumentWrapper,
        original: Boolean,
        expected: SourceVersion?,
        reservedIdentities: Set<String>,
        copySource: Uri?
    ): SourceVersion? {
        val isDrive = uri.authority == "com.google.android.apps.docs.storage"
        val driveProof = if (original && isDrive) expected?.driveSaveProof else null
        fun checkDestination(initial: SourceVersion? = null): SourceVersion? {
            val state = if (original) inspectReadableSource(context, uri) else inspectSource(context, uri)
            val version = state.version
            // The original may have been replaced since open. Also protect its current
            // identity when a picker returns an alias (for example a symlink).
            val identity = version?.identity
            if (identity != null && (identity in reservedIdentities ||
                (copySource != null && inspectSource(context, copySource).version?.identity == identity))) {
                throw IOException("Choose a destination that is not already open")
            }
            val changed = version != null && initial?.differs(version) == true
            if (original) {
                if (state.missing) throw SourceConflict(state)
                if (state.protected || !hasWriteAccess(context, uri)) {
                    throw SourceConflict(state.copy(protected = true))
                }
                if (version == null && (expected != null || initial != null)) {
                    throw IOException("Source metadata became unavailable. Retry or save a copy.")
                }
                if (changed || (driveProof == null && version != null && expected?.differs(version) == true)) {
                    throw SourceConflict(state)
                }
                if (driveProof != null &&
                    (identity == null || identity != expected?.identity || version.size != driveProof.size ||
                        !matchesDriveSave(context, uri, driveProof) || inspectSource(context, uri) != state)) {
                    throw SourceConflict(state)
                }
            } else if (changed || state.protected || (initial != null && version == null)) {
                throw IOException("Destination changed or is unavailable. Choose a different location.")
            }
            return version
        }

        val initial = checkDestination()
        val verifyDownloads = uri.authority == "com.android.providers.downloads.documents"
        val verifyDriveSaveAs = !original && isDrive
        // Some pickers only grant write access. Do not require a read after committing
        // to a destination we already know cannot be read.
        val canVerify = (verifyDownloads || verifyDriveSaveAs) &&
            context.checkUriPermission(uri, Process.myPid(), Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
        var written: SourceVersion? = null
        try {
            save(context, uri, snapshot, afterProviderWrite = { staged ->
                val reported = inspectSource(context, uri).version
                // Drive can publish its new metadata after Save As returns.
                // Limit Drive readback to small files and keep the Downloads policy.
                val stale = reported == initial || (reported?.size != null && reported.size != staged.length())
                val verify = staged.length() <= 65536 || (verifyDownloads && stale)
                written = if (canVerify && initial?.identity != null && verify) {
                    val confirmed = verifyProviderUpdate(context, uri, staged, initial, reported)
                    if (verifyDriveSaveAs) {
                        confirmed.copy(driveSaveProof = DriveSaveProof(staged.length(), digest(staged.readBytes())))
                    } else confirmed
                } else reported
            }) { checkDestination(initial) }
        } catch (error: SecurityException) {
            if (original) throw SourceConflict(SourceState(protected = true))
            throw error
        }
        return if (uri.scheme == "file") inspectSource(context, uri).version else written
    }

    private fun digest(bytes: ByteArray): String =
        android.util.Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes), android.util.Base64.NO_WRAP)

    private fun matchesDriveSave(context: Context, uri: Uri, proof: DriveSaveProof): Boolean {
        val input = context.contentResolver.openInputStream(uri) ?: return false
        return DataInputStream(input).use {
            val bytes = ByteArray(proof.size.toInt())
            try {
                it.readFully(bytes)
            } catch (_: java.io.EOFException) {
                return false
            }
            it.read() == -1 && digest(bytes) == proof.digest
        }
    }

    // A provider can still report the pre-write row just after close. A new timestamp
    // could also belong to a concurrent writer. Only trust it after checking the
    // exact encoded bytes, with unchanged metadata on both sides of the read.
    private fun verifyProviderUpdate(
        context: Context, uri: Uri, staged: File, initial: SourceVersion, reported: SourceVersion?
    ): SourceVersion {
        val length = staged.length()
        var row = reported
        // Metadata can publish asynchronously. Bound the wait on the file worker.
        for (delay in longArrayOf(0, 10, 30, 80, 160)) {
            val current = row ?: break
            if (current.identity != initial.identity ||
                (current != initial && (current.size == null || current.size == length))) break
            if (delay > 0) Thread.sleep(delay)
            row = inspectSource(context, uri).version
        }
        val updated = row
        if (updated == null || updated.identity != initial.identity) {
            throw IOException("Unable to confirm the saved document")
        }
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to verify the saved file")
        DataInputStream(input).use { actual ->
            staged.inputStream().use { expected ->
                val buffer = ByteArray(minOf(65536L, length).toInt().coerceAtLeast(1))
                val other = ByteArray(buffer.size)
                while (true) {
                    val count = expected.read(buffer)
                    if (count < 0) break
                    actual.readFully(other, 0, count)
                    // Both tails are identical from the previous successful comparison.
                    if (!buffer.contentEquals(other)) throw IOException("File changed during save")
                }
                if (actual.read() != -1) throw IOException("File changed during save")
            }
        }
        // If publication is still pending, leave the conservative conflict check in place.
        if (updated == initial) return initial
        if (inspectSource(context, uri).version != updated) throw IOException("File changed during save")
        return updated
    }

    fun save(
        context: Context, uri: Uri, snapshot: DocumentWrapper,
        afterProviderWrite: (File) -> Unit = {}, beforeCommit: () -> Unit = {}
    ) {
        val target = if (uri.scheme == "file") File(requireNotNull(uri.path)).canonicalFile else null
        if (target != null && target.exists() && (!target.isFile || !target.canWrite())) {
            throw IOException("Destination is not a writable file")
        }
        // Finish encoding before opening a provider in truncating mode.
        val temp = File.createTempFile(".texto-", ".tmp", target?.parentFile ?: context.cacheDir)
        try {
            if (!snapshot.exportSnapshot(temp.path)) throw IOException("Could not encode file")
            FileOutputStream(temp, true).use { it.fd.sync() }
            beforeCommit()
            if (target != null) {
                if (target.exists()) Os.chmod(temp.path, Os.stat(target.path).st_mode and 0x1ff)
                Os.rename(temp.path, target.path)
                val directory = Os.open(target.parent, OsConstants.O_RDONLY, 0)
                try { Os.fsync(directory) } finally { Os.close(directory) }
            } else {
                val descriptor = context.contentResolver.openFileDescriptor(uri, "wt")
                    ?: throw IOException("Provider returned no output")
                val output = ParcelFileDescriptor.AutoCloseOutputStream(descriptor)
                output.use { out ->
                    temp.inputStream().use { it.copyTo(out, 65536) }
                    out.flush()
                    val size = descriptor.statSize
                    if (size >= 0 && size != temp.length()) throw IOException("Provider length mismatch")
                    descriptor.checkError()
                }
                afterProviderWrite(temp)
            }
        } finally { temp.delete() }
    }
}
