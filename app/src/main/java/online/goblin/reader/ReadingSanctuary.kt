package online.goblin.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

internal object SanctuaryRules {
    const val PREFERENCE = "readingSanctuaryEnabled"

    fun select(items: List<LibraryItem>, lastId: String?): LibraryItem? {
        val books = items.filter { !it.book.comic && it.status != "finished" }
        return books.firstOrNull { it.book.id == lastId }
            ?: books.filter { it.status == "reading" || it.recent > 0L }
                .sortedWith(compareByDescending<LibraryItem> { it.recent }.thenBy { it.book.id }).firstOrNull()
            ?: books.sortedWith(compareByDescending<LibraryItem> { it.added }.thenBy { it.book.id }).firstOrNull()
    }

    fun started(item: LibraryItem): Boolean =
        item.status == "reading" || item.recent > 0L || (item.progress ?: 0f) > 0f
}

@Composable
internal fun ReadingSanctuary(
    item: LibraryItem?, ready: Boolean, busy: Boolean,
    cover: @Composable (Publication, Modifier) -> Unit,
    open: (Publication) -> Unit, library: () -> Unit, den: () -> Unit,
    importBook: () -> Unit, updateTag: String? = null, onUpdate: () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize().testTag("reading-sanctuary"), color = colors.background) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val landscape = maxWidth >= 640.dp && maxHeight < 600.dp
            val coverWidth = if (landscape) 156.dp else (maxHeight * 0.34f).coerceIn(120.dp, 230.dp)
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = den, enabled = !busy, modifier = Modifier.testTag("sanctuary-exit")) {
                        Text("‹ Reading Den")
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = library, enabled = !busy) { Text("Library") }
                }
                if (updateTag != null) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    RoomUpdateNotice(updateTag, !busy, onUpdate)
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()
                        .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        if (!ready) {
                            CircularProgressIndicator(Modifier.size(28.dp))
                            Text("Opening your library…", color = colors.onSurfaceVariant)
                        } else if (item == null) {
                            Text("A place to read", style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif),
                                textAlign = TextAlign.Center)
                            Text("Choose a book from your library or bring a new story into the sanctuary.",
                                color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                            Button(onClick = library, enabled = !busy) { Text("Choose a book") }
                            TextButton(onClick = importBook, enabled = !busy) { Text("Import a book") }
                        } else {
                            val book = item.book.copy(title = item.title, author = item.author)
                            val started = SanctuaryRules.started(item)
                            @Composable fun details() {
                                Column(Modifier.widthIn(max = 400.dp).fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(if (started) "YOUR CURRENT READ" else "YOUR NEXT READ",
                                        style = MaterialTheme.typography.labelMedium, color = colors.primary)
                                    Text(item.title, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif),
                                        textAlign = TextAlign.Center)
                                    if (item.author.isNotBlank()) Text(item.author, style = MaterialTheme.typography.bodyLarge,
                                        color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                                    item.progress?.takeIf { it.isFinite() }?.let { progress ->
                                        val value = progress.coerceIn(0f, 1f)
                                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            RoomProgress(value)
                                            Text("${(value * 100).toInt()}% read", Modifier.align(Alignment.CenterHorizontally),
                                                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                        }
                                    }
                                    Button(onClick = { open(book) }, enabled = !busy,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("sanctuary-resume"),
                                        shape = MaterialTheme.shapes.medium) {
                                        Text(if (started) "Continue reading" else "Start reading")
                                    }
                                }
                            }
                            if (landscape) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    cover(book, Modifier.width(coverWidth))
                                    Box(Modifier.weight(1f)) { details() }
                                }
                            } else {
                                cover(book, Modifier.width(coverWidth))
                                details()
                            }
                        }
                    }
                }
            }
        }
    }
}
