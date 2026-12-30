package online.goblin.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun StoryMoodShortcut(busy: Boolean, onOpen: () -> Unit) {
    Surface(onClick = onOpen, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("spark-mood-open"),
        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("What are you in the mood for?", style = MaterialTheme.typography.titleSmall)
                Text("Find a story in your own library", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
internal fun StoryMoodDialog(items: List<LibraryItem>, featuredId: String?,
    cover: @Composable (Publication, Modifier) -> Unit, onDismiss: () -> Unit, onOpen: (Publication) -> Unit) {
    var mood by remember { mutableStateOf<StoryMood?>(null) }
    val context = LocalContext.current
    val catalogue by produceState<CatalogueResult?>(null, context) {
        value = withContext(Dispatchers.IO) { CatalogueClient.read(context) }
    }
    var includeFinished by remember { mutableStateOf(false) }
    var includeWishlist by remember { mutableStateOf(false) }
    var openError by remember { mutableStateOf(false) }
    val matches by key(items, mood, featuredId, catalogue, includeFinished, includeWishlist) {
        produceState<List<UnifiedMoodMatch>?>(null) {
            val selected = mood
            value = if (selected == null) emptyList() else withContext(Dispatchers.Default) {
                UnifiedMoodRules.suggest(items, catalogue?.books.orEmpty(), selected, featuredId,
                    includeFinished, includeWishlist)
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (mood == null) "Find your next read" else mood!!.label) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(when {
                    catalogue == null -> "Checking shared collection…"
                    catalogue?.available == true -> "BookGoblin · ${catalogue?.books?.size ?: 0} catalogue records"
                    else -> "Local EPUBs only · enable catalogue sharing in BookGoblin settings"
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (catalogue?.available == true) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = includeWishlist, onCheckedChange = { includeWishlist = it })
                        Text("Include wishlist")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = includeFinished, onCheckedChange = { includeFinished = it })
                    Text("Include books for rereading")
                }
                if (openError) Text("Could not open BookGoblin. Check that the signed companion is installed.", color = MaterialTheme.colorScheme.error)
                if (mood == null) {
                    Text("Choose the experience you want. Discover books in GoblinReader and your shared BookGoblin collection.",
                        style = MaterialTheme.typography.bodyMedium)
                    StoryMood.entries.forEach { option ->
                        OutlinedButton(onClick = { mood = option }, modifier = Modifier.fillMaxWidth()
                            .testTag("spark-mood-" + option.name.lowercase(java.util.Locale.ROOT))) {
                            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Text(option.label, style = MaterialTheme.typography.titleSmall)
                                Text(option.hint, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                } else {
                    Text("Based on your local library metadata, not a prediction of how a book will make you feel.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (matches == null) Text("Finding books…", style = MaterialTheme.typography.bodyMedium)
                    if (matches?.isEmpty() == true) {
                        Text("No matching books yet. Try another mood or add genre tags in your library.",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    matches.orEmpty().forEach { match ->
                        val item = match.item
                        Surface(onClick = {
                            if (match.local != null) onOpen(match.local)
                            else if (match.catalogue != null) {
                                if (CatalogueClient.open(context, match.catalogue.id)) onDismiss() else openError = true
                            }
                        }, shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth().testTag("spark-mood-book-" + item.book.id),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                            Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (match.local != null) cover(match.local, Modifier.width(48.dp))
                                else Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.width(48.dp).height(66.dp)) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text("Book", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(item.title, style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (item.author.isNotBlank()) Text(item.author, style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(match.reason, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    Text(match.availability, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(if (match.local != null) {
                                        if (item.status == "reading") "Continue reading" else if (item.status == "finished") "Open for rereading" else "Start reading"
                                    } else if (match.catalogue?.wanted == true) "Open wishlist in BookGoblin" else "View in BookGoblin",
                                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = { if (mood != null) TextButton(onClick = { mood = null }) { Text("Other moods") } }
    )
}
