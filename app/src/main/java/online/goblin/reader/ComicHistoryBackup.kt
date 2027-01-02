package online.goblin.reader

import com.goblinengine.comic.ComicEdition
import com.goblinengine.comic.ComicMetadata
import com.goblinengine.comic.ComicReadingSession
import com.goblinengine.security.JsonGuard
import com.goblinengine.security.JsonLimits
import org.json.JSONArray
import org.json.JSONObject

internal data class ComicBackupEdition(val edition: ComicEdition, val source: String, val remote: Boolean, val metadata: ComicMetadata)
internal data class ComicBackupEvent(val session: ComicReadingSession, val completed: Boolean)
internal data class ComicBackupLink(val remote: String, val local: String?, val modified: Long)
internal data class ComicHistorySnapshot(
    val editions: List<ComicBackupEdition>, val sessions: List<ComicBackupEvent>, val links: List<ComicBackupLink>
)

/** Bounded, versioned data only. No raw SQLite, file paths, URLs, credentials or consent state. */
internal object ComicHistoryBackup {
    const val MAX_BYTES = 16 * 1024 * 1024
    const val MAX_ROWS = 50000
    const val MAX_PAGE_EVENTS = 2_000_000L

    private fun JSONObject.integer(key: String): Long {
        val n = get(key)
        require(n is Int || n is Long) { "Expected integer in comic history" }
        return (n as Number).toLong()
    }
    private fun JSONObject.int(key: String): Int = integer(key).also {
        require(it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong())
    }.toInt()
    private fun JSONObject.text(key: String, max: Int): String {
        val value = get(key)
        require(value is String && value.length <= max)
        return value
    }
    private fun JSONObject.flag(key: String): Boolean {
        val value = get(key)
        require(value is Boolean)
        return value
    }
    private fun JSONObject.optionalInt(key: String): Int? =
        if (isNull(key)) null else int(key)
    private fun JSONObject.optionalText(key: String, max: Int): String? =
        if (isNull(key)) null else text(key, max)

    fun metadata(raw: JSONObject): ComicMetadata {
        val characters = raw.getJSONArray("characters")
        require(characters.length() <= 64)
        return ComicMetadata(
            title = raw.text("title", 500), series = raw.text("series", 200),
            issueNumber = raw.text("number", 64), volume = raw.optionalInt("volume"),
            year = raw.optionalInt("year"), publisher = raw.text("publisher", 200),
            imprint = raw.text("imprint", 200), writer = raw.text("writer", 500),
            characters = (0 until characters.length()).map {
                val value = characters.get(it)
                require(value is String && value.length <= 120)
                value
            }, declaredPages = raw.optionalInt("declaredPages")
        )
    }

    fun metadataJson(m: ComicMetadata) = JSONObject()
        .put("title", m.title).put("series", m.series).put("number", m.issueNumber)
        .put("volume", m.volume ?: JSONObject.NULL).put("year", m.year ?: JSONObject.NULL)
        .put("publisher", m.publisher).put("imprint", m.imprint).put("writer", m.writer)
        .put("characters", JSONArray(m.characters)).put("declaredPages", m.declaredPages ?: JSONObject.NULL)

    fun encode(snapshot: ComicHistorySnapshot): String {
        val root = JSONObject().put("version", 1)
        root.put("editions", JSONArray().apply {
            snapshot.editions.forEach { row ->
                put(JSONObject().put("id", row.edition.id).put("issue", row.edition.issueId)
                    .put("source", row.source).put("remote", row.remote).put("pages", row.edition.pageCount)
                    .put("metadata", metadataJson(row.metadata)))
            }
        }).put("sessions", JSONArray().apply {
            snapshot.sessions.forEach { row ->
                val s = row.session
                put(JSONObject().put("id", s.id).put("edition", s.edition.id)
                    .put("started", s.startedAtMillis).put("ended", s.endedAtMillis)
                    .put("active", s.activeMillis).put("viewed", JSONArray(s.viewedPages.sorted()))
                    .put("completed", row.completed))
            }
        }).put("links", JSONArray().apply {
            snapshot.links.forEach { row ->
                put(JSONObject().put("remote", row.remote).put("local", row.local ?: JSONObject.NULL)
                    .put("modified", row.modified))
            }
        })
        return root.toString().also { require(it.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) }
    }

    fun decode(raw: String): ComicHistorySnapshot {
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_BYTES)
        JsonGuard.inspect(raw, JsonLimits(maxChars = MAX_BYTES, maxDepth = 12,
            maxTokens = 4_000_000, maxStringChars = 64000, maxNameChars = 64, maxNumberChars = 32))
        val root = JSONObject(raw)
        require(root.int("version") == 1) { "Unsupported comic backup version" }
        fun rows(key: String): List<JSONObject> {
            val array = root.getJSONArray(key)
            require(array.length() <= MAX_ROWS)
            return (0 until array.length()).map { array.getJSONObject(it) }
        }
        val editions = rows("editions").map { row ->
            val source = row.text("source", 64)
            val remote = row.flag("remote")
            val edition = ComicEventIdentity.edition(source, remote, row.int("pages"))
            require(edition.id == row.text("id", 36) && edition.issueId == row.text("issue", 36))
            ComicBackupEdition(edition, source, remote, metadata(row.getJSONObject("metadata")))
        }
        val byEdition = editions.associateBy { it.edition.id }
        require(byEdition.size == editions.size) { "Duplicate comic edition" }
        var pageEvents = 0L
        val sessions = rows("sessions").map { row ->
            val edition = requireNotNull(byEdition[row.text("edition", 36)]).edition
            val viewed = row.getJSONArray("viewed")
            require(viewed.length() in 1..edition.pageCount)
            pageEvents += viewed.length()
            require(pageEvents <= MAX_PAGE_EVENTS)
            val pages = (0 until viewed.length()).map {
                val n = viewed.get(it)
                require(n is Int && n in 0 until edition.pageCount)
                n
            }.sorted()
            val completed = row.flag("completed")
            ComicBackupEvent(ComicReadingSession(row.text("id", 36), edition,
                row.integer("started"), row.integer("ended"), row.integer("active"), pages,
                completed = completed), completed)
        }
        require(sessions.map { it.session.id }.toSet().size == sessions.size) { "Duplicate comic session" }
        // A completion claim must have full observed edition coverage by the
        // end of that session. Never combine page indexes of different editions.
        for ((_, group) in sessions.groupBy { it.session.edition.id }) {
            val coverage = hashSetOf<Int>()
            for (row in group.sortedWith(compareBy<ComicBackupEvent> { it.session.endedAtMillis }
                .thenBy { it.session.id })) {
                coverage.addAll(row.session.viewedPages)
                // Equal end timestamps and clock shifts may reorder events, so
                // validate the claim against total coverage below as well.
            }
            if (group.any { it.completed }) require(coverage.size == group.first().session.edition.pageCount) {
                "Comic completion has insufficient page coverage"
            }
        }
        val links = rows("links").map { row ->
            val remote = row.text("remote", 64)
            val local = row.optionalText("local", 64)
            val modified = row.integer("modified")
            require(ComicEventIdentity.validSource(remote) && (local == null || ComicEventIdentity.validSource(local)))
            require(modified in 0 until Long.MAX_VALUE)
            ComicBackupLink(remote, local, modified)
        }
        require(links.map { it.remote }.toSet().size == links.size) { "Duplicate comic link" }
        return ComicHistorySnapshot(editions, sessions, links)
    }

    /** Merge is deterministic and idempotent. Local descriptive metadata wins;
     * identities and events are immutable. Link deletion wins a timestamp tie;
     * competing live links at the same timestamp are rejected. */
    fun merge(local: ComicHistorySnapshot, incoming: ComicHistorySnapshot): ComicHistorySnapshot {
        val editions = local.editions.associateBy { it.edition.id }.toMutableMap()
        for (row in incoming.editions) {
            val old = editions[row.edition.id]
            require(old == null || (old.edition == row.edition && old.source == row.source && old.remote == row.remote))
            if (old == null) editions[row.edition.id] = row
        }
        val sessions = local.sessions.associateBy { it.session.id }.toMutableMap()
        for (row in incoming.sessions) {
            val old = sessions[row.session.id]
            require(old == null || old == row) { "Conflicting comic session ID" }
            if (old == null) sessions[row.session.id] = row
        }
        val links = local.links.associateBy { it.remote }.toMutableMap()
        for (row in incoming.links) {
            val old = links[row.remote]
            when {
                old == null || row.modified > old.modified -> links[row.remote] = row
                row.modified < old.modified -> Unit
                old == row -> Unit
                row.local == null -> links[row.remote] = row
                old.local == null -> Unit
                else -> error("Conflicting comic links; keep both backups and resolve the link manually")
            }
        }
        require(editions.size <= MAX_ROWS && sessions.size <= MAX_ROWS && links.size <= MAX_ROWS)
        require(sessions.values.sumOf { it.session.viewedPages.size.toLong() } <= MAX_PAGE_EVENTS)
        val merged = ComicHistorySnapshot(editions.values.sortedBy { it.edition.id },
            sessions.values.sortedBy { it.session.id }, links.values.sortedBy { it.remote })
        return decode(encode(merged))
    }
}
