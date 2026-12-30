package xyz.kalalokia.texto.ui

import android.content.res.AssetManager
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import org.json.JSONObject
import xyz.kalalokia.texto.theme.EditorTheme

internal fun isPrerelease(version: String): Boolean {
    val release = version.substringBefore('+')
    return release.startsWith("0.") || '-' in release || Regex("""\d(alpha|beta|rc|preview|snapshot)\d*$""", RegexOption.IGNORE_CASE)
        .containsMatchIn(release)
}

internal data class LicenseNotice(
    val name: String,
    val version: String,
    val group: String,
    val license: String,
    val source: String,
    val text: String
) {
    val title = "$name $version".trimEnd()
    val summary = "$group · $license"
    private val keywords = "$title $summary".lowercase()

    fun matches(term: String) = keywords.contains(term)

    companion object {
        fun read(assets: AssetManager): List<LicenseNotice> {
            val catalog = assets.open("notices.json").bufferedReader().use { JSONObject(it.readText()) }
            val texts = catalog.getJSONObject("texts")
            val entries = catalog.getJSONArray("entries")
            return List(entries.length()) { index ->
                val entry = entries.getJSONObject(index)
                LicenseNotice(
                    entry.getString("name"), entry.getString("version"), entry.getString("group"),
                    entry.getString("license"), entry.getString("source"), texts.getString(entry.getString("text"))
                )
            }
        }
    }
}

internal class NoticeAdapter(
    private val catalog: List<LicenseNotice>,
    private val palette: EditorTheme
) : BaseAdapter() {
    private var rows = catalog
    private val bodies = catalog.map { it.text }.distinct().associateWith { it.lowercase() }

    fun search(query: String) {
        val term = query.trim().lowercase()
        val matchingTexts = if (term.length < 4) emptySet() else bodies.filterValues { term in it }.keys
        rows = if (term.isEmpty()) catalog else catalog.mapNotNull { item ->
            val rank = when {
                item.name.equals(term, ignoreCase = true) -> 0
                item.matches(term) -> 1
                item.text in matchingTexts -> 2
                else -> return@mapNotNull null
            }
            rank to item
        }.sortedBy { it.first }.map { it.second }
        notifyDataSetChanged()
    }

    override fun getCount() = rows.size
    override fun getItem(position: Int) = rows[position]
    override fun getItemId(position: Int) = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val item = getItem(position)
        val row = convertView as? TextView ?: TextView(parent.context).apply {
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            textSize = 16f
            setTextColor(palette.textPrimary)
        }
        row.text = buildSpannedString {
            append(item.title)
            append('\n')
            color(palette.textSecondary) { append(item.summary) }
        }
        return row
    }
}
