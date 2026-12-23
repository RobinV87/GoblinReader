package online.goblin.reader

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.Locale

internal data class ReaderMark(
    val id: String,
    val kind: String,
    val locator: String,
    val title: String,
    val note: String,
    val excerpt: String,
    val created: Long,
    val modified: Long,
    val deleted: Boolean = false,
    val color: String = "yellow",
)

internal object MarkRules {
    const val BOOKMARK = "bookmark"
    const val NOTE = "note"
    const val HIGHLIGHT = "highlight"
    const val MAX_TITLE = 200
    const val MAX_NOTE = 20000
    const val MAX_EXCERPT = 4000
    const val MAX_ROWS = 2000
    const val MAX_BYTES = 2 * 1024 * 1024

    fun search(rows: List<ReaderMark>, query: String, kind: String?): List<ReaderMark> {
        val terms = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotBlank() }
        return rows.filter { row ->
            !row.deleted && (kind == null || row.kind == kind) &&
                terms.all { term -> listOf(row.title, row.note, row.excerpt, row.locator)
                    .any { it.lowercase(Locale.ROOT).contains(term) } }
        }.sortedWith(compareByDescending<ReaderMark> { it.modified }.thenBy { it.id })
    }

    // Readium selection locators include text context. Match within the same
    // resource, never merely by a repeated word elsewhere in the book.
    fun matchingHighlights(rows: List<ReaderMark>, selection: JSONObject): List<ReaderMark> {
        val text = selection.optJSONObject("text") ?: return emptyList()
        val quote = text.optString("highlight").trim()
        if (quote.isEmpty()) return emptyList()
        val href = selection.optString("href").substringBefore('#')
        fun normalize(value: String) = value.replace(Regex("\\s+"), " ")
        val before = normalize(text.optString("before"))
        val after = normalize(text.optString("after"))
        val needle = normalize(quote)
        return rows.filter { row ->
            if (row.deleted || row.kind != HIGHLIGHT) return@filter false
            val saved = JSONObject(row.locator)
            if (saved.optString("href").substringBefore('#') != href) return@filter false
            val t = saved.optJSONObject("text") ?: return@filter false
            val q = normalize(t.optString("highlight").trim())
            val b = normalize(t.optString("before"))
            val a = normalize(t.optString("after"))
            // A selected subphrase of a saved highlight is supported, provided
            // surrounding context agrees on at least one side.
            fun containsAnchored(outer: String, outerBefore: String, outerAfter: String,
                                 inner: String, innerBefore: String, innerAfter: String): Boolean {
                if (inner.isEmpty()) return false
                var start = outer.indexOf(inner)
                while (start >= 0) {
                    val left = outerBefore + outer.substring(0, start)
                    val right = outer.substring(start + inner.length) + outerAfter
                    val n = minOf(left.length, innerBefore.length, 32)
                    val m = minOf(right.length, innerAfter.length, 32)
                    val leftMatches = n > 0 && left.takeLast(n) == innerBefore.takeLast(n)
                    val rightMatches = m > 0 && right.take(m) == innerAfter.take(m)
                    if ((leftMatches || rightMatches) && (n == 0 || leftMatches) && (m == 0 || rightMatches)) return true
                    start = outer.indexOf(inner, start + 1)
                }
                return false
            }
            (q == needle && b == before && a == after && (b.isNotBlank() || a.isNotBlank())) ||
                containsAnchored(q, b, a, needle, before, after) ||
                containsAnchored(needle, before, after, q, b, a)
        }
    }

    fun unhighlight(row: ReaderMark, now: Long, title: String = row.title, note: String = row.note): ReaderMark {
        require(row.kind == HIGHLIGHT && !row.deleted)
        val modified = maxOf(now, row.modified + 1)
        return if (title.isNotBlank() || note.isNotBlank())
            row.copy(kind = NOTE, title = title.trim(), note = note, modified = modified)
        else row.copy(deleted = true, title = "", note = "", excerpt = "", modified = modified)
    }

    // Merge by stable identity, retaining deletion records so stale backups cannot
    // resurrect deleted notes. Divergent live edits are preserved as conflict copies.
    fun merge(existing: List<ReaderMark>, incoming: List<ReaderMark>): List<ReaderMark> {
        val result = existing.associateBy { it.id }.toMutableMap()
        for (row in incoming) {
            val old = result[row.id]
            if (old == null) { result[row.id] = row; continue }
            if (old == row) continue
            if (old.deleted || row.deleted) {
                val newest = if (old.modified >= row.modified) old else row
                result[row.id] = if (old.deleted && row.deleted) newest else {
                    val tombstone = if (old.deleted) old else row
                    val live = if (old.deleted) row else old
                    if (live.modified > tombstone.modified) live else tombstone
                }
                continue
            }
            val winner = if (old.modified >= row.modified) old else row
            val loser = if (winner == old) row else old
            result[row.id] = winner
            if (winner.title != loser.title || winner.note != loser.note ||
                winner.excerpt != loser.excerpt || winner.locator != loser.locator || winner.kind != loser.kind || winner.color != loser.color) {
                // Deterministic id makes importing the same backup again idempotent.
                val fingerprint = listOf(loser.id, loser.kind, loser.locator, loser.title, loser.note,
                    loser.excerpt, loser.created.toString(), loser.modified.toString(), loser.color)
                    .joinToString("") { "${it.length}:$it" }
                val conflictId = UUID.nameUUIDFromBytes(fingerprint.toByteArray(Charsets.UTF_8)).toString()
                // Removing a highlight but keeping its note is a kind transition;
                // do not bring the old colour back as a conflict copy.
                if (winner.kind == NOTE && loser.kind == HIGHLIGHT && winner.locator == loser.locator) {
                    if (winner.title != loser.title || winner.note != loser.note)
                        result.putIfAbsent(conflictId, loser.copy(id = conflictId, kind = NOTE))
                } else result.putIfAbsent(conflictId, loser.copy(id = conflictId))
            }
        }
        return result.values.toList()
    }
}

internal class ReaderMarks(private val prefs: SharedPreferences, bookId: String) {
    private val key = "marks:$bookId"

    fun list(): List<ReaderMark> = synchronized(lock) { decode(prefs.getString(key, "[]") ?: "[]") }
    private fun save(rows: List<ReaderMark>) {
        check(prefs.edit().putString(key, encode(rows)).commit()) { "Unable to save notes" }
    }
    fun add(kind: String, locator: JSONObject, title: String, note: String, excerpt: String, color: String = "yellow"): ReaderMark =
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val row = ReaderMark(UUID.randomUUID().toString(), kind, locator.toString(), title.trim(),
                note, excerpt, now, now, color = color)
            val rows = list()
            if (kind == MarkRules.HIGHLIGHT) {
                val same = rows.firstOrNull { !it.deleted && it.kind == kind && it.locator == row.locator }
                if (same != null) {
                    val updated = same.copy(color = color,
                        title = title.trim().ifBlank { same.title }, note = note.ifBlank { same.note },
                        modified = maxOf(now, same.modified + 1))
                    save(rows.map { if (it.id == same.id) updated else it })
                    return@synchronized updated
                }
            }
            save(rows + row)
            row
        }

    fun update(id: String, title: String, note: String, color: String? = null) = synchronized(lock) {
        val rows = list()
        check(rows.any { it.id == id && !it.deleted }) { "Entry no longer exists" }
        save(rows.map { row ->
            if (row.id == id) row.copy(title = title.trim(), note = note, color = color ?: row.color,
                modified = maxOf(System.currentTimeMillis(), row.modified + 1)) else row
        })
    }

    fun unhighlight(id: String, title: String? = null, note: String? = null) = synchronized(lock) {
        val rows = list()
        val mark = rows.firstOrNull { it.id == id && it.kind == MarkRules.HIGHLIGHT && !it.deleted }
            ?: error("Highlight no longer exists")
        val updated = MarkRules.unhighlight(mark, System.currentTimeMillis(), title ?: mark.title, note ?: mark.note)
        save(rows.map { if (it.id == id) updated else it })
    }

    fun remove(id: String) = synchronized(lock) {
        val rows = list()
        check(rows.any { it.id == id && !it.deleted }) { "Entry no longer exists" }
        save(rows.map { row ->
            if (row.id == id) row.copy(deleted = true, title = "", note = "", excerpt = "",
                modified = maxOf(System.currentTimeMillis(), row.modified + 1)) else row
        })
    }

    companion object {
        private val lock = Any()
        fun isKey(key: String) = key.matches(Regex("marks:[a-f0-9]{64}"))

        private fun validate(row: ReaderMark) {
            require(UUID.fromString(row.id).toString() == row.id) { "Invalid note ID" }
            require(row.kind in setOf(MarkRules.BOOKMARK, MarkRules.NOTE, MarkRules.HIGHLIGHT)) { "Invalid note kind" }
            require(row.title.length <= MarkRules.MAX_TITLE && row.note.length <= MarkRules.MAX_NOTE &&
                row.excerpt.length <= MarkRules.MAX_EXCERPT) { "Note exceeds storage limits" }
            require(HighlightPalette.isValid(row.color)) { "Invalid highlight color" }
            require(row.created >= 0 && row.modified >= row.created && row.modified < Long.MAX_VALUE)
            val locator = JSONObject(row.locator)
            require(locator.getString("href").isNotBlank() && locator.getString("type").isNotBlank()) { "Invalid reading location" }
            if (row.kind == MarkRules.HIGHLIGHT && !row.deleted) {
                require(locator.optJSONObject("text")?.optString("highlight").orEmpty().isNotBlank()) { "Highlight requires a selected text range" }
                require(row.excerpt.isNotBlank()) { "Highlight requires a passage" }
            }
        }

        fun decode(raw: String): List<ReaderMark> {
            require(raw.toByteArray(Charsets.UTF_8).size <= MarkRules.MAX_BYTES) { "Notes exceed storage limit" }
            val array = JSONArray(raw)
            require(array.length() <= MarkRules.MAX_ROWS) { "Too many entries" }
            val rows = (0 until array.length()).map { i ->
                val json = array.getJSONObject(i)
                val note = json.optString("note")
                val row = ReaderMark(json.getString("id"),
                    json.optString("kind", if (note.isBlank()) MarkRules.BOOKMARK else MarkRules.NOTE),
                    json.getJSONObject("locator").toString(), json.optString("title"), note,
                    json.optString("excerpt"), json.optLong("created", 0),
                    json.optLong("modified", json.optLong("created", 0)), json.optBoolean("deleted", false),
                    json.optString("color", "yellow"))
                validate(row)
                row
            }
            require(rows.distinctBy { it.id }.size == rows.size) { "Duplicate note ID" }
            return rows
        }

        fun encode(rows: List<ReaderMark>): String {
            require(rows.size <= MarkRules.MAX_ROWS) { "Entry limit reached for this book" }
            require(rows.distinctBy { it.id }.size == rows.size)
            val array = JSONArray()
            rows.forEach { row ->
                validate(row)
                array.put(JSONObject().put("id", row.id).put("kind", row.kind)
                    .put("locator", JSONObject(row.locator)).put("title", row.title).put("note", row.note)
                    .put("excerpt", row.excerpt).put("created", row.created).put("modified", row.modified)
                    .put("deleted", row.deleted).put("color", row.color))
            }
            return array.toString().also {
                require(it.toByteArray(Charsets.UTF_8).size <= MarkRules.MAX_BYTES) { "Notes storage limit reached for this book" }
            }
        }

        fun mergedBackup(existing: String, incoming: String): String =
            encode(MarkRules.merge(decode(existing), decode(incoming)))
    }
}
