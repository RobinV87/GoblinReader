package online.goblin.reader

import android.content.Context
import java.io.File
import java.nio.file.Files

/** One chapter at a time, via the existing authenticated and bounded import
 * pipeline. The staging folder is private and is not part of the library. */
internal object ComicRunDownloads {
    fun pending(run: ComicRun, localAvailable: (String) -> Boolean): List<ComicRunSlot> =
        run.slots.filter { it.remote != null && it.localId?.let(localAvailable) != true }

    /** Validate an existing content-addressed file before reusing it. */
    fun verifyLocal(file: File, expectedSize: Long) {
        require(file.isFile && file.length() == expectedSize) { "Existing comic differs from downloaded copy" }
        file.inputStream().use { input ->
            BackupArchive.verifiedCopy(input, object : java.io.OutputStream() {
                override fun write(b: Int) = Unit
                override fun write(b: ByteArray, off: Int, len: Int) = Unit
            }, file.name, expectedSize)
        }
    }

    fun download(context: Context, api: KavitaClient, directory: File,
                 store: ComicRunStore, expected: ComicRunState, runId: String,
                 slot: ComicRunSlot): ComicRunState {
        val remote = requireNotNull(slot.remote)
        check(store.read() == expected) { "Reading order changed; reload before downloading" }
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
            val size = staged.length()
            // Never replace an existing file, including one created between
            // the existence check and publication.
            if (!target.exists()) {
                try { Files.move(staged.toPath(), target.toPath()) }
                catch (_: java.nio.file.FileAlreadyExistsException) { /* Verify the winner below. */ }
            }
            verifyLocal(target, size)
            // Compare-and-set before linking. Roll the slot back if the
            // existing logical issue association conflicts or the write fails.
            store.recover(expected, next) {
                val history = ComicEventStore(context)
                try { history.setIssueLink(remote.sourceId, book.id, preserveExisting = true) }
                finally { history.close() }
            }
            // A valid standalone file may remain after a failed attachment.
            return next
        } finally { staging.deleteRecursively() }
    }
}
