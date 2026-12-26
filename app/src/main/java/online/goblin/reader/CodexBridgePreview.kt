package online.goblin.reader

import org.json.JSONArray
import org.json.JSONObject

/** A display-only projection of an already spoiler-filtered wiki, not a backup.
 * No raw boundaries, source locators, excerpts or deleted records leave Reader. */
internal object CodexBridgePreview {
    const val ACTION = "com.goblinengine.bridge.PREVIEW_CODEX"
    const val FILE_ID = "com.goblinengine.bridge.FILE_ID"
    const val VERSION = "com.goblinengine.bridge.VERSION"
    const val NONCE = "com.goblinengine.bridge.NONCE"
    const val PAYLOAD = "com.goblinengine.bridge.CODEX_PREVIEW"
    const val MAX_BYTES = 192 * 1024
    fun validNonce(value: String) = runCatching { java.util.UUID.fromString(value).toString() == value }.getOrDefault(false)

    fun verifiedScope(cutoff: ReadingCutoff?): Boolean = cutoff?.diagnostic == "end of visible page/spread"

    fun encode(wiki: CodexWikiSnapshot): String {
        val entries = JSONArray()
        wiki.entries.forEach { row ->
            entries.put(JSONObject().put("name", row.entityName).put("category", row.label))
        }
        val notes = JSONArray()
        wiki.notes.forEach { row ->
            notes.put(JSONObject().put("owner", wiki.ownerName(row)).put("kind", row.kind)
                .put("label", row.label).put("text", row.text.ifBlank { "Attached passage in GoblinReader" }))
        }
        val links = JSONArray()
        wiki.links.forEach { link ->
            links.put(JSONObject().put("source", link.source.entityName).put("target", link.target.entityName)
                .put("label", link.record.label).put("text", link.record.text))
        }
        return JSONObject().put("version", 1).put("entries", entries).put("notes", notes)
            .put("links", links).toString().also {
                require(it.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Wiki is too large for a preview. Open it in GoblinReader instead." }
            }
    }
}
