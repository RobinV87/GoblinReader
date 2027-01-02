package com.goblinengine.android.catalogue

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.goblinengine.android.DatabaseOptions
import com.goblinengine.android.DatabaseSchema
import com.goblinengine.android.GoblinDatabase
import com.goblinengine.catalogue.*
import java.io.Closeable

/** Separate app-private, disposable metadata database. Use one owner per
 * database, off the UI thread. No credentials, file bytes or progress
 * records; the consumer's existing library and reading stores are unchanged. */
class AtlasCatalogueStore(context: Context, name: String = "goblin-atlas-v1.db") : Closeable {
    private val owner = GoblinDatabase(context, DatabaseOptions(name, AtlasLimits.VERSION), object : DatabaseSchema {
        override fun create(db: SQLiteDatabase) {
            db.execSQL("""CREATE TABLE atlas_scopes (
                id TEXT PRIMARY KEY NOT NULL, provider TEXT NOT NULL,
                revision INTEGER NOT NULL CHECK(revision > 0),
                scanned_at INTEGER NOT NULL CHECK(scanned_at >= 0))""")
            db.execSQL("""CREATE TABLE atlas_items (
                scope_id TEXT NOT NULL REFERENCES atlas_scopes(id) ON DELETE CASCADE,
                source_key TEXT NOT NULL, media TEXT NOT NULL,
                title TEXT NOT NULL, author TEXT NOT NULL, series TEXT NOT NULL,
                issue TEXT NOT NULL, publisher TEXT NOT NULL, year INTEGER,
                pages INTEGER, file_bytes INTEGER, content_id TEXT, remote_revision TEXT,
                stream INTEGER NOT NULL CHECK(stream IN (0,1)),
                on_demand INTEGER NOT NULL CHECK(on_demand IN (0,1)),
                download INTEGER NOT NULL CHECK(download IN (0,1)),
                present INTEGER NOT NULL CHECK(present IN (0,1)),
                last_seen INTEGER NOT NULL CHECK(last_seen >= 0),
                PRIMARY KEY(scope_id, source_key))""")
        }
        override fun upgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
            error("Unsupported Atlas catalogue migration")
    })

    private fun Cursor.text(name: String): String = getString(getColumnIndexOrThrow(name))
    private fun Cursor.long(name: String): Long = getLong(getColumnIndexOrThrow(name))
    private fun Cursor.optionalText(name: String): String? =
        getColumnIndexOrThrow(name).let { if (isNull(it)) null else getString(it) }
    private fun Cursor.optionalLong(name: String): Long? =
        getColumnIndexOrThrow(name).let { if (isNull(it)) null else getLong(it) }
    private fun Cursor.optionalInt(name: String): Int? =
        optionalLong(name)?.let { require(it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()); it.toInt() }
    private fun Cursor.flag(name: String): Boolean =
        long(name).let { require(it == 0L || it == 1L); it == 1L }

    private fun scopes(db: SQLiteDatabase): List<AtlasScope> =
        db.query("atlas_scopes", arrayOf("id", "provider"), null, null, null, null, "id",
            (AtlasLimits.MAX_SCOPES + 1).toString()).use { c ->
            require(c.count <= AtlasLimits.MAX_SCOPES)
            buildList { while (c.moveToNext()) add(AtlasScope(c.text("id"), AtlasProvider.valueOf(c.text("provider")))) }
        }

    private fun snapshot(db: SQLiteDatabase, scope: AtlasScope): AtlasSnapshot {
        val header = db.query("atlas_scopes", null, "id=?", arrayOf(scope.id), null, null, null).use { c ->
            if (!c.moveToFirst()) null else {
                require(c.text("provider") == scope.provider.name) { "Catalogue scope provider changed" }
                c.long("revision") to c.long("scanned_at")
            }
        } ?: return AtlasSnapshot(scope)
        val entries = db.query("atlas_items", null, "scope_id=?", arrayOf(scope.id), null, null, "source_key",
            (AtlasLimits.MAX_ITEMS + 1).toString()).use { c ->
            require(c.count <= AtlasLimits.MAX_ITEMS)
            buildList {
                while (c.moveToNext()) {
                    val item = AtlasItem(AtlasRef(scope, c.text("source_key")), AtlasMedia.valueOf(c.text("media")),
                        AtlasMetadata(c.text("title"), c.text("author"), c.text("series"), c.text("issue"),
                            c.text("publisher"), c.optionalInt("year"), c.optionalInt("pages"), c.optionalLong("file_bytes")),
                        AtlasCapabilities(c.flag("stream"), c.flag("on_demand"), c.flag("download")),
                        c.optionalText("content_id"), c.optionalText("remote_revision"))
                    add(AtlasEntry(item, c.flag("present"), c.long("last_seen")))
                }
            }
        }
        return AtlasSnapshot(scope, header.first, header.second, entries)
    }

    fun scopes(): List<AtlasScope> = owner.read { scopes(it) }

    fun read(scope: AtlasScope): AtlasSnapshot = owner.transaction { snapshot(it, scope) }

    /** Commit only a complete scan. Generation compare-and-set, global caps,
     * and all rows are checked in the same SQLite transaction. */
    fun refresh(scope: AtlasScope, expectedRevision: Long, observedAtMillis: Long,
                discovered: List<AtlasItem>): AtlasSnapshot = owner.transaction { db ->
        val old = snapshot(db, scope)
        val next = AtlasRules.refresh(old, expectedRevision, observedAtMillis, discovered)
        val allScopes = scopes(db)
        require(old.revision != 0L || allScopes.size < AtlasLimits.MAX_SCOPES) { "Catalogue scope limit reached" }
        val otherCount = db.rawQuery("SELECT COUNT(*) FROM atlas_items WHERE scope_id != ?", arrayOf(scope.id)).use { c ->
            check(c.moveToFirst()); c.getLong(0)
        }
        require(otherCount + next.entries.size <= AtlasLimits.MAX_ITEMS) { "Total catalogue limit reached" }
        val header = ContentValues().apply {
            put("id", scope.id); put("provider", scope.provider.name)
            put("revision", next.revision); put("scanned_at", observedAtMillis)
        }
        if (old.revision == 0L) db.insertOrThrow("atlas_scopes", null, header)
        else check(db.update("atlas_scopes", header, "id=?", arrayOf(scope.id)) == 1)
        db.delete("atlas_items", "scope_id=?", arrayOf(scope.id))
        for (entry in next.entries) {
            val item = entry.item
            val m = item.metadata
            db.insertOrThrow("atlas_items", null, ContentValues().apply {
                put("scope_id", scope.id); put("source_key", item.ref.key); put("media", item.media.name)
                put("title", m.title); put("author", m.author); put("series", m.series)
                put("issue", m.issue); put("publisher", m.publisher)
                put("year", m.year); put("pages", m.pageCount); put("file_bytes", m.fileBytes)
                put("content_id", item.verifiedContentId); put("remote_revision", item.remoteRevision)
                put("stream", if (item.capabilities.stream) 1 else 0)
                put("on_demand", if (item.capabilities.openOnDemand) 1 else 0)
                put("download", if (item.capabilities.download) 1 else 0)
                put("present", if (entry.presentAtLastScan) 1 else 0); put("last_seen", entry.lastSeenMillis)
            })
        }
        next
    }

    override fun close() = owner.close()
}
