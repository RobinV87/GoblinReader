package online.goblin.reader

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal object SessionBackup {
    private fun prefs(context: Context) = context.getSharedPreferences("reading_sessions", Context.MODE_PRIVATE)
    fun export(context: Context): JSONObject = synchronized(ReadingSessions::class.java) {
        JSONObject().apply {
            for ((id, raw) in prefs(context).all) {
                if (id.matches(Regex("[a-f0-9]{64}")) && raw is String) put(id, JSONArray(raw))
            }
        }
    }
    fun validate(data: JSONObject?): Map<String, List<JSONObject>> {
        if (data == null) return emptyMap()
        require(data.length() <= 10000)
        return data.keys().asSequence().associateWith { id ->
            require(id.matches(Regex("[a-f0-9]{64}")))
            val array = data.getJSONArray(id)
            require(array.length() <= 500)
            (0 until array.length()).map { i ->
                val row = array.getJSONObject(i)
                val event = row.getString("id")
                require(UUID.fromString(event).toString() == event)
                val started = row.getLong("started")
                val seconds = row.getLong("seconds")
                val delta = row.getDouble("delta")
                require(started > 0 && seconds in 1L..86400L && delta.isFinite() && delta in 0.0..1.0)
                JSONObject().put("id", event).put("started", started).put("seconds", seconds).put("delta", delta)
            }
        }
    }
    fun merge(context: Context, rows: Map<String, List<JSONObject>>) = synchronized(ReadingSessions::class.java) {
        val prefs = prefs(context)
        val edit = prefs.edit()
        for ((id, incoming) in rows) {
            val existing = JSONArray(prefs.getString(id, "[]"))
            val combined = ((0 until existing.length()).map { existing.getJSONObject(it) } + incoming)
                .distinctBy { it.getString("id") }.sortedBy { it.getLong("started") }.takeLast(500)
            edit.putString(id, JSONArray(combined).toString())
        }
        check(edit.commit()) { "Cannot restore reading sessions" }
    }
}
