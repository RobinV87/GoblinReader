package online.goblin.reader

import com.goblinengine.catalogue.*
import org.json.JSONArray
import org.json.JSONObject

/** The real transport uses the same authenticated, redirect-rejecting and
 * bounded JSON client as the existing browser. No publication reads. */
internal interface KavitaAtlasTransport {
    fun libraries(): JSONArray
    fun series(page: Int, size: Int): Pair<JSONArray, String>
    fun volumes(seriesId: Int): JSONArray
}

internal class KavitaReaderAtlasTransport(private val api: KavitaClient) : KavitaAtlasTransport {
    override fun libraries() = api.libraries()
    override fun series(page: Int, size: Int) = api.catalogueSeriesPage(page, size)
    override fun volumes(seriesId: Int) = api.volumes(seriesId)
}

internal object KavitaAtlasParsing {
    fun int(row: JSONObject, field: String): Int {
        val value = row.get(field)
        require(value is Int) { "Invalid Kavita numeric field" }
        return value
    }
    fun optionalInt(row: JSONObject, field: String): Int? =
        if (row.isNull(field)) null else int(row, field)
    fun label(row: JSONObject, field: String, max: Int): String {
        if (row.isNull(field)) return ""
        val value = row.get(field)
        require(value is String)
        return value.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().take(max)
    }
    fun rows(array: JSONArray): List<JSONObject> {
        require(array.length() <= AtlasLimits.MAX_ITEMS)
        return (0 until array.length()).map(array::getJSONObject)
    }
    /** Upstream Pagination header uses CurrentPage, ItemsPerPage, TotalItems,
     * TotalPages, serialized as camelCase on recent servers. */
    fun total(header: String, page: Int, size: Int, count: Int): Int {
        require(header.length in 2..2048)
        val raw = JSONObject(header)
        fun field(name: String): Int {
            val keys = raw.keys().asSequence().filter { it.equals(name, true) }.toList()
            require(keys.size == 1)
            return int(raw, keys.single())
        }
        val total = field("totalItems")
        require(total in 0..AtlasLimits.MAX_ITEMS && field("currentPage") == page &&
            field("itemsPerPage") == size)
        val expectedPages = (total + size - 1) / size
        require(field("totalPages") == expectedPages || (total == 0 && field("totalPages") == 1))
        require(count == (total - (page - 1) * size).coerceIn(0, size))
        return total
    }

    fun chapters(volumes: JSONArray, seriesFormat: Int?): List<KavitaIndexChapter> {
        val seenVolumes = hashSetOf<Int>()
        val seenChapters = hashSetOf<Int>()
        return buildList {
            for (volume in rows(volumes)) {
                val volumeId = int(volume,"id")
                require(volumeId > 0 && seenVolumes.add(volumeId))
                for (chapter in rows(volume.getJSONArray("chapters"))) {
                    val id = int(chapter,"id")
                    require(id > 0 && seenChapters.add(id))
                    require(optionalInt(chapter,"volumeId")?.let { it == volumeId } != false)
                    val format = optionalInt(chapter,"format") ?: seriesFormat
                    val kind = when (format) {
                        0,1 -> KavitaIndexKind.COMIC
                        3 -> KavitaIndexKind.BOOK
                        else -> KavitaIndexKind.UNSUPPORTED
                    }
                    val issue = label(chapter,"range",100).ifBlank { label(chapter,"number",100) }
                    val title = label(chapter,"titleName",500).ifBlank { label(chapter,"title",500) }
                        .ifBlank { issue }.ifBlank { "Chapter $id" }
                    val pages = optionalInt(chapter,"pages")?.also { require(it in 0..1_000_000) }?.takeIf { it > 0 }
                    add(KavitaIndexChapter(id,kind,title,issue=issue,pages=pages,
                        streamCandidate=kind == KavitaIndexKind.COMIC,downloadable=kind != KavitaIndexKind.UNSUPPORTED))
                    require(size <= AtlasLimits.MAX_ITEMS)
                }
            }
        }
    }
}

internal class KavitaReaderAtlasFeed(private val transport: KavitaAtlasTransport,
                                    private val checkActive: () -> Unit = {}) : KavitaIndexFeed {
    private data class Series(val library: Int, val row: KavitaIndexSeries, val format: Int?)
    private val libraries by lazy {
        checkActive()
        KavitaAtlasParsing.rows(transport.libraries()).map { KavitaIndexLibrary(KavitaAtlasParsing.int(it,"id")) }
            .also { require(it.map { row -> row.id }.toSet().size == it.size) }
    }
    // /Series/v2 covers all accessible libraries. Collect verified pages once,
    // then expose per-library slices to the shared Engine traversal.
    private val seriesByLibrary by lazy {
        val result = ArrayList<Series>()
        val seen = hashSetOf<Int>()
        val allowed = libraries.map { it.id }.toSet()
        var page = 1
        var total: Int? = null
        do {
            checkActive()
            val (array,header) = transport.series(page, KavitaAtlasIndex.PAGE_SIZE)
            val rows = KavitaAtlasParsing.rows(array)
            val count = KavitaAtlasParsing.total(header,page,KavitaAtlasIndex.PAGE_SIZE,rows.size)
            require(total == null || total == count) { "Kavita series count changed during scan" }
            total = count
            for (row in rows) {
                val id = KavitaAtlasParsing.int(row,"id")
                val library = KavitaAtlasParsing.int(row,"libraryId")
                require(library in allowed && seen.add(id))
                val title = KavitaAtlasParsing.label(row,"name",200).ifBlank { "Series $id" }
                result.add(Series(library,KavitaIndexSeries(id,title),KavitaAtlasParsing.optionalInt(row,"format")))
            }
            page++
        } while (result.size < requireNotNull(total))
        result.groupBy { it.library }
    }
    private var chapterCache: Pair<Int,List<KavitaIndexChapter>>? = null
    private fun <T> page(rows: List<T>,offset: Int,limit: Int): KavitaIndexPage<T> {
        require(offset in 0..rows.size && limit in 1..KavitaAtlasIndex.PAGE_SIZE)
        return KavitaIndexPage(offset,rows.size,rows.subList(offset,minOf(rows.size,offset+limit)).toList())
    }
    override fun libraries(offset: Int,limit: Int) = page(libraries,offset,limit)
    override fun series(libraryId: Int,offset: Int,limit: Int) =
        page(seriesByLibrary[libraryId].orEmpty().map { it.row },offset,limit)
    override fun chapters(seriesId: Int,offset: Int,limit: Int): KavitaIndexPage<KavitaIndexChapter> {
        checkActive()
        val current = chapterCache?.takeIf { it.first == seriesId } ?: run {
            val series = seriesByLibrary.values.asSequence().flatten().first { it.row.id == seriesId }
            // Avoid volume requests for non-comic and unknown series formats.
            val rows = if (series.format in listOf(0,1)) KavitaAtlasParsing.chapters(transport.volumes(seriesId),series.format)
                else emptyList()
            (seriesId to rows).also { chapterCache = it }
        }
        return page(current.second,offset,limit)
    }
}
