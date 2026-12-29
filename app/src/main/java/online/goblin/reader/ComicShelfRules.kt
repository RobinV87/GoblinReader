package online.goblin.reader

/** Local collection rules; explicit metadata and user edits override filename guesses. */
internal object ComicShelfRules {
    private const val UNGROUPED = "Standalone / ungrouped"
    private val suffix = Regex("""(?:\s*\([^()]*\)|\s*\[[^\[\]]*\])+$""")
    private val year = Regex("""\((19\d{2}|20\d{2})\)""")
    private val explicit = Regex("""^(.+?)\s+(?:#\s*|issue\s+)(\d{1,5}(?:\.\d+)?)$""", RegexOption.IGNORE_CASE)
    private val padded = Regex("""^(.+?)\s+(0\d{1,4}(?:\.\d+)?)$""")
    data class Guess(val series: String, val number: Double, val year: String?)

    fun infer(title: String): Guess? {
        val stem = title.trim().replace(Regex("""\.(cbz|cbr)$""", RegexOption.IGNORE_CASE), "")
        val clean = stem.replace(suffix, "").trim()
        val match = explicit.matchEntire(clean) ?: padded.matchEntire(clean) ?: return null
        val series = match.groupValues[1].trim().trimEnd('-', '_', ':').trim()
        val number = match.groupValues[2].toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..100000.0 } ?: return null
        if (series.isBlank() || series.length > 200) return null
        return Guess(series, number, year.find(stem.substring(clean.length))?.groupValues?.get(1))
    }

    fun series(book: Publication, data: LibraryBookData?): String =
        data?.series ?: book.series.ifBlank { infer(data?.title ?: book.title)?.series.orEmpty() }

    fun number(book: Publication, data: LibraryBookData?): Double? {
        if (data?.seriesNumberSet == true) return data.seriesNumber
        book.seriesNumber?.let { return it }
        val guess = infer(data?.title ?: book.title) ?: return null
        return guess.number.takeIf { LibraryRules.key(guess.series) == LibraryRules.key(series(book, data)) }
    }

    private fun groupLabel(item: LibraryItem): String {
        if (item.series.isBlank()) return UNGROUPED
        val volume = item.book.comicVolume
        val inferredYear = if (item.book.series.isBlank() && item.data?.series == null) infer(item.title)?.year else null
        val run = when {
            volume != null -> " · Vol. $volume"
            inferredYear != null -> " · $inferredYear"
            else -> ""
        }
        val name = if (LibraryRules.key(item.series) == LibraryRules.key(UNGROUPED)) item.series + " (series)" else item.series
        return name + run
    }

    fun groups(items: List<LibraryItem>): Map<String, List<LibraryItem>> =
        items.filter { it.book.comic }.groupBy { LibraryRules.key(groupLabel(it)) }.values
            .sortedBy { LibraryRules.key(groupLabel(it.first())) }
            .associate { groupLabel(it.first()) to order(it) }

    fun order(items: List<LibraryItem>, ascending: Boolean = true): List<LibraryItem> {
        val byNumber = compareBy<LibraryItem> { it.number ?: Double.POSITIVE_INFINITY }
        val comparator = if (ascending) byNumber else byNumber.reversed()
        return items.sortedWith(compareBy<LibraryItem> { it.number == null }
            .then(comparator).thenBy { ComicArchive.orderKey(it.title) }.thenBy { it.book.id })
    }

    fun resume(items: List<LibraryItem>): LibraryItem? =
        items.filter { it.book.comic && it.status == "reading" }.maxByOrNull { it.recent }
            ?: order(items.filter { it.book.comic && it.status == "unread" }).firstOrNull()

    fun next(items: List<LibraryItem>, currentId: String): LibraryItem? {
        val current = items.firstOrNull { it.book.id == currentId && it.book.comic } ?: return null
        val number = current.number ?: return null
        if (current.series.isBlank()) return null
        val siblings = items.filter { it.book.comic && it.series.isNotBlank() &&
            LibraryRules.key(groupLabel(it)) == LibraryRules.key(groupLabel(current)) }
        if (siblings.count { it.number == number } != 1) return null
        val nextNumber = siblings.mapNotNull { it.number }.filter { it > number }.minOrNull() ?: return null
        return siblings.singleOrNull { it.number == nextNumber }
    }
}
