package online.goblin.reader

import com.goblinengine.catalogue.*

/** A match is a suggestion, not edition identity or proof of reachability. */
internal object ComicRunAtlas {
    data class Candidate(val entry: AtlasEntry, val route: KavitaIndexRoute?) {
        val title get() = entry.item.metadata.title
        val series get() = entry.item.metadata.series
    }

    private fun series(value: String) = LibraryRules.key(value.replace(Regex("""\s*\((?:19|20)\d{2}\)\s*$"""), "").trim())
    private fun year(value: String) = Regex("""\((19\d{2}|20\d{2})\)""").find(value)?.groupValues?.get(1)?.toIntOrNull()

    fun match(label: String, entry: AtlasEntry): Boolean {
        if (!entry.presentAtLastScan || entry.item.media != AtlasMedia.COMIC) return false
        val wanted = ComicShelfRules.infer(label) ?: return false
        val m = entry.item.metadata
        val actualNumber = if (m.issue.isNotBlank()) m.issue.trim().removePrefix("#").trim().toDoubleOrNull()
            else ComicShelfRules.infer(m.title)?.number
        if (actualNumber == null) return false
        val actualYear = m.year ?: year(m.series)
        val requestedYear = wanted.year?.toIntOrNull()
        return actualNumber == wanted.number && series(m.series) == series(wanted.series) &&
            (requestedYear == null || actualYear == null || requestedYear == actualYear)
    }

    fun candidates(label: String, snapshot: AtlasSnapshot?, routes: Map<AtlasRef, KavitaIndexRoute>): List<Candidate> =
        snapshot?.entries.orEmpty().asSequence().filter { match(label, it) }
            .map { Candidate(it, routes[it.item.ref]) }.take(101).toList()

    /** Confirm exact authenticated route and supported comic format before assigning.
     * Cached metadata and route IDs are never used as progress identities. */
    fun verify(api: KavitaClient, candidate: Candidate): ComicRunRemote {
        val route = requireNotNull(candidate.route)
        require(candidate.entry.item.capabilities.stream)
        val info = api.streamInfo(route.chapterId)
        require(info.seriesId == route.seriesId && info.libraryId == route.libraryId)
        require(series(info.series) == series(candidate.series)) { "Kavita series changed; refresh catalogue" }
        return ComicRunRemote(route.chapterId, api.streamIdentity(route.chapterId))
    }
}
