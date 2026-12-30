package online.goblin.reader

/** No generated plot claims: select source prose strictly before the saved anchor. */
internal object StorySparkRules {
    const val PREFERENCE = "storySparkEnabled"
    private const val MAX_CHARS = 240
    private const val MAX_PASSAGES = 3

    fun passages(elements: List<IndexedTextElement>, descriptors: List<ResourceDescriptor>,
                 href: String, selector: String?): List<MemoryPassage> {
        val scope = MemoryRules.scope(elements, descriptors, href, selector) ?: return emptyList()
        return scope.elements.asSequence()
            .filter { it.role.lowercase(java.util.Locale.ROOT) in setOf("body", "quote", "text") }
            .map { it.ordinal to it.text.trim().replace(Regex("\\s+"), " ") }
            .filter { it.second.length >= 40 }
            .toList().asReversed().asSequence()
            .distinctBy { it.second }
            .take(MAX_PASSAGES)
            .map { (ordinal, text) ->
                val excerpt = if (text.length <= MAX_CHARS) text else {
                    val cut = text.take(MAX_CHARS - 1)
                    val end = cut.lastIndexOf(' ').takeIf { it >= MAX_CHARS / 2 } ?: cut.length
                    cut.take(end).trimEnd() + "…"
                }
                MemoryPassage(ordinal, excerpt)
            }.toList()
    }
}
