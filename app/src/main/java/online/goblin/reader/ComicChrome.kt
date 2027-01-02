package online.goblin.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt

internal object ComicChromeRules {
    fun pageIndex(text: String, count: Int): Int? =
        text.trim().toIntOrNull()?.takeIf { it in 1..count }?.minus(1)

    fun rangeLabel(pages: List<Int>): String =
        if (pages.size > 1) "${pages.first() + 1}–${pages.last() + 1}" else "${pages.first() + 1}"

    fun percent(lastPage: Int, count: Int): Int =
        if (count <= 0) 0 else (((lastPage.coerceIn(0, count - 1) + 1L) * 100) / count).toInt()
}

private val ComicPalette = darkColorScheme(
    primary = Color(0xFFA8D6B2), onPrimary = Color(0xFF12291A),
    surface = Color(0xFF17191C), onSurface = Color(0xFFF0F1F2),
    surfaceContainer = Color(0xFF23262A), onSurfaceVariant = Color(0xFFBFC4C8),
    outlineVariant = Color(0xFF454A4F), background = Color(0xFF17191C),
    onBackground = Color(0xFFF0F1F2)
)

@Composable
private fun ComicTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ComicPalette, content = content)
}

private enum class ComicGlyph { BACK, PREVIOUS, NEXT, BOOKMARK, PAGES, SETTINGS, CLOSE }

@Composable
private fun ComicIcon(glyph: ComicGlyph, color: Color, filled: Boolean = false) {
    Canvas(Modifier.size(24.dp)) {
        val unit = size.width / 24f
        fun point(x: Float, y: Float) = Offset(x * unit, y * unit)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, point(x1,y1), point(x2,y2), 1.8f * unit, StrokeCap.Round)
        when (glyph) {
            ComicGlyph.BACK -> { line(20f,12f,4f,12f); line(4f,12f,11f,5f); line(4f,12f,11f,19f) }
            ComicGlyph.PREVIOUS -> { line(15f,5f,8f,12f); line(8f,12f,15f,19f) }
            ComicGlyph.NEXT -> { line(9f,5f,16f,12f); line(16f,12f,9f,19f) }
            ComicGlyph.CLOSE -> { line(6f,6f,18f,18f); line(18f,6f,6f,18f) }
            ComicGlyph.BOOKMARK -> {
                val path = Path().apply {
                    moveTo(6f*unit,4f*unit); lineTo(18f*unit,4f*unit)
                    lineTo(18f*unit,21f*unit); lineTo(12f*unit,16f*unit)
                    lineTo(6f*unit,21f*unit); close()
                }
                if (filled) drawPath(path, color) else drawPath(path, color, style = Stroke(1.8f * unit))
            }
            ComicGlyph.PAGES -> for (x in listOf(4f,13f)) for (y in listOf(4f,13f)) {
                drawRect(color, point(x,y), Size(7f*unit,7f*unit), style = Stroke(1.6f*unit))
            }
            ComicGlyph.SETTINGS -> for ((y,x) in listOf(5f to 9f,12f to 15f,19f to 9f)) {
                line(3f,y,x-2f,y); line(x+2f,y,21f,y)
                drawCircle(color,2f*unit,point(x,y),style = Stroke(1.5f*unit))
            }
        }
    }
}

@Composable
private fun ComicIconButton(glyph: ComicGlyph, label: String, onClick: () -> Unit,
                            enabled: Boolean = true, active: Boolean = false) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)
        .semantics { contentDescription = label }) {
        val color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        ComicIcon(glyph, if (enabled) color else color.copy(alpha = .38f), active)
    }
}

@Composable
internal fun ComicTopBar(title: String, bookmarked: Boolean, onBack: () -> Unit,
                         onBookmark: () -> Unit, onSettings: () -> Unit, onHide: () -> Unit,
                         modifier: Modifier = Modifier, runLabel: String? = null) {
    ComicTheme {
        Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface.copy(alpha = .96f),
            contentColor = MaterialTheme.colorScheme.onSurface) {
            Box(Modifier.fillMaxWidth().statusBarsPadding().displayCutoutPadding(), contentAlignment = Alignment.Center) {
                Row(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    ComicIconButton(ComicGlyph.BACK, "Back to library", onBack)
                    Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(runLabel ?: "COMIC READER", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    ComicIconButton(ComicGlyph.BOOKMARK, if (bookmarked) "Remove page bookmark" else "Bookmark page",
                        onBookmark, active = bookmarked)
                    ComicIconButton(ComicGlyph.SETTINGS, "Comic settings", onSettings)
                    ComicIconButton(ComicGlyph.CLOSE, "Hide comic controls", onHide)
                }
            }
        }
    }
}

@Composable
internal fun ComicBottomBar(page: Int, count: Int, visiblePages: List<Int>, layout: String, fit: String,
                            zoom: Float, canPrevious: Boolean, canNext: Boolean,
                            onPrevious: () -> Unit, onNext: () -> Unit, onJump: (Int) -> Unit,
                            onPages: () -> Unit, onFit: () -> Unit, onLayout: () -> Unit,
                            onResetZoom: () -> Unit, modifier: Modifier = Modifier,
                            nextIssueTitle: String? = null, onNextIssue: (() -> Unit)? = null,
                            onSyncProgress: (() -> Unit)? = null, syncing: Boolean = false,
                            visionLabel: String? = null, onResumePanels: (() -> Unit)? = null,
                            nextIssuePrefix: String = "Next available issue") {
    ComicTheme {
        // Preview only while dragging; do not decode or persist intermediate pages.
        var scrub by remember(page, count) { mutableStateOf<Float?>(null) }
        val preview = scrub?.roundToInt()?.coerceIn(0, count - 1)
        val label = preview?.let { "${it + 1}" } ?: ComicChromeRules.rangeLabel(visiblePages)
        Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface.copy(alpha = .96f),
            contentColor = MaterialTheme.colorScheme.onSurface) {
            Box(Modifier.fillMaxWidth().navigationBarsPadding().displayCutoutPadding(), contentAlignment = Alignment.Center) {
                Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Page $label / $count", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                        Text("${ComicChromeRules.percent(preview ?: visiblePages.last(), count)}%",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (count > 1) Slider(value = scrub ?: page.toFloat(), onValueChange = { scrub = it },
                        onValueChangeFinished = { scrub?.roundToInt()?.let(onJump); scrub = null },
                        valueRange = 0f..(count - 1).toFloat(),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Jump to comic page" })
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        ComicIconButton(ComicGlyph.PREVIOUS, "Previous page", onPrevious, canPrevious)
                        ComicIconButton(ComicGlyph.PAGES, "Browse pages", onPages)
                        TextButton(onClick = onFit, enabled = layout != "Scroll", modifier = Modifier.weight(1f)
                            .semantics { contentDescription = "Change image fit mode" }) {
                            Text(fit, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = onLayout, modifier = Modifier.weight(1f)) {
                            Text(layout, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        ComicIconButton(ComicGlyph.NEXT, "Next page", onNext, canNext)
                    }
                    if (visionLabel != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(visionLabel, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        if (onResumePanels != null) TextButton(onClick = onResumePanels) { Text("Resume panels") }
                    }
                    if (onSyncProgress != null) TextButton(onClick = onSyncProgress, enabled = !syncing,
                        modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text(if (syncing) "Syncing to Kavita…" else "Sync position to Kavita")
                    }
                    if (nextIssueTitle != null && onNextIssue != null) FilledTonalButton(onClick = onNextIssue, modifier = Modifier.fillMaxWidth()) {
                        Text("$nextIssuePrefix · $nextIssueTitle", maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (zoom > 1.01f && layout != "Scroll") TextButton(onClick = onResetZoom,
                        modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("Reset zoom · ${(zoom * 100).roundToInt()}%")
                    }
                }
            }
        }
    }
}

/** A bounded, responsive sheet-like dialog, independent from the EPUB settings. */
@Composable
private fun ComicDialog(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ComicTheme {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp),
                contentAlignment = Alignment.Center) {
                val availableHeight = maxHeight
                Surface(Modifier.widthIn(max = 680.dp).fillMaxWidth().heightIn(max = availableHeight),
                    shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surface) {
                    Column {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                            ComicIconButton(ComicGlyph.CLOSE, "Close $title", onClose)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        content()
                    }
                }
            }
        }
    }
}

@Composable
internal fun ComicPagesDialog(count: Int, page: Int, marks: Set<Int>, bookmarksOnly: Boolean,
                               onFilter: (Boolean) -> Unit, onJump: (Int) -> Unit, onClose: () -> Unit,
                               thumbnail: @Composable (Int, Modifier) -> Unit) {
    ComicDialog("Pages", onClose) {
        var input by remember(page) { mutableStateOf((page + 1).toString()) }
        val target = ComicChromeRules.pageIndex(input, count)
        val indices = remember(count, marks, bookmarksOnly) {
            if (bookmarksOnly) marks.filter { it in 0 until count }.sorted() else (0 until count).toList()
        }
        val state = rememberLazyGridState()
        LaunchedEffect(bookmarksOnly, indices) {
            if (indices.isNotEmpty()) state.scrollToItem(indices.indexOf(page).coerceAtLeast(0))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !bookmarksOnly, onClick = { onFilter(false) }, label = { Text("All · $count") })
            FilterChip(selected = bookmarksOnly, onClick = { onFilter(true) }, label = { Text("Bookmarks · ${marks.size}") })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = input, onValueChange = { if (it.length <= 6) input = it },
                modifier = Modifier.weight(1f), label = { Text("Page number") }, singleLine = true,
                isError = target == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Button(onClick = { target?.let(onJump) }, enabled = target != null) { Text("Go") }
        }
        if (indices.isEmpty()) {
            Text("No bookmarked pages yet. Use the bookmark icon while reading.", Modifier.padding(24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyVerticalGrid(columns = GridCells.Adaptive(86.dp), state = state,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(indices.size, key = { indices[it] }) { n ->
                    val i = indices[n]
                    val current = i == page
                    val shape = MaterialTheme.shapes.small
                    Column(Modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(if (current) 2.dp else 1.dp,
                            if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
                        .clickable(role = Role.Button) { onJump(i) }
                        .semantics { selected = current; contentDescription = "Open page ${i+1}" }
                        .padding(5.dp)) {
                        thumbnail(i, Modifier.fillMaxWidth().height(116.dp))
                        Text("${i+1}" + if (i in marks) " · Saved" else "", Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

@Composable
private fun ComicChoice(title: String, values: List<Pair<String,String>>, current: String, onSelect: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        values.forEach { (value,label) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .selectable(selected = value == current, onClick = { onSelect(value) }, role = Role.RadioButton),
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = value == current, onClick = null)
                Spacer(Modifier.width(12.dp)); Text(label)
            }
        }
    }
}

@Composable
private fun ComicToggle(title: String, description: String, checked: Boolean,
                        onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .padding(horizontal = 16.dp, vertical = 10.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun ComicSettingsDialog(
    layout: String, onLayout: (String) -> Unit, rtl: Boolean, onRtl: (Boolean) -> Unit,
    separateCover: Boolean, onCover: (Boolean) -> Unit, taps: Boolean, onTaps: (Boolean) -> Unit,
    swipes: Boolean, onSwipes: (Boolean) -> Unit, smartNavigation: Boolean, onSmartNavigation: (Boolean) -> Unit,
    vision: Boolean, onVision: (Boolean) -> Unit,
    fit: String, onFit: (String) -> Unit, enhancedDetail: Boolean, onDetail: (Boolean) -> Unit,
    detailAvailable: Boolean, paper: String, onPaper: (String) -> Unit, contrast: Float, onContrast: (Float) -> Unit,
    brightness: Float, onBrightness: (Float) -> Unit, onBookmarks: () -> Unit, onClose: () -> Unit,
    smoothTurns: Boolean = true, onSmoothTurns: (Boolean) -> Unit = {},
    turnHaptics: Boolean = false, onTurnHaptics: (Boolean) -> Unit = {},
    onLinkLocal: (() -> Unit)? = null
) {
    ComicDialog("Comic settings", onClose) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Saved for this comic. EPUB settings are independent.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SettingsGroup("Reading layout") {
                ComicChoice("Pages", listOf("Auto" to "Automatic", "Single" to "Single page",
                    "Spread" to "Double-page spread", "Scroll" to "Continuous scroll"), layout, onLayout)
                SettingsRule()
                ComicToggle("Manga direction", "Read from right to left.", rtl, onRtl)
                SettingsRule()
                ComicToggle("Separate cover", "Keep the first page on its own.", separateCover, onCover)
            }
            SettingsGroup("Navigation") {
                ComicToggle("Tap zones", "Tap the page edges to move; center opens controls.", taps, onTaps)
                SettingsRule()
                ComicToggle("Swipe navigation", "Swipe horizontally in paged modes.", swipes, onSwipes)
                SettingsRule()
                ComicToggle("Smooth page turns", "A short directional slide in paged reading. Scroll and panel modes stay unchanged.", smoothTurns, onSmoothTurns)
                SettingsRule()
                ComicToggle("Page-turn vibration", "A gentle tactile tick when a page actually changes.", turnHaptics, onTurnHaptics)
                SettingsRule()
                ComicToggle("Smart navigation", "Move through zoomed artwork before turning the page.", smartNavigation, onSmartNavigation)
                SettingsRule()
                ComicToggle("GoblinVision · experimental", "Detect clear panel gutters offline. Uses single pages and edge taps; drag or pinch for manual view. Scroll mode is unchanged.", vision, onVision)
            }
            SettingsGroup("Artwork") {
                ComicChoice("Image fit", ComicZoomRules.fits.map { it to "Fit $it" }, fit, onFit)
                SettingsRule()
                ComicToggle("Enhanced detail", if (detailAvailable) "Load more source detail when zoomed on a single page."
                    else "Unavailable with this device's comic memory budget.", enhancedDetail, onDetail, detailAvailable)
                SettingsRule()
                ComicChoice("GoblinPaper", ComicReadingRules.papers.map { it to it }, paper, onPaper)
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("Contrast · ${(contrast * 100).roundToInt()}%")
                    Slider(value = contrast, onValueChange = onContrast, valueRange = .7f..1.4f)
                    Text(if (brightness < 0f) "Brightness · System" else "Brightness · ${(brightness * 100).roundToInt()}%")
                    Slider(value = if (brightness < 0f) .5f else brightness, onValueChange = onBrightness, valueRange = .05f..1f)
                    TextButton(onClick = { onBrightness(-1f) }) { Text("Use system brightness") }
                }
            }
            if (onLinkLocal != null) {
                SettingsGroup("Comic identity") {
                    SettingsAction("Link local comic", "Count a matching offline copy as the same issue in statistics.", onClick = onLinkLocal)
                }
            }
            SettingsGroup("Saved pages") {
                SettingsAction("Bookmarks", "Open your bookmarked comic pages.", onClick = onBookmarks)
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.End) {
            Button(onClick = onClose) { Text("Done") }
        }
    }
}
