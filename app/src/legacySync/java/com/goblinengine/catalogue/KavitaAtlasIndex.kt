package com.goblinengine.catalogue

import java.security.MessageDigest

/** Read-only transport contract. Adapters must prove the total or exhaust a
 * documented unpaginated endpoint before returning a page. An absent total,
 * partial response or malformed record is an error, not an empty catalogue. */
data class KavitaIndexPage<T>(val offset: Int, val total: Int, val rows: List<T>)
data class KavitaIndexLibrary(val id: Int) { init { require(id > 0) } }
data class KavitaIndexSeries(val id: Int, val title: String) {
    init { require(id > 0 && title.isNotBlank() && AtlasLimits.text(title, 200)) }
}
enum class KavitaIndexKind { COMIC, BOOK, UNSUPPORTED }
data class KavitaIndexChapter(
    val id: Int, val kind: KavitaIndexKind, val title: String,
    val issue: String = "", val author: String = "", val publisher: String = "",
    val year: Int? = null, val pages: Int? = null, val bytes: Long? = null,
    val streamCandidate: Boolean = false, val downloadable: Boolean = false,
    val remoteRevision: String? = null
) {
    init {
        require(id > 0)
        AtlasMetadata(title, author, "", issue, publisher, year, pages, bytes)
        require(remoteRevision == null || AtlasLimits.digest(remoteRevision))
        require(!streamCandidate || kind == KavitaIndexKind.COMIC)
    }
}

/** No archive, image, write-progress or credential methods are exposed here.
 * Implementations use the consumer's existing authenticated connection. */
interface KavitaIndexFeed {
    fun libraries(offset: Int, limit: Int): KavitaIndexPage<KavitaIndexLibrary>
    fun series(libraryId: Int, offset: Int, limit: Int): KavitaIndexPage<KavitaIndexSeries>
    fun chapters(seriesId: Int, offset: Int, limit: Int): KavitaIndexPage<KavitaIndexChapter>
}

/** Routing is separate from cached descriptive metadata. Keep it private and
 * bind it to the same configured scope before any read/download action. */
data class KavitaIndexRoute(val ref: AtlasRef, val chapterId: Int, val seriesId: Int, val libraryId: Int) {
    init {
        require(ref.scope.provider == AtlasProvider.KAVITA && chapterId > 0 && seriesId > 0 && libraryId > 0)
        require(ref == KavitaAtlasIndex.reference(ref.scope, chapterId))
    }
}
data class KavitaIndexResult(val scope: AtlasScope, val items: List<AtlasItem>,
                             val routes: List<KavitaIndexRoute>, val requests: Int) {
    init {
        require(scope.provider == AtlasProvider.KAVITA)
        require(items.size <= AtlasLimits.MAX_ITEMS && items.size == routes.size)
        require(items.all { it.ref.scope == scope } && routes.all { it.ref.scope == scope })
        require(items.map { it.ref }.toSet().size == items.size)
        require(routes.map { it.ref }.toSet() == items.map { it.ref }.toSet())
    }
    fun refresh(previous: AtlasSnapshot, expectedRevision: Long, observedAtMillis: Long): AtlasSnapshot {
        require(previous.scope == scope)
        return AtlasRules.refresh(previous, expectedRevision, observedAtMillis, items)
    }
}

object KavitaAtlasIndex {
    const val PAGE_SIZE = 200
    const val MAX_REQUESTS = 20_000
    private const val MAX_RAW_ROWS = 100_000

    /** Stable within a configured scope; independent of titles, URL and secrets.
     * This is a catalogue source key, not the current Reader stream identity
     * or a verified file digest. Never transfer existing progress by this key. */
    fun reference(scope: AtlasScope, chapterId: Int): AtlasRef {
        require(scope.provider == AtlasProvider.KAVITA && chapterId > 0)
        val raw = "goblinatlas:kavita:v1:" + scope.id + ":" + chapterId
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return AtlasRef(scope, digest)
    }

    /** Explicit foreground scan. No result is returned until every selected
     * endpoint has been traversed completely. Any failure leaves the existing
     * store untouched. Scope covers the whole authenticated catalogue; media
     * filtering must be a stable policy per scope or be handled in the UI. */
    fun scan(scope: AtlasScope, feed: KavitaIndexFeed,
             media: Set<AtlasMedia> = setOf(AtlasMedia.COMIC),
             requestLimit: Int = MAX_REQUESTS,
             checkActive: () -> Unit = {}): KavitaIndexResult {
        require(scope.provider == AtlasProvider.KAVITA && media.isNotEmpty())
        require(requestLimit in 1..MAX_REQUESTS)
        var requests = 0
        var rawRows = 0
        fun <T> all(fetch: (Int, Int) -> KavitaIndexPage<T>, id: (T) -> Int): List<T> {
            val result = ArrayList<T>()
            val seen = hashSetOf<Int>()
            var total: Int? = null
            do {
                checkActive()
                require(++requests <= requestLimit) { "Kavita scan request limit reached" }
                val offset = result.size
                val page = fetch(offset, PAGE_SIZE)
                checkActive()
                require(page.offset == offset && page.total in 0..AtlasLimits.MAX_ITEMS) { "Invalid Kavita page" }
                require(total == null || total == page.total) { "Kavita catalogue changed during scan" }
                total = page.total
                require(page.rows.size <= PAGE_SIZE && offset + page.rows.size <= page.total)
                require(page.rows.isNotEmpty() || offset == page.total) { "Incomplete Kavita response" }
                require(page.rows.all { seen.add(id(it)) }) { "Duplicate Kavita page entries" }
                rawRows += page.rows.size
                require(rawRows <= MAX_RAW_ROWS) { "Kavita scan row limit reached" }
                result.addAll(page.rows)
            } while (result.size < requireNotNull(total))
            return result
        }
        val items = ArrayList<AtlasItem>()
        val routes = ArrayList<KavitaIndexRoute>()
        val seriesSeen = hashSetOf<Int>()
        val chaptersSeen = hashSetOf<Int>()
        for (library in all(feed::libraries) { it.id }) {
            for (series in all({ offset, limit -> feed.series(library.id, offset, limit) }) { it.id }) {
                require(seriesSeen.add(series.id)) { "Series appears in multiple libraries" }
                for (chapter in all({ offset, limit -> feed.chapters(series.id, offset, limit) }) { it.id }) {
                    checkActive()
                    require(chaptersSeen.add(chapter.id)) { "Chapter appears in multiple series" }
                    val kind = when (chapter.kind) {
                        KavitaIndexKind.COMIC -> AtlasMedia.COMIC
                        KavitaIndexKind.BOOK -> AtlasMedia.BOOK
                        KavitaIndexKind.UNSUPPORTED -> continue
                    }
                    if (kind !in media) continue
                    val ref = reference(scope, chapter.id)
                    // Candidate capability is advisory. Reader must validate
                    // authenticated chapter-info before streaming or downloading.
                    val canStream = kind == AtlasMedia.COMIC && chapter.streamCandidate &&
                        (chapter.pages == null || chapter.pages in 1..10_000)
                    items.add(AtlasItem(ref, kind, AtlasMetadata(chapter.title, chapter.author,
                        series.title, chapter.issue, chapter.publisher, chapter.year, chapter.pages, chapter.bytes),
                        AtlasCapabilities(stream=canStream, download=chapter.downloadable),
                        remoteRevision=chapter.remoteRevision))
                    routes.add(KavitaIndexRoute(ref, chapter.id, series.id, library.id))
                    require(items.size <= AtlasLimits.MAX_ITEMS) { "Kavita catalogue limit reached" }
                }
            }
        }
        checkActive()
        return KavitaIndexResult(scope, items.toList(), routes.toList(), requests)
    }
}
