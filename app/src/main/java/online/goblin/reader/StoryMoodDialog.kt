package online.goblin.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
    val matches = remember(items, mood, featuredId) {
        mood?.let { StoryMoodRules.suggest(items, it, featuredId) }.orEmpty()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (mood == null) "Find your next read" else mood!!.label) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mood == null) {
                    Text("Choose the experience you want. Only books already in your library are considered.",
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
                    if (matches.isEmpty()) {
                        Text("No matching unfinished EPUBs yet. Try another mood or add genre tags in your library.",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    matches.forEach { match ->
                        val item = match.item
                        val book = item.book.copy(title = item.title, author = item.author)
                        Surface(onClick = { onOpen(book) }, shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth().testTag("spark-mood-book-" + book.id),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                            Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                cover(book, Modifier.width(48.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(item.title, style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (item.author.isNotBlank()) Text(item.author, style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(match.reason, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    Text(if (item.status == "reading") "Continue reading" else "Start reading",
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
