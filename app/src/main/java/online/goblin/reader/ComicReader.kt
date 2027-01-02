package online.goblin.reader

import android.app.Activity
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.flow.collect
import java.io.File
import kotlin.math.abs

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
private fun ComicImage(cache: ComicEngine, index: Int, modifier: Modifier, side: Int = 3072, fit: ContentScale = ContentScale.Fit, natural: Boolean = false, paper: String = "Original", contrast: Float = 1f, reportRatio: ((Float) -> Unit)? = null, reportBitmap: ((Bitmap) -> Unit)? = null, reportReady: ((Boolean) -> Unit)? = null) {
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
    val currentReportReady by rememberUpdatedState(reportReady)
    DisposableEffect(cache, index, bitmap != null) {
        currentReportReady?.invoke(bitmap != null)
        onDispose { currentReportReady?.invoke(false) }
    }
    if (bitmap != null) {
        val ratio = bitmap.width.toFloat() / bitmap.height
        LaunchedEffect(bitmap, index, reportBitmap != null) { reportRatio?.invoke(ratio); reportBitmap?.invoke(bitmap) }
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
internal fun ComicReader(file: File?, book: Publication, initialPage: Int, save: (Int) -> Unit, close: () -> Unit,
                nextIssueTitle: String? = null, onNextIssue: (() -> Unit)? = null,
                remoteSource: ComicPageSource? = null, onSyncProgress: ((Int) -> Unit)? = null,
                syncing: Boolean = false, localComics: List<Publication>? = null,
                nextIssuePrefix: String = "Next available issue", runLabel: String? = null) {
    val context = LocalContext.current
    val view = LocalView.current
    val prefs = remember { context.getSharedPreferences("reader", 0) }
    val prefix = "comicOptions:" + book.id + ":"
    val budgetMiB = remember(context) {
        val manager = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        ((manager?.memoryClass ?: 128) / 8).coerceIn(8, 48)
    }
    val cache = remember(book.id, file, book.spine, budgetMiB, remoteSource) {
        ComicEngine(file, book.spine, budgetMiB * 1024 * 1024, remoteSource)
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
    var vision by remember(book.id) { mutableStateOf(prefs.getBoolean(prefix + "vision", false)) }
    var entryDirection by remember(book.id) { mutableIntStateOf(1) }
    var smoothTurns by remember { mutableStateOf(prefs.getBoolean("comicPageTurnMotion", true)) }
    var turnHaptics by remember { mutableStateOf(prefs.getBoolean("comicPageTurnHaptics", false)) }
    var pendingTurn by remember(book.id) { mutableStateOf<ComicPageTurn?>(null) }
    var brightness by remember(book.id) { mutableFloatStateOf(prefs.getFloat(prefix + "brightness", -1f).takeIf { it == -1f || it in 0.05f..1f } ?: -1f) }
    var marks by remember(book.id) { mutableStateOf(prefs.getStringSet(prefix + "marks", emptySet()).orEmpty().mapNotNull { it.toIntOrNull()?.takeIf { page -> page in book.spine.indices } }.toSet()) }
    var separateCover by remember(book.id) { mutableStateOf(prefs.getBoolean(prefix + "cover", true)) }
    var controls by rememberSaveable(book.id) { mutableStateOf(false) }
    var showHint by rememberSaveable(book.id) { mutableStateOf(!prefs.getBoolean("comicImmersiveHintSeen", false)) }
    LaunchedEffect(book.id, controls) {
        if (showHint) {
            if (!controls) kotlinx.coroutines.delay(3500L)
            showHint = false
            prefs.edit().putBoolean("comicImmersiveHintSeen", true).apply()
        }
    }
    var scrollTarget by remember { mutableStateOf<Int?>(null) }
    val ratios = remember(book.id) { mutableStateMapOf<Int, Float>() }
    DisposableEffect(cache) { onDispose { cache.close() } }
    var dialog by remember { mutableStateOf("") }
    val tracker = remember(book.id, book.spine.size, file, remoteSource) {
        ComicEventTracker(ComicEventIdentity.edition(book.id, remoteSource != null, book.spine.size), persist = { event ->
            ComicEventStore.enqueue(context, book, file, remoteSource != null, event)
        })
    }
    val lifecycle = (context as? LifecycleOwner)?.lifecycle
    var foreground by remember(lifecycle) {
        mutableStateOf(lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true)
    }
    DisposableEffect(lifecycle, tracker) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> foreground = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {
                    foreground = false; tracker.finish()
                }
                else -> Unit
            }
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer); tracker.finish() }
    }
    val tracking = foreground && dialog.isEmpty()
    LaunchedEffect(tracking) { if (!tracking) tracker.finish() }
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
    LaunchedEffect(window) {
        window?.let {
            val controller = WindowCompat.getInsetsController(it, it.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
    LaunchedEffect(layout, rtl, fitMode, taps, swipes, brightness, marks, paper, contrast, separateCover, smartNavigation, enhancedDetail, vision) {
        prefs.edit().putString(prefix + "layout", layout).putBoolean(prefix + "rtl", rtl)
            .putString(prefix + "fitMode", fitMode).putBoolean(prefix + "width", fitMode == ComicZoomRules.WIDTH)
            .putBoolean(prefix + "enhancedDetail", enhancedDetail).putBoolean(prefix + "cover", separateCover).putBoolean(prefix + "taps", taps)
            .putString(prefix + "paper", paper).putFloat(prefix + "contrast", contrast)
            .putBoolean(prefix + "swipes", swipes).putBoolean(prefix + "smartNavigation", smartNavigation).putBoolean(prefix + "vision", vision).putFloat(prefix + "brightness", brightness)
            .putStringSet(prefix + "marks", marks.map { it.toString() }.toSet()).apply()
        window?.let { it.attributes = it.attributes.apply { screenBrightness = brightness } }
    }
    fun jump(index: Int, direction: Int = 1, pageTurn: Boolean = false) {
        val target = index.coerceIn(0, book.spine.lastIndex)
        if (target != page) {
            entryDirection = direction
            pendingTurn = if (pageTurn && smoothTurns && layout != "Scroll" && !vision &&
                android.animation.ValueAnimator.areAnimatorsEnabled()) ComicPageTurn(target, direction) else null
            if (pageTurn && turnHaptics && layout != "Scroll") {
                view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        page = target
        if (layout == "Scroll") scrollTarget = page
        save(page)
    }
    fun exit() { save(page); close() }
    BackHandler { if (dialog.isNotEmpty()) dialog = "" else if (!controls) controls = true else exit() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val spread = !vision && (layout == "Spread" || (layout == "Auto" && maxWidth > maxHeight))
        val groups = remember(book.id, spread, separateCover) {
            ComicReadingRules.groups(book.spine.size, spread, separateCover, book.comicSinglePages)
        }
        val groupIndex = ComicReadingRules.groupIndex(groups, page)
        val pages = groups[groupIndex]
        val side = if (pages.size > 1) 2048 else 3072
        val guided = vision && layout != "Scroll"
        var panelBitmap by remember(cache, page, guided) { mutableStateOf<Bitmap?>(null) }
        var panels by remember(cache, page, guided, rtl) { mutableStateOf<List<VisionPanel>?>(null) }
        var panelIndex by remember(cache, page, guided, rtl) { mutableIntStateOf(-1) }
        var manualPanel by remember(cache, page, guided, rtl) { mutableStateOf(false) }
        LaunchedEffect(cache, page, guided, rtl, panelBitmap) {
            val bitmap = panelBitmap ?: return@LaunchedEffect
            if (!guided || panels != null) return@LaunchedEffect
            val detected = try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { GoblinVision.scan(bitmap, rtl) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
            catch (_: OutOfMemoryError) { emptyList() }
            panels = detected
            panelIndex = if (detected.isEmpty()) -1 else if (entryDirection < 0) detected.lastIndex else 0
        }
        fun move(direction: Int) {
            if (layout == "Scroll") jump(page + direction)
            else jump(ComicReadingRules.target(groups, page, direction), direction, pageTurn = true)
        }
        LaunchedEffect(cache, groupIndex, groups, layout, side) {
            if (layout != "Scroll") {
                kotlinx.coroutines.delay(180L)
                cache.prefetch(ComicEngineRules.nextRequests(groups, groupIndex))
            }
        }
        if (layout == "Scroll") {
            val state = rememberLazyListState(page)
            val decodedScroll = remember(cache) { mutableStateMapOf<Int, Boolean>() }
            val visiblePages = if (!tracking || state.isScrollInProgress) emptyList() else state.layoutInfo.let { info ->
                info.visibleItemsInfo.filter { item ->
                    decodedScroll[item.index] == true && ComicVisibilityRules.visible(
                        item.offset, item.size, info.viewportStartOffset, info.viewportEndOffset)
                }.map { it.index }
            }
            LaunchedEffect(tracking, visiblePages) {
                if (tracking && visiblePages.isNotEmpty()) {
                    kotlinx.coroutines.delay(ComicVisibilityRules.DWELL_MS)
                    tracker.viewed(visiblePages)
                }
            }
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
                        fit = ContentScale.FillWidth, natural = true, paper = paper, contrast = contrast,
                        reportReady = { ready -> if (ready) decodedScroll[i] = true else decodedScroll.remove(i) })
                }
            }
        } else {
            LaunchedEffect(layout) { scrollTarget = null }
            val density = LocalDensity.current
            val vw = with(density) { maxWidth.toPx() }
            val vh = with(density) { maxHeight.toPx() }
            val turn = pendingTurn?.takeIf { it.page == page && smoothTurns && !guided &&
                android.animation.ValueAnimator.areAnimatorsEnabled() }
            val turnProgress = remember(cache, pages, turn) { Animatable(if (turn == null) 1f else 0f) }
            val decoded = remember(cache, pages) { mutableStateMapOf<Int, Boolean>() }
            val spreadReady = pages.all { decoded[it] == true }
            LaunchedEffect(tracking, pages, spreadReady) {
                if (tracking && spreadReady) {
                    kotlinx.coroutines.delay(ComicVisibilityRules.DWELL_MS)
                    tracker.viewed(pages)
                }
            }
            LaunchedEffect(turn, spreadReady, turnProgress) {
                if (turn != null && spreadReady) {
                    turnProgress.animateTo(1f, tween(PageTurnRules.COMIC_DURATION_MS, easing = FastOutSlowInEasing))
                    if (pendingTurn == turn) pendingTurn = null
                }
            }
            val turnDistance = turn?.let {
                PageTurnRules.comicOffset(it.direction, rtl, vw, with(density) { 56.dp.toPx() })
            } ?: 0f
            val cellWidth = vw / pages.size
            val fitted = pages.associateWith { ComicZoomRules.fittedSize(cellWidth, vh, ratios[it] ?: 0.67f, if (guided) ComicZoomRules.PAGE else fitMode) }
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
            LaunchedEffect(pages, vw, vh, fitMode, guided) { zoom = 1f; offset = Offset.Zero }
            LaunchedEffect(ready, contentWidth, contentHeight, vw, vh, fitMode, smartNavigation, rtl) {
                if (!guided && ready && needsInitialAnchor && smartNavigation && fitMode != ComicZoomRules.PAGE) {
                    val limitX = ComicReadingRules.panLimit(contentWidth, vw, 1f)
                    val limitY = ComicReadingRules.panLimit(contentHeight, vh, 1f)
                    val sign = if (entryDirection < 0) -1f else 1f
                    offset = Offset(limitX * sign * if (rtl) -1f else 1f, limitY * sign)
                    needsInitialAnchor = false
                }
            }
            LaunchedEffect(contentWidth, contentHeight, vw, vh, zoom) { offset = clampOffset(offset, zoom) }
            LaunchedEffect(panels, panelIndex, manualPanel, ready, contentWidth, contentHeight, vw, vh, fitMode) {
                val panel = panels?.getOrNull(panelIndex)
                if (guided && !manualPanel && ready && panel != null) {
                    needsInitialAnchor = false
                    val focus = GoblinVisionRules.focus(panel, contentWidth, contentHeight, vw, vh)
                    zoom = focus.zoom
                    offset = clampOffset(Offset(focus.x, focus.y), zoom)
                }
            }
            fun advanceArtwork(direction: Int) {
                needsInitialAnchor = false
                val detected = panels
                if (guided && !manualPanel && detected != null && detected.isNotEmpty() && panelIndex in detected.indices) {
                    val next = panelIndex + direction
                    if (next in detected.indices) panelIndex = next
                    else move(direction)
                    return
                }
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
                .pointerInput(page, rtl, taps, smartNavigation, guided, pages, fitMode, contentWidth, contentHeight, vw, vh) {
                    detectTapGestures(onDoubleTap = { point ->
                        needsInitialAnchor = false
                        if (guided) manualPanel = true
                        applyZoom(if (zoom > 1f) 1f else 2.5f, point)
                    }, onTap = { p ->
                        val direction = ComicReadingRules.tapDirection(p.x / size.width, rtl)
                        if (!taps || direction == 0) controls = !controls
                        else if (guided || smartNavigation) advanceArtwork(direction)
                        else if (zoom > 1f) controls = !controls
                        else move(direction)
                    })
                }
                .pointerInput(page, rtl, swipes, smartNavigation, guided, pages, fitMode, contentWidth, contentHeight, vw, vh) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        // A new gesture must always take control of the artwork immediately.
                        pendingTurn = null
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
                                if (guided) manualPanel = true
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
                    .graphicsLayer {
                        scaleX = zoom; scaleY = zoom
                        translationX = offset.x + turnDistance * (1f - turnProgress.value)
                        translationY = offset.y
                    },
                    verticalAlignment = Alignment.CenterVertically) {
                    ComicReadingRules.visualPages(pages, rtl).forEach { i ->
                        key(i) {
                            val dimensions = fitted.getValue(i)
                            ComicImage(cache, i, Modifier
                                .width(with(density) { (dimensions.first * canvasScale).coerceAtLeast(1f).toDp() })
                                .height(with(density) { (dimensions.second * canvasScale).coerceAtLeast(1f).toDp() }),
                                side = renderSide, fit = ContentScale.Fit,
                                paper = paper, contrast = contrast, reportRatio = { ratios[i] = it; decoded[i] = true },
                                reportBitmap = if (guided) { bitmap -> if (panelBitmap == null) panelBitmap = bitmap } else null)
                        }
                    }
                }
            }
        }
        if (controls) {
            ComicTopBar(
                title = book.title,
                runLabel = runLabel,
                bookmarked = page in marks,
                onBack = { exit() },
                onBookmark = { marks = if (page in marks) marks - page else marks + page },
                onSettings = { dialog = "Settings" },
                onHide = { controls = false },
                modifier = Modifier.align(Alignment.TopCenter)
            )
            ComicBottomBar(
                page = page, count = book.spine.size,
                visiblePages = if (layout == "Scroll") listOf(page) else pages,
                layout = layout, fit = fitMode, zoom = zoom,
                canPrevious = if (layout == "Scroll") page > 0 else groupIndex > 0,
                canNext = if (layout == "Scroll") page < book.spine.lastIndex else groupIndex < groups.lastIndex,
                onPrevious = { move(-1) }, onNext = { move(1) },
                onJump = { jump(it, if (it < page) -1 else 1) },
                onPages = { dialog = "Pages" },
                onFit = { fitMode = ComicZoomRules.nextFit(fitMode) },
                onLayout = { dialog = "Settings" },
                onResetZoom = { manualPanel = true; zoom = 1f; offset = Offset.Zero },
                visionLabel = if (!vision) null else if (!guided) "GoblinVision · unavailable in scroll" else when {
                    panels == null -> "GoblinVision · detecting panels"
                    panels.orEmpty().isEmpty() -> "GoblinVision · normal page"
                    manualPanel -> "GoblinVision · manual view"
                    else -> "Panel ${panelIndex + 1} / ${panels.orEmpty().size}"
                },
                onResumePanels = if (guided && manualPanel && panels.orEmpty().isNotEmpty()) { { manualPanel = false } } else null,
                nextIssueTitle = nextIssueTitle?.takeIf {
                    val lastPage = if (layout == "Scroll") page == book.spine.lastIndex else pages.last() == book.spine.lastIndex
                    lastPage && (!guided || panels.orEmpty().isEmpty() || manualPanel || panelIndex == panels.orEmpty().lastIndex)
                },
                nextIssuePrefix = nextIssuePrefix,
                onNextIssue = onNextIssue?.let { action -> { save(book.spine.lastIndex); tracker.finish(); action() } },
                onSyncProgress = onSyncProgress?.let { action -> { action(page) } }, syncing = syncing,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        } else if (showHint) {
            Surface(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(24.dp),
                color = Color(0xE6222528), contentColor = Color.White, shape = MaterialTheme.shapes.large) {
                Text("Tap the center for comic controls", Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if (dialog == "Settings") {
        ComicSettingsDialog(
            layout = layout, onLayout = { layout = it },
            rtl = rtl, onRtl = { rtl = it },
            separateCover = separateCover, onCover = { separateCover = it },
            taps = taps, onTaps = { taps = it },
            swipes = swipes, onSwipes = { swipes = it },
            smoothTurns = smoothTurns, onSmoothTurns = {
                smoothTurns = it; pendingTurn = null
                prefs.edit().putBoolean("comicPageTurnMotion", it).apply()
            },
            turnHaptics = turnHaptics, onTurnHaptics = {
                turnHaptics = it; prefs.edit().putBoolean("comicPageTurnHaptics", it).apply()
            },
            smartNavigation = smartNavigation, onSmartNavigation = { smartNavigation = it },
            vision = vision, onVision = { vision = it },
            fit = fitMode, onFit = { fitMode = it },
            enhancedDetail = enhancedDetail, onDetail = { enhancedDetail = it },
            detailAvailable = budgetMiB >= ComicZoomRules.MIN_DETAIL_BUDGET_MIB,
            paper = paper, onPaper = { paper = it },
            contrast = contrast, onContrast = { contrast = it },
            brightness = brightness, onBrightness = { brightness = it },
            onBookmarks = { dialog = "Bookmarks" },
            onClose = { dialog = "" },
            onLinkLocal = if (remoteSource != null && localComics != null) { { dialog = "LinkLocal" } } else null
        )
    }
    if (dialog == "LinkLocal" && localComics != null) {
        ComicIssueLinkDialog(book, localComics) { dialog = "" }
    }
    if (dialog == "Pages" || dialog == "Bookmarks") {
        ComicPagesDialog(
            count = book.spine.size, page = page, marks = marks,
            bookmarksOnly = dialog == "Bookmarks",
            onFilter = { dialog = if (it) "Bookmarks" else "Pages" },
            onJump = { jump(it, if (it < page) -1 else 1); dialog = ""; controls = false },
            onClose = { dialog = "" }
        ) { i, modifier -> ComicImage(cache, i, modifier, side = 256) }
    }
}
