package online.goblin.reader

import java.security.MessageDigest

internal enum class MemoryDepth(val label: String, val passages: Int, val entities: Int, val window: Int) {
    QUICK("Quick refresher", 3, 3, 60),
    STANDARD("Story refresher", 5, 5, 140),
    DEEP("Extended refresher", 8, 8, 260)
}

internal data class MemoryCheckpoint(val book: String, val at: Long, val anchorHash: String)
internal data class MemoryScope(val elements: List<IndexedTextElement>, val sameResource: Boolean)
internal data class MemoryPassage(val ordinal: Int, val text: String)
internal data class MemoryEntity(val name: String, val type: BrainEntityType, val passage: MemoryPassage)
internal data class MemoryRecap(val passages: List<MemoryPassage>, val entities: List<MemoryEntity>)

internal object MemoryRules {
    private const val DAY = 86400000L
    fun hash(raw: String): String = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 255) }

    fun absence(checkpoint: MemoryCheckpoint?, book: String, raw: String, now: Long): Long? {
        if (checkpoint == null || checkpoint.book != book || checkpoint.anchorHash != hash(raw) ||
            checkpoint.at <= 0L || checkpoint.at > now) return null
        return (now - checkpoint.at) / DAY
    }
    fun depth(days: Long): MemoryDepth = when {
        days >= 21 -> MemoryDepth.DEEP
        days >= 7 -> MemoryDepth.STANDARD
        else -> MemoryDepth.QUICK
    }
    fun valid(rows: List<MemoryCheckpoint>, now: Long): List<MemoryCheckpoint> =
        rows.filter { it.book.matches(Regex("[a-f0-9]{64}")) && it.anchorHash.matches(Regex("[a-f0-9]{64}")) &&
            it.at > 0L && it.at <= now && now - it.at <= 365L * DAY }
            .sortedBy { it.at }.associateBy { it.book }.values.toList().takeLast(100)

    /**
     * Strictly earlier than the saved anchor, never the currently visible paragraph.
     * A unique exact resource and selector are required for same-resource evidence.
     * No approximate progression, live DOM, whole-book graph, metadata or fuzzy match.
     */
    fun scope(elements: List<IndexedTextElement>, descriptors: List<ResourceDescriptor>,
              href: String, selector: String?): MemoryScope? {
        val key = ReaderSearch.hrefKey(href)
        if (key.isBlank()) return null
        val resource = descriptors.singleOrNull { ReaderSearch.hrefKey(it.href) == key } ?: return null
        val ordered = elements.sortedBy { it.ordinal }
        if (ordered.zipWithNext().any { (a, b) -> b.ordinal <= a.ordinal || b.resourceIndex < a.resourceIndex }) return null
        val same = ordered.filter { it.resourceIndex == resource.index && ReaderSearch.hrefKey(it.href) == key }
        val anchor = selector?.takeIf { it.isNotBlank() }?.let { exact -> same.singleOrNull { it.cssSelector == exact } }
        val prefix = ordered.takeWhile { element ->
            element.resourceIndex < resource.index || (anchor != null && element.resourceIndex == resource.index &&
                ReaderSearch.hrefKey(element.href) == key && element.ordinal < anchor.ordinal)
        }
        // Reject inconsistent resource mapping rather than trust the cached index blindly.
        val resources = descriptors.groupBy { it.index }
        if (prefix.any { element ->
                val descriptor = resources[element.resourceIndex]?.singleOrNull()
                descriptor == null || ReaderSearch.hrefKey(descriptor.href) != ReaderSearch.hrefKey(element.href)
            }) return null
        return MemoryScope(prefix, anchor != null)
    }

    private fun prose(element: IndexedTextElement): Boolean =
        element.role.lowercase() in setOf("body", "quote", "text") && element.text.trim().length >= 40

    private fun excerpt(element: IndexedTextElement): MemoryPassage =
        MemoryPassage(element.ordinal, element.text.trim().take(360).let { if (element.text.trim().length > 360) "$it…" else it })

    /** Only source excerpts from the bounded, already-read text are displayed. */
    fun recap(scope: MemoryScope, depth: MemoryDepth, bookKey: String, fileHash: String,
              onProgress: (CodexProgress) -> Unit = {}): MemoryRecap {
        val recent = scope.elements.filter(::prose).takeLast(depth.window)
        if (recent.isEmpty()) return MemoryRecap(emptyList(), emptyList())
        val passages = recent.takeLast(depth.passages).map(::excerpt)
        // Reuse the Codex name/mention engine, not its whole-book graph or user aliases.
        // Strip all chapter labels/metadata, which can originate from unread TOC entries.
        val input = recent.map { it.copy(chapter = "", sectionTitle = "", resourceTitle = "", rels = emptySet()) }
        val graph = BookBrain.build(bookKey, fileHash, input, emptyList(), emptyList(),
            onProgress = onProgress, journalOnly = true)
        val byOrdinal = recent.associateBy { it.ordinal }
        val entities = graph.entities.filter { !it.hidden && it.type in setOf(BrainEntityType.CHARACTER, BrainEntityType.PLACE,
            BrainEntityType.ORGANISATION, BrainEntityType.FACTION) }
            .mapNotNull { entity ->
                val mentions = graph.mentions.filter { !it.premise && it.entityId == entity.id && it.elementOrdinal in byOrdinal }
                val last = mentions.maxWithOrNull(compareBy<BrainMention> { it.elementOrdinal }.thenBy { it.start }) ?: return@mapNotNull null
                val source = byOrdinal.getValue(last.elementOrdinal)
                if (last.start !in source.text.indices || last.end !in (last.start + 1)..source.text.length ||
                    !source.text.contains(entity.name, ignoreCase = true)) return@mapNotNull null
                val start = (last.start - 100).coerceAtLeast(0)
                val end = (last.end + 180).coerceAtMost(source.text.length)
                val quote = (if (start > 0) "…" else "") + source.text.substring(start, end).trim() +
                    if (end < source.text.length) "…" else ""
                MemoryEntity(entity.name, entity.type, MemoryPassage(source.ordinal, quote)) to mentions.size
            }.sortedWith(compareByDescending<Pair<MemoryEntity, Int>> { it.first.passage.ordinal }.thenByDescending { it.second })
            .take(depth.entities).map { it.first }
        return MemoryRecap(passages, entities)
    }
}
