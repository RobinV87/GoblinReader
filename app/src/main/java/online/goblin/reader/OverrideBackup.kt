package online.goblin.reader

import org.json.JSONObject

internal object OverrideBackup {
    fun validate(data: JSONObject?): Map<String, List<BrainOverride>> {
        if (data == null) return emptyMap()
        require(data.length() <= 10000) { "Too many Codex books" }
        var total = 0
        return data.keys().asSequence().associateWith { id ->
            require(id.matches(Regex("[a-f0-9]{64}"))) { "Invalid Codex book ID" }
            val rows = data.getJSONArray(id)
            total += rows.length()
            require(rows.length() <= 10000 && total <= 50000) { "Too many Codex overrides" }
            (0 until rows.length()).map { i ->
                val row = rows.getJSONObject(i)
                val action = row.getString("action")
                val entity = row.getString("entityId")
                val target = row.getString("targetId")
                val value = row.getString("value")
                require(action in setOf("rename", "hide", "unhide", "merge", "split"))
                require(entity.isNotBlank() && entity.length <= 2048 && target.length <= 2048 && value.length <= 2048)
                require(action != "merge" || target.isNotBlank() && target != entity)
                require(action !in setOf("rename", "split") || value.isNotBlank())
                BrainOverride(action, entity, target, value)
            }.distinct()
        }
    }
}
