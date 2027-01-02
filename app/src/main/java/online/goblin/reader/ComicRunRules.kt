package online.goblin.reader

import android.content.Context
import com.goblinengine.security.JsonGuard
import com.goblinengine.security.JsonLimits
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Slots own their order and label independently of publication files.
 * Only explicit assignments attach a source; metadata never establishes identity. */
internal data class ComicRunRemote(val chapterId: Int, val sourceId: String) {
    init { require(chapterId > 0 && ComicEventIdentity.validSource(sourceId)) }
}
internal data class ComicRunSlot(val id: String, val label: String, val localId: String? = null,
                                 val remote: ComicRunRemote? = null) {
    val assigned get() = localId != null || remote != null
    val sourceKey get() = localId?.let { "local:$it" } ?: remote?.let { "remote:${it.sourceId}" }
    /** Both references were explicitly attached to this slot. This does not
     * merge global edition identity or transfer page indexes. */
    fun isComplete(completed: Set<String>): Boolean =
        localId?.let { "local:$it" in completed } == true ||
            remote?.let { "remote:${it.sourceId}" in completed } == true
}
internal data class ComicRun(val id: String, val title: String, val slots: List<ComicRunSlot> = emptyList(),
                             val modified: Long = 0, val deleted: Boolean = false)
internal data class ComicRunState(val runs: List<ComicRun> = emptyList())

internal object ComicRunRules {
    const val MAX_RUNS = 100
    const val MAX_SLOTS = 500
    const val MAX_TOTAL_SLOTS = 5000
    const val MAX_BYTES = 4 * 1024 * 1024

    private fun uuid(value: String) = require(UUID.fromString(value).toString() == value)
    private fun text(value: String, max: Int): String {
        val clean = value.trim()
        require(clean.length in 1..max && clean.none { it.isISOControl() }) { "Enter a valid name (1–$max characters)" }
        return clean
    }
    private fun stamp(previous: Long = 0): Long {
        require(previous in 0 until Long.MAX_VALUE)
        return maxOf(System.currentTimeMillis(), previous + 1)
    }
    fun active(state: ComicRunState): List<ComicRun> = state.runs.filterNot { it.deleted }
    fun validate(state: ComicRunState): ComicRunState {
        require(state.runs.size <= MAX_RUNS) { "Run limit reached" }
        require(state.runs.map { it.id }.distinct().size == state.runs.size)
        require(state.runs.sumOf { it.slots.size } <= MAX_TOTAL_SLOTS) { "Total slot limit reached" }
        val slotIds = hashSetOf<String>()
        for (run in state.runs) {
            uuid(run.id)
            require(run.title == text(run.title, 150))
            require(run.modified in 0 until Long.MAX_VALUE)
            require(run.slots.size <= MAX_SLOTS) { "Run slot limit reached" }
            require(!run.deleted || run.slots.isEmpty())
            val sourceIds = hashSetOf<String>()
            for (slot in run.slots) {
                uuid(slot.id)
                require(slotIds.add(slot.id)) { "Duplicate slot identity" }
                require(slot.label == text(slot.label, 300))
                slot.localId?.let {
                    require(ComicEventIdentity.validSource(it))
                    require(sourceIds.add("local:$it")) { "Local comic already assigned in this run" }
                }
                slot.remote?.let {
                    require(sourceIds.add("remote:${it.sourceId}")) { "Online comic already assigned in this run" }
                }
            }
        }
        return state
    }

    fun create(state: ComicRunState, title: String): ComicRunState =
        validate(state.copy(runs = state.runs + ComicRun(UUID.randomUUID().toString(), text(title, 150), modified = stamp())))

    private fun update(state: ComicRunState, runId: String, edit: (ComicRun) -> ComicRun): ComicRunState {
        val old = active(state).singleOrNull { it.id == runId } ?: error("Run no longer exists")
        val next = edit(old)
        if (next == old) return state
        return validate(state.copy(runs = state.runs.map {
            if (it.id == runId) next.copy(modified = stamp(old.modified)) else it
        }))
    }
    fun rename(state: ComicRunState, runId: String, title: String) =
        update(state, runId) { it.copy(title = text(title, 150)) }
    fun delete(state: ComicRunState, runId: String) =
        update(state, runId) { it.copy(deleted = true, slots = emptyList()) }
    fun placeholder(state: ComicRunState, runId: String, label: String) =
        update(state, runId) { it.copy(slots = it.slots + ComicRunSlot(UUID.randomUUID().toString(), text(label, 300))) }

    /** Caller supplies the exact selected order. A bulk operation is one update,
     * and cannot silently move an already assigned comic into a different slot. */
    fun appendLocal(state: ComicRunState, runId: String, comics: List<Pair<String, String>>) =
        update(state, runId) { run ->
            require(comics.isNotEmpty())
            run.copy(slots = run.slots + comics.map { (id, label) ->
                require(ComicEventIdentity.validSource(id))
                ComicRunSlot(UUID.randomUUID().toString(), text(label, 300), id)
            })
        }

    private fun slotEdit(state: ComicRunState, runId: String, slotId: String,
                         edit: (ComicRunSlot) -> ComicRunSlot): ComicRunState =
        update(state, runId) { run ->
            require(run.slots.any { it.id == slotId }) { "Slot no longer exists" }
            run.copy(slots = run.slots.map { if (it.id == slotId) edit(it) else it })
        }
    fun label(state: ComicRunState, runId: String, slotId: String, label: String) =
        slotEdit(state, runId, slotId) { it.copy(label = text(label, 300)) }
    fun assign(state: ComicRunState, runId: String, slotId: String, localId: String?) =
        slotEdit(state, runId, slotId) { it.copy(localId = localId, remote = null) }
    fun assignRemote(state: ComicRunState, runId: String, slotId: String, remote: ComicRunRemote) =
        slotEdit(state, runId, slotId) { it.copy(localId = null, remote = remote) }
    /** Attach a downloaded copy without losing the authenticated chapter reference. */
    fun attachOffline(state: ComicRunState, runId: String, slotId: String,
                      expectedRemote: ComicRunRemote, localId: String) =
        slotEdit(state, runId, slotId) {
            require(it.remote == expectedRemote) { "Online assignment changed" }
            require(ComicEventIdentity.validSource(localId))
            it.copy(localId = localId)
        }

    fun appendRemote(state: ComicRunState, runId: String, remote: ComicRunRemote, label: String) =
        update(state, runId) { run ->
            run.copy(slots = run.slots + ComicRunSlot(UUID.randomUUID().toString(), text(label, 300), remote = remote))
        }
    fun remove(state: ComicRunState, runId: String, slotId: String) =
        update(state, runId) { run ->
            require(run.slots.any { it.id == slotId })
            run.copy(slots = run.slots.filterNot { it.id == slotId })
        }
    fun move(state: ComicRunState, runId: String, slotId: String, delta: Int) =
        update(state, runId) { run ->
            require(delta == -1 || delta == 1)
            val index = run.slots.indexOfFirst { it.id == slotId }
            require(index >= 0)
            val target = index + delta
            if (target !in run.slots.indices) run
            else run.copy(slots = run.slots.toMutableList().apply { add(target, removeAt(index)) })
        }

    /** A drag preview supplies the complete stable-ID permutation. Reject a
     * stale or malformed order instead of dropping or duplicating slots. */
    fun reorder(state: ComicRunState, runId: String, slotIds: List<String>) =
        update(state, runId) { run ->
            val byId = run.slots.associateBy { it.id }
            require(slotIds.size == byId.size && slotIds.toSet() == byId.keys) {
                "Reading order changed; reload before saving"
            }
            run.copy(slots = slotIds.map(byId::getValue))
        }

    fun moveTo(ids: List<String>, id: String, target: Int): List<String> {
        val from = ids.indexOf(id)
        require(from >= 0 && target in ids.indices)
        if (from == target) return ids
        return ids.toMutableList().apply { add(target, removeAt(from)) }
    }

    fun encode(state: ComicRunState): String {
        validate(state)
        return JSONObject().put("version", 3).put("runs", JSONArray().apply {
            for (run in state.runs) put(JSONObject().put("id", run.id).put("title", run.title)
                .put("modified", run.modified).put("deleted", run.deleted)
                .put("slots", JSONArray().apply {
                    for (slot in run.slots) put(JSONObject().put("id", slot.id).put("label", slot.label)
                        .put("local", slot.localId ?: JSONObject.NULL)
                        .put("remote", slot.remote?.let { JSONObject().put("chapter", it.chapterId)
                            .put("source", it.sourceId) } ?: JSONObject.NULL))
                }))
        }).toString().also { inspect(it) }
    }

    private fun inspect(raw: String) {
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_BYTES)
        JsonGuard.inspect(raw, JsonLimits(maxChars = MAX_BYTES, maxDepth = 8,
            maxTokens = 120_000, maxStringChars = 512, maxNameChars = 32, maxNumberChars = 32))
    }
    private fun fields(row: JSONObject, vararg names: String) {
        require(row.keys().asSequence().toSet() == names.toSet()) { "Unexpected reading-order fields" }
    }
    fun decode(raw: String): ComicRunState {
        inspect(raw)
        val root = JSONObject(raw)
        fields(root, "version", "runs")
        val version = root.get("version")
        require(version == 1 || version == 2 || version == 3)
        val rows = root.getJSONArray("runs")
        require(rows.length() <= MAX_RUNS)
        var total = 0
        fun string(row: JSONObject, key: String): String = row.get(key).let { require(it is String); it }
        return validate(ComicRunState((0 until rows.length()).map { i ->
            val run = rows.getJSONObject(i)
            fields(run, "id", "title", "modified", "deleted", "slots")
            val slots = run.getJSONArray("slots")
            require(slots.length() <= MAX_SLOTS)
            total += slots.length()
            require(total <= MAX_TOTAL_SLOTS)
            val modified = run.get("modified")
            require(modified is Int || modified is Long)
            val deleted = run.get("deleted")
            require(deleted is Boolean)
            ComicRun(string(run, "id"), string(run, "title"), (0 until slots.length()).map { j ->
                val slot = slots.getJSONObject(j)
                if (version == 1) fields(slot, "id", "label", "local")
                else fields(slot, "id", "label", "local", "remote")
                require(slot.has("local"))
                val remote = if (version == 2 || version == 3) {
                    require(slot.has("remote"))
                    if (slot.isNull("remote")) null else {
                        val row = slot.getJSONObject("remote")
                        fields(row, "chapter", "source")
                        val chapter = row.get("chapter")
                        require(chapter is Int && chapter > 0)
                        ComicRunRemote(chapter, string(row, "source"))
                    }
                } else {
                    require(!slot.has("remote"))
                    null
                }
                val local = if (slot.isNull("local")) null else string(slot, "local")
                require(version == 3 || local == null || remote == null)
                ComicRunSlot(string(slot, "id"), string(slot, "label"), local, remote)
            }, (modified as Number).toLong(), deleted)
        }))
    }

    /** Global recorded completion, not a guessed last-page percentage.
     * Linked Kavita copies can satisfy a local assignment's logical issue. */
    fun completedSourceKeys(snapshot: ComicHistorySnapshot): Set<String> {
        val local = completedLocalIds(snapshot)
        val byEdition = snapshot.editions.associateBy { it.edition.id }
        val remote = snapshot.sessions.asSequence().filter { it.completed }.mapNotNull { row ->
            val edition = byEdition.getValue(row.session.edition.id)
            edition.source.takeIf { edition.remote }
        }.toSet() + snapshot.links.filter { it.local in local }.map { it.remote }
        return local.map { "local:$it" }.toSet() + remote.map { "remote:$it" }
    }

    fun completedLocalIds(snapshot: ComicHistorySnapshot): Set<String> {
        val links = snapshot.links.mapNotNull { link -> link.local?.let { link.remote to it } }.toMap()
        val byEdition = snapshot.editions.associateBy { it.edition.id }
        return snapshot.sessions.asSequence().filter { it.completed }.mapNotNull { row ->
            val edition = byEdition.getValue(row.session.edition.id)
            if (edition.remote) links[edition.source] else edition.source
        }.toSet()
    }
}

/** App-private, committed synchronously on IO. Compare-and-set prevents a
 * stale editor from overwriting a newer state. Invalid storage fails closed. */
internal class ComicRunStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("comic_runs", Context.MODE_PRIVATE)
    fun read(): ComicRunState = synchronized(lock) {
        prefs.getString("state", null)?.let(ComicRunRules::decode) ?: ComicRunState()
    }
    fun save(expected: ComicRunState, next: ComicRunState): ComicRunState = synchronized(lock) {
        check(read() == expected) { "Runs changed; reopen the editor" }
        recover(expected, next) {}
        next
    }
    /** Hold the run-store lock across the existing recovery callback. Ordinary
     * callback failure restores the previous raw preference, including absence.
     * This is not a distributed transaction across preferences and SQLite. */
    fun recover(expected: ComicRunState, next: ComicRunState, finish: () -> Unit) = synchronized(lock) {
        check(read() == expected) { "Runs changed; review the backup again" }
        if (next == expected) {
            finish()
            return@synchronized
        }
        val original = prefs.getString("state", null)
        val encoded = ComicRunRules.encode(next)
        try {
            check(prefs.edit().putString("state", encoded).commit()) { "Could not save recovered runs" }
            finish()
        } catch (failure: Exception) {
            val restored = runCatching {
                val edit = prefs.edit()
                if (original == null) edit.remove("state") else edit.putString("state", original)
                edit.commit()
            }.getOrDefault(false)
            if (!restored) throw IllegalStateException(
                "Run recovery interrupted; use the verified safety ZIP to reconcile local state.", failure)
            throw failure
        }
    }

    companion object { private val lock = Any() }
}
