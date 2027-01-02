package online.goblin.reader

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.SystemClock
import com.goblinengine.comic.ComicEdition
import com.goblinengine.comic.ComicInfoMetadata
import com.goblinengine.comic.ComicMetadata
import com.goblinengine.comic.ComicReadingSession
import com.goblinengine.comic.ComicSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile

/** Stable provisional identity. Local files and remote chapters remain separate
 * until an explicit, verified link exists. Never match on titles or page counts. */
internal object ComicEventIdentity {
    fun edition(sourceId: String, remote: Boolean, pages: Int): ComicEdition {
        require(sourceId.matches(Regex("[a-f0-9]{64}")))
        val source = if (remote) "kavita" else "local"
        fun key(kind: String) = UUID.nameUUIDFromBytes(
            "goblinhoard:v1:$kind:$source:$sourceId".toByteArray(Charsets.UTF_8)).toString()
        return ComicEdition(key("edition:$pages"), key("issue"), pages)
    }
}

/** App-private, append-only comic history. Existing EPUB and comic resume
 * preferences are not rewritten. Future sync must export these stable IDs. */
internal class ComicEventStore(context: Context, databaseName: String = "comic-events-v1.db") : SQLiteOpenHelper(
    context.applicationContext, databaseName, null, 1
) {
    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE editions (id TEXT PRIMARY KEY NOT NULL, issue_id TEXT NOT NULL, source_id TEXT NOT NULL, remote INTEGER NOT NULL, pages INTEGER NOT NULL, metadata TEXT NOT NULL)")
        db.execSQL("CREATE TABLE sessions (id TEXT PRIMARY KEY NOT NULL, edition_id TEXT NOT NULL REFERENCES editions(id), started INTEGER NOT NULL, ended INTEGER NOT NULL, active INTEGER NOT NULL, viewed TEXT NOT NULL, completed INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX comic_sessions_edition ON sessions(edition_id)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("Unsupported comic history migration")
    }

    private fun metadata(book: Publication, file: File?): String {
        fun clean(value: String, max: Int) = value.map { if (it.isISOControl()) ' ' else it }
            .joinToString("").trim().take(max)
        val parsed = if (file == null) null else runCatching {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry("ComicInfo.xml") ?: return@use null
                val out = ByteArrayOutputStream()
                zip.getInputStream(entry).use { Books.copyBounded(it, out, 2L * 1024 * 1024) }
                ComicInfoMetadata.parse(out.toByteArray())
            }
        }.getOrNull()
        val m = (parsed ?: ComicMetadata()).let {
            it.copy(title = it.title.ifBlank { clean(book.title, 500) },
                series = it.series.ifBlank { clean(book.series, 200) },
                issueNumber = it.issueNumber.ifBlank { book.seriesNumber?.toString().orEmpty() },
                writer = it.writer.ifBlank { clean(book.author, 500) },
                volume = it.volume ?: book.comicVolume)
        }
        return JSONObject().put("title", m.title).put("series", m.series)
            .put("number", m.issueNumber).put("volume", m.volume ?: JSONObject.NULL)
            .put("year", m.year ?: JSONObject.NULL).put("publisher", m.publisher)
            .put("imprint", m.imprint).put("writer", m.writer)
            .put("characters", JSONArray(m.characters))
            .put("declaredPages", m.declaredPages ?: JSONObject.NULL).toString()
    }

    fun record(book: Publication, file: File?, remote: Boolean, row: ComicReadingSession) {
        require(row.edition == ComicEventIdentity.edition(book.id, remote, book.spine.size))
        if (!remote) ComicSource.Local(book.id)
        val db = writableDatabase
        db.beginTransaction()
        try {
            val edition = row.edition
            // An existing edition is immutable as to source and page order.
            val exists = db.query("editions", arrayOf("issue_id", "source_id", "remote", "pages"),
                "id=?", arrayOf(edition.id), null, null, null).use { c ->
                if (!c.moveToFirst()) false else {
                    check(c.getString(0) == edition.issueId && c.getString(1) == book.id &&
                        c.getInt(2) == (if (remote) 1 else 0))
                    check(c.getInt(3) == edition.pageCount)
                    true
                }
            }
            if (!exists) db.insertOrThrow("editions", null, ContentValues().apply {
                put("id", edition.id); put("issue_id", edition.issueId); put("source_id", book.id)
                put("remote", if (remote) 1 else 0); put("pages", edition.pageCount)
                put("metadata", metadata(book, file))
            })
            val viewed = JSONArray(row.viewedPages.sorted()).toString()
            // Repeat saves of the same stable event must never add a second row.
            val existing = db.query("sessions", arrayOf("edition_id", "started", "ended", "active", "viewed"),
                "id=?", arrayOf(row.id), null, null, null).use { c ->
                if (!c.moveToFirst()) false else {
                    check(c.getString(0) == edition.id && c.getLong(1) == row.startedAtMillis &&
                        c.getLong(2) == row.endedAtMillis && c.getLong(3) == row.activeMillis &&
                        c.getString(4) == viewed) { "Conflicting comic session" }
                    true
                }
            }
            if (!existing) {
                val coverage = row.viewedPages.toMutableSet()
                // Completion requires actual observed coverage, not just jumping
                // to the last page. Do not mix page indexes between editions.
                if (edition.pageCount - 1 in coverage && coverage.size < edition.pageCount) {
                    db.query("sessions", arrayOf("viewed"), "edition_id=?", arrayOf(edition.id),
                        null, null, null).use { c ->
                        while (coverage.size < edition.pageCount && c.moveToNext()) {
                            val pages = JSONArray(c.getString(0))
                            require(pages.length() <= edition.pageCount)
                            for (i in 0 until pages.length()) {
                                val page = pages.getInt(i)
                                require(page in 0 until edition.pageCount)
                                coverage.add(page)
                            }
                        }
                    }
                }
                val completed = edition.pageCount - 1 in row.viewedPages && coverage.size == edition.pageCount
                db.insertOrThrow("sessions", null, ContentValues().apply {
                    put("id", row.id); put("edition_id", edition.id)
                    put("started", row.startedAtMillis); put("ended", row.endedAtMillis)
                    put("active", row.activeMillis); put("viewed", viewed); put("completed", if (completed) 1 else 0)
                })
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** Read-only bounded aggregate. No titles, identifiers, page indexes or
     * account information are returned to the companion. Reread pages count
     * as new activity only when recorded in a distinct session. */
    fun summary(): ComicHistorySummary {
        val db = readableDatabase
        var sessions = 0L
        var pages = 0L
        val issues = hashSetOf<String>()
        val finished = hashSetOf<String>()
        db.rawQuery("SELECT e.issue_id, e.pages, s.viewed, s.completed FROM sessions s JOIN editions e ON e.id=s.edition_id LIMIT 50001", null).use { c ->
            while (c.moveToNext()) {
                require(++sessions <= 50000) { "Comic history exceeds summary budget" }
                val id = c.getString(0)
                val count = c.getInt(1)
                require(count in 1..10000)
                val raw = c.getString(2)
                require(raw.length <= 60001)
                val viewed = JSONArray(raw)
                require(viewed.length() in 1..count)
                val unique = hashSetOf<Int>()
                for (i in 0 until viewed.length()) {
                    val page = viewed.getInt(i)
                    require(page in 0 until count && unique.add(page))
                }
                pages += unique.size
                require(pages <= 2_000_000L) { "Comic history exceeds summary budget" }
                issues.add(id)
                if (c.getInt(3) == 1) finished.add(id)
            }
        }
        return ComicHistorySummary(sessions, pages, issues.size.toLong(), finished.size.toLong())
    }

    companion object {
        // Serialized IO survives leaving the composable but not a killed process.
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val lock = Any()
        fun enqueue(context: Context, book: Publication, file: File?, remote: Boolean, event: ComicReadingSession) {
            val app = context.applicationContext
            scope.launch {
                try {
                    synchronized(lock) {
                        // SQLiteOpenHelper is not AutoCloseable on Android 8.
                        val store = ComicEventStore(app)
                        try { store.record(book, file, remote, event) }
                        finally { store.close() }
                    }
                } catch (_: Exception) {
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(app, "Comic history could not be saved; reading position is unchanged.", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }
}

/** Main-thread foreground session accumulator. No prefetch or thumbnail calls.
 * Elapsed time is an idle-capped estimate, not eye tracking. */
internal class ComicEventTracker(
    private val edition: ComicEdition,
    private val persist: (ComicReadingSession) -> Unit,
    private val wall: () -> Long = System::currentTimeMillis,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
) {
    private val pages = linkedSetOf<Int>()
    private val clock = ReadingClock()
    private var started = 0L
    private var active = 0L
    private var event: String? = null

    fun viewed(indices: List<Int>) {
        val valid = indices.filter { it in 0 until edition.pageCount }
        if (valid.isEmpty()) return
        val now = elapsed()
        if (event == null) {
            event = UUID.randomUUID().toString()
            started = (wall() - ComicVisibilityRules.DWELL_MS).coerceAtLeast(0)
            active = ComicVisibilityRules.DWELL_MS
            clock.begin(now)
        } else active += clock.activity(now)
        pages.addAll(valid)
    }

    fun finish() {
        val id = event ?: return
        val end = wall().coerceAtLeast(started)
        val duration = (active + clock.finish(elapsed())).coerceIn(0L, end - started)
        val row = ComicReadingSession(id, edition, started, end, duration, pages.sorted())
        event = null; pages.clear(); active = 0
        persist(row)
    }
}

internal object ComicVisibilityRules {
    const val DWELL_MS = 750L
    fun visible(offset: Int, size: Int, start: Int, end: Int): Boolean {
        if (size <= 0 || end <= start) return false
        val overlap = (minOf(offset.toLong() + size, end.toLong()) - maxOf(offset.toLong(), start.toLong())).coerceAtLeast(0)
        return overlap * 2 >= minOf(size.toLong(), end.toLong() - start)
    }
}
