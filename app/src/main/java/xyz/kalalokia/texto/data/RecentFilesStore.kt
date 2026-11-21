package xyz.kalalokia.texto.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

data class RecentFile(
    val uriString: String,
    val title: String,
    val lastOpened: Long = System.currentTimeMillis()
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
                        lastOpened = obj.optLong("lastOpened", 0L)
                    )
                )
            }
        } catch (e: Exception) {
            // Return whatever was successfully parsed
        }
        return list
    }

    fun addRecent(uri: Uri, title: String) {
        val uriStr = uri.toString()
        val current = getRecentFiles().toMutableList()
        current.removeAll { it.uriString == uriStr }
        current.add(0, RecentFile(uriString = uriStr, title = title, lastOpened = System.currentTimeMillis()))
        if (current.size > MAX_RECENT_FILES) {
            current.subList(MAX_RECENT_FILES, current.size).clear()
        }

        val jsonArray = JSONArray()
        for (item in current) {
            val obj = JSONObject().apply {
                put("uri", item.uriString)
                put("title", item.title)
                put("lastOpened", item.lastOpened)
            }
            jsonArray.put(obj)
        }

        prefs.edit().putString(KEY_RECENTS, jsonArray.toString()).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_RECENTS).apply()
    }

    companion object {
        private const val KEY_RECENTS = "recent_files_json"
        private const val MAX_RECENT_FILES = 20
    }
}
