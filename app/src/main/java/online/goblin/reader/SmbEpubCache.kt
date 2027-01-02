package online.goblin.reader

import java.io.File
import java.util.UUID

internal data class CachedSmbEpub(val book: Publication, val ticket: String)

/**
 * Temporary, private reading sessions, not library imports. Reuse the same bounded
 * and validated Books.import path so the SHA-256 identity matches an offline copy.
 * A new session removes abandoned process-death caches, never live sessions.
 */
internal object SmbEpubCache {
    const val TICKET_EXTRA = "smb_epub_cache_ticket"
    private val ticketPattern = Regex("[a-f0-9]{32}")
    private val idPattern = Regex("[a-f0-9]{64}")
    private val active = mutableSetOf<String>()
    private fun root(cache: File) = File(cache, "smb-epub-sessions")

    fun validTicket(ticket: String) = ticket.matches(ticketPattern)

    fun offlineFile(directory: File, id: String?): File? {
        if (id == null || !id.matches(idPattern)) return null
        return File(directory, "$id.epub").takeIf { it.isFile }
    }

    private fun reserve(cache: File): String = synchronized(this) {
        val root = root(cache)
        check(root.isDirectory || root.mkdirs()) { "Cannot create reading cache" }
        for (folder in root.listFiles().orEmpty()) {
            if (validTicket(folder.name) && folder.name !in active) {
                check(folder.deleteRecursively()) { "Cannot clean old reading cache" }
            }
        }
        check(active.size < 2) { "Close the previous network book first" }
        val ticket = UUID.randomUUID().toString().replace("-", "")
        check(File(root, ticket).mkdir()) { "Cannot create reading session" }
        active.add(ticket)
        ticket
    }

    fun stage(cache: File, load: (File) -> Publication): CachedSmbEpub {
        val ticket = reserve(cache)
        var complete = false
        try {
            val folder = File(root(cache), ticket)
            val book = load(folder)
            check(!book.comic && offlineFile(folder, book.id) != null) { "Invalid network EPUB" }
            complete = true
            return CachedSmbEpub(book, ticket)
        } finally {
            if (!complete) release(cache, ticket)
        }
    }

    fun claim(cache: File, ticket: String, id: String): File? = synchronized(this) {
        if (!validTicket(ticket)) return@synchronized null
        offlineFile(File(root(cache), ticket), id)?.also { active.add(ticket) }
    }

    fun release(cache: File, ticket: String) = synchronized(this) {
        if (validTicket(ticket)) {
            active.remove(ticket)
            File(root(cache), ticket).deleteRecursively()
        }
        Unit
    }
}
