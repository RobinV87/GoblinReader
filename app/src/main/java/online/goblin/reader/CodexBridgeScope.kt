package online.goblin.reader

import android.content.Context
import org.json.JSONObject
import com.goblinengine.codex.CodexBridge

/** A previously viewed, exact-EPUB scope. Not a reading-position authority. */
internal data class CodexBridgeScope(val hash: String, val locator: String, val cutoff: ReadingCutoff) {
    companion object {
        private fun prefs(context: Context) = context.getSharedPreferences("codex_bridge_scope", Context.MODE_PRIVATE)

        fun remember(context: Context, id: String, hash: String, locator: String, cutoff: ReadingCutoff) {
            if (!CodexBridge.validFileId(id) || !CodexBridge.validFileId(hash) ||
                locator.length > 65536 || cutoff.elementOrdinal < 0 || cutoff.charLimit < 0) return
            val row = JSONObject().put("hash", hash).put("version", BookBrain.INDEX_VERSION)
                .put("locator", locator).put("ordinal", cutoff.elementOrdinal).put("offset", cutoff.charLimit)
                .put("chapter", cutoff.chapter.take(500))
            cutoff.totalProgression?.takeIf { it.isFinite() && it in 0.0..1.0 }?.let { row.put("progress", it) }
            prefs(context).edit().putString(id, row.toString()).apply()
        }

        fun read(context: Context, id: String): CodexBridgeScope? = runCatching {
            require(CodexBridge.validFileId(id))
            val raw = prefs(context).getString(id, null) ?: return null
            val row = JSONObject(raw)
            require(row.getInt("version") == BookBrain.INDEX_VERSION)
            val locator = row.getString("locator")
            require(locator.length <= 65536 && BackupPreferences.validLocator(locator))
            require(context.getSharedPreferences("reader", Context.MODE_PRIVATE).getString("locator:$id", null) == locator)
            val hash = row.getString("hash")
            require(CodexBridge.validFileId(hash))
            val ordinal = row.getInt("ordinal")
            val offset = row.getInt("offset")
            require(ordinal >= 0 && offset >= 0)
            val progression = row.optDouble("progress").takeIf { it.isFinite() && it in 0.0..1.0 }
            CodexBridgeScope(hash, locator, ReadingCutoff(ordinal, offset, row.getString("chapter").take(500), progression))
        }.getOrNull()
    }
}
