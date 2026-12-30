package online.goblin.reader

import java.util.Locale

internal enum class StoryMood(val label: String, val hint: String, val tags: Set<String>) {
    ESCAPE("Escape into another world", "Fantasy, science fiction and imagined worlds",
        setOf("fantasy", "science fiction", "sci fi", "space opera", "portal fantasy", "isekai")),
    DARK("Something dark", "Horror, dark fantasy and dystopia",
        setOf("horror", "dark fantasy", "gothic", "grimdark", "dystopia", "dystopian")),
    THINK("Something thought-provoking", "Philosophy, speculative fiction and cyberpunk",
        setOf("philosophy", "speculative fiction", "cyberpunk", "literary fiction", "essays", "science fiction")),
    ADVENTURE("An adventure", "Adventure, action, thriller and mystery",
        setOf("adventure", "action", "thriller", "mystery", "suspense", "crime")),
    FAMILIAR("A familiar world", "Authors or series you have already started or finished", emptySet()),
    SHORT("A shorter read", "Books explicitly tagged as novellas or short stories",
        setOf("novella", "novellas", "short story", "short stories", "short fiction"))
}

internal data class StoryMoodMatch(val item: LibraryItem, val reason: String)

internal object StoryMoodRules {
    const val PREFERENCE = "storyMoodEnabled"
    private const val LIMIT = 3

    private fun normal(value: String): String = value.lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    private fun tagMatches(value: String, tag: String): Boolean =
        (" " + normal(value) + " ").contains(" " + tag + " ")

    fun suggest(items: List<LibraryItem>, mood: StoryMood, featuredId: String?, includeFinished: Boolean = false, excludedIds: Set<String> = emptySet()): List<StoryMoodMatch> {
        val epubs = items.filterNot { it.book.comic }.distinctBy { it.book.id }
        val candidates = epubs.filter { it.book.id !in excludedIds && (includeFinished || it.status != "finished") }
        val familiar = epubs.filter { it.book.id !in excludedIds && (it.status == "finished" || it.status == "reading") }
        val familiarIds = familiar.mapTo(HashSet()) { it.book.id }
        val authors = if (mood == StoryMood.FAMILIAR) familiar.groupingBy { normal(it.author) }.eachCount() else emptyMap()
        val series = if (mood == StoryMood.FAMILIAR) familiar.groupingBy { normal(it.series) }.eachCount() else emptyMap()
        val matches = candidates.mapNotNull { item ->
            val reason = if (mood == StoryMood.FAMILIAR) {
                val self = if (item.book.id in familiarIds) 1 else 0
                when {
                    normal(item.series).isNotBlank() && (series[normal(item.series)] ?: 0) > self ->
                        "A series you have already started: ${item.series}"
                    normal(item.author).isNotBlank() && (authors[normal(item.author)] ?: 0) > self ->
                        "An author you have already read: ${item.author}"
                    else -> null
                }
            } else {
                item.genres.firstOrNull { genre -> mood.tags.any { tagMatches(genre, it) } }?.let { "Library genre: $it" }
            } ?: return@mapNotNull null
            StoryMoodMatch(item, reason)
        }
        // Prefer a new option over the current featured book; stable ordering, no
        // random refresh, engagement ranking, reading history collection or guessing.
        return matches.sortedWith(compareBy<StoryMoodMatch> { it.item.book.id == featuredId }
            .thenBy { if (it.item.status == "reading") 0 else 1 }
            .thenByDescending { it.item.recent }
            .thenByDescending { it.item.added }
            .thenBy { it.item.book.id }).take(LIMIT)
    }
}
