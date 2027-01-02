package online.goblin.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import com.goblinengine.catalogue.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ComicRunDiscoveryScreen(comics: List<LibraryItem>, existing: List<ComicRun>,
    kavita: KavitaClient? = null, onClose: () -> Unit,
    onImport: (ComicRunGuide, Map<String, String>, Map<String, ComicRunRemote>) -> Unit) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<ComicRunGuide?>(null) }
    var reviewed by remember(selected) { mutableStateOf<Map<String, String>>(emptyMap()) }
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var online by remember { mutableStateOf<List<ComicRunReference>>(emptyList()) }
    var onlineQuery by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val guide = selected
    val context = LocalContext.current
    val cache = remember(context) { KavitaAtlasCache(context) }
    val feed = remember(context) { ComicRunGuideFeed(context) }
    var extraGuides by remember { mutableStateOf<List<ComicRunGuide>>(emptyList()) }
    var feedBusy by remember { mutableStateOf(true) }
    var feedMessage by remember { mutableStateOf("") }
    LaunchedEffect(feed) {
        try { extraGuides = withContext(Dispatchers.IO) { feed.cached() } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { feedMessage = "Cached online guides unavailable; refresh to retry." }
        finally { feedBusy = false }
    }
    var snapshot by remember(kavita) { mutableStateOf<AtlasSnapshot?>(null) }
    var routes by remember(kavita) { mutableStateOf<Map<AtlasRef, KavitaIndexRoute>>(emptyMap()) }
    var atlasBusy by remember(kavita) { mutableStateOf(true) }
    var atlasMessage by remember(kavita) { mutableStateOf("") }
    var remoteReviewed by remember(selected, kavita, snapshot) { mutableStateOf<Map<String, ComicRunRemote>>(emptyMap()) }
    var verifying by remember(selected, kavita, snapshot) { mutableStateOf<String?>(null) }
    LaunchedEffect(kavita) {
        try {
            val result = withContext(Dispatchers.IO) {
                val saved = cache.read(kavita)
                saved to if (saved != null && kavita?.canStream == true) cache.runRoutes(kavita, saved) else emptyMap()
            }
            snapshot = result.first
            routes = result.second
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { atlasMessage = "Cached catalogue unavailable; refresh to retry." }
        finally { atlasBusy = false }
    }
    fun refreshAtlas() {
        val api = kavita ?: return
        if (atlasBusy || !api.canStream) return
        atlasBusy = true
        atlasMessage = ""
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val job = currentCoroutineContext()
                    val saved = cache.refresh(api) { job.ensureActive() }
                    saved to cache.runRoutes(api, saved)
                }
                snapshot = result.first
                routes = result.second
                atlasMessage = "Catalogue refreshed. No comic pages downloaded."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { atlasMessage = "Refresh failed; previous catalogue retained if available." }
            finally { atlasBusy = false }
        }
    }
    val remoteCandidates by produceState<Map<String, List<ComicRunAtlas.Candidate>>?>(null, guide, snapshot, routes) {
        value = null
        if (guide != null) value = withContext(Dispatchers.Default) {
            guide.issues.associateWith { ComicRunAtlas.candidates(it, snapshot, routes) }
        }
    }
    val candidates by produceState<Map<String, List<ComicRunMatching.Candidate>>?>(null, guide, comics) {
        value = null
        if (guide != null) value = withContext(Dispatchers.Default) {
            guide.issues.associateWith { label ->
                ComicRunMatching.suggest(ComicRunSlot("preview", label), comics)
            }
        }
    }
    Dialog(onDismissRequest = { if (verifying == null && !atlasBusy) { if (guide != null) selected = null else onClose() } },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (guide != null) TextButton(onClick = { selected = null }, enabled = verifying == null && !atlasBusy) { Text("‹ Discover") }
                    Text(guide?.title ?: "Discover runs", Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClick = onClose, enabled = verifying == null && !atlasBusy) { Text("Close") }
                }
                if (guide == null) {
                    OutlinedTextField(query, { query = it.take(100) }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text("Hero, villain, team or run") })
                    Text("Curated reading orders · built-in and cached online · not live rankings",
                        style = MaterialTheme.typography.bodySmall)
                    if (atlasBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(if (snapshot == null) "No cached Kavita catalogue"
                        else "Kavita catalogue · ${snapshot?.entries?.count { it.presentAtLastScan } ?: 0} indexed items",
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { refreshAtlas() }, enabled = !atlasBusy && kavita?.canStream == true) {
                        Text("Refresh Kavita catalogue")
                    }
                    if (atlasMessage.isNotBlank()) Text(atlasMessage, style = MaterialTheme.typography.bodySmall)
                    val matches = ComicRunDiscovery.search(query, extraGuides)
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(matches, key = { it.title }) { entry ->
                            Surface(onClick = { selected = entry }, shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(entry.title, style = MaterialTheme.typography.titleMedium)
                                    Text(entry.publisher + " · " + entry.kind + " · " + entry.issues.size + " issues")
                                    Text(entry.characters.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if (matches.isEmpty()) item { Text("No curated order matches. Refresh online orders or search references below.") }
                        item {
                            HorizontalDivider()
                            Text("Online discovery", style = MaterialTheme.typography.titleMedium)
                            Text("Refresh the public GoblinReader reading-order catalogue. Downloaded guides remain searchable offline.",
                                style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = {
                                feedBusy = true
                                feedMessage = ""
                                scope.launch {
                                    try {
                                        extraGuides = withContext(Dispatchers.IO) { feed.refresh() }
                                        feedMessage = "Catalogue updated · ${extraGuides.size} online guides"
                                    } catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { feedMessage = "Refresh unavailable; last cached guides retained." }
                                    finally { feedBusy = false }
                                }
                            }, enabled = !feedBusy) { Text(if (feedBusy) "Loading guides…" else "Refresh online reading orders") }
                            if (feedMessage.isNotBlank()) Text(feedMessage, style = MaterialTheme.typography.bodySmall)
                            Text("Optional Wikipedia search sends only your search text. Results are references, not verified reading orders.",
                                style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = {
                                val requested = query.trim()
                                searching = true
                                onlineQuery = requested
                                online = emptyList()
                                message = ""
                                scope.launch {
                                    try {
                                        online = withContext(Dispatchers.IO) { ComicRunOnline.search(requested) }
                                        if (online.isEmpty()) message = "No references found."
                                    } catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { message = "Online lookup unavailable. Offline orders still work." }
                                    finally { searching = false }
                                }
                            }, enabled = !searching && query.isNotBlank()) {
                                Text(if (searching) "Searching…" else "Search online references")
                            }
                            if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
                            if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall)
                            if (online.isNotEmpty()) Text("Wikipedia results for " + onlineQuery,
                                style = MaterialTheme.typography.labelMedium)
                        }
                        items(online, key = { it.pageId }) { reference ->
                            OutlinedButton(onClick = {
                                runCatching { uri.openUri("https://en.wikipedia.org/?curid=" + reference.pageId) }
                                    .onFailure { message = "No browser available." }
                            }, modifier = Modifier.fillMaxWidth()) { Text(reference.title) }
                        }
                    }
                } else {
                    val current = candidates
                    Text(guide.note)
                    Text("Review local or Kavita matches before importing. Cached matches are not verified availability; unchecked issues remain unassigned.",
                        style = MaterialTheme.typography.bodySmall)
                    if (current == null || remoteCandidates == null || atlasBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else Text("${current.values.count { it.isNotEmpty() }} of ${guide.issues.size} issues have possible local matches · ${reviewed.size} selected",
                        style = MaterialTheme.typography.bodySmall)
                    val remote = remoteCandidates
                    if (atlasMessage.isNotBlank()) Text(atlasMessage, style = MaterialTheme.typography.bodySmall)
                    if (current != null && remote != null) {
                        val localCount = guide.issues.count { current[it].orEmpty().isNotEmpty() }
                        val serverOnly = guide.issues.count { current[it].orEmpty().isEmpty() && remote[it].orEmpty().isNotEmpty() }
                        Text("$localCount local candidates · $serverOnly server-only candidates · ${guide.issues.size - localCount - serverOnly} unmatched",
                            style = MaterialTheme.typography.bodySmall)
                        if (snapshot == null) Text("Server coverage unknown until a catalogue is available.", style = MaterialTheme.typography.bodySmall)
                    }
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(guide.issues) { label ->
                            val possible = current?.get(label).orEmpty()
                            val unique = possible.singleOrNull()
                            Column(Modifier.fillMaxWidth()) {
                                Text(label, style = MaterialTheme.typography.titleSmall)
                                if (unique != null) {
                                    val id = unique.item.book.id
                                    val checked = reviewed[label] == id
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = checked,
                                            enabled = verifying == null && (checked || (id !in reviewed.values && label !in remoteReviewed)),
                                            onCheckedChange = { yes ->
                                                reviewed = if (yes) reviewed + (label to id) else reviewed - label
                                            })
                                        Text(unique.item.title + " · " + unique.reason,
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                } else Text(when {
                                    current == null -> "Checking library…"
                                    possible.isEmpty() -> "No local match · add a copy later"
                                    else -> "${possible.size} possible editions · choose after import"
                                }, style = MaterialTheme.typography.bodySmall)
                                val server = remote?.get(label).orEmpty()
                                if (server.isNotEmpty()) {
                                    val candidate = server.singleOrNull()
                                    if (candidate == null) Text("${server.size} cached Kavita matches · choose manually after import",
                                        style = MaterialTheme.typography.bodySmall)
                                    else {
                                        val checked = label in remoteReviewed
                                        val api = kavita
                                        val canVerify = api?.canStream == true && candidate.route != null &&
                                            candidate.entry.item.capabilities.stream
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(checked = checked,
                                                enabled = verifying == null && (checked || (canVerify && label !in reviewed)),
                                                onCheckedChange = { yes ->
                                                    if (!yes) remoteReviewed = remoteReviewed - label
                                                    else if (api != null) {
                                                        verifying = label
                                                        atlasMessage = ""
                                                        scope.launch {
                                                            try {
                                                                val value = withContext(Dispatchers.IO) { ComicRunAtlas.verify(api, candidate) }
                                                                if (remoteReviewed.values.none { it.sourceId == value.sourceId })
                                                                    remoteReviewed = remoteReviewed + (label to value)
                                                                else atlasMessage = "This server comic is already selected."
                                                            } catch (e: CancellationException) { throw e }
                                                            catch (_: Exception) { atlasMessage = "Could not verify Kavita issue. Refresh or assign manually." }
                                                            finally { verifying = null }
                                                        }
                                                    }
                                                })
                                            Text(candidate.title + when {
                                                checked -> " · verified stream candidate"
                                                verifying == label -> " · checking…"
                                                !canVerify -> " · cached only"
                                                else -> " · cached · verify to select"
                                            }, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val duplicate = existing.any { it.title.equals(guide.title, ignoreCase = true) }
                    Button(onClick = { onImport(guide, reviewed, remoteReviewed) }, enabled = current != null && remoteCandidates != null && !atlasBusy && verifying == null && !duplicate,
                        modifier = Modifier.fillMaxWidth()) { Text(if (duplicate) "Already in your runs" else "Import reading order") }
                }
            }
        }
    }
}
