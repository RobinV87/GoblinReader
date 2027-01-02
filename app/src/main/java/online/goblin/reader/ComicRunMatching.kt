package online.goblin.reader

/** Suggestions only. Exact title or matching parsed series and issue number
 * can surface candidates, but never establishes source or edition identity. */
internal object ComicRunMatching {
    data class Candidate(val item: LibraryItem, val reason: String)

    private fun title(value: String) = LibraryRules.key(value.replace(
        Regex("""\.(cbz|cbr)$""", RegexOption.IGNORE_CASE), ""))
    private val explicitYear = Regex("""\((19\d{2}|20\d{2})\)""")
    private fun year(value: String) = explicitYear.find(value)?.groupValues?.get(1)

    fun suggest(slot: ComicRunSlot, eligible: List<LibraryItem>): List<Candidate> {
        val guess = ComicShelfRules.infer(slot.label)
        val requestedYear = year(slot.label)
        return eligible.asSequence().filter { it.book.comic }.distinctBy { it.book.id }.mapNotNull { item ->
            val actualYear = year(item.title)
            if (requestedYear != null && actualYear != null && requestedYear != actualYear) return@mapNotNull null
            val reason = when {
                title(slot.label) == title(item.title) -> "Exact title"
                guess != null && item.number == guess.number &&
                    LibraryRules.key(item.series) == LibraryRules.key(guess.series) -> "Series and issue number"
                else -> return@mapNotNull null
            }
            Candidate(item, reason)
        }.sortedWith(compareBy<Candidate> { it.reason != "Exact title" }
            .thenBy { LibraryRules.key(it.item.title) }.thenBy { it.item.book.id }).toList()
    }
}
