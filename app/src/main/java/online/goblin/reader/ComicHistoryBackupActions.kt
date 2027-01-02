package online.goblin.reader

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Separate recovery workflow: only comic history is modified, and the
 * SQLite transaction cannot leave an EPUB restore partially applied. */
@Composable
internal fun ComicHistoryBackupActions(enabled: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<ComicHistorySnapshot?>(null) }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null && !busy) {
            busy = true
            status = ""
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val store = ComicEventStore(context)
                        val raw = try { store.exportHistory() } finally { store.close() }
                        val bytes = raw.toByteArray(Charsets.UTF_8)
                        val fingerprint = bytes.inputStream().use { BackupArchive.fingerprint(it) }
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                        requireNotNull(context.contentResolver.openInputStream(uri)).use {
                            BackupArchive.requireReadBack(fingerprint, it)
                        }
                    }
                    status = "Comic history exported and read-back verified."
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { status = "Export failed. Check the destination before using the file." }
                finally { busy = false }
            }
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) {
            busy = true
            status = ""
            scope.launch {
                try {
                    pending = withContext(Dispatchers.IO) {
                        val bytes = ByteArrayOutputStream()
                        requireNotNull(context.contentResolver.openInputStream(uri)).use {
                            Books.copyBounded(it, bytes, ComicHistoryBackup.MAX_BYTES.toLong())
                        }
                        val raw = Charsets.UTF_8.newDecoder()
                            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                            .decode(java.nio.ByteBuffer.wrap(bytes.toByteArray())).toString()
                        ComicHistoryBackup.decode(raw).also { incoming ->
                            val store = ComicEventStore(context)
                            try { ComicHistoryBackup.merge(ComicHistoryBackup.decode(store.exportHistory()), incoming) }
                            finally { store.close() }
                        }
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { status = "Invalid or conflicting comic history backup. No reading history changed." }
                finally { busy = false }
            }
        }
    }
    SettingsAction("Export comic history", "Portable JSON · reading statistics and comic links", enabled = enabled && !busy) {
        export.launch("GoblinReader-comic-history-${System.currentTimeMillis()}.json")
    }
    SettingsRule()
    SettingsAction("Restore comic history", "Review and merge a comic history JSON backup", enabled = enabled && !busy) {
        restore.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
    }
    SettingsNote("Comic history backups are separate from library ZIPs and are not encrypted. They contain titles and reading activity, but no login credentials or sharing permissions.")
    if (busy) LinearProgressIndicator()
    if (status.isNotBlank()) SettingsNote(status)
    pending?.let { incoming ->
        AlertDialog(onDismissRequest = { pending = null }, title = { Text("Merge comic history?") },
            text = { Text("${incoming.editions.size} editions, ${incoming.sessions.size} sessions and ${incoming.links.size} link records in this backup. Existing sessions are preserved. Newer link records can change or remove an association. No book files or saved reading positions are replaced.") },
            confirmButton = {
                Button(onClick = {
                    pending = null
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                val store = ComicEventStore(context)
                                try { store.restoreHistory(incoming) } finally { store.close() }
                            }
                            status = "Comic history merged. Duplicate sessions were not imported twice."
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { status = "Comic history merge failed. The transaction was rolled back." }
                        finally { busy = false }
                    }
                }, enabled = enabled && !busy) { Text("Merge") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } })
    }
}
