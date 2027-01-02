package online.goblin.reader

/** Coverage is edition-specific. A known page count is not a prediction
 * of reading time or a claim that every observed page was understood. */
internal data class ComicRunPageEstimate(
    val remainingKnownPages: Long, val knownIncompleteSlots: Int,
    val unknownIncompleteSlots: Int, val historicalCountSlots: Int
) {
    fun description(): String = when {
        unknownIncompleteSlots == 0 -> "$remainingKnownPages unobserved pages remaining"
        knownIncompleteSlots == 0 -> "Remaining pages unknown · $unknownIncompleteSlots slots"
        else -> "$remainingKnownPages known unobserved pages + $unknownIncompleteSlots unknown slots"
    }
}

internal data class ComicRunCoverage(val pageCount: Int, val observed: Int)
internal class ComicRunEstimateIndex private constructor(
    val completed: Set<String>,
    private val bySource: Map<String, Map<Int, ComicRunCoverage>>
) {
    fun estimate(run: ComicRun, currentLocalPages: Map<String, Int>): ComicRunPageEstimate {
        var remaining = 0L
        var known = 0
        var unknown = 0
        var historical = 0
        for (slot in run.slots) {
            if (slot.isComplete(completed)) continue
            val actual = slot.localId?.let { currentLocalPages[it] }?.takeIf { it in 1..10000 }
            // If a downloaded file disappears, estimate the streaming
            // edition instead. Do not mix local and remote page indexes.
            val key = if (actual == null && slot.remote != null) "remote:${slot.remote.sourceId}" else slot.sourceKey
            val editions = key?.let { bySource[it] }.orEmpty()
            val recorded = editions.values.singleOrNull()
            // Live local page count wins. Without a local copy, only a single
            // historical edition count is usable; ambiguous versions stay unknown.
            val count = actual ?: recorded?.pageCount
            if (count == null) {
                unknown++
                continue
            }
            val observed = editions[count]?.observed ?: 0
            remaining += (count - observed).coerceIn(0, count).toLong()
            known++
            if (actual == null) historical++
        }
        return ComicRunPageEstimate(remaining, known, unknown, historical)
    }

    companion object {
        fun build(snapshot: ComicHistorySnapshot): ComicRunEstimateIndex {
            val sessions = snapshot.sessions.groupBy { it.session.edition.id }
            val bySource = linkedMapOf<String, MutableMap<Int, ComicRunCoverage>>()
            for (row in snapshot.editions) {
                val key = (if (row.remote) "remote:" else "local:") + row.source
                val count = row.edition.pageCount
                val observed = hashSetOf<Int>()
                sessions[row.edition.id].orEmpty().forEach { event ->
                    observed.addAll(event.session.viewedPages)
                }
                // A source/count pair identifies exactly one immutable edition
                // under ComicEventIdentity. Never pool page indexes across counts.
                val entries = bySource.getOrPut(key) { linkedMapOf() }
                check(entries.put(count, ComicRunCoverage(count, observed.size)) == null)
            }
            return ComicRunEstimateIndex(ComicRunRules.completedSourceKeys(snapshot), bySource)
        }
    }
}
