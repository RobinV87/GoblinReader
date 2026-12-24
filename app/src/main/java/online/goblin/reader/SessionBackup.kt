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
                fun integer(key: String): Long {
                    val number = row.get(key)
                    require(number is Number && number.toDouble().isFinite() && number.toDouble() == number.toLong().toDouble())
                    return number.toLong()
                }
                val started = integer("started")
                val seconds = integer("seconds")
                val rawDelta = row.get("delta")
                require(rawDelta is Number)
                val delta = rawDelta.toDouble()
                require(started > 0 && seconds in 1L..86400L && delta.isFinite() && delta in 0.0..1.0)
                JSONObject().put("id", event).put("started", started).put("seconds", seconds).put("delta", delta)
            }
        }
    }
    fun plan(local: Map<String, *>, rows: Map<String, List<JSONObject>>): Map<String, String> {
        return rows.mapValues { (id, incoming) ->
            val old = local[id]
            require(old == null || old is String) { "Invalid local reading history" }
            val existing = JSONArray(old as? String ?: "[]")
            val validated = validate(JSONObject().put(id, existing)).getValue(id)
            val combined = (validated + incoming)
                .distinctBy { it.getString("id") }.sortedBy { it.getLong("started") }.takeLast(500)
            JSONArray(combined).toString()
        }
    }

    fun merge(context: Context, rows: Map<String, List<JSONObject>>) = synchronized(ReadingSessions::class.java) {
        val prefs = prefs(context)
        val edit = prefs.edit()
        plan(prefs.all, rows).forEach { (id, raw) -> edit.putString(id, raw) }
        check(edit.commit()) { "Cannot restore reading sessions" }
    }
}
