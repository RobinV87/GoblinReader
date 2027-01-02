package online.goblin.reader

import android.content.Context
import java.io.File
import java.nio.file.Files

/** One chapter at a time, via the existing authenticated and bounded import
 * pipeline. The staging folder is private and is not part of the library. */
internal object ComicRunDownloads {
    fun pending(run: ComicRun, localAvailable: (String) -> Boolean): List<ComicRunSlot> =
        run.slots.filter { it.remote != null && it.localId?.let(localAvailable) != true }

    fun download(context: Context, api: KavitaClient, directory: File,
                 store: ComicRunStore, expected: ComicRunState, runId: String,
                 slot: ComicRunSlot): ComicRunState {
        val remote = requireNotNull(slot.remote)
        require(ComicRunKavita.matches(api, remote)) { "Matching Kavita login required" }
        require(directory.isDirectory || directory.mkdirs())
        // Leave room for temporary archive and conversion. Exact remote sizes
        // aren't available here; the existing import bounds still apply.
        require(directory.usableSpace >= 256L * 1024 * 1024) { "Not enough free storage" }
        val staging = Files.createTempDirectory(directory.toPath(), "run-download-").toFile()
        try {
            val book = api.download(remote.chapterId, staging)
            require(book.comic && ComicEventIdentity.validSource(book.id))
            require(ComicRunKavita.matches(api, remote))
            val staged = File(staging, "${book.id}.cbz")
            require(staged.isFile)
            val next = ComicRunRules.attachOffline(expected, runId, slot.id, remote, book.id)
            val target = File(directory, "${book.id}.cbz")
            // Reuse a byte-identical content-addressed file; don't replace it.
            if (!target.exists()) check(staged.renameTo(target)) { "Could not save offline comic" }
            require(target.isFile)
            // Logical issue association, not page-order equivalence. Respect
            // an existing conflicting manual association instead of replacing it.
            val history = ComicEventStore(context)
            try { history.setIssueLink(remote.sourceId, book.id, preserveExisting = true) }
            finally { history.close() }
            // An ordinary failure after publishing a file may leave a valid
            // library copy, but never a slot pointing to a partial archive.
            return store.save(expected, next)
        } finally { staging.deleteRecursively() }
    }
}
