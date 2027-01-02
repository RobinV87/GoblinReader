package com.goblinengine.catalogue

import java.util.UUID

/** Provider-neutral, local-first catalogue. Source keys are opaque and
 * scoped; metadata equality never establishes publication identity. */
object AtlasLimits {
    const val VERSION = 1
    const val MAX_SCOPES = 32
    const val MAX_ITEMS = 50_000
    internal fun digest(value: String) = value.matches(Regex("[a-f0-9]{64}"))
    internal fun uuid(value: String) =
        runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)
    internal fun text(value: String, max: Int) =
        value.length <= max && value.none { it.isISOControl() }
}

enum class AtlasProvider { LOCAL, SMB, KAVITA }
enum class AtlasMedia { BOOK, COMIC }

/** Persist the same scope UUID for an explicitly configured source/account.
 * Its private endpoint, login and routing map are owned by the consumer.
 * Never derive this UUID or an item key from a password or auth token. */
data class AtlasScope(val id: String, val provider: AtlasProvider) {
    init { require(AtlasLimits.uuid(id)) }
}

data class AtlasRef(val scope: AtlasScope, val key: String) {
    init { require(AtlasLimits.digest(key)) }
}

data class AtlasMetadata(
    val title: String, val author: String = "", val series: String = "",
    val issue: String = "", val publisher: String = "", val year: Int? = null,
    val pageCount: Int? = null, val fileBytes: Long? = null
) {
    init {
        require(title.isNotBlank() && AtlasLimits.text(title, 500))
        require(AtlasLimits.text(author, 500) && AtlasLimits.text(series, 200))
        require(AtlasLimits.text(issue, 100) && AtlasLimits.text(publisher, 200))
        require(year == null || year in 1800..9999)
        require(pageCount == null || pageCount in 1..1_000_000)
        require(fileBytes == null || fileBytes > 0)
    }
}

data class AtlasCapabilities(val stream: Boolean = false, val openOnDemand: Boolean = false,
                             val download: Boolean = false)

/** verifiedContentId is only populated after the consumer verifies exact
 * local bytes. It is not an ISBN, title hash, remote revision, or claim
 * made by a server. Invalidation on remote changes belongs to adapters. */
data class AtlasItem(
    val ref: AtlasRef, val media: AtlasMedia, val metadata: AtlasMetadata,
    val capabilities: AtlasCapabilities = AtlasCapabilities(),
    val verifiedContentId: String? = null, val remoteRevision: String? = null
) {
    init {
        require(verifiedContentId == null || AtlasLimits.digest(verifiedContentId))
        require(remoteRevision == null || AtlasLimits.digest(remoteRevision))
        if (ref.scope.provider == AtlasProvider.LOCAL) {
            require(verifiedContentId == ref.key && remoteRevision == null)
            require(capabilities == AtlasCapabilities())
        }
    }
}

data class AtlasEntry(val item: AtlasItem, val presentAtLastScan: Boolean, val lastSeenMillis: Long) {
    init { require(lastSeenMillis >= 0) }
}

data class AtlasSnapshot(
    val scope: AtlasScope, val revision: Long = 0, val scannedAtMillis: Long? = null,
    val entries: List<AtlasEntry> = emptyList()
) {
    init {
        require(revision >= 0 && (scannedAtMillis == null || scannedAtMillis >= 0))
        require(if (revision == 0L) scannedAtMillis == null && entries.isEmpty() else scannedAtMillis != null)
        require(entries.size <= AtlasLimits.MAX_ITEMS)
        require(entries.all { it.item.ref.scope == scope })
        require(entries.map { it.item.ref.key }.toSet().size == entries.size)
    }
}

enum class AtlasConnection { UNKNOWN, REACHABLE, DISCONNECTED }
enum class AtlasAvailability { OFFLINE_AVAILABLE, STREAMABLE, ON_DEMAND, DOWNLOADABLE, UNAVAILABLE, UNVERIFIED }

object AtlasRules {
    /** Only call after a complete successful scan. An interrupted or partial
     * scan must never replace a good snapshot. Retain absent entries so the
     * UI can explain that a previously known publication is missing. */
    fun refresh(previous: AtlasSnapshot, expectedRevision: Long, observedAtMillis: Long,
                discovered: List<AtlasItem>): AtlasSnapshot {
        require(previous.revision == expectedRevision) { "Catalogue changed; scan again" }
        require(previous.revision < Long.MAX_VALUE && observedAtMillis >= 0)
        require(discovered.size <= AtlasLimits.MAX_ITEMS)
        val rows = previous.entries.associateBy { it.item.ref.key }.toMutableMap()
        val seen = hashSetOf<String>()
        for (item in discovered) {
            require(item.ref.scope == previous.scope && seen.add(item.ref.key)) { "Invalid or duplicate catalogue source" }
            rows[item.ref.key] = AtlasEntry(item, true, observedAtMillis)
            require(rows.size <= AtlasLimits.MAX_ITEMS) { "Catalogue entry limit reached" }
        }
        for ((key, old) in rows.toMap()) if (key !in seen) rows[key] = old.copy(presentAtLastScan = false)
        return AtlasSnapshot(previous.scope, previous.revision + 1, observedAtMillis,
            rows.values.sortedBy { it.item.ref.key })
    }

    /** A local hash must be supplied by a caller that has verified the actual
     * available file. Reachability is runtime evidence, never cached as a
     * permanent online flag. It is still not a guarantee of open success. */
    fun availability(entry: AtlasEntry, verifiedLocalDigest: String?,
                     connection: AtlasConnection): AtlasAvailability {
        val item = entry.item
        if (verifiedLocalDigest != null && verifiedLocalDigest == item.verifiedContentId)
            return AtlasAvailability.OFFLINE_AVAILABLE
        if (item.ref.scope.provider == AtlasProvider.LOCAL || !entry.presentAtLastScan ||
            connection == AtlasConnection.DISCONNECTED) return AtlasAvailability.UNAVAILABLE
        if (connection == AtlasConnection.UNKNOWN) return AtlasAvailability.UNVERIFIED
        return when {
            item.capabilities.stream -> AtlasAvailability.STREAMABLE
            item.capabilities.openOnDemand -> AtlasAvailability.ON_DEMAND
            item.capabilities.download -> AtlasAvailability.DOWNLOADABLE
            else -> AtlasAvailability.UNAVAILABLE
        }
    }
}
