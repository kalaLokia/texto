package xyz.kalalokia.texto.core

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract.Document
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** Only compare fields that both observations actually supplied. */
internal data class DriveSaveProof(val size: Long, val digest: String)

internal data class SourceVersion(
    val identity: String?,
    val size: Long?,
    val modified: String?,
    // Only the next live overwrite can use this proof. Draft metadata stores the fingerprint.
    val driveSaveProof: DriveSaveProof? = null
) {
    // Files use a stat fingerprint (mtime seconds:nanos:ctime seconds:nanos).
    // Provider timestamps and pre-27 file timestamps are already milliseconds.
    val modifiedMillis: Long? get() {
        val stamp = modified ?: return null
        if (!stamp.contains(':')) return stamp.toLongOrNull()?.takeIf { it > 0 }
        val parts = stamp.split(':')
        if (parts.size != 4) return null
        val seconds = parts[0].toLongOrNull() ?: return null
        val nanos = parts[1].toLongOrNull() ?: return null
        return seconds * 1000 + nanos / 1_000_000
    }

    fun differs(other: SourceVersion) =
        (identity != null && other.identity != null && identity != other.identity) ||
        (size != null && other.size != null && size != other.size) ||
        (modified != null && other.modified != null && modified != other.modified)

    fun encode() = JSONObject().put("identity", identity).put("size", size).put("modified", modified)

    companion object {
        fun decode(json: JSONObject) = SourceVersion(
            json.optString("identity").ifEmpty { null },
            json.optLong("size", -1).takeIf { it >= 0 },
            json.optString("modified").ifEmpty { null }
        )
    }
}

internal data class SourceState(
    val version: SourceVersion? = null,
    val missing: Boolean = false,
    val protected: Boolean = false,
    val emptyCursor: Boolean = false
)

internal class SourceConflict(val observed: SourceState) : IOException("Source changed or is unavailable")

/** File worker only. No descriptor is opened for writing to probe access. */
internal fun inspectSource(context: Context, uri: Uri): SourceState {
    if (uri.scheme == "file") {
        val file = File(requireNotNull(uri.path))
        val stat = try {
            Os.stat(file.path)
        } catch (e: ErrnoException) {
            return when (e.errno) {
                OsConstants.ENOENT, OsConstants.ENOTDIR -> SourceState(missing = true)
                OsConstants.EACCES, OsConstants.EPERM -> SourceState(protected = true)
                else -> throw IOException(e)
            }
        }
        val modified = if (Build.VERSION.SDK_INT >= 27) {
            "${stat.st_mtim.tv_sec}:${stat.st_mtim.tv_nsec}:${stat.st_ctim.tv_sec}:${stat.st_ctim.tv_nsec}"
        } else file.lastModified().toString()
        return SourceState(SourceVersion("file:${stat.st_dev}:${stat.st_ino}", stat.st_size, modified),
            protected = !file.canWrite())
    }
    if (uri.scheme != "content") return SourceState()
    return try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return SourceState(missing = true, emptyCursor = true)
            fun number(name: String): Long? {
                val index = cursor.getColumnIndex(name)
                return if (index >= 0 && cursor.getType(index) == Cursor.FIELD_TYPE_INTEGER)
                    cursor.getLong(index) else null
            }
            val id = cursor.getColumnIndex(Document.COLUMN_DOCUMENT_ID).takeIf { it >= 0 }
                ?.let { cursor.getString(it) }?.takeIf { it.isNotBlank() }
            val size = number(Document.COLUMN_SIZE)?.takeIf { it >= 0 }
            val time = number(Document.COLUMN_LAST_MODIFIED)?.takeIf { it > 0 }
            val flags = number(Document.COLUMN_FLAGS)?.takeIf { it >= 0 }
            val version = SourceVersion(id?.let { "content:${uri.authority}:$it" }, size, time?.toString())
            SourceState(version, protected = flags != null && flags.toInt() and Document.FLAG_SUPPORTS_WRITE == 0)
        } ?: SourceState()
    } catch (_: FileNotFoundException) {
        SourceState(missing = true)
    } catch (_: SecurityException) {
        SourceState(protected = true)
    } catch (_: RuntimeException) {
        // Stream-only providers can reject metadata queries.
        SourceState()
    }
}
