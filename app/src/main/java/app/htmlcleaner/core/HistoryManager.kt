package app.htmlcleaner.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class HistoryEntry(
    val id: Long,
    val title: String,
    val url: String?,
    val timestamp: Long,
    val htmlBytes: Long,
    val formats: List<String>,
    val fileNames: List<String>,
    val success: Boolean,
    val message: String?,
    val cachedHtml: String?, // file name under files/history_html, if kept
)

/** Local processing/export history stored as JSON in the app's private files. */
class HistoryManager(context: Context) {

    private val file = File(context.filesDir, "history.json")
    val htmlDir = File(context.filesDir, "history_html").apply { mkdirs() }
    private val _entries = MutableStateFlow(load())
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    private fun load(): List<HistoryEntry> = runCatching {
        if (!file.exists()) return emptyList()
        val arr = JSONArray(file.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            HistoryEntry(
                id = o.optLong("id"),
                title = o.optString("title"),
                url = o.optString("url").ifEmpty { null },
                timestamp = o.optLong("ts"),
                htmlBytes = o.optLong("htmlBytes"),
                formats = o.optJSONArray("formats")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
                fileNames = o.optJSONArray("files")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
                success = o.optBoolean("success"),
                message = o.optString("message").ifEmpty { null },
                cachedHtml = o.optString("cachedHtml").ifEmpty { null },
            )
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun add(entry: HistoryEntry) {
        val list = listOf(entry) + _entries.value
        val trimmed = list.take(500)
        list.drop(500).forEach { e -> e.cachedHtml?.let { File(htmlDir, it).delete() } }
        save(trimmed)
    }

    @Synchronized
    fun delete(id: Long) {
        val e = _entries.value.firstOrNull { it.id == id }
        e?.cachedHtml?.let { File(htmlDir, it).delete() }
        save(_entries.value.filterNot { it.id == id })
    }

    @Synchronized
    fun clear() {
        htmlDir.listFiles()?.forEach { it.delete() }
        save(emptyList())
    }

    fun cachedHtmlFile(e: HistoryEntry): File? = e.cachedHtml?.let { File(htmlDir, it) }?.takeIf { it.exists() }

    private fun save(list: List<HistoryEntry>) {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(JSONObject().apply {
                put("id", e.id); put("title", e.title); put("url", e.url ?: ""); put("ts", e.timestamp)
                put("htmlBytes", e.htmlBytes); put("formats", JSONArray(e.formats)); put("files", JSONArray(e.fileNames))
                put("success", e.success); put("message", e.message ?: ""); put("cachedHtml", e.cachedHtml ?: "")
            })
        }
        val tmp = File(file.parentFile, "history.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
        _entries.value = list
    }
}
