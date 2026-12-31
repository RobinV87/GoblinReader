package online.goblin.reader

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.random.Random

@Composable
internal fun StoryMoodShortcut(busy: Boolean, onOpen: () -> Unit) {
    Surface(onClick = onOpen, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("spark-mood-open"),
        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Discover your next read", style = MaterialTheme.typography.titleMedium)
                Text("Find a story for your mood", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

private val StoryMood.shortLabel: String get() = when (this) {
    StoryMood.ESCAPE -> "Escape"
    StoryMood.DARK -> "Dark & mysterious"
    StoryMood.THINK -> "Food for thought"
    StoryMood.ADVENTURE -> "Adventure"
    StoryMood.FAMILIAR -> "Familiar worlds"
    StoryMood.SHORT -> "A shorter read"
}

private val StoryMood.shortHint: String get() = when (this) {
    StoryMood.ESCAPE -> "Explore another world"
    StoryMood.DARK -> "Horror and dark fiction"
    StoryMood.THINK -> "Explore big ideas"
    StoryMood.ADVENTURE -> "Into the unknown"
    StoryMood.FAMILIAR -> "Authors and series you know"
    StoryMood.SHORT -> "Novellas and short stories"
}

private val StoryMood.symbol: String get() = when (this) {
    StoryMood.ESCAPE -> "✦"
    StoryMood.DARK -> "☾"
    StoryMood.THINK -> "◇"
    StoryMood.ADVENTURE -> "↗"
    StoryMood.FAMILIAR -> "⌂"
    StoryMood.SHORT -> "≡"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StoryMoodDialog(items: List<LibraryItem>, featuredId: String?,
    cover: @Composable (Publication, Modifier) -> Unit, onDismiss: () -> Unit, onOpen: (Publication) -> Unit) {
    var selectedName by rememberSaveable { mutableStateOf<String?>(null) }
    val mood = StoryMood.entries.firstOrNull { it.name == selectedName }
    val surprise = selectedName == "surprise"
    val selected = mood != null || surprise
    var surpriseSeed by rememberSaveable { mutableStateOf(0) }
    var includeFinished by rememberSaveable { mutableStateOf(false) }
    var includeWishlist by rememberSaveable { mutableStateOf(false) }
    var filtersOpen by rememberSaveable { mutableStateOf(false) }
    var openError by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val catalogue by produceState<CatalogueResult?>(null, context) {
        value = withContext(Dispatchers.IO) { CatalogueClient.read(context) }
    }
    val matches by key(items, selectedName, surpriseSeed, featuredId, catalogue, includeFinished, includeWishlist) {
        produceState<List<UnifiedMoodMatch>?>(null) {
            val shared = catalogue
            if (selected && shared != null) {
                value = withContext(Dispatchers.Default) {
                    UnifiedMoodRules.suggest(items, shared.books, mood, featuredId, includeFinished,
                        includeWishlist, surpriseSeed)
                }
            }
        }
    }
    fun back() {
        when {
            filtersOpen -> filtersOpen = false
            selected -> { selectedName = null; openError = false }
            else -> onDismiss()
        }
    }
    fun openMatch(match: UnifiedMoodMatch) {
        val local = match.local
        val remote = match.catalogue
        if (local != null) {
            onOpen(local)
        } else if (remote != null) {
            if (CatalogueClient.open(context, remote.id)) onDismiss() else openError = true
        }
    }

    Dialog(onDismissRequest = { back() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { back() }) { Text(if (selected) "‹ Back" else "Close") }
                    Text("Discover", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { filtersOpen = true }, modifier = Modifier.testTag("spark-mood-filters")) {
                        val count = (if (includeFinished) 1 else 0) +
                            (if (includeWishlist && catalogue?.available == true) 1 else 0)
                        Text(if (count == 0) "Filters" else "Filters ($count)")
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    key(selectedName) {
                        Column(Modifier.widthIn(max = 920.dp).fillMaxWidth()
                            .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            if (!selected) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("What are you in the mood for?", style = MaterialTheme.typography.headlineMedium)
                                    Text("Find your next story in your collection.",
                                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                BoxWithConstraints(Modifier.fillMaxWidth()) {
                                    val columns = if (maxWidth >= 640.dp) 3 else if (maxWidth >= 300.dp) 2 else 1
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        StoryMood.entries.chunked(columns).forEach { group ->
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                                group.forEach { option ->
                                                    Surface(onClick = { selectedName = option.name; openError = false },
                                                        modifier = Modifier.weight(1f).heightIn(min = 132.dp)
                                                            .testTag("spark-mood-" + option.name.lowercase(java.util.Locale.ROOT)),
                                                        shape = MaterialTheme.shapes.large,
                                                        color = MaterialTheme.colorScheme.surfaceContainer) {
                                                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                            Text(option.symbol, style = MaterialTheme.typography.headlineSmall,
                                                                color = MaterialTheme.colorScheme.primary)
                                                            Text(option.shortLabel, style = MaterialTheme.typography.titleMedium)
                                                            Text(option.shortHint, style = MaterialTheme.typography.bodySmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                        }
                                                    }
                                                }
                                                repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                                            }
                                        }
                                    }
                                }
                                Surface(onClick = { surpriseSeed = Random.nextInt(); selectedName = "surprise"; openError = false },
                                    modifier = Modifier.fillMaxWidth().testTag("spark-mood-surprise"),
                                    shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                                    Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Text("✧", style = MaterialTheme.typography.headlineMedium)
                                        Column(Modifier.weight(1f)) {
                                            Text("Surprise me", style = MaterialTheme.typography.titleMedium)
                                            Text("Pick an unread book from my collection", style = MaterialTheme.typography.bodySmall)
                                        }
                                        Text("›", style = MaterialTheme.typography.headlineSmall)
                                    }
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(mood?.shortLabel ?: "A little surprise", style = MaterialTheme.typography.headlineMedium)
                                    Text(mood?.hint ?: "Discover something you haven't started yet.",
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (openError) {
                                    Text("Could not open BookGoblin. Check that the signed companion is installed.",
                                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                                }
                                val results = matches
                                when {
                                    results == null -> Row(verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                        Text("Finding books…")
                                    }
                                    results.isEmpty() -> {
                                        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                                            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                Text("No matching books yet", style = MaterialTheme.typography.titleMedium)
                                                Text(if (surprise) "Add an unread book to your library or include wishlist titles."
                                                    else "Try another mood, adjust filters or add genre tags to your books.",
                                                    style = MaterialTheme.typography.bodyMedium)
                                                TextButton(onClick = { selectedName = null }) { Text("Explore other moods") }
                                            }
                                        }
                                    }
                                    else -> {
                                        Text("Your next read", style = MaterialTheme.typography.titleMedium)
                                        MoodBookCard(results.first(), cover, featured = true, onOpen = { openMatch(results.first()) })
                                        if (results.size > 1) {
                                            Text("More from your collection", style = MaterialTheme.typography.titleMedium)
                                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                                val columns = if (maxWidth >= 640.dp) 2 else 1
                                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                    results.drop(1).chunked(columns).forEach { group ->
                                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                                            group.forEach { match ->
                                                                Box(Modifier.weight(1f)) {
                                                                    MoodBookCard(match, cover, featured = false, onOpen = { openMatch(match) })
                                                                }
                                                            }
                                                            repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        if (surprise) OutlinedButton(onClick = { surpriseSeed = Random.nextInt() },
                                            modifier = Modifier.fillMaxWidth()) { Text("Try another pick") }
                                    }
                                }
                                Text("Suggestions are based on your library metadata.",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Text(when {
                                catalogue == null -> "Connecting to your shared collection…"
                                catalogue?.available == true -> "From GoblinReader and BookGoblin"
                                else -> "From GoblinReader · Share your collection in BookGoblin settings to discover more."
                            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (filtersOpen) {
                ModalBottomSheet(onDismissRequest = { filtersOpen = false }) {
                    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Discovery filters", style = MaterialTheme.typography.headlineSmall)
                        if (catalogue?.available == true) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Include wishlist", style = MaterialTheme.typography.titleSmall)
                                    Text("Discover books you want to own", style = MaterialTheme.typography.bodySmall)
                                }
                                Switch(checked = includeWishlist, onCheckedChange = { includeWishlist = it })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Include rereads", style = MaterialTheme.typography.titleSmall)
                                Text("Include finished books in mood suggestions; surprises stay unread.",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = includeFinished, onCheckedChange = { includeFinished = it })
                        }
                        Button(onClick = { filtersOpen = false }, modifier = Modifier.fillMaxWidth()) { Text("Done") }
                    }
                }
            }
        }
    }
}

private fun UnifiedMoodMatch.shortReason(): String = when {
    reason.startsWith("An author you have already read:") -> "An author you've read before"
    reason.startsWith("A series you have already started:") -> "A series you've already started"
    reason.startsWith("Library genre: ") -> "Matches your mood · " + reason.removePrefix("Library genre: ")
    else -> reason
}

@Composable
private fun MoodBookCard(match: UnifiedMoodMatch, cover: @Composable (Publication, Modifier) -> Unit,
    featured: Boolean, onOpen: () -> Unit) {
    val item = match.item
    val local = match.local
    val context = LocalContext.current
    val catalogueId = match.catalogue?.id
    val sharedCover by key(catalogueId) {
        produceState<android.graphics.Bitmap?>(null, context, catalogueId) {
            if (local == null && catalogueId != null) {
                value = withContext(Dispatchers.IO) { CatalogueClient.cover(context, catalogueId) }
            }
        }
    }
    val action = when {
        local != null && item.status == "reading" -> "Continue reading"
        local != null && item.status == "finished" -> "Read again"
        local != null -> "Read now"
        match.catalogue?.wanted == true -> "View wishlist entry"
        else -> "View in BookGoblin"
    }
    val availability = when {
        local != null -> "On this device"
        match.catalogue?.wanted == true -> "Wishlist"
        else -> match.catalogue?.formats?.sorted()?.joinToString(" · ")?.takeIf { it.isNotBlank() } ?: "BookGoblin collection"
    }
    Surface(onClick = onOpen, modifier = Modifier.fillMaxWidth().testTag("spark-mood-book-" + item.book.id),
        shape = MaterialTheme.shapes.large, color = if (featured) MaterialTheme.colorScheme.surfaceContainerHigh
        else MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(if (featured) 16.dp else 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
            val width = if (featured) 104.dp else 76.dp
            if (local != null) cover(local, Modifier.width(width))
            else if (sharedCover != null) Image(
                bitmap = sharedCover!!.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.width(width).aspectRatio(2f / 3f).clip(MaterialTheme.shapes.small),
                contentScale = ContentScale.Fit
            )
            else Surface(Modifier.width(width).aspectRatio(2f / 3f),
                shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.width(5.dp).fillMaxHeight()) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.primary) {}
                    }
                    Column(Modifier.weight(1f).fillMaxHeight().padding(7.dp),
                        verticalArrangement = Arrangement.SpaceBetween) {
                        Text(item.title, style = MaterialTheme.typography.labelMedium, maxLines = 4,
                            overflow = TextOverflow.Ellipsis)
                        Text("✦", style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(availability, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(item.title, style = if (featured) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (item.author.isNotBlank()) Text(item.author, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(match.shortReason(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (featured) Button(onClick = onOpen, modifier = Modifier.padding(top = 6.dp)) { Text(action) }
                else Text("$action ›", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
