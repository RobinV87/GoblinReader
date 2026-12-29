package online.goblin.reader

internal data class ComicPageRequest(val index: Int, val side: Int)
internal data class ComicCacheBudget(val reading: Int, val thumbnails: Int)

internal object ComicEngineRules {
    const val THUMBNAIL_SIDE = 256

    fun budget(totalBytes: Int): ComicCacheBudget {
        require(totalBytes >= 2)
        val thumbnails = (totalBytes / 8).coerceAtLeast(1)
        return ComicCacheBudget(totalBytes - thumbnails, thumbnails)
    }

    fun nextRequests(groups: List<List<Int>>, current: Int): List<ComicPageRequest> {
        if (current !in groups.indices) return emptyList()
        val next = groups.getOrNull(current + 1) ?: return emptyList()
        val side = if (next.size > 1) 2048 else 3072
        return next.map { ComicPageRequest(it, side) }
    }
}
