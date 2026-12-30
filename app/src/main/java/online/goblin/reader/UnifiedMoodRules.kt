package online.goblin.reader

import java.util.Locale
import kotlin.random.Random

internal data class UnifiedMoodMatch(val item: LibraryItem, val reason: String, val local: Publication?,
    val catalogue: CatalogueBook?, val availability: String)

internal object UnifiedMoodRules {
    private fun isbn(value: String): String = value.filter { it.isDigit() || it == 'X' || it == 'x' }.uppercase(Locale.ROOT)
        .takeIf { it.length == 10 || it.length == 13 }.orEmpty()
    private fun status(book: CatalogueBook): String = when (book.status.trim().lowercase(Locale.ROOT)) {
        "read", "finished", "completed" -> "finished"
        "reading", "currently reading", "in progress" -> "reading"
        else -> "unread"
    }
    private fun availability(book: CatalogueBook): String = when {
        book.wanted -> "Wishlist · not marked as owned"
        book.formats.isEmpty() -> "In BookGoblin · format unspecified"
        else -> "Owned · " + book.formats.sorted().joinToString(" · ")
    }

    fun suggest(local: List<LibraryItem>, catalogue: List<CatalogueBook>, mood: StoryMood?,
        featuredId: String?, includeFinished: Boolean = false, includeWishlist: Boolean = false,
        surpriseSeed: Int = 0): List<UnifiedMoodMatch> {
        val epubs = local.filterNot { it.book.comic }.distinctBy { it.book.id }
        val byId = epubs.associateBy { it.book.id }
        val byIsbn = epubs.flatMap { item ->
            item.book.identifiers.map(::isbn).filter { it.isNotBlank() }.distinct().map { it to item }
        }.groupBy({ it.first }, { it.second })
        val linked = mutableMapOf<String, MutableList<CatalogueBook>>()
        val remote = mutableListOf<CatalogueBook>()
        for (entry in catalogue.distinctBy { it.id }) {
            if (entry.wanted && !includeWishlist) continue
            val exact = byId[entry.fileId]
            val code = isbn(entry.isbn)
            val match = exact ?: if (entry.fileId.isBlank() && code.isNotBlank()) byIsbn[code]?.singleOrNull() else null
            if (match != null) linked.getOrPut(match.book.id) { mutableListOf() }.add(entry)
            else remote.add(entry)
        }
        val combined = epubs.map { item ->
            val records = linked[item.book.id].orEmpty()
            val genres = (item.genres + records.map { it.genre }.filter { it.isNotBlank() }).distinct()
            val series = item.series.ifBlank { records.firstOrNull { it.series.isNotBlank() }?.series.orEmpty() }
            val combinedStatus = when {
                item.status == "finished" || records.any { !it.wanted && status(it) == "finished" } -> "finished"
                item.status == "reading" || records.any { !it.wanted && status(it) == "reading" } -> "reading"
                else -> item.status
            }
            item.copy(data = (item.data ?: LibraryBookData(item.book.id)).copy(genres = genres,
                series = series, status = combinedStatus))
        }.toMutableList()
        val remoteById = remote.associateBy { "catalogue:" + it.id }
        for ((id, entry) in remoteById) {
            combined += LibraryItem(Publication(id, entry.title, emptyList(), entry.author,
                genres = listOf(entry.genre).filter { it.isNotBlank() }, series = entry.series),
                LibraryBookData(id, status = if (entry.wanted) "unread" else status(entry)), null, 0L, 0L)
        }
        // A surprise is deliberately independent of genre tags and only selects unread books.
        // Shuffle once per explicit request; the seed keeps the result stable across recomposition.
        val suggestions = if (mood == null) {
            combined.filter { it.status == "unread" }
                .shuffled(Random(surpriseSeed))
                .sortedBy { it.book.id == featuredId }
                .take(3)
                .map { StoryMoodMatch(it, "An unread pick from your collection") }
        } else StoryMoodRules.suggest(combined, mood, featuredId, includeFinished)
        return suggestions.map { match ->
            val original = byId[match.item.book.id]
            val remoteBook = remoteById[match.item.book.id]
            val ready = original?.let { it.book.copy(title = it.title, author = it.author) }
            UnifiedMoodMatch(match.item, match.reason, ready, remoteBook,
                if (ready != null) "Ready to read · local EPUB" else remoteBook?.let(::availability).orEmpty())
        }
    }
}
