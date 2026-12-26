package online.goblin.reader

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.security.MessageDigest
import com.goblinengine.codex.CodexCacheKey

// SQLiteOpenHelper is not AutoCloseable on all supported Android versions.
// Close explicitly rather than relying on the newer SDK's use() contract.
internal inline fun <T> BookBrainStore.withOpenStore(block: (BookBrainStore) -> T): T =
    try {
        block(this)
    } finally {
        close()
    }

internal data class StoredBookIndex(
    val data: BookBrainData?,
    val elements: List<IndexedTextElement>,
    val locators: Map<Int, String>,
    val descriptors: List<ResourceDescriptor>,
    val premiseSources: List<PremiseSource>,
    val status: String,
    val progress: Int,
)

internal object BookBrainInvalidation {
    fun needsRebuild(
        storedHash: String?,
        storedVersion: Int?,
        storedStatus: String?,
        currentHash: String,
        currentVersion: Int = BookBrain.INDEX_VERSION,
    ): Boolean = storedHash != currentHash ||
        storedVersion != currentVersion ||
        storedStatus !in setOf("extracted", "ready")
}

internal class BookBrainStore(context: Context) :
    SQLiteOpenHelper(context, "book_brain.db", null, 1), PrefixGraphCache {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE books(
                book_key TEXT PRIMARY KEY,
                file_hash TEXT NOT NULL,
                index_version INTEGER NOT NULL,
                status TEXT NOT NULL,
                progress INTEGER NOT NULL DEFAULT 0,
                error TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL DEFAULT 0
            )""",
        )
        db.execSQL(
            """CREATE TABLE elements(
                book_key TEXT NOT NULL, ordinal INTEGER NOT NULL,
                resource_index INTEGER NOT NULL, href TEXT NOT NULL,
                chapter TEXT NOT NULL, text TEXT NOT NULL,
                progression REAL, total_progression REAL, css_selector TEXT,
                role TEXT NOT NULL, resource_title TEXT NOT NULL,
                rels TEXT NOT NULL, section_title TEXT NOT NULL,
                scene_index INTEGER NOT NULL, heading_kind TEXT NOT NULL,
                locator_json TEXT NOT NULL DEFAULT '',
                PRIMARY KEY(book_key, ordinal)
            )""",
        )
        db.execSQL(
            """CREATE TABLE descriptors(
                book_key TEXT NOT NULL, resource_index INTEGER NOT NULL,
                href TEXT NOT NULL, title TEXT NOT NULL, rels TEXT NOT NULL,
                chapter TEXT NOT NULL,
                PRIMARY KEY(book_key, resource_index)
            )""",
        )
        db.execSQL(
            """CREATE TABLE premise_sources(
                book_key TEXT NOT NULL, source_index INTEGER NOT NULL,
                type TEXT NOT NULL, label TEXT NOT NULL, text TEXT NOT NULL,
                element_ordinal INTEGER, href TEXT NOT NULL,
                resource_index INTEGER NOT NULL,
                PRIMARY KEY(book_key, source_index)
            )""",
        )
        db.execSQL(
            """CREATE TABLE entities(
                book_key TEXT NOT NULL, entity_id TEXT NOT NULL,
                name TEXT NOT NULL, type TEXT NOT NULL, confidence REAL NOT NULL,
                first_ordinal INTEGER NOT NULL, first_start INTEGER NOT NULL,
                hidden INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(book_key, entity_id)
            )""",
        )
        db.execSQL(
            """CREATE TABLE aliases(
                book_key TEXT NOT NULL, entity_id TEXT NOT NULL,
                name TEXT NOT NULL, normalized TEXT NOT NULL,
                first_ordinal INTEGER NOT NULL, first_start INTEGER NOT NULL,
                explicit INTEGER NOT NULL, premise INTEGER NOT NULL,
                PRIMARY KEY(book_key, entity_id, normalized)
            )""",
        )
        db.execSQL(
            """CREATE TABLE mentions(
                book_key TEXT NOT NULL, entity_id TEXT NOT NULL, alias TEXT NOT NULL,
                element_ordinal INTEGER NOT NULL, start_offset INTEGER NOT NULL,
                end_offset INTEGER NOT NULL, chapter TEXT NOT NULL,
                sentence TEXT NOT NULL, score INTEGER NOT NULL,
                premise INTEGER NOT NULL, source_label TEXT NOT NULL
            )""",
        )
        db.execSQL(
            """CREATE TABLE facts(
                book_key TEXT NOT NULL, subject_id TEXT NOT NULL, kind TEXT NOT NULL,
                statement TEXT NOT NULL, object_id TEXT, object_text TEXT NOT NULL,
                element_ordinal INTEGER NOT NULL, start_offset INTEGER NOT NULL,
                end_offset INTEGER NOT NULL, chapter TEXT NOT NULL,
                evidence TEXT NOT NULL, confidence REAL NOT NULL,
                premise INTEGER NOT NULL, source_label TEXT NOT NULL
            )""",
        )
        db.execSQL(
            """CREATE TABLE edges(
                book_key TEXT NOT NULL, first_id TEXT NOT NULL, second_id TEXT NOT NULL,
                weight INTEGER NOT NULL, first_ordinal INTEGER NOT NULL,
                last_ordinal INTEGER NOT NULL, heuristic INTEGER NOT NULL,
                PRIMARY KEY(book_key, first_id, second_id)
            )""",
        )
        db.execSQL(
            """CREATE TABLE overrides(
                book_key TEXT NOT NULL, action TEXT NOT NULL,
                entity_id TEXT NOT NULL, target_id TEXT NOT NULL DEFAULT '',
                value TEXT NOT NULL DEFAULT '',
                PRIMARY KEY(book_key, action, entity_id, target_id, value)
            )""",
        )
        db.execSQL("CREATE INDEX mentions_book_entity ON mentions(book_key, entity_id, element_ordinal)")
        db.execSQL("CREATE INDEX facts_book_subject ON facts(book_key, subject_id, element_ordinal)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Index data is rebuildable from the owned EPUB. Overrides are kept
        // in their own table and intentionally not dropped here in future.
    }

    fun fileHash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buffer = ByteArray(32_768)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun status(bookKey: String): Triple<String, Int, String>? {
        readableDatabase.query(
            "books", arrayOf("status", "progress", "file_hash"),
            "book_key=?", arrayOf(bookKey), null, null, null,
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return Triple(cursor.getString(0), cursor.getInt(1), cursor.getString(2))
        }
    }

    fun setStatus(
        bookKey: String,
        fileHash: String,
        status: String,
        progress: Int,
        error: String = "",
    ) {
        check(writableDatabase.insertWithOnConflict(
            "books",
            null,
            ContentValues().apply {
                put("book_key", bookKey)
                put("file_hash", fileHash)
                put("index_version", BookBrain.INDEX_VERSION)
                put("status", status)
                put("progress", progress.coerceIn(0, 100))
                put("error", error)
                put("updated_at", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        ) != -1L) { "Unable to write index state" }
    }

    fun load(bookKey: String, currentHash: String, includeGraph: Boolean = true): StoredBookIndex? {
        val db = readableDatabase
        var storedHash: String? = null
        var storedVersion: Int? = null
        var status: String? = null
        var progress = 0
        db.query(
            "books", arrayOf("file_hash", "index_version", "status", "progress"),
            "book_key=?", arrayOf(bookKey), null, null, null,
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            storedHash = cursor.getString(0)
            storedVersion = cursor.getInt(1)
            status = cursor.getString(2)
            progress = cursor.getInt(3)
        }
        if (BookBrainInvalidation.needsRebuild(storedHash, storedVersion, status, currentHash)) {
            return null
        }
        val elements = mutableListOf<IndexedTextElement>()
        val locators = mutableMapOf<Int, String>()
        db.query(
            "elements", null, "book_key=?", arrayOf(bookKey),
            null, null, "ordinal ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val ordinal = cursor.getInt(cursor.getColumnIndexOrThrow("ordinal"))
                elements += IndexedTextElement(
                    ordinal = ordinal,
                    resourceIndex = cursor.getInt(cursor.getColumnIndexOrThrow("resource_index")),
                    href = cursor.getString(cursor.getColumnIndexOrThrow("href")),
                    chapter = cursor.getString(cursor.getColumnIndexOrThrow("chapter")),
                    text = cursor.getString(cursor.getColumnIndexOrThrow("text")),
                    progression = cursor.nullableDouble("progression"),
                    totalProgression = cursor.nullableDouble("total_progression"),
                    cssSelector = cursor.nullableString("css_selector"),
                    role = cursor.getString(cursor.getColumnIndexOrThrow("role")),
                    resourceTitle = cursor.getString(cursor.getColumnIndexOrThrow("resource_title")),
                    rels = splitSet(cursor.getString(cursor.getColumnIndexOrThrow("rels"))),
                    sectionTitle = cursor.getString(cursor.getColumnIndexOrThrow("section_title")),
                    sceneIndex = cursor.getInt(cursor.getColumnIndexOrThrow("scene_index")),
                    headingKind = cursor.getString(cursor.getColumnIndexOrThrow("heading_kind")),
                )
                val locator = cursor.getString(cursor.getColumnIndexOrThrow("locator_json"))
                if (locator.isNotBlank()) locators[ordinal] = locator
            }
        }
        if (elements.isEmpty()) return null
        val descriptors = mutableListOf<ResourceDescriptor>()
        db.query(
            "descriptors", null, "book_key=?", arrayOf(bookKey),
            null, null, "resource_index ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                descriptors += ResourceDescriptor(
                    index = cursor.getInt(cursor.getColumnIndexOrThrow("resource_index")),
                    href = cursor.getString(cursor.getColumnIndexOrThrow("href")),
                    title = cursor.getString(cursor.getColumnIndexOrThrow("title")),
                    rels = splitSet(cursor.getString(cursor.getColumnIndexOrThrow("rels"))),
                    chapter = cursor.getString(cursor.getColumnIndexOrThrow("chapter")),
                )
            }
        }
        val premise = mutableListOf<PremiseSource>()
        db.query(
            "premise_sources", null, "book_key=?", arrayOf(bookKey),
            null, null, "source_index ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                premise += PremiseSource(
                    type = runCatching {
                        PremiseSourceType.valueOf(cursor.getString(cursor.getColumnIndexOrThrow("type")))
                    }.getOrDefault(PremiseSourceType.REFERENCE),
                    label = cursor.getString(cursor.getColumnIndexOrThrow("label")),
                    text = cursor.getString(cursor.getColumnIndexOrThrow("text")),
                    elementOrdinal = cursor.nullableInt("element_ordinal"),
                    href = cursor.getString(cursor.getColumnIndexOrThrow("href")),
                    resourceIndex = cursor.getInt(cursor.getColumnIndexOrThrow("resource_index")),
                )
            }
        }
        val data = if (includeGraph && status == "ready") {
            loadBrain(bookKey, currentHash, elements, descriptors, premise)
        } else {
            null
        }
        return StoredBookIndex(data, elements, locators, descriptors, premise, status.orEmpty(), progress)
    }

    private fun loadBrain(
        bookKey: String,
        fileHash: String,
        elements: List<IndexedTextElement>,
        descriptors: List<ResourceDescriptor>,
        premise: List<PremiseSource>,
    ): BookBrainData {
        val db = readableDatabase
        val aliases = mutableMapOf<String, MutableList<BrainAlias>>()
        db.query("aliases", null, "book_key=?", arrayOf(bookKey), null, null, null).use { cursor ->
            while (cursor.moveToNext()) {
                val entityId = cursor.getString(cursor.getColumnIndexOrThrow("entity_id"))
                aliases.getOrPut(entityId) { mutableListOf() } += BrainAlias(
                    name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                    normalized = cursor.getString(cursor.getColumnIndexOrThrow("normalized")),
                    firstOrdinal = cursor.getInt(cursor.getColumnIndexOrThrow("first_ordinal")),
                    firstStart = cursor.getInt(cursor.getColumnIndexOrThrow("first_start")),
                    explicit = cursor.getInt(cursor.getColumnIndexOrThrow("explicit")) != 0,
                    premise = cursor.getInt(cursor.getColumnIndexOrThrow("premise")) != 0,
                )
            }
        }
        val entities = mutableListOf<BrainEntity>()
        db.query("entities", null, "book_key=?", arrayOf(bookKey), null, null, "first_ordinal ASC").use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(cursor.getColumnIndexOrThrow("entity_id"))
                entities += BrainEntity(
                    id = id,
                    name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                    type = runCatching {
                        BrainEntityType.valueOf(cursor.getString(cursor.getColumnIndexOrThrow("type")))
                    }.getOrDefault(BrainEntityType.UNKNOWN),
                    confidence = cursor.getDouble(cursor.getColumnIndexOrThrow("confidence")),
                    aliases = aliases[id].orEmpty(),
                    firstOrdinal = cursor.getInt(cursor.getColumnIndexOrThrow("first_ordinal")),
                    firstStart = cursor.getInt(cursor.getColumnIndexOrThrow("first_start")),
                    hidden = cursor.getInt(cursor.getColumnIndexOrThrow("hidden")) != 0,
                )
            }
        }
        val mentions = mutableListOf<BrainMention>()
        db.query("mentions", null, "book_key=?", arrayOf(bookKey), null, null, "element_ordinal ASC, start_offset ASC").use { cursor ->
            while (cursor.moveToNext()) {
                mentions += BrainMention(
                    entityId = cursor.getString(cursor.getColumnIndexOrThrow("entity_id")),
                    alias = cursor.getString(cursor.getColumnIndexOrThrow("alias")),
                    elementOrdinal = cursor.getInt(cursor.getColumnIndexOrThrow("element_ordinal")),
                    start = cursor.getInt(cursor.getColumnIndexOrThrow("start_offset")),
                    end = cursor.getInt(cursor.getColumnIndexOrThrow("end_offset")),
                    chapter = cursor.getString(cursor.getColumnIndexOrThrow("chapter")),
                    sentence = cursor.getString(cursor.getColumnIndexOrThrow("sentence")),
                    explanatoryScore = cursor.getInt(cursor.getColumnIndexOrThrow("score")),
                    premise = cursor.getInt(cursor.getColumnIndexOrThrow("premise")) != 0,
                    sourceLabel = cursor.getString(cursor.getColumnIndexOrThrow("source_label")),
                )
            }
        }
        val facts = mutableListOf<BrainFact>()
        db.query("facts", null, "book_key=?", arrayOf(bookKey), null, null, "element_ordinal ASC, start_offset ASC").use { cursor ->
            while (cursor.moveToNext()) {
                facts += BrainFact(
                    subjectId = cursor.getString(cursor.getColumnIndexOrThrow("subject_id")),
                    kind = runCatching {
                        BrainFactKind.valueOf(cursor.getString(cursor.getColumnIndexOrThrow("kind")))
                    }.getOrDefault(BrainFactKind.EVENT),
                    statement = cursor.getString(cursor.getColumnIndexOrThrow("statement")),
                    objectId = cursor.nullableString("object_id"),
                    objectText = cursor.getString(cursor.getColumnIndexOrThrow("object_text")),
                    elementOrdinal = cursor.getInt(cursor.getColumnIndexOrThrow("element_ordinal")),
                    start = cursor.getInt(cursor.getColumnIndexOrThrow("start_offset")),
                    end = cursor.getInt(cursor.getColumnIndexOrThrow("end_offset")),
                    chapter = cursor.getString(cursor.getColumnIndexOrThrow("chapter")),
                    evidence = cursor.getString(cursor.getColumnIndexOrThrow("evidence")),
                    confidence = cursor.getDouble(cursor.getColumnIndexOrThrow("confidence")),
                    premise = cursor.getInt(cursor.getColumnIndexOrThrow("premise")) != 0,
                    sourceLabel = cursor.getString(cursor.getColumnIndexOrThrow("source_label")),
                )
            }
        }
        val edges = mutableListOf<BrainEdge>()
        db.query("edges", null, "book_key=?", arrayOf(bookKey), null, null, "weight DESC").use { cursor ->
            while (cursor.moveToNext()) {
                edges += BrainEdge(
                    firstId = cursor.getString(cursor.getColumnIndexOrThrow("first_id")),
                    secondId = cursor.getString(cursor.getColumnIndexOrThrow("second_id")),
                    weight = cursor.getInt(cursor.getColumnIndexOrThrow("weight")),
                    firstOrdinal = cursor.getInt(cursor.getColumnIndexOrThrow("first_ordinal")),
                    lastOrdinal = cursor.getInt(cursor.getColumnIndexOrThrow("last_ordinal")),
                    heuristic = cursor.getInt(cursor.getColumnIndexOrThrow("heuristic")) != 0,
                )
            }
        }
        return BookBrainData(
            bookKey, fileHash, BookBrain.INDEX_VERSION,
            elements, descriptors, premise, entities, mentions, facts, edges,
            journalOnly = true,
        )
    }

    fun saveExtracted(
        bookKey: String,
        fileHash: String,
        elements: List<IndexedTextElement>,
        locatorJson: Map<Int, String>,
        descriptors: List<ResourceDescriptor>,
        premiseSources: List<PremiseSource>,
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            listOf(
                "elements", "descriptors", "premise_sources", "entities", "aliases",
                "mentions", "facts", "edges",
            ).forEach { table -> db.delete(table, "book_key=?", arrayOf(bookKey)) }
            elements.forEach { element ->
                db.insert("elements", null, ContentValues().apply {
                    put("book_key", bookKey)
                    put("ordinal", element.ordinal)
                    put("resource_index", element.resourceIndex)
                    put("href", element.href)
                    put("chapter", element.chapter)
                    put("text", element.text)
                    element.progression?.let { put("progression", it) }
                    element.totalProgression?.let { put("total_progression", it) }
                    element.cssSelector?.let { put("css_selector", it) }
                    put("role", element.role)
                    put("resource_title", element.resourceTitle)
                    put("rels", element.rels.joinToString("\u001F"))
                    put("section_title", element.sectionTitle)
                    put("scene_index", element.sceneIndex)
                    put("heading_kind", element.headingKind)
                    put("locator_json", locatorJson[element.ordinal].orEmpty())
                })
            }
            descriptors.forEach { descriptor ->
                db.insert("descriptors", null, ContentValues().apply {
                    put("book_key", bookKey)
                    put("resource_index", descriptor.index)
                    put("href", descriptor.href)
                    put("title", descriptor.title)
                    put("rels", descriptor.rels.joinToString("\u001F"))
                    put("chapter", descriptor.chapter)
                })
            }
            premiseSources.filter { it.type != PremiseSourceType.METADATA_TITLE_AUTHOR }
                .forEachIndexed { index, source ->
                    db.insert("premise_sources", null, ContentValues().apply {
                        put("book_key", bookKey)
                        put("source_index", index)
                        put("type", source.type.name)
                        put("label", source.label)
                        put("text", source.text)
                        source.elementOrdinal?.let { put("element_ordinal", it) }
                        put("href", source.href)
                        put("resource_index", source.resourceIndex)
                    })
                }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        setStatus(bookKey, fileHash, "extracted", 45)
    }

    fun saveBrain(data: BookBrainData) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            listOf("entities", "aliases", "mentions", "facts", "edges").forEach { table ->
                db.delete(table, "book_key=?", arrayOf(data.bookKey))
            }
            data.entities.forEach { entity ->
                db.insertOrThrow("entities", null, ContentValues().apply {
                    put("book_key", data.bookKey)
                    put("entity_id", entity.id)
                    put("name", entity.name)
                    put("type", entity.type.name)
                    put("confidence", entity.confidence)
                    put("first_ordinal", entity.firstOrdinal)
                    put("first_start", entity.firstStart)
                    put("hidden", if (entity.hidden) 1 else 0)
                })
                entity.aliases.forEach { alias ->
                    db.insertOrThrow("aliases", null, ContentValues().apply {
                        put("book_key", data.bookKey)
                        put("entity_id", entity.id)
                        put("name", alias.name)
                        put("normalized", alias.normalized)
                        put("first_ordinal", alias.firstOrdinal)
                        put("first_start", alias.firstStart)
                        put("explicit", if (alias.explicit) 1 else 0)
                        put("premise", if (alias.premise) 1 else 0)
                    })
                }
            }
            data.mentions.forEach { mention ->
                db.insertOrThrow("mentions", null, ContentValues().apply {
                    put("book_key", data.bookKey)
                    put("entity_id", mention.entityId)
                    put("alias", mention.alias)
                    put("element_ordinal", mention.elementOrdinal)
                    put("start_offset", mention.start)
                    put("end_offset", mention.end)
                    put("chapter", mention.chapter)
                    put("sentence", mention.sentence)
                    put("score", mention.explanatoryScore)
                    put("premise", if (mention.premise) 1 else 0)
                    put("source_label", mention.sourceLabel)
                })
            }
            data.facts.forEach { fact ->
                db.insertOrThrow("facts", null, ContentValues().apply {
                    put("book_key", data.bookKey)
                    put("subject_id", fact.subjectId)
                    put("kind", fact.kind.name)
                    put("statement", fact.statement)
                    fact.objectId?.let { put("object_id", it) }
                    put("object_text", fact.objectText)
                    put("element_ordinal", fact.elementOrdinal)
                    put("start_offset", fact.start)
                    put("end_offset", fact.end)
                    put("chapter", fact.chapter)
                    put("evidence", fact.evidence)
                    put("confidence", fact.confidence)
                    put("premise", if (fact.premise) 1 else 0)
                    put("source_label", fact.sourceLabel)
                })
            }
            data.edges.forEach { edge ->
                db.insertOrThrow("edges", null, ContentValues().apply {
                    put("book_key", data.bookKey)
                    put("first_id", edge.firstId)
                    put("second_id", edge.secondId)
                    put("weight", edge.weight)
                    put("first_ordinal", edge.firstOrdinal)
                    put("last_ordinal", edge.lastOrdinal)
                    put("heuristic", if (edge.heuristic) 1 else 0)
                })
            }
            setStatus(data.bookKey, data.fileHash, "ready", 100)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun prefixNamespace(bookKey: String): String {
        require(bookKey.matches(Regex("[a-f0-9]{64}")))
        return "prefix:$bookKey:"
    }

    private fun prefixStorageKey(bookKey: String, key: CodexCacheKey): String =
        prefixNamespace(bookKey) + key.fingerprint

    // Read graph rows and their ready marker atomically. The extracted text is
    // supplied by the already validated canonical index, not duplicated on disk.
    override fun load(bookKey: String, key: CodexCacheKey, elements: List<IndexedTextElement>): BookBrainData? {
        if (elements.lastOrNull()?.ordinal != key.lastCompleteOrdinal) return null
        return runCatching {
            val storageKey = prefixStorageKey(bookKey, key)
            val db = writableDatabase
            db.beginTransactionNonExclusive()
            try {
                val marker = status(storageKey)
                if (marker?.first != "ready" || marker.third != key.fingerprint) return@runCatching null
                val result = loadBrain(storageKey, key.fileHash, elements, emptyList(), emptyList())
                    .copy(bookKey = bookKey, journalOnly = key.journalOnly)
                db.execSQL("UPDATE books SET updated_at=? WHERE book_key=?", arrayOf(System.currentTimeMillis(), storageKey))
                db.setTransactionSuccessful()
                result
            } finally { db.endTransaction() }
        }.getOrNull()
    }

    override fun save(key: CodexCacheKey, graph: BookBrainData) {
        if (graph.elements.lastOrNull()?.ordinal != key.lastCompleteOrdinal ||
            graph.fileHash != key.fileHash || graph.indexVersion != key.indexVersion ||
            graph.journalOnly != key.journalOnly) return
        // Cache storage failure must not stop reading or mutate the personal journal.
        runCatching {
            val storageKey = prefixStorageKey(graph.bookKey, key)
            val db = writableDatabase
            db.beginTransaction()
            try {
                saveBrain(graph.copy(bookKey = storageKey, fileHash = key.fingerprint))
                val old = mutableListOf<String>()
                db.query("books", arrayOf("book_key"), "book_key LIKE ?", arrayOf(prefixNamespace(graph.bookKey) + "%"),
                    null, null, "updated_at DESC, book_key DESC").use { cursor ->
                    while (cursor.moveToNext()) old += cursor.getString(0)
                }
                old.drop(CodexCacheKey.RETAIN_PER_BOOK).forEach { deletePrefixRows(db, it) }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
    }

    private fun deletePrefixRows(db: SQLiteDatabase, key: String) {
        listOf("entities", "aliases", "mentions", "facts", "edges", "books").forEach { table ->
            db.delete(table, "book_key=?", arrayOf(key))
        }
    }

    fun clearPrefixes(bookKey: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val keys = mutableListOf<String>()
            db.query("books", arrayOf("book_key"), "book_key LIKE ?", arrayOf(prefixNamespace(bookKey) + "%"),
                null, null, null).use { cursor ->
                while (cursor.moveToNext()) keys += cursor.getString(0)
            }
            keys.forEach { deletePrefixRows(db, it) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun overrides(bookKey: String): List<BrainOverride> {
        val result = mutableListOf<BrainOverride>()
        readableDatabase.query(
            "overrides", null, "book_key=?", arrayOf(bookKey), null, null, "rowid ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += BrainOverride(
                    action = cursor.getString(cursor.getColumnIndexOrThrow("action")),
                    entityId = cursor.getString(cursor.getColumnIndexOrThrow("entity_id")),
                    targetId = cursor.getString(cursor.getColumnIndexOrThrow("target_id")),
                    value = cursor.getString(cursor.getColumnIndexOrThrow("value")),
                )
            }
        }
        return result
    }

    fun addOverride(bookKey: String, override: BrainOverride) {
        writableDatabase.insertWithOnConflict(
            "overrides", null,
            ContentValues().apply {
                put("book_key", bookKey)
                put("action", override.action)
                put("entity_id", override.entityId)
                put("target_id", override.targetId)
                put("value", override.value)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun exportUserOverrides(): org.json.JSONObject {
        val result = org.json.JSONObject()
        readableDatabase.query("overrides", null, null, null, null, null, "rowid ASC").use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(cursor.getColumnIndexOrThrow("book_key"))
                val rows = result.optJSONArray(id) ?: org.json.JSONArray().also { result.put(id, it) }
                rows.put(org.json.JSONObject()
                    .put("action", cursor.getString(cursor.getColumnIndexOrThrow("action")))
                    .put("entityId", cursor.getString(cursor.getColumnIndexOrThrow("entity_id")))
                    .put("targetId", cursor.getString(cursor.getColumnIndexOrThrow("target_id")))
                    .put("value", cursor.getString(cursor.getColumnIndexOrThrow("value"))))
            }
        }
        OverrideBackup.validate(result)
        return result
    }

    /** Overrides are an ordered set of user edits; do not combine incompatible
     * rename/merge/split histories. A local history wins for that book. */
    fun restoreUserOverrides(rows: Map<String, List<BrainOverride>>) {
        if (rows.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((id, edits) in rows) {
                val exists = db.rawQuery("SELECT 1 FROM overrides WHERE book_key=? LIMIT 1", arrayOf(id)).use { it.moveToFirst() }
                if (exists) continue
                for (edit in edits) db.insertOrThrow("overrides", null, ContentValues().apply {
                    put("book_key", id); put("action", edit.action); put("entity_id", edit.entityId)
                    put("target_id", edit.targetId); put("value", edit.value)
                })
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun splitSet(value: String): Set<String> =
        value.split('\u001F').filter { it.isNotBlank() }.toSet()

    private fun android.database.Cursor.nullableString(column: String): String? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getString(index)
    }

    private fun android.database.Cursor.nullableInt(column: String): Int? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getInt(index)
    }

    private fun android.database.Cursor.nullableDouble(column: String): Double? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getDouble(index)
    }
}
