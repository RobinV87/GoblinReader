package online.goblin.reader

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/** User observations are never inserted into the generated BookBrain fact graph. */
internal data class CodexBoundary(
    val ordinal: Int,
    val offset: Int,
    val href: String,
    val textHash: String,
    val chapter: String,
    val selector: String? = null,
)

internal data class CodexNote(
    val id: String,
    val entityId: String,
    val entityName: String,
    val kind: String,
    val text: String,
    val boundary: CodexBoundary?,
    val wholeBookOnly: Boolean,
    val sourceLocator: String = "",
    val excerpt: String = "",
    val created: Long,
    val modified: Long,
    val deleted: Boolean = false,
    val label: String = "",
)

internal object PersonalCodexRules {
    const val NOTE = "note"
    const val OBSERVATION = "observation"
    const val THEORY = "theory"
    const val DESCRIPTION = "description"
    const val ATTRIBUTE = "attribute"
    const val MAX_LABEL = 100
    const val MAX_TEXT = 12000
    const val MAX_ROWS = 1500
    const val MAX_BYTES = 2 * 1024 * 1024
    val kinds = linkedMapOf(DESCRIPTION to "Description", ATTRIBUTE to "Attribute", NOTE to "Note", OBSERVATION to "Observation", THEORY to "Theory")

    fun isKey(key: String) = key.matches(Regex("codexNotes:[a-f0-9]{64}"))
    private fun hash(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

    fun boundary(elements: List<IndexedTextElement>, cutoff: ReadingCutoff?): CodexBoundary? {
        val c = cutoff ?: return null
        val element = elements.firstOrNull { it.ordinal == c.elementOrdinal } ?: return null
        if (c.charLimit !in 0..element.text.length) return null
        return CodexBoundary(element.ordinal, c.charLimit, ReaderSearch.hrefKey(element.href),
            hash(element.text), element.chapter.take(500), element.cssSelector?.takeIf { it.length <= 4096 })
    }

    /** Cache hashes only in resources actually referenced by notes. */
    class Shield(private val elements: List<IndexedTextElement>, private val cutoff: ReadingCutoff?, private val wholeBook: Boolean) {
        private val resources by lazy { elements.groupBy { ReaderSearch.hrefKey(it.href) } }
        private val hashes = mutableMapOf<Int, String>()
        private val resolved = mutableMapOf<CodexBoundary, Pair<Int, Int>?>()
        private val passages = mutableMapOf<String, Boolean>()

        fun resolve(boundary: CodexBoundary?): Pair<Int, Int>? {
            val b = boundary ?: return null
            return resolved.getOrPut(b) {
                val matches = resources[b.href].orEmpty().filter {
                    b.offset <= it.text.length && (b.selector == null || it.cssSelector == b.selector) &&
                        hashes.getOrPut(it.ordinal) { hash(it.text) } == b.textHash
                }
                matches.singleOrNull()?.let { it.ordinal to b.offset }
            }
        }

        fun visible(row: CodexNote): Boolean {
            if (row.deleted) return false
            if (wholeBook) return true
            val c = cutoff ?: return false
            if (row.wholeBookOnly) return false
            val (ordinal, offset) = resolve(row.boundary) ?: return false
            val inScope = ordinal < c.elementOrdinal || (ordinal == c.elementOrdinal && offset <= c.charLimit)
            if (!inScope) return false
            return row.sourceLocator.isBlank() || passages.getOrPut(row.sourceLocator) {
                passageVisible(row.sourceLocator, elements, c)
            }
        }
    }

    fun resolve(boundary: CodexBoundary?, elements: List<IndexedTextElement>): Pair<Int, Int>? =
        Shield(elements, null, false).resolve(boundary)

    fun visible(row: CodexNote, elements: List<IndexedTextElement>, cutoff: ReadingCutoff?, wholeBook: Boolean): Boolean =
        Shield(elements, cutoff, wholeBook).visible(row)

    // Moving a note to another identity may itself reveal a later discovery.
    // Preserve the later of its original scope and the scope of the reassignment.
    fun moveScope(row: CodexNote, to: String, boundary: CodexBoundary?, wholeBook: Boolean,
                  elements: List<IndexedTextElement>): CodexNote {
        val shield = Shield(elements, null, false)
        val old = shield.resolve(row.boundary)
        val next = shield.resolve(boundary)
        val later = if (old == null || next == null) row.boundary
            else if (old.first > next.first || (old.first == next.first && old.second >= next.second)) row.boundary else boundary
        return row.copy(entityId = to, boundary = later,
            wholeBookOnly = row.wholeBookOnly || wholeBook || old == null || next == null)
    }

    /** Exact selected passage within one indexed block; ambiguous passages are never offered by the shield. */
    fun passageBoundary(locator: String, elements: List<IndexedTextElement>): CodexBoundary? {
        val json = JSONObject(locator)
        val href = ReaderSearch.hrefKey(json.optString("href"))
        val t = json.optJSONObject("text") ?: return null
        val quote = t.optString("highlight")
        if (quote.isBlank() || quote.length > MarkRules.MAX_EXCERPT) return null
        val before = t.optString("before")
        val after = t.optString("after")
        val matches = mutableListOf<Pair<IndexedTextElement, Int>>()
        for (element in elements.filter { ReaderSearch.hrefKey(it.href) == href }) {
            var start = element.text.indexOf(quote)
            while (start >= 0) {
                val end = start + quote.length
                val left = minOf(before.length, start, 32)
                val right = minOf(after.length, element.text.length - end, 32)
                if ((left == 0 || element.text.substring(start - left, start) == before.takeLast(left)) &&
                    (right == 0 || element.text.substring(end, end + right) == after.take(right))) {
                    matches += element to end
                    if (matches.size > 1) return null
                }
                start = element.text.indexOf(quote, start + 1)
            }
        }
        val (element, end) = matches.singleOrNull() ?: return null
        return boundary(elements, ReadingCutoff(element.ordinal, end, element.chapter))
    }

    fun passageVisible(locator: String, elements: List<IndexedTextElement>, cutoff: ReadingCutoff?): Boolean {
        val c = cutoff ?: return false
        val b = passageBoundary(locator, elements) ?: return false
        val resolved = resolve(b, elements) ?: return false
        return resolved.first < c.elementOrdinal || (resolved.first == c.elementOrdinal && resolved.second <= c.charLimit)
    }

    /** Entity associations change only via explicit user action; no future aliases are inferred. */
    fun belongs(row: CodexNote, entityId: String): Boolean = row.entityId == entityId

    fun merge(local: List<CodexNote>, incoming: List<CodexNote>): List<CodexNote> {
        val rows = local.associateBy { it.id }.toMutableMap()
        for (row in incoming) {
            val old = rows[row.id]
            if (old == null) { rows[row.id] = row; continue }
            if (old == row) continue
            val winner = if (old.modified > row.modified || (old.modified == row.modified && (old.deleted || !row.deleted))) old else row
            val loser = if (winner == old) row else old
            rows[row.id] = winner
            // Retain a same-timestamp concurrent edit, but don't duplicate older backup revisions.
            if (winner.modified == loser.modified && !winner.deleted && !loser.deleted) {
                val copyId = UUID.nameUUIDFromBytes(encode(listOf(loser)).toByteArray(Charsets.UTF_8)).toString()
                rows.putIfAbsent(copyId, loser.copy(id = copyId))
            }
        }
        return rows.values.toList()
    }

    private fun validate(row: CodexNote) {
        require(UUID.fromString(row.id).toString() == row.id)
        require(row.entityId.isNotBlank() && row.entityId.length <= 500 && row.entityName.length in 1..500)
        require(row.kind in kinds && row.text.length <= MAX_TEXT && row.excerpt.length <= MarkRules.MAX_EXCERPT)
        require(row.deleted || row.text.isNotBlank() || row.excerpt.isNotBlank())
        require(row.label.length <= MAX_LABEL && (row.label.isBlank() || row.kind == ATTRIBUTE))
        require(row.deleted || row.kind != ATTRIBUTE || (row.label.isNotBlank() && row.text.isNotBlank()))
        require(row.deleted || row.kind != DESCRIPTION || row.text.isNotBlank())
        require(row.created >= 0 && row.modified >= row.created && row.modified < Long.MAX_VALUE)
        require(row.wholeBookOnly || row.boundary != null) { "Missing spoiler boundary" }
        row.boundary?.let {
            require(it.ordinal >= 0 && it.offset >= 0 && it.href.length in 1..4096 && it.chapter.length <= 500)
            require(it.textHash.matches(Regex("[a-f0-9]{64}")) && (it.selector?.length ?: 0) <= 4096)
        }
        require(row.sourceLocator.length <= 64000)
        if (row.sourceLocator.isNotBlank()) {
            val locator = JSONObject(row.sourceLocator)
            require(locator.getString("href").isNotBlank() && locator.getString("type").isNotBlank())
            require(row.excerpt.isNotBlank() && locator.optJSONObject("text")?.optString("highlight") == row.excerpt)
        } else require(row.excerpt.isBlank())
    }

    fun encode(rows: List<CodexNote>): String {
        require(rows.size <= MAX_ROWS && rows.distinctBy { it.id }.size == rows.size) { "Codex note limit reached" }
        val array = JSONArray()
        rows.forEach { row ->
            validate(row)
            val b = row.boundary
            array.put(JSONObject().put("id", row.id).put("entityId", row.entityId).put("entityName", row.entityName)
                .put("kind", row.kind).put("text", row.text).put("wholeBookOnly", row.wholeBookOnly)
                .put("boundary", if (b == null) JSONObject.NULL else JSONObject().put("ordinal", b.ordinal)
                    .put("offset", b.offset).put("href", b.href).put("hash", b.textHash).put("chapter", b.chapter)
                    .put("selector", b.selector ?: JSONObject.NULL))
                .put("sourceLocator", row.sourceLocator).put("excerpt", row.excerpt)
                .put("created", row.created).put("modified", row.modified).put("deleted", row.deleted)
                .apply { if (row.label.isNotBlank()) put("label", row.label) })
        }
        return array.toString().also { require(it.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Codex note storage limit reached" } }
    }

    fun decode(raw: String): List<CodexNote> {
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_BYTES)
        val json = JSONArray(raw)
        require(json.length() <= MAX_ROWS)
        val rows = (0 until json.length()).map { i ->
            val j = json.getJSONObject(i)
            val b = j.optJSONObject("boundary")?.let {
                CodexBoundary(it.getInt("ordinal"), it.getInt("offset"), it.getString("href"), it.getString("hash"), it.getString("chapter"), it.optString("selector").takeIf { value -> value.isNotBlank() && value != "null" })
            }
            CodexNote(j.getString("id"), j.getString("entityId"), j.getString("entityName"),
                j.getString("kind"), j.getString("text"), b, j.getBoolean("wholeBookOnly"),
                j.optString("sourceLocator"), j.optString("excerpt"), j.getLong("created"), j.getLong("modified"),
                j.optBoolean("deleted"), j.optString("label")).also { validate(it) }
        }
        require(rows.distinctBy { it.id }.size == rows.size)
        return rows
    }

    fun mergeBackup(local: String, incoming: String): String = encode(merge(decode(local), decode(incoming)))
}

internal class PersonalCodexStore(private val prefs: SharedPreferences, bookId: String) {
    companion object { private val lock = Any() }
    private val key = "codexNotes:$bookId".also { require(PersonalCodexRules.isKey(it)) }

    fun list(): List<CodexNote> = synchronized(lock) {
        PersonalCodexRules.decode(prefs.getString(key, "[]") ?: "[]")
    }

    private fun save(rows: List<CodexNote>) {
        check(prefs.edit().putString(key, PersonalCodexRules.encode(rows)).commit()) { "Unable to save Codex notes" }
    }

    fun put(note: CodexNote) = synchronized(lock) {
        val rows = list()
        val previous = rows.firstOrNull { it.id == note.id }
        require(previous?.deleted != true) { "Note has been deleted" }
        val next = if (previous == null) note else note.copy(created = previous.created,
            modified = maxOf(note.modified, previous.modified + 1))
        save(rows.filterNot { it.id == note.id } + next)
    }

    fun remove(noteId: String) = synchronized(lock) {
        val rows = list()
        require(rows.any { it.id == noteId && !it.deleted })
        save(rows.map { if (it.id == noteId) it.copy(deleted = true, text = "", excerpt = "", sourceLocator = "", label = "",
            modified = maxOf(System.currentTimeMillis(), it.modified + 1)) else it })
    }

    /** Preserve original entity label and spoiler boundary when the user explicitly merges entities. */
    fun move(from: String, to: String, boundary: CodexBoundary?, wholeBook: Boolean, elements: List<IndexedTextElement>) = synchronized(lock) {
        require(from != to && to.isNotBlank())
        val rows = list()
        val now = System.currentTimeMillis()
        val updated = rows.map {
            if (!it.deleted && it.entityId == from)
                PersonalCodexRules.moveScope(it, to, boundary, wholeBook, elements).copy(modified = maxOf(now, it.modified + 1)) else it
        }
        if (updated != rows) save(updated)
    }

    fun reassign(noteId: String, to: String, boundary: CodexBoundary?, wholeBook: Boolean, elements: List<IndexedTextElement>) = synchronized(lock) {
        val rows = list()
        require(rows.any { it.id == noteId && !it.deleted })
        save(rows.map { if (it.id == noteId) PersonalCodexRules.moveScope(it, to, boundary, wholeBook, elements)
            .copy(modified = maxOf(System.currentTimeMillis(), it.modified + 1)) else it })
    }
}
