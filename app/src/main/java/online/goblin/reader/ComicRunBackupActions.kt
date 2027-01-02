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
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

private data class RunRecoveryPreview(val expected: ComicRunState, val plan: ComicRunMergePlan)

@Composable
internal fun ComicRunBackupActions(enabled: Boolean, onRestored: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { ComicRunStore(context) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<RunRecoveryPreview?>(null) }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null && !busy && enabled) {
            busy = true
            status = ""
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val bytes = ComicRunRules.encode(store.read()).toByteArray(Charsets.UTF_8)
                        val fingerprint = bytes.inputStream().use { BackupArchive.fingerprint(it) }
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                        requireNotNull(context.contentResolver.openInputStream(uri)).use {
                            BackupArchive.requireReadBack(fingerprint, it)
                        }
                    }
                    status = "Reading orders exported and read-back verified."
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { status = "Export failed. Check the destination before using the file." }
                finally { busy = false }
            }
        }
    }

    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy && enabled) {
            busy = true
            status = ""
            scope.launch {
                try {
                    pending = withContext(Dispatchers.IO) {
                        val bytes = ByteArrayOutputStream()
                        requireNotNull(context.contentResolver.openInputStream(uri)).use {
                            Books.copyBounded(it, bytes, ComicRunRules.MAX_BYTES.toLong())
                        }
                        val raw = Charsets.UTF_8.newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
                        val incoming = ComicRunRules.decode(raw)
                        val expected = store.read()
                        RunRecoveryPreview(expected, ComicRunRecovery.plan(expected, incoming))
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { status = "Invalid or conflicting reading-order backup. No runs changed." }
                finally { busy = false }
            }
        }
    }

    SettingsAction("Export comic runs", "Portable JSON · reading orders and source references",
        enabled = enabled && !busy && pending == null) {
        export.launch("GoblinReader-comic-runs-${System.currentTimeMillis()}.json")
    }
    SettingsRule()
    SettingsAction("Restore comic runs", "Preview and merge saved reading orders",
        enabled = enabled && !busy && pending == null) {
        restore.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
    }
    SettingsNote("Run backups are not encrypted. They include titles, slots and source references, but no credentials, comic files, reading history or pinned preferences. Export comic history separately for recorded completion.")
    if (busy) LinearProgressIndicator()
    if (status.isNotBlank()) SettingsNote(status)
    pending?.let { preview ->
        val plan = preview.plan
        AlertDialog(onDismissRequest = { pending = null }, title = { Text("Review reading-order recovery") },
            text = { Text(
                "${plan.added} new runs, ${plan.replaced} newer run revisions, ${plan.deleted} new or newer deletion records. " +
                "${plan.retained} older revisions ignored and ${plan.unchanged} identical records retained. " +
                "Newer revisions replace the complete order, including assignments and removed slots. Device timestamps determine revision order. " +
                "No comic files or reading history are changed. Only restore trusted backups."
            ) },
            confirmButton = {
                Button(onClick = {
                    pending = null
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                // Compare-and-set: do not apply a preview to a
                                // state which changed since it was reviewed.
                                store.save(preview.expected, plan.state)
                            }
                            status = "Reading orders restored."
                            onRestored()
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { status = "Recovery could not be committed. Reopen the backup to review current state." }
                        finally { busy = false }
                    }
                }, enabled = enabled && !busy) { Text("Merge runs") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } })
    }
}
