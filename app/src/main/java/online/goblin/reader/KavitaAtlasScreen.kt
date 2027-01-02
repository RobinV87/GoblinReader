package online.goblin.reader

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.goblinengine.catalogue.*
import kotlinx.coroutines.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun KavitaAtlasScreen(context: Context,api: KavitaClient?,onClose: () -> Unit) {
    val cache = remember(context) { KavitaAtlasCache(context) }
    val scope = rememberCoroutineScope()
    var snapshot by remember(api) { mutableStateOf<AtlasSnapshot?>(null) }
    var busy by remember(api) { mutableStateOf(true) }
    var verified by remember(api) { mutableStateOf(false) }
    var status by remember(api) { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(api) {
        try { snapshot = withContext(Dispatchers.IO) { cache.read(api) } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { status = "Cached catalogue unavailable. Refresh to try again." }
        finally { busy = false }
    }
    val rows = remember(snapshot,query) {
        snapshot?.entries.orEmpty().filter { entry ->
            val m = entry.item.metadata
            listOf(m.title,m.series,m.issue).any { it.contains(query,true) }
        }.sortedWith(compareBy<AtlasEntry> { it.item.metadata.series.lowercase(java.util.Locale.ROOT) }
            .thenBy { it.item.metadata.title.lowercase(java.util.Locale.ROOT) }.thenBy { it.item.ref.key })
    }
    Dialog(onDismissRequest = { if (!busy) onClose() },properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text("GoblinAtlas · Kavita",Modifier.weight(1f),style=MaterialTheme.typography.headlineSmall)
                    TextButton(onClick=onClose,enabled=!busy) { Text("Close") }
                }
                Text("Metadata only. No comics or page images are downloaded.")
                Button(onClick={
                    if (!busy && api?.canStream == true) {
                        busy=true; status="Refreshing libraries, series and issues…"; verified=false
                        scope.launch {
                            try {
                                snapshot = withContext(Dispatchers.IO) {
                                    val job=currentCoroutineContext()
                                    cache.refresh(api) { job.ensureActive() }
                                }
                                verified=true
                                status="Catalogue refreshed."
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { status="Refresh stopped safely. Last cached catalogue retained; check connection and server pagination." }
                            finally { busy=false }
                        }
                    }
                },enabled=!busy && api?.canStream == true,modifier=Modifier.fillMaxWidth()) { Text("Refresh comic catalogue") }
                if (api?.canStream != true) Text("Reconnect with a Kavita auth key to refresh.",style=MaterialTheme.typography.bodySmall)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status.isNotBlank()) Text(status,style=MaterialTheme.typography.bodySmall)
                snapshot?.let { saved ->
                    val date = saved.scannedAtMillis?.let { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM,FormatStyle.SHORT)
                        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(it)) }
                    Text("${saved.entries.count { it.presentAtLastScan }} found · ${saved.entries.count { !it.presentAtLastScan }} missing · $date",
                        style=MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(query,{query=it.take(200)},singleLine=true,label={Text("Search cached comics")},modifier=Modifier.fillMaxWidth())
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    if (rows.isEmpty() && !busy) item { Text("No matching cached comics.") }
                    items(rows,key={it.item.ref.key}) { entry ->
                        val m=entry.item.metadata
                        val connection=when { api==null -> AtlasConnection.DISCONNECTED; verified -> AtlasConnection.REACHABLE; else -> AtlasConnection.UNKNOWN }
                        val availability=AtlasRules.availability(entry,null,connection)
                        Surface(Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.surfaceContainer,shape=MaterialTheme.shapes.medium) {
                            Column(Modifier.padding(12.dp)) {
                                Text(m.title,style=MaterialTheme.typography.titleMedium)
                                Text(listOf(m.series,m.issue,m.pageCount?.let { "$it pages" }.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                                Text(when(availability) {
                                    AtlasAvailability.STREAMABLE -> "Stream candidate · download supported"
                                    AtlasAvailability.DOWNLOADABLE -> "Download candidate"
                                    AtlasAvailability.UNVERIFIED -> "Cached · connection not verified"
                                    else -> if (!entry.presentAtLastScan) "Missing at last refresh" else "Cached · unavailable"
                                },style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                Text("Availability is advisory; use the existing Sources browser to read or download. Local file linking comes later.",
                    style=MaterialTheme.typography.bodySmall)
            }
        }
    }
}
