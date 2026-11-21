package xyz.kalalokia.texto.data

import android.content.Context
import org.json.JSONObject
import java.io.File

data class DraftMetadata(
    val id: String,
    val title: String,
    val uriString: String? = null,
    val cursorOffset: Int = 0,
    val scrollY: Float = 0f,
    val scrollX: Float = 0f,
    val isModified: Boolean = false,
    val isReadOnly: Boolean = false,
    val orderIndex: Int = 0,
    val timestamp: Long = System.currentTimeMillis()
)

class DraftStore(private val context: Context) {

    val draftsDir: File = File(context.filesDir, "drafts")

    init {
        if (!draftsDir.exists()) {
            draftsDir.mkdirs()
        }
    }

    private fun getMetaFile(id: String): File = File(draftsDir, "$id.meta")
    private fun getContentFile(id: String): File = File(draftsDir, "$id.txt")

    fun saveDraft(tab: Tab, orderIndex: Int = 0): Boolean {
        if (!tab.document.isValid) return false
        val contentFile = getContentFile(tab.id)
        val success = tab.document.exportSnapshot(contentFile.absolutePath)
        if (!success) return false

        val json = JSONObject().apply {
            put("id", tab.id)
            put("title", tab.title)
            put("uri", tab.uri?.toString())
            put("cursorOffset", tab.cursorOffset)
            put("scrollY", tab.scrollY.toDouble())
            put("scrollX", tab.scrollX.toDouble())
            put("isModified", tab.isModified)
            put("isReadOnly", tab.isReadOnly)
            put("orderIndex", orderIndex)
            put("timestamp", System.currentTimeMillis())
        }

        val metaFile = getMetaFile(tab.id)
        metaFile.writeText(json.toString())
        return true
    }

    fun loadAllDrafts(): List<Pair<DraftMetadata, File>> {
        if (!draftsDir.exists()) return emptyList()

        val metaFiles = draftsDir.listFiles { file -> file.name.endsWith(".meta") } ?: return emptyList()
        val results = mutableListOf<Pair<DraftMetadata, File>>()

        for (metaFile in metaFiles) {
            try {
                val json = JSONObject(metaFile.readText())
                val id = json.getString("id")
                val contentFile = getContentFile(id)
                if (contentFile.exists()) {
                    val meta = DraftMetadata(
                        id = id,
                        title = json.optString("title", "Untitled"),
                        uriString = if (json.isNull("uri")) null else json.optString("uri"),
                        cursorOffset = json.optInt("cursorOffset", 0),
                        scrollY = json.optDouble("scrollY", 0.0).toFloat(),
                        scrollX = json.optDouble("scrollX", 0.0).toFloat(),
                        isModified = json.optBoolean("isModified", false),
                        isReadOnly = json.optBoolean("isReadOnly", false),
                        orderIndex = json.optInt("orderIndex", 0),
                        timestamp = json.optLong("timestamp", 0L)
                    )
                    results.add(Pair(meta, contentFile))
                }
            } catch (e: Exception) {
                // Ignore corrupted draft
            }
        }

        return results.sortedWith(compareBy({ it.first.orderIndex }, { it.first.timestamp }))
    }

    fun deleteDraft(id: String) {
        val metaFile = getMetaFile(id)
        val contentFile = getContentFile(id)
        if (metaFile.exists()) metaFile.delete()
        if (contentFile.exists()) contentFile.delete()
    }

    fun clearAllDrafts() {
        val files = draftsDir.listFiles() ?: return
        for (f in files) {
            f.delete()
        }
    }
}
