package online.goblin.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal data class DenShelves(val featured: LibraryItem?, val reading: List<LibraryItem>, val added: List<LibraryItem>)
internal fun denShelves(items: List<LibraryItem>, lastId: String?): DenShelves {
    val recent = items.sortedWith(compareByDescending<LibraryItem> { it.recent }.thenBy { it.book.id })
    val featured = recent.firstOrNull { it.book.id == lastId && it.status != "finished" }
        ?: recent.firstOrNull { it.status == "reading" }
        ?: recent.firstOrNull { it.book.id == lastId }
        ?: items.sortedWith(compareByDescending<LibraryItem> { it.added }.thenBy { it.book.id }).firstOrNull()
    val reading = recent.filter { it.status == "reading" && it.book.id != featured?.book?.id }.take(12)
    val used = reading.map { it.book.id }.toSet() + listOfNotNull(featured?.book?.id)
    val added = items.filterNot { it.book.id in used }
        .sortedWith(compareByDescending<LibraryItem> { it.added }.thenBy { it.book.id }).take(12)
    return DenShelves(featured, reading, added)
}

@Composable
internal fun ReadingDen(
    items: List<LibraryItem>, lastId: String?, ready: Boolean, busy: Boolean,
    cover: @Composable (Publication, Modifier) -> Unit, open: (Publication) -> Unit,
    library: () -> Unit, importBook: () -> Unit, sources: () -> Unit, vocabulary: () -> Unit,
    showSenseShortcut: Boolean = false, senseStatus: String = "", onSense: () -> Unit = {},
    onSupport: () -> Unit = {}
) {
    val shelves = denShelves(items, lastId)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val twoPane = maxWidth >= 680.dp
        val compact = maxWidth < 350.dp
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(24.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp)) {
            if (!ready) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(Modifier.size(28.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("Opening your shelves", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (ready && shelves.featured == null) item {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.extraLarge) {
                    Column(Modifier.fillMaxWidth().padding(28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        DenExLibris()
                        Text("A room of your own.", style = MaterialTheme.typography.headlineLarge.copy(fontFamily = FontFamily.Serif))
                        Text("Fill these shelves with stories. EPUBs and comics are yours to keep, wherever you read.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(enabled = !busy, onClick = importBook) { Text("Bring in a book") }
                        TextButton(enabled = !busy, onClick = sources) { Text("Browse your own servers") }
                    }
                }
            }
            shelves.featured?.let { featured ->
                item(key = "featured") {
                    if (twoPane) Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1.55f)) {
                            DenFeature(featured, compact = false, tall = true, busy = busy, cover = cover, open = open)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            DenSidePanel(items, busy, library, sources, vocabulary)
                            if (shelves.reading.isNotEmpty()) {
                                DenSection("Other open books", "Browse", library)
                                shelves.reading.take(3).forEach { item ->
                                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(enabled = !busy) { open(item.book.copy(title = item.title, author = item.author)) }.padding(6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        cover(item.book, Modifier.width(48.dp))
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                            item.progress?.let { RoomProgress(it); Text("${(it * 100).toInt()}% read", style = MaterialTheme.typography.labelSmall) }
                                        }
                                    }
                                }
                            }
                        }
                    } else DenFeature(featured, compact, tall = false, busy = busy, cover = cover, open = open)
                }
            }
            if (ready && showSenseShortcut) item(key = "sense-shortcut") {
                SenseHomeShortcut(senseStatus, busy, onSense)
            }
            if (!twoPane && shelves.reading.isNotEmpty()) item(key = "reading") {
                DenSection("Other open books", "Library", library)
                DenShelf(shelves.reading, busy, cover, open, 112)
            }
            if (shelves.added.isNotEmpty()) item(key = "added") {
                DenSection("Recently added", "All books", library)
                DenShelf(shelves.added, busy, cover, open, if (twoPane) 152 else 118)
            }
            if (ready && items.isNotEmpty() && !twoPane) item(key = "tools") {
                DenSidePanel(items, busy, library, sources, vocabulary)
            }
            item(key = "colophon") {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("EX LIBRIS  ·  GOBLINREADER", style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (ready) {
                        Text("Independently built. Enjoy the reading room.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = onSupport, enabled = !busy, modifier = Modifier.testTag("den-support")) {
                            Text("Buy me a coffee · PayPal", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DenExLibris() {
    val ink = MaterialTheme.colorScheme.primary
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Canvas(Modifier.size(30.dp)) {
            val u = size.width / 32
            val p = Path().apply {
                moveTo(16*u, 2*u); lineTo(29*u, 8*u); lineTo(29*u, 23*u); lineTo(16*u,30*u)
                lineTo(3*u,23*u); lineTo(3*u,8*u); close()
                moveTo(7*u,10*u); lineTo(16*u,14*u); lineTo(25*u,10*u); lineTo(25*u,20*u)
                lineTo(16*u,25*u); lineTo(7*u,20*u); close()
                moveTo(16*u,14*u); lineTo(16*u,25*u)
            }
            drawPath(p, ink, style = Stroke(width = 1.25f*u))
            drawCircle(ink, 1.2f*u, center = androidx.compose.ui.geometry.Offset(16*u,7*u))
        }
        Text("THE READING DEN", style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold), color = ink)
    }
}

@Composable
private fun DenFeature(item: LibraryItem, compact: Boolean, tall: Boolean, busy: Boolean,
    cover: @Composable (Publication, Modifier) -> Unit, open: (Publication) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val book = item.book.copy(title = item.title, author = item.author)
    val started = item.recent > 0L || (item.progress ?: 0f) > 0f
    val action = if (item.status == "finished") "Open book" else if (started) "Continue reading" else "Start reading"
    Surface(Modifier.fillMaxWidth().testTag("den-feature"), shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainerHigh) {
        Column(Modifier.background(Brush.verticalGradient(listOf(colors.surfaceContainerHigh, colors.surface))).padding(if (compact) 16.dp else 22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            DenExLibris()
            @Composable fun details() {
                Text(if (item.status == "finished") "FINISHED" else if (started) "ON YOUR READING DESK" else "NEXT ON YOUR SHELF",
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.sp), color = colors.primary)
                Text(item.title, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif),
                    maxLines = 4, overflow = TextOverflow.Ellipsis)
                if (item.author.isNotBlank()) Text(item.author, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                if (item.series.isNotBlank()) Text(item.series, style = MaterialTheme.typography.labelMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
            }
            if (tall || compact) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    cover(book, Modifier.width(if (tall) 170.dp else 112.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { details() }
            } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                cover(book, Modifier.width(100.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) { details() }
            }
            item.progress?.let { value ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Reading position", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Text("${(value * 100).toInt()}%", style = MaterialTheme.typography.titleMedium, color = colors.primary)
                }
                RoomProgress(value)
            }
            Button(onClick = { open(book) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("den-resume"),
                shape = MaterialTheme.shapes.medium) { Text(action); Spacer(Modifier.width(10.dp)); Text("›", style = MaterialTheme.typography.titleLarge) }
        }
    }
}

@Composable
private fun DenSection(title: String, action: String, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Serif))
        TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun DenShelf(items: List<LibraryItem>, busy: Boolean,
    cover: @Composable (Publication, Modifier) -> Unit, open: (Publication) -> Unit, width: Int) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(top = 8.dp)) {
        items(items, key = { it.book.id }) { item ->
            val book = item.book.copy(title = item.title, author = item.author)
            Column(Modifier.width(width.dp).clip(MaterialTheme.shapes.small).clickable(enabled = !busy) { open(book) },
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                cover(book, Modifier.fillMaxWidth())
                Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (item.author.isNotBlank()) Text(item.author, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.status == "reading") item.progress?.let { RoomProgress(it) }
            }
        }
    }
}

@Composable
private fun DenSidePanel(items: List<LibraryItem>, busy: Boolean, library: () -> Unit, sources: () -> Unit, vocabulary: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Your collection", style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif))
            Text("${items.size} on this device · ${items.count { it.status == "reading" }} in progress",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            DenLink("Browse the shelves", "Books, comics and collections", busy, library)
            DenLink("My vocabulary", "Words collected along the way", busy, vocabulary)
            DenLink("Your sources", "SMB and Kavita libraries", busy, sources)
        }
    }
}

@Composable
private fun DenLink(title: String, subtitle: String, busy: Boolean, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(enabled = !busy, onClick = action).heightIn(min = 48.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("›", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
    }
}
