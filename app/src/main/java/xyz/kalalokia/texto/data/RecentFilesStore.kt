package xyz.kalalokia.texto.data

import androidx.core.content.edit
import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

data class RecentFile(
    val uriString: String,
    val title: String,
    val lastOpened: Long = System.currentTimeMillis(),
    val cursor: Int? = null,
    val viewport: ViewportAnchor? = null,
    val scrollX: Float = 0f
)

class RecentFilesStore(context: Context) {

    private val prefs = context.getSharedPreferences("texto_recent_files", Context.MODE_PRIVATE)

    fun getRecentFiles(): List<RecentFile> {
        val raw = prefs.getString(KEY_RECENTS, null) ?: return emptyList()
        val list = mutableListOf<RecentFile>()
        try {
            val jsonArray = JSONArray(raw)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                list.add(
                    RecentFile(
                        uriString = obj.getString("uri"),
                        title = obj.getString("title"),
                        lastOpened = obj.optLong("lastOpened", 0L),
                        cursor = obj.optInt("cursor", -1).takeIf { it >= 0 },
                        viewport = if (obj.has("line")) ViewportAnchor(obj.optInt("line"),
                            obj.optDouble("column", 0.0).toFloat(), obj.optDouble("fraction", 0.0).toFloat()) else null,
                        scrollX = obj.optDouble("x", 0.0).toFloat()
                    )
                )
            }
        } catch (e: Exception) {
            // Return whatever was successfully parsed
        }
        return list.filterNot { it.uriString == "text://shared" }.take(MAX_RECENT_FILES)
    }

    fun addRecent(uri: Uri, title: String) {
        val uriStr = uri.toString()
        val current = getRecentFiles().toMutableList()
        val old = current.find { it.uriString == uriStr } ?: RecentFile(uriStr, title)
        current.removeAll { it.uriString == uriStr }
        current.add(0, old.copy(title = title, lastOpened = System.currentTimeMillis()))
        if (current.size > MAX_RECENT_FILES) {
            current.subList(MAX_RECENT_FILES, current.size).clear()
        }

        write(current)
    }

    fun remember(tab: Tab) {
        val entries = getRecentFiles()
        val item = entries.find { it.uriString == tab.uri.toString() } ?: return
        write(entries.map { if (it === item) it.copy(cursor = tab.cursorOffset,
            viewport = tab.viewport, scrollX = tab.scrollX) else it })
    }

    fun remove(item: RecentFile): (() -> Unit)? {
        val entries = getRecentFiles().toMutableList()
        val index = entries.indexOfFirst { it.uriString == item.uriString }
        if (index < 0) return null
        val removed = entries.removeAt(index)
        write(entries)
        return {
            val current = getRecentFiles().toMutableList()
            if (current.none { it.uriString == removed.uriString }) {
                // Stable sort preserves the original order for equal timestamps.
                current.add(index.coerceAtMost(current.size), removed)
                write(current.sortedByDescending { it.lastOpened }.take(MAX_RECENT_FILES))
            }
        }
    }

    private fun write(current: List<RecentFile>) {
        val jsonArray = JSONArray()
        for (item in current) {
            val obj = JSONObject().apply {
                put("uri", item.uriString)
                put("title", item.title)
                put("lastOpened", item.lastOpened)
                put("cursor", item.cursor)
                put("x", item.scrollX)
                item.viewport?.let {
                    put("line", it.line)
                    put("column", it.column)
                    put("fraction", it.rowFraction)
                }
            }
            jsonArray.put(obj)
        }

        prefs.edit { putString(KEY_RECENTS, jsonArray.toString()) }
    }

    fun clear() {
        prefs.edit { remove(KEY_RECENTS) }
    }

    companion object {
        private const val KEY_RECENTS = "recent_files_json"
        private const val MAX_RECENT_FILES = 20
    }
}
