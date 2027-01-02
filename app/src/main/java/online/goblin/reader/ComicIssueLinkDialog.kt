package online.goblin.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** User confirms the same logical issue, not identical edition or page order.
 * No archive is downloaded, modified, or deleted by this dialog. */
@Composable
internal fun ComicIssueLinkDialog(remote: Publication, localComics: List<Publication>, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var linked by remember(remote.id) { mutableStateOf<String?>(null) }
    var selected by remember(remote.id) { mutableStateOf<Publication?>(null) }
    var query by remember(remote.id) { mutableStateOf("") }
    var ready by remember(remote.id) { mutableStateOf(false) }
    var busy by remember(remote.id) { mutableStateOf(false) }
    var error by remember(remote.id) { mutableStateOf("") }
    var message by remember(remote.id) { mutableStateOf("") }
    val candidates = remember(localComics, query) {
        val terms = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        localComics.asSequence().filter { it.comic && ComicEventIdentity.validSource(it.id) }
            .distinctBy { it.id }
            .filter { book -> terms.all { term ->
                listOf(book.title, book.series, book.author, book.seriesNumber?.toString().orEmpty())
                    .any { it.contains(term, ignoreCase = true) }
            } }.sortedBy { it.title.lowercase(java.util.Locale.ROOT) }.take(100).toList()
    }

    LaunchedEffect(remote.id) {
        ready = false
        error = ""
        try {
            linked = withContext(Dispatchers.IO) {
                val store = ComicEventStore(context)
                try { store.linkedLocal(remote.id) } finally { store.close() }
            }
            ready = true
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "Could not load the current comic link." }
    }

    fun saveLink(id: String?) {
        if (!ready || busy) return
        busy = true
        error = ""
        message = ""
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (id != null) {
                        require(ComicEventIdentity.validSource(id))
                        require(File(context.filesDir, "books/$id.cbz").isFile) { "Local copy is unavailable" }
                    }
                    val store = ComicEventStore(context)
                    try { store.setIssueLink(remote.id, id) } finally { store.close() }
                }
                linked = id
                selected = null
                message = if (id == null) "Link removed. Reading history retained." else "Linked as the same issue."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Could not save the comic link. Existing history is unchanged." }
            finally { busy = false }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Link local comic") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(remote.title, style = MaterialTheme.typography.titleMedium)
                Text("Kavita · ${remote.spine.size} pages")
                Text("Choose the same issue, even if its edition differs. Compare the title, series, issue number and cover yourself. Page positions stay independent.",
                    style = MaterialTheme.typography.bodySmall)
                if (ready && linked != null) {
                    val current = localComics.firstOrNull { it.id == linked }
                    Text("Linked: " + (current?.title ?: "Local copy not on this device"))
                    TextButton(onClick = { saveLink(null) }, enabled = !busy) { Text("Unlink") }
                }
                if (!ready && error.isBlank()) LinearProgressIndicator(Modifier.fillMaxWidth())
                OutlinedTextField(query, { query = it.take(200); selected = null },
                    label = { Text("Search local comics") }, singleLine = true,
                    enabled = ready && !busy, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 230.dp)) {
                    items(candidates, key = { it.id }) { book ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            RadioButton(selected = selected?.id == book.id,
                                onClick = { selected = book }, enabled = ready && !busy)
                            Column(Modifier.weight(1f)) {
                                Text(book.title, maxLines = 2)
                                Text(listOfNotNull(book.series.takeIf { it.isNotBlank() },
                                    book.seriesNumber?.let { "#$it" }, "${book.spine.size} pages").joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                if (candidates.isEmpty()) Text("No matching local comics. Download or import the issue first.")
                else Text("Showing up to 100 matches. Search to narrow the list.", style = MaterialTheme.typography.bodySmall)
                selected?.let { Text("Confirm same issue: " + it.title, style = MaterialTheme.typography.bodyMedium) }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                if (message.isNotBlank()) Text(message)
            }
        },
        confirmButton = {
            Button(onClick = { selected?.let { saveLink(it.id) } },
                enabled = ready && !busy && selected != null && selected?.id != linked) {
                Text(if (busy) "Saving…" else "Link same issue")
            }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Done") } }
    )
}
