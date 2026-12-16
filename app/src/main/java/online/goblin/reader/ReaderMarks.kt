package online.goblin.reader

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal class ReaderMarks(private val prefs: SharedPreferences, bookId: String) {
    private val key = "marks:$bookId"
    fun list(): List<JSONObject> = runCatching {
        val array = JSONArray(prefs.getString(key, "[]"))
        (0 until array.length()).map { array.getJSONObject(it) }
    }.getOrDefault(emptyList())
    private fun save(rows: List<JSONObject>) {
        val raw = JSONArray(rows).toString()
        require(raw.toByteArray(Charsets.UTF_8).size <= 512 * 1024) { "Bookmark storage limit reached" }
        check(prefs.edit().putString(key, raw).commit()) { "Cannot save bookmarks" }
    }
    fun add(locator: JSONObject, note: String) {
        val rows = list()
        require(rows.size < 500) { "Bookmark limit reached" }
        save(rows + JSONObject().put("id", UUID.randomUUID().toString()).put("locator", locator).put("note", note.take(2000)))
    }
    fun update(id: String, note: String) = save(list().map { if (it.getString("id") == id) it.put("note", note.take(2000)) else it })
    fun remove(id: String) = save(list().filterNot { it.getString("id") == id })
    companion object {
        fun validated(raw: String): List<JSONObject> {
            require(raw.toByteArray(Charsets.UTF_8).size <= 512 * 1024)
            val array = JSONArray(raw)
            require(array.length() <= 500)
            return (0 until array.length()).map { i ->
                val row = array.getJSONObject(i)
                val id = row.getString("id")
                require(UUID.fromString(id).toString() == id)
                val locator = row.getJSONObject("locator")
                require(locator.getString("href").isNotBlank())
                require(locator.getString("type").isNotBlank())
                JSONObject().put("id", id).put("locator", locator).put("note", row.optString("note").take(2000))
            }.distinctBy { it.getString("id") }
        }
    }
}
