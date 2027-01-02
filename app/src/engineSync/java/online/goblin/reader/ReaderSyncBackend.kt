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
import com.goblinengine.sync.ArchiveSnapshotInspector
import com.goblinengine.sync.ArchiveSnapshotInspection
import com.goblinengine.security.JsonGuard
import com.goblinengine.security.JsonLimits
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

internal class ReaderSyncAdapter(private val context: Context) : SyncAdapter, ArchiveSnapshotInspector {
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
        return JSONObject().put("format", "GoblinReader sync metadata").put("version", 3)
            .put("preferences", values).put("readingSessions", ReaderSyncRules.sortedObject(history))
            .put("codexOverrides", ReaderSyncRules.sortedObject(overrides))
            .put(ComicHistoryRecovery.KEY, ComicHistoryRecovery.export(context))
            .put(ComicRunRecovery.KEY, ComicRunRecovery.export(context))
    }

    override fun exportSnapshot(): ByteArray = synchronized(ReaderSyncFence) {
        synchronized(ReadingSessions::class.java) {
            metadata().toString().toByteArray(Charsets.UTF_8).also {
                // The same metadata must fit in the verified portable safety ZIP.
                require(it.size.toLong() in 1..BackupArchive.MAX_METADATA &&
                    it.size <= SnapshotEnvelope.MAX_PLAINTEXT) { "Reader metadata exceeds sync or safety backup limit" }
                ReaderParserGuard.backup(it)
            }
        }
    }

    private data class RecoveryPlan(
        val preferences: Map<String, Any>,
        val sessions: Map<String, String>,
        val overrides: Map<String, List<BrainOverride>>,
        val comicHistory: ComicHistorySnapshot?,
        val comicRuns: ComicRunRecovery.Prepared?,
        val description: String,
    )

    private fun prepare(snapshot: ByteArray, store: BookBrainStore): RecoveryPlan {
        val root = ReaderSyncRules.parseSnapshot(snapshot)
        val incoming = root.getJSONObject("preferences")
        val local = prefs.all
        ReaderSyncRules.requireCompatiblePositions(local, incoming)
        val changes = BackupPreferences.plan(local, incoming)
        val rows = SessionBackup.validate(root.getJSONObject("readingSessions"))
        val mergedSessions = SessionBackup.plan(sessions.all, rows)
        val overrides = OverrideBackup.validate(root.getJSONObject("codexOverrides"))
        val comicHistory = ComicHistoryRecovery.decode(root)
        ComicHistoryRecovery.preflight(context, comicHistory)
        val comicRuns = ComicRunRecovery.prepare(context, ComicRunRecovery.decode(root))
        val localOverrides = OverrideBackup.validate(store.exportUserOverrides())
        for ((id, edits) in overrides) {
            require(localOverrides[id] == null || localOverrides[id] == edits) {
                "Conflicting Codex edits require manual reconciliation"
            }
        }
        val before = metadata().apply {
            remove("format"); put("version", BackupArchive.VERSION); put("books", JSONArray())
        }
        require(before.toString().toByteArray(Charsets.UTF_8).size.toLong() <= BackupArchive.MAX_METADATA) {
            "Local safety backup exceeds portable metadata limit"
        }
        val description = ReaderSyncRules.previewDescription(incoming, changes, rows.values.sumOf { it.size }, overrides.size) +
            "\n" + ComicHistoryRecovery.description(comicHistory) +
            "\n" + ComicRunRecovery.description(comicRuns) +
            "\nComic history recovery merges events and links; no source files or server credentials are transferred."
        return RecoveryPlan(changes, mergedSessions, overrides, comicHistory, comicRuns, description)
    }

    override fun inspectSnapshot(snapshot: ByteArray): ArchiveSnapshotInspection = synchronized(ReaderSyncFence) {
        synchronized(ReadingSessions::class.java) inspection@{
            if (ReaderSyncFence.active.isNotEmpty()) return@inspection ArchiveSnapshotInspection(
                "Close all reader and library screens before recovering.", false)
            try {
                BookBrainStore(context).use { store ->
                    val plan = prepare(snapshot, store)
                    ArchiveSnapshotInspection(plan.description)
                }
            } catch (e: Exception) {
                val reason = when (e.message) {
                    "Reading position conflict; keep both backups and reconcile before recovering" ->
                        "Reading positions differ between this device and the selected backup. Keep both backups and reconcile before recovering."
                    "Conflicting Codex edits require manual reconciliation" ->
                        "Codex suggestion edits conflict with local changes. Keep both backups and reconcile before recovering."
                    "Local safety backup exceeds portable metadata limit" ->
                        "Local metadata is too large for the safety ZIP. Recovery was blocked before any restore writes."
                    else -> "This snapshot could not be validated against the local library. No data was changed. Check backup and app compatibility."
                }
                ArchiveSnapshotInspection(reason, false)
            }
        }
    }

    override fun mergeSnapshot(snapshot: ByteArray) = synchronized(ReaderSyncFence) {
        check(ReaderSyncFence.active.isEmpty()) { "Close all reader and library screens before recovering" }
        synchronized(ReadingSessions::class.java) {
            BookBrainStore(context).use { store ->
                val plan = prepare(snapshot, store)
                // A portable, metadata-only safety ZIP uses the existing
                // restore format. It is app-private and never uploaded.
                val folder = File(context.noBackupFilesDir, "sync-safety").apply { check(isDirectory || mkdirs()) }
                val safety = File.createTempFile("reader-", ".zip", folder)
                try {
                    val before = metadata().apply { remove("format") }
                    safety.outputStream().use { BackupArchive.write(it, before, emptyList()) }
                    java.io.RandomAccessFile(safety, "rw").use { it.fd.sync() }
                    // Verify the exact ZIP can be staged before touching local
                    // preferences. It contains metadata only, never book files.
                    val staging = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "sync-check-").toFile()
                    try { BackupArchive.stage(safety, staging, {}) }
                    finally { staging.deleteRecursively() }
                } catch (e: Exception) { safety.delete(); throw e }
                RestoreCommit.apply(File(context.filesDir, "books"), emptyList(), prefs, plan.preferences, sessions, plan.sessions) {
                    ComicRunRecovery.apply(context, plan.comicRuns) {
                        ComicHistoryRecovery.apply(context, plan.comicHistory) {
                            store.restoreUserOverrides(plan.overrides)
                        }
                    }
                }
                folder.listFiles().orEmpty().filter { it.name.startsWith("reader-") && it.extension == "zip" }
                    .sortedByDescending { it.lastModified() }.drop(3).forEach { it.delete() }
            }
        }
    }
}

internal object ReaderSyncRules {
    fun parseSnapshot(snapshot: ByteArray): JSONObject {
        require(snapshot.size in 1..SnapshotEnvelope.MAX_PLAINTEXT)
        val raw = String(snapshot, Charsets.UTF_8)
        require(raw.toByteArray(Charsets.UTF_8).contentEquals(snapshot)) { "Invalid snapshot encoding" }
        JsonGuard.inspect(raw, JsonLimits(maxChars = SnapshotEnvelope.MAX_PLAINTEXT,
            maxStringChars = SnapshotEnvelope.MAX_PLAINTEXT, maxTokens = 4_000_000, maxNameChars = 4096))
        val root = JSONObject(raw)
        val version = root.get("version")
        require(root.getString("format") == "GoblinReader sync metadata" &&
            (version == 1 || version == 2 || version == 3)) { "Unsupported Reader sync version" }
        if (version == 2 || version == 3) require(root.optJSONObject(ComicHistoryRecovery.KEY) != null) {
            "Missing comic history in Reader sync snapshot"
        }
        // Validate the optional field even on older snapshots; never ignore a
        // malformed comic payload or duplicate JSON key.
        ComicHistoryRecovery.decode(root)
        if (version == 3) require(root.optJSONObject(ComicRunRecovery.KEY) != null) {
            "Missing comic runs in Reader sync snapshot"
        }
        ComicRunRecovery.decode(root)
        return root
    }

    fun previewDescription(incoming: JSONObject, mergedPreferences: Map<String, Any>,
                           sessionCount: Int, overrideBooks: Int): String {
        val keys = incoming.keys().asSequence().toList()
        val codex = keys.filter(PersonalCodexRules::isKey)
            .map { PersonalCodexRules.auditBackup(PersonalCodexRules.decode(incoming.getString(it))) }
        val mergedCodex = mergedPreferences.filterKeys(PersonalCodexRules::isKey).values
            .map { PersonalCodexRules.auditBackup(PersonalCodexRules.decode(it as String)) }
        val marks = keys.filter { ReaderMarks.isKey(it) }.sumOf {
            ReaderMarks.decode(incoming.getString(it)).count { row -> !row.deleted }
        }
        val positions = keys.count { it.matches(Regex("(locator:|comicPage:)[a-f0-9]{64}")) }
        return buildString {
            append("Validated GoblinReader metadata snapshot.\n\n")
            append("$positions saved reading positions\n$marks bookmarks, notes and highlights\n")
            append("${codex.sumOf { it.entities }} permanent Codex entries\n")
            append("${codex.sumOf { it.notes }} personal Codex records\n")
            append("${codex.sumOf { it.links }} relationships\n")
            append("$sessionCount reading sessions · $overrideBooks books with entity corrections\n")
            append("Library organisation and vocabulary are included when present.\n")
            val dangling = mergedCodex.sumOf { it.danglingLinks }
            val duplicates = mergedCodex.sumOf { it.duplicateOrigins }
            if (dangling > 0) append("\n$dangling incomplete connections will remain stored but hidden until both entries exist.")
            if (duplicates > 0) append("\n$duplicates shared suggestion identities require manual reconciliation.")
            append("\n\nCounts describe the archive, not new additions. Existing local appearance and matching reading positions are kept. Versioned records use the existing merge policy; simultaneous same-timestamp conflicts are retained as copies. A verified local safety ZIP is created before writing.")
            append("\nBook and comic files, credentials, downloaded dictionaries and caches are not included.")
        }
    }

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
