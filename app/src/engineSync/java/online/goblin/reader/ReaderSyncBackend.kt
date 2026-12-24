package online.goblin.reader

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import com.goblinengine.android.sync.GoblinSync
import com.goblinengine.android.sync.GoblinSyncHost
import com.goblinengine.android.sync.SyncSettingsActivity
import com.goblinengine.sync.SnapshotEnvelope
import com.goblinengine.sync.SyncAdapter
import org.json.JSONObject
import org.json.JSONArray
import java.io.File

class ReaderSyncApplication : Application(), GoblinSyncHost {
    override val syncAppId = "goblinreader"
    override fun syncAdapter(): SyncAdapter = ReaderSyncAdapter(this)
    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                if (activity !is SyncSettingsActivity) synchronized(ReaderSyncFence) { ReaderSyncFence.active.add(activity) }
            }
            override fun onActivityDestroyed(activity: Activity) {
                synchronized(ReaderSyncFence) { ReaderSyncFence.active.remove(activity) }
            }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        })
    }
}

private object ReaderSyncFence {
    val active = mutableSetOf<Activity>()
}
internal fun readerSyncAvailable() = true
internal fun openReaderSync(activity: Activity) {
    activity.startActivity(GoblinSync.settingsIntent(activity))
    activity.finish()
}
internal fun queueReaderSync(context: Context) {
    runCatching { GoblinSync(context).enqueueOnLaunch() }
}

internal class ReaderSyncAdapter(private val context: Context) : SyncAdapter {
    private val prefs = context.getSharedPreferences("reader", Context.MODE_PRIVATE)
    private val sessions = context.getSharedPreferences("reading_sessions", Context.MODE_PRIVATE)

    private fun metadata(): JSONObject {
        // Reuse the existing restore whitelist rather than shipping arbitrary
        // settings or server connection credentials to another device.
        val allowed = BackupPreferences.plan(emptyMap<String, Any>(), BackupPreferences.export(prefs.all))
        val values = ReaderSyncRules.sortedPreferences(allowed)
        val history = SessionBackup.export(context)
        SessionBackup.validate(history)
        val overrides = BookBrainStore(context).use { it.exportUserOverrides() }
        return JSONObject().put("format", "GoblinReader sync metadata").put("version", 1)
            .put("preferences", values).put("readingSessions", ReaderSyncRules.sortedObject(history))
            .put("codexOverrides", ReaderSyncRules.sortedObject(overrides))
    }

    override fun exportSnapshot(): ByteArray = synchronized(ReaderSyncFence) {
        synchronized(ReadingSessions::class.java) {
            metadata().toString().toByteArray(Charsets.UTF_8).also {
                require(it.size in 1..SnapshotEnvelope.MAX_PLAINTEXT) { "Reader metadata exceeds sync limit" }
            }
        }
    }

    override fun mergeSnapshot(snapshot: ByteArray) = synchronized(ReaderSyncFence) {
        check(ReaderSyncFence.active.isEmpty()) { "Close all reader and library screens before recovering" }
        synchronized(ReadingSessions::class.java) {
            require(snapshot.size in 1..SnapshotEnvelope.MAX_PLAINTEXT)
            val root = JSONObject(String(snapshot, Charsets.UTF_8))
            require(root.getString("format") == "GoblinReader sync metadata" && root.getInt("version") == 1)
            val incoming = root.getJSONObject("preferences")
            val local = prefs.all
            ReaderSyncRules.requireCompatiblePositions(local, incoming)
            val changes = BackupPreferences.plan(local, incoming)
            val rows = SessionBackup.validate(root.getJSONObject("readingSessions"))
            val mergedSessions = SessionBackup.plan(sessions.all, rows)
            val overrides = OverrideBackup.validate(root.getJSONObject("codexOverrides"))
            BookBrainStore(context).use { store ->
                val localOverrides = OverrideBackup.validate(store.exportUserOverrides())
                for ((id, edits) in overrides) {
                    require(localOverrides[id] == null || localOverrides[id] == edits) {
                        "Conflicting Codex edits require manual reconciliation"
                    }
                }
                // A portable, metadata-only safety ZIP uses the existing
                // restore format. It is app-private and never uploaded.
                val folder = File(context.noBackupFilesDir, "sync-safety").apply { check(isDirectory || mkdirs()) }
                val safety = File.createTempFile("reader-", ".zip", folder)
                try {
                    val before = metadata().apply { remove("format") }
                    safety.outputStream().use { BackupArchive.write(it, before, emptyList()) }
                } catch (e: Exception) { safety.delete(); throw e }
                RestoreCommit.apply(File(context.filesDir, "books"), emptyList(), prefs, changes, sessions, mergedSessions) {
                    store.restoreUserOverrides(overrides)
                }
                folder.listFiles().orEmpty().filter { it.name.startsWith("reader-") && it.extension == "zip" }
                    .sortedByDescending { it.lastModified() }.drop(3).forEach { it.delete() }
            }
        }
    }
}

internal object ReaderSyncRules {
    fun sortedObject(input: JSONObject) = JSONObject().apply {
        input.keys().asSequence().sorted().forEach { key -> put(key, input.get(key)) }
    }
    fun sortedPreferences(input: Map<String, *>) = JSONObject().apply {
        input.toSortedMap().forEach { (key, value) ->
            put(key, if (value is Set<*>) JSONArray(value.filterIsInstance<String>().sorted()) else value)
        }
    }
    /** S3 does not know the common base locator. Refuse divergent reading
     * positions rather than silently rolling back either device. */
    fun requireCompatiblePositions(local: Map<String, *>, incoming: JSONObject) {
        val position = Regex("(locator:|comicPage:)[a-f0-9]{64}")
        for (key in incoming.keys()) if (position.matches(key) && local.containsKey(key)) {
            val a = local[key]
            val b = incoming.get(key)
            val same = if (a is String && b is String && key.startsWith("locator:"))
                JSONObject(a).similarValue(JSONObject(b)) else a == b
            require(same) { "Reading position conflict; keep both backups and reconcile before recovering" }
        }
    }
    // android's JSONObject has no similar() API; compare normalized object keys
    // recursively and preserve array order and exact scalar values.
    private fun JSONObject.similarValue(other: JSONObject): Boolean {
        if (length() != other.length()) return false
        return keys().asSequence().all { key -> other.has(key) && sameValue(get(key), other.get(key)) }
    }
    private fun sameValue(a: Any?, b: Any?): Boolean = when {
        a is JSONObject && b is JSONObject -> a.similarValue(b)
        a is JSONArray && b is JSONArray -> a.length() == b.length() && (0 until a.length()).all { sameValue(a.get(it), b.get(it)) }
        a is Number && b is Number -> a.toDouble() == b.toDouble()
        else -> a == b
    }
}
