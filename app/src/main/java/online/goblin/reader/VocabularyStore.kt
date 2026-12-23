package online.goblin.reader

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.Locale

internal data class VocabularyEntry(
    val id: String,
    val term: String,
    val source: String,
    val target: String = "",
    val definition: String = "",
    val translation: String = "",
    val note: String = "",
    val bookId: String,
    val bookTitle: String,
    val locator: String,
    val created: Long,
    val modified: Long,
    val deleted: Boolean = false,
    val dictionaryAttribution: String = "",
    val dictionarySource: String = "",
)

internal object VocabularyRules {
    const val KEY = "vocabulary:v1"
    const val MAX_TEXT = 4000
    const val MAX_ROWS = 3000
    const val MAX_BYTES = 4 * 1024 * 1024

    fun search(rows: List<VocabularyEntry>, query: String, language: String? = null, book: String? = null): List<VocabularyEntry> {
        val words = query.lowercase(Locale.ROOT).trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return rows.filter { row ->
            !row.deleted && (language == null || row.source == language) && (book == null || row.bookId == book) &&
                words.all { word -> listOf(row.term, row.definition, row.translation, row.note, row.bookTitle, row.source, row.target)
                    .any { it.lowercase(Locale.ROOT).contains(word) } }
        }.sortedWith(compareByDescending<VocabularyEntry> { it.modified }.thenBy { it.id })
    }

    private fun anchorKey(locator: String): List<String> {
        val json = JSONObject(locator)
        val t = json.optJSONObject("text")
        return listOf(json.optString("href"), t?.optString("before").orEmpty(),
            t?.optString("highlight").orEmpty(), t?.optString("after").orEmpty())
    }

    fun attribution(row: VocabularyEntry): String = row.dictionaryAttribution.ifBlank {
        if (row.definition.isNotBlank()) DictionaryCatalog.attribution(row.source) else ""
    }
    fun definitionSource(row: VocabularyEntry): String = row.dictionarySource.ifBlank {
        if (row.definition.isNotBlank() && row.dictionaryAttribution.isBlank()) DictionaryCatalog.source(row.source) else ""
    }

    fun record(rows: List<VocabularyEntry>, incoming: VocabularyEntry): Pair<List<VocabularyEntry>, VocabularyEntry> {
        val existing = rows.filter { !it.deleted && it.bookId == incoming.bookId &&
            it.term.equals(incoming.term, true) && it.source == incoming.source &&
            (incoming.target.isBlank() || it.target.isBlank() || it.target == incoming.target) &&
            anchorKey(it.locator) == anchorKey(incoming.locator) }.maxByOrNull { it.modified }
        if (existing == null) return (rows + incoming) to incoming
        val updated = existing.copy(
            target = existing.target.ifBlank { incoming.target },
            definition = (existing.definition.split("\n\n") + incoming.definition.split("\n\n"))
                .filter { it.isNotBlank() }.distinct().joinToString("\n\n"),
            translation = existing.translation.ifBlank { incoming.translation },
            dictionaryAttribution = (attribution(existing).lines() + attribution(incoming).lines()).filter { it.isNotBlank() }.distinct().joinToString("\n"),
            dictionarySource = (definitionSource(existing).lines() + definitionSource(incoming).lines()).filter { it.isNotBlank() }.distinct().joinToString("\n"),
            modified = maxOf(incoming.modified, existing.modified + 1))
        return rows.map { if (it.id == existing.id) updated else it } to updated
    }

    fun merge(local: List<VocabularyEntry>, incoming: List<VocabularyEntry>): List<VocabularyEntry> {
        val rows = local.associateBy { it.id }.toMutableMap()
        for (row in incoming) {
            val old = rows[row.id]
            if (old == null) { rows[row.id] = row; continue }
            if (old == row) continue
            val winner = if (old.modified > row.modified || (old.modified == row.modified && (old.deleted || !row.deleted))) old else row
            val loser = if (winner == old) row else old
            rows[row.id] = winner
            if (!winner.deleted && !loser.deleted && winner.copy(modified = 0) != loser.copy(modified = 0)) {
                val fingerprint = encode(listOf(loser))
                val id = UUID.nameUUIDFromBytes(fingerprint.toByteArray(Charsets.UTF_8)).toString()
                rows.putIfAbsent(id, loser.copy(id = id))
            }
        }
        return rows.values.toList()
    }

    private fun validate(row: VocabularyEntry) {
        require(UUID.fromString(row.id).toString() == row.id)
        require(row.bookId.matches(Regex("[a-f0-9]{64}")))
        require(row.source.matches(Regex("[a-zA-Z0-9-]{2,20}")) && (row.target.isEmpty() || row.target.matches(Regex("[a-zA-Z0-9-]{2,20}"))))
        require(row.created >= 0 && row.modified >= row.created && row.modified < Long.MAX_VALUE)
        require(listOf(row.term, row.definition, row.translation, row.note, row.bookTitle, row.dictionaryAttribution, row.dictionarySource).all { it.length <= MAX_TEXT })
        require(row.deleted || row.term.isNotBlank())
        val locator = JSONObject(row.locator)
        require(locator.getString("href").isNotBlank() && locator.getString("type").isNotBlank())
        require(row.locator.length <= 64000)
    }

    fun encode(rows: List<VocabularyEntry>): String {
        require(rows.size <= MAX_ROWS && rows.distinctBy { it.id }.size == rows.size) { "Vocabulary entry limit reached or duplicate IDs" }
        val array = JSONArray()
        rows.forEach { row ->
            validate(row)
            array.put(JSONObject().put("id", row.id).put("term", row.term).put("source", row.source)
                .put("target", row.target).put("definition", row.definition).put("translation", row.translation)
                .put("note", row.note).put("bookId", row.bookId).put("bookTitle", row.bookTitle)
                .put("locator", JSONObject(row.locator)).put("created", row.created).put("modified", row.modified)
                .put("deleted", row.deleted).put("dictionaryAttribution", row.dictionaryAttribution).put("dictionarySource", row.dictionarySource))
        }
        return array.toString().also { require(it.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Vocabulary storage limit reached" } }
    }

    fun decode(raw: String): List<VocabularyEntry> {
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_BYTES)
        val array = JSONArray(raw)
        require(array.length() <= MAX_ROWS)
        val rows = (0 until array.length()).map { i ->
            val j = array.getJSONObject(i)
            VocabularyEntry(j.getString("id"), j.getString("term"), j.getString("source"),
                j.optString("target"), j.optString("definition"), j.optString("translation"), j.optString("note"),
                j.getString("bookId"), j.getString("bookTitle"), j.getJSONObject("locator").toString(),
                j.getLong("created"), j.getLong("modified"), j.optBoolean("deleted"), j.optString("dictionaryAttribution"), j.optString("dictionarySource")).also { validate(it) }
        }
        require(rows.distinctBy { it.id }.size == rows.size)
        return rows
    }

    fun mergeBackup(local: String, incoming: String): String = encode(merge(decode(local), decode(incoming)))

    fun csv(rows: List<VocabularyEntry>): String {
        fun cell(value: String): String {
            // Prevent spreadsheet formula interpretation of user/book supplied values.
            val safe = if (value.trimStart().firstOrNull() in listOf('=', '+', '-', '@') ||
                value.startsWith("\t") || value.startsWith("\r")) "'" + value else value
            return "\"" + safe.replace("\"", "\"\"") + "\""
        }
        return buildString {
            append("Term,Source language,Target language,Definition,Translation,Note,Book,Passage,Chapter,Dictionary attribution,Dictionary source\r\n")
            rows.filterNot { it.deleted }.forEach { row ->
                val locator = JSONObject(row.locator)
                append(listOf(row.term, row.source, row.target, row.definition, row.translation, row.note,
                    row.bookTitle, locator.optJSONObject("text")?.optString("highlight").orEmpty(),
                    locator.optString("title"), attribution(row).takeIf { row.definition.isNotBlank() }.orEmpty(),
                    definitionSource(row).takeIf { row.definition.isNotBlank() }.orEmpty()).joinToString(",") { cell(it) })
                append("\r\n")
            }
        }
    }
}

internal class VocabularyStore(private val prefs: SharedPreferences) {
    companion object { private val lock = Any() }
    fun list(): List<VocabularyEntry> = synchronized(lock) {
        VocabularyRules.decode(prefs.getString(VocabularyRules.KEY, "[]") ?: "[]")
    }
    private fun save(rows: List<VocabularyEntry>) {
        check(prefs.edit().putString(VocabularyRules.KEY, VocabularyRules.encode(rows)).commit()) { "Unable to save vocabulary" }
    }
    fun add(row: VocabularyEntry): VocabularyEntry = synchronized(lock) {
        val (rows, entry) = VocabularyRules.record(list(), row)
        save(rows); entry
    }
    fun update(row: VocabularyEntry) = synchronized(lock) {
        val rows = list()
        val previous = rows.firstOrNull { it.id == row.id && !it.deleted } ?: error("Entry no longer exists")
        save(rows.map { if (it.id == row.id) row.copy(modified = maxOf(System.currentTimeMillis(), previous.modified + 1)) else it })
    }
    fun remove(id: String) = synchronized(lock) {
        val rows = list()
        check(rows.any { it.id == id && !it.deleted }) { "Entry no longer exists" }
        save(rows.map { if (it.id == id) it.copy(deleted = true, term = "", definition = "", translation = "", note = "", dictionaryAttribution = "", dictionarySource = "",
            modified = maxOf(System.currentTimeMillis(), it.modified + 1)) else it })
    }
}
