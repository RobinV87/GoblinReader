package online.goblin.reader

import android.content.Context
import org.json.JSONObject

/** Shared recovery boundary for portable ZIPs and GoblinSync. The history
 * remains in its own SQLite database; credentials and consent never travel. */
internal object ComicHistoryRecovery {
    const val KEY = "comicHistory"

    private fun <T> withStore(context: Context, action: (ComicEventStore) -> T): T {
        val store = ComicEventStore(context)
        try { return action(store) } finally { store.close() }
    }

    fun export(context: Context): JSONObject = withStore(context) {
        JSONObject(it.exportHistory())
    }

    /** Absent field denotes an older snapshot, not an instruction to erase data. */
    fun decode(manifest: JSONObject): ComicHistorySnapshot? =
        if (manifest.has(KEY)) ComicHistoryBackup.decode(manifest.getJSONObject(KEY).toString()) else null

    fun preflight(context: Context, incoming: ComicHistorySnapshot?) {
        if (incoming == null) return
        withStore(context) { store ->
            ComicHistoryBackup.merge(ComicHistoryBackup.decode(store.exportHistory()), incoming)
        }
    }

    /** Revalidate during the SQLite transaction. If the final Codex write
     * throws, comic changes roll back and RestoreCommit rolls back its own
     * preferences/files. A process kill or cross-database commit failure
     * still isn't a distributed atomic transaction; retry is idempotent. */
    fun apply(context: Context, incoming: ComicHistorySnapshot?, finish: () -> Unit) {
        if (incoming == null) finish()
        else withStore(context) { it.restoreHistory(incoming, finish) }
    }

    fun description(incoming: ComicHistorySnapshot?): String =
        if (incoming == null) "No comic history in this older backup; local history retained."
        else "${incoming.editions.size} comic editions · ${incoming.sessions.size} comic sessions · ${incoming.links.size} comic link records"
}
