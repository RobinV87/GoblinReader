package online.goblin.reader

import android.app.Activity
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.flow.collect
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

private fun comicPaperFilter(mode: String, contrast: Float): ColorFilter? {
    if (mode == "Original" && contrast == 1f) return null
    val sat = when (mode) { "Carta" -> 0f; "Kaleido" -> 0.45f; else -> 1f }
    val gain = contrast * if (mode == "Kaleido") 0.82f else if (mode == "Carta") 0.92f else 1f
    val shift = 128f * (1f - gain)
    val r = (1f-sat)*0.213f*gain
    val g = (1f-sat)*0.715f*gain
    val b = (1f-sat)*0.072f*gain
    val d = sat*gain
    return ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
        r+d,g,b,0f,shift, r,g+d,b,0f,shift,
        r,g,b+d,0f,shift - (if (mode == "Kaleido") 5f else 0f),
        0f,0f,0f,1f,0f
    )))
}

@Composable
private fun ComicImage(cache: ComicEngine, index: Int, modifier: Modifier, side: Int = 3072, fit: ContentScale = ContentScale.Fit, natural: Boolean = false, paper: String = "Original", contrast: Float = 1f, reportRatio: ((Float) -> Unit)? = null) {
    var retry by remember(cache, index, side) { mutableIntStateOf(0) }
    var failed by remember(cache, index, side, retry) { mutableStateOf(false) }
    // Keep the previous resolution visible while the same page upgrades.
    // A different page or engine session gets its own state.
    var image by remember(cache, index) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(cache, index, side, retry) {
        failed = false
        try { image = cache.load(index, side) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { failed = image == null }
    }
    val bitmap = image
    if (bitmap != null) {
        val ratio = bitmap.width.toFloat() / bitmap.height
        LaunchedEffect(bitmap, index) { reportRatio?.invoke(ratio) }
        Image(bitmap.asImageBitmap(), "Page " + (index + 1),
            if (natural) modifier.aspectRatio(ratio) else modifier, contentScale = fit, colorFilter = comicPaperFilter(paper, contrast))
    }
    else Box(if (natural) modifier.height(240.dp) else modifier, contentAlignment = Alignment.Center) {
        if (failed) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Cannot read page " + (index + 1), color = Color.White)
            TextButton(onClick = { retry++ }) { Text("Retry") }
        } else CircularProgressIndicator()
    }
}

@Composable
fun ComicReader(file: File, book: Publication, initialPage: Int, save: (Int) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("reader", 0) }
    val prefix = "comicOptions:" + book.id + ":"
    val budgetMiB = remember(context) {
        val manager = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        ((manager?.memoryClass ?: 128) / 8).coerceIn(8, 48)
    }
    val cache = remember(book.id, file, book.spine, budgetMiB) {
        ComicEngine(file, book.spine, budgetMiB * 1024 * 1024)
    }
    var page by rememberSaveable(book.id) { mutableIntStateOf(initialPage.coerceIn(0, book.spine.lastIndex)) }
    var layout by remember(book.id) { mutableStateOf(prefs.getString(prefix + "layout", "Auto")?.takeIf { it in ComicReadingRules.layouts } ?: "Auto") }
    var rtl by remember(book.id) { mutableStateOf(prefs.getBoolean(prefix + "rtl", book.comicRtl)) }
    var paper by remember(book.id) { mutableStateOf(prefs.getString(prefix + "paper", "Original")?.takeIf { it in ComicReadingRules.papers } ?: "Original") }
    var contrast by remember(book.id) { mutableFloatStateOf(prefs.getFloat(prefix + "contrast", 1f).takeIf { it.isFinite() }?.coerceIn(0.7f, 1.4f) ?: 1f) }
    var fitMode by remember(book.id) {
        mutableStateOf(ComicZoomRules.restoreFit(prefs.getString(prefix + "fitMode", null), prefs.getBoolean(prefix + "width", false)))
    }
    var enhancedDetail by remember(book.id) { mutableStateOf(prefs.getBoolean(prefix + "enhancedDetail", true)) }
    var taps by remember(book.id) { mutableStateOf(prefs.getBoolean(prefix + "taps", true)) }
    var swipes by remember(book.id) { mutableStateOf(prefs.getBoolean(prefix + "swipes", true)) }
    var smartNavigation by remember(book.id) { mutableStateOf(prefs.getBoolean(prefix + "smartNavigation", true)) }
    var entryDirection by remember(book.id) { mutableIntStateOf(1) }
    var brightness by remember(book.id) { mutableFloatStateOf(prefs.getFloat(prefix + "brightness", -1f).takeIf { it == -1f || it in 0.05f..1f } ?: -1f) }
    var marks by remember(book.id) { mutableStateOf(prefs.getStringSet(prefix + "marks", emptySet()).orEmpty().mapNotNull { it.toIntOrNull()?.takeIf { page -> page in book.spine.indices } }.toSet()) }
    var separateCover by remember(book.id) { mutableStateOf(prefs.getBoolean(prefix + "cover", true)) }
    var controls by rememberSaveable(book.id) { mutableStateOf(true) }
    var scrollTarget by remember { mutableStateOf<Int?>(null) }
    val ratios = remember(book.id) { mutableStateMapOf<Int, Float>() }
    DisposableEffect(cache) { onDispose { cache.close() } }
    var dialog by remember { mutableStateOf("") }
    var zoom by remember(page, layout, fitMode, separateCover) { mutableFloatStateOf(1f) }
    var offset by remember(page, layout, fitMode, separateCover) { mutableStateOf(Offset.Zero) }
    val window = (context as? Activity)?.window
    DisposableEffect(window) {
        val old = window?.attributes?.screenBrightness ?: -1f
        onDispose {
            window?.let {
                it.attributes = it.attributes.apply { screenBrightness = old }
                WindowCompat.getInsetsController(it, it.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    LaunchedEffect(controls, window) {
        window?.let {
            val controller = WindowCompat.getInsetsController(it, it.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (controls) controller.show(WindowInsetsCompat.Type.systemBars()) else controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
    LaunchedEffect(layout, rtl, fitMode, taps, swipes, brightness, marks, paper, contrast, separateCover, smartNavigation, enhancedDetail) {
        prefs.edit().putString(prefix + "layout", layout).putBoolean(prefix + "rtl", rtl)
            .putString(prefix + "fitMode", fitMode).putBoolean(prefix + "width", fitMode == ComicZoomRules.WIDTH)
            .putBoolean(prefix + "enhancedDetail", enhancedDetail).putBoolean(prefix + "cover", separateCover).putBoolean(prefix + "taps", taps)
            .putString(prefix + "paper", paper).putFloat(prefix + "contrast", contrast)
            .putBoolean(prefix + "swipes", swipes).putBoolean(prefix + "smartNavigation", smartNavigation).putFloat(prefix + "brightness", brightness)
            .putStringSet(prefix + "marks", marks.map { it.toString() }.toSet()).apply()
        window?.let { it.attributes = it.attributes.apply { screenBrightness = brightness } }
    }
    fun jump(index: Int, direction: Int = 1) {
        val target = index.coerceIn(0, book.spine.lastIndex)
        if (target != page) entryDirection = direction
        page = target
        if (layout == "Scroll") scrollTarget = page
        save(page)
    }
    fun exit() { save(page); close() }
    BackHandler { if (dialog.isNotEmpty()) dialog = "" else if (!controls) controls = true else exit() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val spread = layout == "Spread" || (layout == "Auto" && maxWidth > maxHeight)
        val groups = remember(book.id, spread, separateCover) {
            ComicReadingRules.groups(book.spine.size, spread, separateCover, book.comicSinglePages)
        }
        val groupIndex = ComicReadingRules.groupIndex(groups, page)
        val pages = groups[groupIndex]
        val side = if (pages.size > 1) 2048 else 3072
        fun move(direction: Int) {
            if (layout == "Scroll") jump(page + direction)
            else jump(ComicReadingRules.target(groups, page, direction), direction)
        }
        LaunchedEffect(cache, groupIndex, groups, layout, side) {
            if (layout != "Scroll") {
                kotlinx.coroutines.delay(180L)
                cache.prefetch(ComicEngineRules.nextRequests(groups, groupIndex))
            }
        }
        if (layout == "Scroll") {
            val state = rememberLazyListState(page)
            // Observing scroll must never issue another programmatic scroll.
            LaunchedEffect(state) {
                var wasScrolling = false
                snapshotFlow {
                    val index = if (!state.canScrollForward &&
                        state.layoutInfo.visibleItemsInfo.lastOrNull()?.index == book.spine.lastIndex) book.spine.lastIndex
                        else state.firstVisibleItemIndex
                    Triple(index, state.isScrollInProgress, scrollTarget)
                }.collect { (index, scrolling, pending) ->
                    // Keep the requested page when a short final item cannot align to
                    // the top; only actual user scrolling changes the saved anchor.
                    if (pending == null && (scrolling || wasScrolling) && page != index) {
                        page = index; save(index)
                    }
                    wasScrolling = pending == null && scrolling
                }
            }
            LaunchedEffect(state, scrollTarget) {
                val target = scrollTarget ?: return@LaunchedEffect
                state.scrollToItem(target)
                if (scrollTarget == target) scrollTarget = null
            }
            LazyColumn(state = state, modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(onTap = { controls = !controls })
            }) {
                items(book.spine.size, key = { it }) { i ->
                    ComicImage(cache, i, Modifier.fillMaxWidth(), side = 2048,
                        fit = ContentScale.FillWidth, natural = true, paper = paper, contrast = contrast)
                }
            }
        } else {
            LaunchedEffect(layout) { scrollTarget = null }
            val density = LocalDensity.current
            val vw = with(density) { maxWidth.toPx() }
            val vh = with(density) { maxHeight.toPx() }
            val cellWidth = vw / pages.size
            val fitted = pages.associateWith { ComicZoomRules.fittedSize(cellWidth, vh, ratios[it] ?: 0.67f, fitMode) }
            // Use each page's actual fitted dimensions, including unequal spread pages.
            val rawWidth = fitted.values.sumOf { it.first.toDouble() }.toFloat().coerceAtLeast(1f)
            val rawHeight = fitted.values.maxOf { it.second }.coerceAtLeast(1f)
            val canvasScale = ComicZoomRules.canvasScale(rawWidth, rawHeight)
            val contentWidth = rawWidth * canvasScale
            val contentHeight = rawHeight * canvasScale
            val rowWidth = with(density) { contentWidth.toDp() }
            val rowHeight = with(density) { contentHeight.toDp() }
            var detailRequested by remember(cache, pages) { mutableStateOf(false) }
            LaunchedEffect(cache, pages, zoom >= 1.8f, enhancedDetail, budgetMiB) {
                if (enhancedDetail && ComicZoomRules.detailSide(side, pages.size, zoom, budgetMiB) > side) {
                    kotlinx.coroutines.delay(250)
                    detailRequested = true
                }
            }
            val renderSide = if (enhancedDetail && detailRequested)
                ComicZoomRules.detailSide(side, pages.size, 2f, budgetMiB) else side
            fun clampOffset(value: Offset, scale: Float): Offset {
                val limitX = ComicReadingRules.panLimit(contentWidth, vw, scale)
                val limitY = ComicReadingRules.panLimit(contentHeight, vh, scale)
                return Offset(value.x.coerceIn(-limitX, limitX), value.y.coerceIn(-limitY, limitY))
            }
            var needsInitialAnchor by remember(pages, vw, vh, fitMode, smartNavigation, rtl) { mutableStateOf(true) }
            val ready = pages.all { ratios[it] != null }
            LaunchedEffect(pages, vw, vh, fitMode) { zoom = 1f; offset = Offset.Zero }
            LaunchedEffect(ready, contentWidth, contentHeight, vw, vh, fitMode, smartNavigation, rtl) {
                if (ready && needsInitialAnchor && smartNavigation && fitMode != ComicZoomRules.PAGE) {
                    val limitX = ComicReadingRules.panLimit(contentWidth, vw, 1f)
                    val limitY = ComicReadingRules.panLimit(contentHeight, vh, 1f)
                    val sign = if (entryDirection < 0) -1f else 1f
                    offset = Offset(limitX * sign * if (rtl) -1f else 1f, limitY * sign)
                    needsInitialAnchor = false
                }
            }
            LaunchedEffect(contentWidth, contentHeight, vw, vh, zoom) { offset = clampOffset(offset, zoom) }
            fun advanceArtwork(direction: Int) {
                needsInitialAnchor = false
                val limitX = ComicReadingRules.panLimit(contentWidth, vw, zoom)
                val limitY = ComicReadingRules.panLimit(contentHeight, vh, zoom)
                val next = ComicNavigation.step(offset.x, offset.y, limitX, limitY, vw, vh, direction, rtl)
                if (next != null) offset = Offset(next.x, next.y)
                else move(direction)
            }
            fun applyZoom(target: Float, focus: Offset, pan: Offset = Offset.Zero) {
                val nextZoom = target.coerceIn(1f, 5f)
                val pivot = focus - Offset(vw / 2f, vh / 2f)
                val nextOffset = Offset(
                    ComicZoomRules.anchoredOffset(offset.x, pivot.x, zoom, nextZoom) + pan.x,
                    ComicZoomRules.anchoredOffset(offset.y, pivot.y, zoom, nextZoom) + pan.y
                )
                offset = clampOffset(nextOffset, nextZoom)
                zoom = nextZoom
            }
            Box(Modifier.fillMaxSize().clipToBounds()
                .pointerInput(page, rtl, taps, smartNavigation, pages, fitMode, contentWidth, contentHeight, vw, vh) {
                    detectTapGestures(onDoubleTap = { point ->
                        needsInitialAnchor = false
                        applyZoom(if (zoom > 1f) 1f else 2.5f, point)
                    }, onTap = { p ->
                        val direction = ComicReadingRules.tapDirection(p.x / size.width, rtl)
                        if (!taps || direction == 0) controls = !controls
                        else if (smartNavigation) advanceArtwork(direction)
                        else if (zoom > 1f) controls = !controls
                        else move(direction)
                    })
                }
                .pointerInput(page, rtl, swipes, smartNavigation, pages, fitMode, contentWidth, contentHeight, vw, vh) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        val startOffset = offset
                        val startZoom = zoom
                        var drag = Offset.Zero
                        var multi = false
                        var moved = false
                        do {
                            val event = awaitPointerEvent()
                            val pan = event.calculatePan()
                            drag += pan
                            if (event.changes.count { it.pressed } > 1) multi = true
                            if (multi || drag.getDistance() > viewConfiguration.touchSlop) moved = true
                            if (moved) {
                                needsInitialAnchor = false
                                val centroid = event.calculateCentroid(useCurrent = false)
                                if (multi && centroid.x.isFinite() && centroid.y.isFinite()) {
                                    applyZoom(zoom * event.calculateZoom(), centroid, pan)
                                } else {
                                    offset = clampOffset(offset + pan, zoom)
                                }
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (!multi && swipes && abs(drag.x) > 64.dp.toPx() && abs(drag.x) > abs(drag.y)) {
                            val direction = if ((drag.x < 0) != rtl) 1 else -1
                            val startLimit = ComicReadingRules.panLimit(contentWidth, vw, startZoom)
                            if (smartNavigation && ComicNavigation.atHorizontalEdge(startOffset.x, startLimit, direction, rtl)) {
                                // A new gesture must start at the edge; panning to it never skips artwork.
                                advanceArtwork(direction)
                            } else if (!smartNavigation && zoom <= 1f &&
                                ComicReadingRules.panLimit(contentWidth, vw, zoom) <= 0.5f) {
                                move(direction)
                            }
                        }
                    }
                }, contentAlignment = Alignment.Center) {
                Row(Modifier.requiredSize(rowWidth, rowHeight)
                    .graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = offset.x, translationY = offset.y),
                    verticalAlignment = Alignment.CenterVertically) {
                    ComicReadingRules.visualPages(pages, rtl).forEach { i ->
                        key(i) {
                            val dimensions = fitted.getValue(i)
                            ComicImage(cache, i, Modifier
                                .width(with(density) { (dimensions.first * canvasScale).coerceAtLeast(1f).toDp() })
                                .height(with(density) { (dimensions.second * canvasScale).coerceAtLeast(1f).toDp() }),
                                side = renderSide, fit = ContentScale.Fit,
                                paper = paper, contrast = contrast, reportRatio = { ratios[i] = it })
                        }
                    }
                }
            }
        }
        if (controls) {
            Surface(Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding(), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { exit() }) { Text("Back") }
                    Text(book.title, Modifier.weight(1f), maxLines = 1, color = Color.White)
                    TextButton(onClick = { marks = if (page in marks) marks - page else marks + page }, modifier = Modifier.semantics { contentDescription = if (page in marks) "Remove page bookmark" else "Bookmark page" }) { Text(if (page in marks) "★" else "☆") }
                    TextButton(onClick = { dialog = "Settings" }) { Text("Settings") }
                }
            }
            Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding(), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)) {
                Column(Modifier.padding(horizontal = 12.dp)) {
                    val shown = if (layout != "Scroll" && pages.size > 1) "${pages.first() + 1}–${pages.last() + 1}" else "${page + 1}"
                    val visibleEnd = if (layout == "Scroll") page else pages.last()
                    Text("Page $shown / ${book.spine.size} · ${(visibleEnd + 1) * 100 / book.spine.size}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (book.spine.size > 1) Slider(value = page.toFloat(), onValueChange = { jump(it.roundToInt()) }, valueRange = 0f..book.spine.lastIndex.toFloat())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        TextButton(onClick = { move(-1) }, enabled = page > 0 && (layout == "Scroll" || groupIndex > 0)) { Text("Prev") }
                        TextButton(onClick = { dialog = "Pages" }) { Text("Pages") }
                        TextButton(onClick = { fitMode = ComicZoomRules.nextFit(fitMode) }, enabled = layout != "Scroll", modifier = Modifier.semantics { contentDescription = "Change image fit mode" }) { Text(fitMode) }
                        TextButton(onClick = { dialog = "Settings" }) { Text(layout) }
                        TextButton(onClick = { move(1) }, enabled = if (layout == "Scroll") page < book.spine.lastIndex else groupIndex < groups.lastIndex) { Text("Next") }
                    }
                }
            }
        }
    }
    if (dialog == "Settings") AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("Comic controls") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                listOf("Auto", "Single", "Spread", "Scroll").forEach { mode ->
                    Row(Modifier.fillMaxWidth().clickable { layout = mode }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = layout == mode, onClick = { layout = mode }); Text(mode)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(rtl, { rtl = it }); Text("Right-to-left manga") }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(separateCover, { separateCover = it }); Text("Keep first page separate") }
                Text("Declared double-page images are displayed alone.", style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(taps, { taps = it }); Text("Tap zones") }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(swipes, { swipes = it }); Text("Swipe navigation") }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(smartNavigation, { smartNavigation = it }); Text("Smart navigation") }
                Text("Edge taps and swipes at an image boundary move through zoomed or tall artwork before changing pages. Center tap shows controls.", style = MaterialTheme.typography.bodySmall)
                Text("Image fit")
                ComicZoomRules.fits.forEach { mode ->
                    Row(Modifier.fillMaxWidth().clickable { fitMode = mode }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(fitMode == mode, { fitMode = mode }); Text("Fit " + mode.lowercase())
                    }
                }
                Text("Image detail")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(enhancedDetail, { enhancedDetail = it }, enabled = budgetMiB >= ComicZoomRules.MIN_DETAIL_BUDGET_MIB)
                    Text("Enhanced detail when zoomed")
                }
                Text(if (budgetMiB >= ComicZoomRules.MIN_DETAIL_BUDGET_MIB)
                    "Single pages can load more source detail when zoomed. Memory and source resolution limits still apply."
                    else "Enhanced detail is unavailable with this device's comic memory budget.", style = MaterialTheme.typography.bodySmall)
                Text("GoblinPaper")
                listOf("Original", "Carta", "Kaleido").forEach { mode -> Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(paper == mode, { paper = mode }); Text(mode) } }
                Text("Contrast")
                Slider(value = contrast, onValueChange = { contrast = it }, valueRange = 0.7f..1.4f)
                Text("Brightness")
                Slider(value = if (brightness < 0) 0.5f else brightness, onValueChange = { brightness = it }, valueRange = 0.05f..1f)
                TextButton(onClick = { brightness = -1f }) { Text("System brightness") }
                TextButton(onClick = { dialog = "Bookmarks" }) { Text("Bookmarks") }
            }
        }, confirmButton = { TextButton(onClick = { dialog = "" }) { Text("Done") } })
    if (dialog == "Pages" || dialog == "Bookmarks") AlertDialog(onDismissRequest = { dialog = "" }, title = { Text(dialog) },
        text = {
            val indices = if (dialog == "Bookmarks") marks.sorted().filter { it in book.spine.indices } else book.spine.indices.toList()
            LazyVerticalGrid(columns = GridCells.Adaptive(80.dp), modifier = Modifier.height(360.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(indices.size) { n ->
                    val i = indices[n]
                    Column(Modifier.clickable { jump(i); dialog = "" }) {
                        ComicImage(cache, i, Modifier.fillMaxWidth().height(100.dp), side = 256)
                        Text("${i + 1}" + if (i in marks) " ★" else "")
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { dialog = "" }) { Text("Close") } })
}
