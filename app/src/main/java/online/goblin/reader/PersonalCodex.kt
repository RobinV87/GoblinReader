package online.goblin.reader

import android.content.SharedPreferences
import com.goblinengine.journal.JournalRecord
import com.goblinengine.journal.JournalRules
import com.goblinengine.journal.JournalAudit
import com.goblinengine.android.journal.JournalJsonCodec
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

internal typealias CodexNote = JournalRecord<CodexBoundary>

internal data class CodexLink(val record: CodexNote, val source: CodexNote, val target: CodexNote)

/** Presentation snapshot: all counts, categories and search results derive only
 * from the visible subset. Never search or count the raw backup records in UI. */
internal data class CodexWikiSnapshot(
    val entries: List<CodexNote>,
    val links: List<CodexLink>,
    val notes: List<CodexNote>,
) {
    private val byId = entries.associateBy { it.id }
    val categories: List<Pair<String, Int>> = entries.groupBy { it.label.lowercase(java.util.Locale.ROOT) }
        .values.map { group -> group.first().label to group.size }
        .sortedBy { it.first.lowercase(java.util.Locale.ROOT) }

    fun ownerName(note: CodexNote): String = byId[note.entityId]?.entityName ?: note.entityName
    fun noteCount(id: String): Int = notes.count { it.entityId == id }
    fun linkCount(id: String): Int = links.count { it.source.id == id || it.target.id == id }

    private fun matches(query: String, vararg fields: String): Boolean {
        val q = query.trim().lowercase(java.util.Locale.ROOT)
        return q.isBlank() || fields.any { it.lowercase(java.util.Locale.ROOT).contains(q) }
    }

    fun findEntries(query: String, category: String? = null): List<CodexNote> =
        entries.filter { (category == null || it.label.equals(category, true)) &&
            matches(query, it.entityName, it.label) }

    fun findLinks(query: String): List<CodexLink> = links.filter {
        matches(query, it.source.entityName, it.target.entityName, it.record.label, it.record.text)
    }

    fun findNotes(query: String): List<CodexNote> = notes.filter {
        matches(query, ownerName(it), it.entityName, it.label,
            PersonalCodexRules.kinds[it.kind].orEmpty(), it.text, it.excerpt, it.boundary?.chapter.orEmpty())
    }

    fun recentEntries(limit: Int = 6): List<CodexNote> = entries
        .sortedWith(compareByDescending<CodexNote> { it.modified }.thenBy { it.id }).take(limit)
}

internal typealias CodexBackupAudit = JournalAudit

internal object PersonalCodexRules {
    const val NOTE = JournalRules.NOTE
    const val OBSERVATION = JournalRules.OBSERVATION
    const val THEORY = JournalRules.THEORY
    const val DESCRIPTION = JournalRules.DESCRIPTION
    const val ATTRIBUTE = JournalRules.ATTRIBUTE
    const val ENTITY = JournalRules.ENTITY
    const val RELATIONSHIP = JournalRules.RELATIONSHIP
    val relationshipLabels = listOf("is related to", "is parent of", "is sibling of", "is friend of", "is ally of", "is enemy of", "belongs to", "serves", "lives in", "owns", "created", "is located in")
    const val MAX_ENTITY_NAME = JournalRules.MAX_ENTITY_NAME
    val entityCategories = listOf("Character", "Location", "Organisation", "Faction", "Object", "Species", "Concept", "Other")
    const val MAX_LABEL = JournalRules.MAX_LABEL
    const val MAX_TEXT = JournalRules.MAX_TEXT
    const val MAX_ROWS = JournalRules.MAX_ROWS
    const val MAX_BYTES = JournalRules.MAX_BYTES
    val kinds = JournalRules.kinds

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
    fun belongs(row: CodexNote, entityId: String): Boolean = row.kind in kinds && row.entityId == entityId

    fun visibleEntities(rows: List<CodexNote>, elements: List<IndexedTextElement>, cutoff: ReadingCutoff?, wholeBook: Boolean): List<CodexNote> {
        val shield = Shield(elements, cutoff, wholeBook)
        return rows.filter { it.kind == ENTITY && shield.visible(it) }.sortedBy { it.entityName.lowercase(java.util.Locale.ROOT) }
    }

    /** Both endpoints must be visible. Never render a stored link or its label
     * merely because its own boundary is readable. Dangling links stay stored
     * for recovery after a later backup, but are never shown as connections. */
    fun visibleLinks(rows: List<CodexNote>, elements: List<IndexedTextElement>,
                     cutoff: ReadingCutoff?, wholeBook: Boolean, entityId: String? = null): List<CodexLink> {
        val shield = Shield(elements, cutoff, wholeBook)
        val entities = rows.filter { it.kind == ENTITY && shield.visible(it) }.associateBy { it.id }
        return rows.asSequence().filter { it.kind == RELATIONSHIP && shield.visible(it) &&
            (entityId == null || it.entityId == entityId || it.targetId == entityId) }.mapNotNull { row ->
            val source = entities[row.entityId] ?: return@mapNotNull null
            val target = entities[row.targetId] ?: return@mapNotNull null
            CodexLink(row, source, target)
        }.sortedWith(compareBy<CodexLink> { it.source.entityName.lowercase(java.util.Locale.ROOT) }
            .thenBy { it.target.entityName.lowercase(java.util.Locale.ROOT) }
            .thenBy { it.record.created }.thenBy { it.record.id }).toList()
    }

    /** New and edited links are always scoped to the current reading boundary.
     * Endpoints are immutable: replacing a connection is an explicit new link. */
    fun saveLinkRows(rows: List<CodexNote>, linkId: String, sourceId: String, targetId: String,
                     label: String, detail: String, elements: List<IndexedTextElement>,
                     cutoff: ReadingCutoff?, wholeBook: Boolean, now: Long): List<CodexNote> {
        val boundary = boundary(elements, cutoff)
        require(wholeBook || resolve(boundary, elements) != null) { "Cannot verify the reading position" }
        val visible = visibleEntities(rows, elements, cutoff, wholeBook).associateBy { it.id }
        val source = requireNotNull(visible[sourceId]) { "Choose two visible saved entries" }
        require(sourceId != targetId && visible.containsKey(targetId)) { "Choose two different visible saved entries" }
        val previous = rows.singleOrNull { it.id == linkId }
        if (previous != null) {
            require(previous.kind == RELATIONSHIP && !previous.deleted &&
                previous.entityId == sourceId && previous.targetId == targetId &&
                visibleLinks(rows, elements, cutoff, wholeBook).any { it.record.id == linkId }) { "Connection is unavailable" }
        }
        val scoped = previous?.let { moveScope(it, sourceId, boundary, wholeBook, elements) }
        val link = CodexNote(linkId, sourceId, source.entityName, RELATIONSHIP, detail.trim(),
            scoped?.boundary ?: boundary, scoped?.wholeBookOnly ?: wholeBook,
            created = previous?.created ?: now, modified = if (previous == null) now else maxOf(now, previous.modified + 1),
            label = label.trim(), targetId = targetId)
        return (rows.filterNot { it.id == linkId } + link).also { encode(it) }
    }

    fun deleteLinkRows(rows: List<CodexNote>, linkId: String, elements: List<IndexedTextElement>,
                       cutoff: ReadingCutoff?, wholeBook: Boolean, now: Long): List<CodexNote> {
        require(visibleLinks(rows, elements, cutoff, wholeBook).any { it.record.id == linkId }) { "Connection is unavailable" }
        return rows.map { if (it.id == linkId) it.copy(deleted = true, label = "", text = "",
            modified = maxOf(now, it.modified + 1)) else it }.also { encode(it) }
    }

    fun wikiSnapshot(rows: List<CodexNote>, elements: List<IndexedTextElement>,
                     cutoff: ReadingCutoff?, wholeBook: Boolean): CodexWikiSnapshot {
        val shield = Shield(elements, cutoff, wholeBook)
        val entries = rows.filter { it.kind == ENTITY && shield.visible(it) }
            .sortedWith(compareBy<CodexNote> { it.entityName.lowercase(java.util.Locale.ROOT) }.thenBy { it.id })
        val permanentIds = rows.filter { it.kind == ENTITY }.map { it.id }.toSet()
        val visibleIds = entries.map { it.id }.toSet()
        // Legacy/orphan notes remain recoverable, but a known hidden permanent
        // owner must not leak its profile or note contents through the dashboard.
        val notes = rows.filter { it.kind in kinds && shield.visible(it) &&
            (it.entityId !in permanentIds || it.entityId in visibleIds) }
            .sortedWith(compareByDescending<CodexNote> { it.modified }.thenBy { it.id })
        return CodexWikiSnapshot(entries, visibleLinks(rows, elements, cutoff, wholeBook), notes)
    }

    // Only an explicit, exact-ID adoption may move old notes. No fuzzy
    // matching after reindexing, and no dependence on the generated graph.
    fun adoptedEntity(visible: List<CodexNote>, originId: String): CodexNote? =
        visible.filter { it.kind == ENTITY && !it.deleted && it.originId.isNotBlank() && it.originId == originId }.singleOrNull()

    fun createEntityRows(rows: List<CodexNote>, entity: CodexNote, description: CodexNote?,
                         elements: List<IndexedTextElement>): List<CodexNote> {
        require(entity.kind == ENTITY && !entity.deleted && rows.none { it.id == entity.id })
        require(entity.originId.isBlank() || rows.none { it.kind == ENTITY && !it.deleted && it.originId == entity.originId }) {
            "Unable to save this suggestion at this reading position. You can create a separate entry manually."
        }
        require(description == null || (description.kind == DESCRIPTION && description.entityId == entity.id))
        val moved = if (entity.originId.isBlank()) rows else rows.map { row ->
            if (!row.deleted && belongs(row, entity.originId))
                moveScope(row, entity.id, entity.boundary, entity.wholeBookOnly, elements)
                    .copy(modified = maxOf(entity.modified, row.modified + 1))
            else row
        }
        return (moved + entity + listOfNotNull(description)).also { encode(it) }
    }

    fun editEntityRows(rows: List<CodexNote>, entityId: String, name: String, category: String,
                       boundary: CodexBoundary?, wholeBook: Boolean, elements: List<IndexedTextElement>, now: Long): List<CodexNote> {
        val previous = rows.single { it.id == entityId && it.kind == ENTITY && !it.deleted }
        val scoped = moveScope(previous, previous.id, boundary, wholeBook, elements)
        val edited = scoped.copy(entityName = name, text = name, label = category,
            modified = maxOf(now, previous.modified + 1))
        return rows.map { if (it.id == entityId) edited else it }.also { encode(it) }
    }

    // Only the reader interprets EPUB scope and source locations. The engine
    // receives opaque boundary values and validation callbacks.
    private val journal = JournalJsonCodec<CodexBoundary>(
        encodeBoundary = { b ->
            JSONObject().put("ordinal", b.ordinal).put("offset", b.offset)
                .put("href", b.href).put("hash", b.textHash).put("chapter", b.chapter)
                .put("selector", b.selector ?: JSONObject.NULL)
        },
        decodeBoundary = {
            CodexBoundary(it.getInt("ordinal"), it.getInt("offset"), it.getString("href"),
                it.getString("hash"), it.getString("chapter"),
                it.optString("selector").takeIf { value -> value.isNotBlank() && value != "null" })
        },
        validateBoundary = {
            require(it.ordinal >= 0 && it.offset >= 0 && it.href.length in 1..4096 && it.chapter.length <= 500)
            require(it.textHash.matches(Regex("[a-f0-9]{64}")) && (it.selector?.length ?: 0) <= 4096)
        },
        validateSource = { source, excerpt ->
            val locator = JSONObject(source)
            require(locator.getString("href").isNotBlank() && locator.getString("type").isNotBlank())
            require(locator.optJSONObject("text")?.optString("highlight") == excerpt)
        },
    )

    fun merge(local: List<CodexNote>, incoming: List<CodexNote>): List<CodexNote> = journal.merge(local, incoming)
    fun encode(rows: List<CodexNote>): String = journal.encode(rows)
    fun decode(raw: String): List<CodexNote> = journal.decode(raw)
    fun auditBackup(rows: List<CodexNote>): CodexBackupAudit = journal.audit(rows)
    fun mergeBackup(local: String, incoming: String): String = journal.mergeBackup(local, incoming)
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
        require(note.kind in PersonalCodexRules.kinds)
        val rows = list()
        val previous = rows.firstOrNull { it.id == note.id }
        require(previous?.deleted != true && (previous == null || previous.kind in PersonalCodexRules.kinds)) { "Note cannot be changed" }
        val next = if (previous == null) note else note.copy(created = previous.created,
            modified = maxOf(note.modified, previous.modified + 1))
        save(rows.filterNot { it.id == note.id } + next)
    }

    fun remove(noteId: String) = synchronized(lock) {
        val rows = list()
        require(rows.any { it.id == noteId && !it.deleted && it.kind in PersonalCodexRules.kinds })
        save(rows.map { if (it.id == noteId) it.copy(deleted = true, text = "", excerpt = "", sourceLocator = "", label = "",
            modified = maxOf(System.currentTimeMillis(), it.modified + 1)) else it })
    }

    fun createEntity(name: String, category: String, originId: String, description: String,
                     boundary: CodexBoundary?, wholeBook: Boolean, elements: List<IndexedTextElement>): CodexNote = synchronized(lock) {
        val uid = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val entity = CodexNote(uid, uid, name, PersonalCodexRules.ENTITY, name, boundary, wholeBook,
            created = now, modified = now, label = category, originId = originId)
        val note = description.takeIf { it.isNotBlank() }?.let {
            CodexNote(UUID.randomUUID().toString(), uid, name, PersonalCodexRules.DESCRIPTION, it,
                boundary, wholeBook, created = now, modified = now)
        }
        save(PersonalCodexRules.createEntityRows(list(), entity, note, elements))
        entity
    }

    fun editEntity(entityId: String, name: String, category: String, boundary: CodexBoundary?,
                   wholeBook: Boolean, elements: List<IndexedTextElement>): CodexNote = synchronized(lock) {
        val rows = PersonalCodexRules.editEntityRows(list(), entityId, name, category, boundary, wholeBook, elements, System.currentTimeMillis())
        save(rows)
        rows.single { it.id == entityId }
    }

    fun saveLink(linkId: String?, sourceId: String, targetId: String, label: String, detail: String,
                 elements: List<IndexedTextElement>, cutoff: ReadingCutoff?, wholeBook: Boolean) = synchronized(lock) {
        save(PersonalCodexRules.saveLinkRows(list(), linkId ?: UUID.randomUUID().toString(), sourceId, targetId,
            label, detail, elements, cutoff, wholeBook, System.currentTimeMillis()))
    }

    fun removeLink(linkId: String, elements: List<IndexedTextElement>, cutoff: ReadingCutoff?, wholeBook: Boolean) = synchronized(lock) {
        save(PersonalCodexRules.deleteLinkRows(list(), linkId, elements, cutoff, wholeBook, System.currentTimeMillis()))
    }

    /** Preserve original entity label and spoiler boundary when the user explicitly merges entities. */
    fun move(from: String, to: String, boundary: CodexBoundary?, wholeBook: Boolean, elements: List<IndexedTextElement>) = synchronized(lock) {
        require(from != to && to.isNotBlank())
        val rows = list()
        val now = System.currentTimeMillis()
        val updated = rows.map {
            if (!it.deleted && PersonalCodexRules.belongs(it, from))
                PersonalCodexRules.moveScope(it, to, boundary, wholeBook, elements).copy(modified = maxOf(now, it.modified + 1)) else it
        }
        if (updated != rows) save(updated)
    }

    fun reassign(noteId: String, to: String, boundary: CodexBoundary?, wholeBook: Boolean, elements: List<IndexedTextElement>) = synchronized(lock) {
        val rows = list()
        require(rows.any { it.id == noteId && !it.deleted && it.kind in PersonalCodexRules.kinds })
        save(rows.map { if (it.id == noteId) PersonalCodexRules.moveScope(it, to, boundary, wholeBook, elements)
            .copy(modified = maxOf(System.currentTimeMillis(), it.modified + 1)) else it })
    }
}
