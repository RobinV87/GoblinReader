package online.goblin.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

@Composable
internal fun ComicStatisticsScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    var period by remember { mutableStateOf(ComicStatsPeriod.MONTH) }
    var history by remember { mutableStateOf<ComicHistorySnapshot?>(null) }
    var report by remember { mutableStateOf<ComicStatsReport?>(null) }
    var failed by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var chartIssues by remember { mutableStateOf(false) }
    var breakdown by remember { mutableStateOf("Series") }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    LaunchedEffect(refresh) {
        history = null
        report = null
        failed = false
        try {
            history = withContext(Dispatchers.IO) {
                val store = ComicEventStore(context)
                try { store.historySnapshot() } finally { store.close() }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    LaunchedEffect(history, period, today, zone) {
        report = null
        val snapshot = history ?: return@LaunchedEffect
        failed = false
        try { report = withContext(Dispatchers.Default) { ComicStatistics.report(snapshot, period, today, zone) } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Comic statistics", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text("Close") }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ComicStatsPeriod.entries) { item ->
                        FilterChip(selected = period == item, onClick = { period = item },
                            label = { Text(item.label) })
                    }
                }
                val data = report
                when {
                    failed -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Comic history could not be loaded. Your reading history has not been changed.")
                        OutlinedButton(onClick = { refresh++ }) { Text("Retry") }
                    }
                    data == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    else -> LazyColumn(Modifier.fillMaxSize().testTag("comic-statistics-content"),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)) {
                        item {
                            Text("Recorded reading · ${period.label}", style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ComicStatsTile("Issues completed", data.completedIssues.toString(), Modifier.weight(1f))
                                ComicStatsTile("Pages viewed", data.pages.toString(), Modifier.weight(1f))
                            }
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ComicStatsTile("Issues opened", data.activeIssues.toString(), Modifier.weight(1f))
                                ComicStatsTile("Reading sessions", data.sessions.toString(), Modifier.weight(1f))
                            }
                        }
                        item {
                            Text("${data.activeDays} active days · ${data.uniqueEditionPages} distinct edition pages viewed",
                                style = MaterialTheme.typography.bodyMedium)
                        }
                        if (data.sessions == 0) item {
                            Text("No comic activity recorded in this period. Read a comic and return here to see new activity. Older saved positions are not historical reading events.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (data.buckets.isNotEmpty()) item {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Reading activity", style = MaterialTheme.typography.titleMedium)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(selected = !chartIssues, onClick = { chartIssues = false }, label = { Text("Pages") })
                                        FilterChip(selected = chartIssues, onClick = { chartIssues = true }, label = { Text("Issues") })
                                    }
                                    val max = data.buckets.maxOf { if (chartIssues) it.completed.toLong() else it.pages }.coerceAtLeast(1L)
                                    Row(Modifier.fillMaxWidth().height(100.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        verticalAlignment = Alignment.Bottom) {
                                        data.buckets.forEach { bucket ->
                                            val count = if (chartIssues) bucket.completed.toLong() else bucket.pages
                                            Surface(Modifier.weight(1f).fillMaxHeight(if (count == 0L) .02f else
                                                (count.toFloat() / max).coerceIn(.03f, 1f)),
                                                color = if (count == 0L) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.primary,
                                                shape = MaterialTheme.shapes.extraSmall) {}
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth()) {
                                        Text(data.buckets.first().label, style = MaterialTheme.typography.labelSmall)
                                        Spacer(Modifier.weight(1f))
                                        Text(data.buckets.last().label, style = MaterialTheme.typography.labelSmall)
                                    }
                                    if (data.limitedYears) Text("Chart shows the most recent 12 years with activity; totals include all years.",
                                        style = MaterialTheme.typography.bodySmall)
                                    // Exact bucket values, accessible without relying on bar height.
                                    var details by remember { mutableStateOf(false) }
                                    TextButton(onClick = { details = !details }) { Text(if (details) "Hide activity breakdown" else "Show activity breakdown") }
                                    if (details) data.buckets.asReversed().forEach { bucket ->
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Text(bucket.label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                            Text("${bucket.pages} pages · ${bucket.completed} issues", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            Text("Collection breakdown", style = MaterialTheme.typography.titleLarge)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("Series", "Publishers", "Characters").forEach { label ->
                                    FilterChip(selected = breakdown == label, onClick = { breakdown = label }, label = { Text(label) })
                                }
                            }
                        }
                        val rows = when (breakdown) {
                            "Publishers" -> data.publishers
                            "Characters" -> data.characters
                            else -> data.series
                        }
                        if (rows.isEmpty()) item {
                            Text(if (breakdown == "Characters") "No recorded character metadata for this period." else "No activity for this period.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        items(rows.take(30), key = { it.name.lowercase(java.util.Locale.ROOT) }) { row ->
                            Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(row.name, style = MaterialTheme.typography.titleMedium)
                                    Text("${row.completed} completed · ${row.issues} opened · ${row.pages} pages", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if (rows.size > 30) item { Text("Top 30 of ${rows.size} entries, ordered by completions then pages.") }
                        item {
                            Text("Displayed pages are counted once per session; rereads in new sessions count again. Issues completed are first recorded completions, with linked copies counted together. Character groups may overlap. Dates use the session end and this device's time zone.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { refresh++ }) { Text("Refresh statistics") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComicStatsTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineMedium)
        }
    }
}
