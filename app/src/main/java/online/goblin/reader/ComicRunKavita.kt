package online.goblin.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Bind a chapter to the current authenticated source before persisting.
 * No pages or complete archives are downloaded during selection. */
internal object ComicRunKavita {
    fun matches(api: KavitaClient?, remote: ComicRunRemote): Boolean =
        api?.canStream == true && runCatching { api.streamIdentity(remote.chapterId) == remote.sourceId }.getOrDefault(false)

    fun select(api: KavitaClient, chapter: Int, fallback: String): Pair<ComicRunRemote, String> {
        val info = api.streamInfo(chapter)
        val label = listOf(info.series, info.title.ifBlank { fallback }).filter { it.isNotBlank() }.distinct().joinToString(" · ")
            .map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().take(300).ifBlank { "Comic chapter $chapter" }
        return ComicRunRemote(chapter, api.streamIdentity(chapter)) to label
    }

    fun open(context: android.content.Context, api: KavitaClient, remote: ComicRunRemote, label: String): KavitaStream {
        require(matches(api, remote)) { "Reconnect to the matching Kavita account" }
        return KavitaStream.open(context, api, remote.chapterId, label).also { stream ->
            if (stream.book.id != remote.sourceId) {
                stream.source.close()
                error("Kavita identity changed")
            }
        }
    }
}

@Composable
internal fun ComicRunRemotePicker(api: KavitaClient?, excluded: Set<String>, onClose: () -> Unit,
                                  onPick: (ComicRunRemote, String) -> Unit) {
    val scope = rememberCoroutineScope()
    var stack by remember(api) { mutableStateOf<List<KavitaFolder>>(emptyList()) }
    var folder by remember(api) { mutableStateOf(KavitaFolder("Libraries", emptyList())) }
    var query by remember(api) { mutableStateOf("") }
    var busy by remember(api) { mutableStateOf(false) }
    var error by remember(api) { mutableStateOf("") }
    var picked by remember(api) { mutableStateOf<Pair<ComicRunRemote, String>?>(null) }

    fun request(action: suspend () -> Unit) {
        if (busy) return
        busy = true; error = ""
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Kavita request failed. Check the connection and comic format." }
            finally { busy = false }
        }
    }
    LaunchedEffect(api) {
        if (api?.canStream == true) {
            busy = true
            try {
                folder = withContext(Dispatchers.IO) { KavitaFolder("Libraries", KavitaFolders.rows(api.libraries(), KavitaKind.LIBRARY)) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Could not load Kavita libraries." }
            finally { busy = false }
        }
    }
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text("Choose Kavita comic") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (api?.canStream != true) {
                    Text("Connect through Sources > Kavita with an auth key, then return to Comic runs. No credentials are stored in the run.")
                } else {
                    Text((stack.map { it.title } + folder.title).joinToString(" / "), style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = {
                        folder = stack.last(); stack = stack.dropLast(1); query = ""; picked = null
                    }, enabled = !busy && stack.isNotEmpty()) { Text("Up a folder") }
                    OutlinedTextField(query, { query = it.take(200); picked = null }, singleLine = true,
                        label = { Text("Search folder") }, modifier = Modifier.fillMaxWidth(), enabled = !busy)
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    val rows = folder.rows.filter { it.title.contains(query, true) }.take(200)
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                        items(rows, key = { "${it.kind}:${it.id}" }) { row ->
                            val chapter = row.kind == KavitaKind.CHAPTER
                            val duplicate = chapter && api.streamIdentity(row.id) in excluded
                            TextButton(onClick = {
                                request {
                                    if (chapter) {
                                        val result = withContext(Dispatchers.IO) { ComicRunKavita.select(api, row.id, row.title) }
                                        require(result.first.sourceId !in excluded)
                                        picked = result
                                    } else {
                                        val next = withContext(Dispatchers.IO) {
                                            when (row.kind) {
                                                KavitaKind.LIBRARY -> KavitaFolders.rows(api.series(row.id), KavitaKind.SERIES)
                                                KavitaKind.SERIES -> KavitaFolders.volumes(api.volumes(row.id), row.format)
                                                KavitaKind.VOLUME -> row.children
                                                else -> error("Not a folder")
                                            }
                                        }
                                        stack = stack + folder
                                        folder = KavitaFolder(row.title, next); query = ""; picked = null
                                    }
                                }
                            }, enabled = !busy && !duplicate && (!chapter || row.streamable), modifier = Modifier.fillMaxWidth()) {
                                Text(row.title + if (duplicate) " · already assigned" else if (!chapter) " ›" else "")
                            }
                        }
                    }
                    if (rows.isEmpty() && !busy) Text("No matching items.")
                    if (folder.rows.size > 200) Text("Showing up to 200 matches. Search to narrow the folder.", style = MaterialTheme.typography.bodySmall)
                    picked?.let { Text("Selected: " + it.second, style = MaterialTheme.typography.titleSmall) }
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            }
        }, confirmButton = {
            Button(onClick = { picked?.let { onPick(it.first, it.second) } },
                enabled = !busy && picked != null) { Text("Assign online comic") }
        }, dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Cancel") } })
}
