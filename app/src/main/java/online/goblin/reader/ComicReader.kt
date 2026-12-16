package online.goblin.reader

import android.app.Activity
import android.graphics.Bitmap
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

private class ComicCache(private val file: File, private val book: Publication) {
    private val cache = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    suspend fun load(index: Int, side: Int): Bitmap = withContext(Dispatchers.IO) {
        val key = "$index:$side"
        cache.get(key) ?: ComicArchive.decode(file, book.spine[index], side).also { cache.put(key, it) }
    }
}

@Composable
private fun ComicImage(cache: ComicCache, index: Int, modifier: Modifier, side: Int = 3072, fit: ContentScale = ContentScale.Fit, natural: Boolean = false, paper: String = "Original", contrast: Float = 1f) {
    var failed by remember(index, side) { mutableStateOf(false) }
    val image by produceState<Bitmap?>(null, cache, index, side) {
        value = null
        try { value = cache.load(index, side) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { failed = true }
    }
    val bitmap = image
    if (bitmap != null) Image(bitmap.asImageBitmap(), "Page " + (index + 1),
        if (natural) modifier.aspectRatio(bitmap.width.toFloat() / bitmap.height) else modifier, contentScale = fit, colorFilter = comicPaperFilter(paper, contrast))
    else Box(if (natural) modifier.height(240.dp) else modifier, contentAlignment = Alignment.Center) {
        if (failed) Text("Cannot read page", color = Color.White) else CircularProgressIndicator()
    }
}

@Composable
fun ComicReader(file: File, book: Publication, initialPage: Int, save: (Int) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("reader", 0) }
    val prefix = "comicOptions:" + book.id + ":"
    val cache = remember(book.id) { ComicCache(file, book) }
    var page by remember(book.id) { mutableIntStateOf(initialPage.coerceIn(0, book.spine.lastIndex)) }
    var layout by remember(book.id) { mutableStateOf(prefs.getString(prefix + "layout", "Auto") ?: "Auto") }
    var rtl by remember(book.id) { mutableStateOf(prefs.getBoolean(prefix + "rtl", false)) }
    var paper by remember(book.id) { mutableStateOf(prefs.getString(prefix + "paper", "Original") ?: "Original") }
    var contrast by remember(book.id) { mutableFloatStateOf(prefs.getFloat(prefix + "contrast", 1f).coerceIn(0.7f, 1.4f)) }
    var widthFit by remember(book.id) { mutableStateOf(prefs.getBoolean(prefix + "width", false)) }
    var taps by remember(book.id) { mutableStateOf(prefs.getBoolean(prefix + "taps", true)) }
    var swipes by remember(book.id) { mutableStateOf(prefs.getBoolean(prefix + "swipes", true)) }
    var brightness by remember(book.id) { mutableFloatStateOf(prefs.getFloat(prefix + "brightness", -1f)) }
    var marks by remember(book.id) { mutableStateOf(prefs.getStringSet(prefix + "marks", emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()) }
    var controls by remember { mutableStateOf(true) }
    var dialog by remember { mutableStateOf("") }
    var zoom by remember(page, layout, widthFit) { mutableFloatStateOf(1f) }
    var offset by remember(page, layout, widthFit) { mutableStateOf(Offset.Zero) }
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
    LaunchedEffect(layout, rtl, widthFit, taps, swipes, brightness, marks, paper, contrast) {
        prefs.edit().putString(prefix + "layout", layout).putBoolean(prefix + "rtl", rtl)
            .putBoolean(prefix + "width", widthFit).putBoolean(prefix + "taps", taps)
            .putString(prefix + "paper", paper).putFloat(prefix + "contrast", contrast)
            .putBoolean(prefix + "swipes", swipes).putFloat(prefix + "brightness", brightness)
            .putStringSet(prefix + "marks", marks.map { it.toString() }.toSet()).apply()
        window?.let { it.attributes = it.attributes.apply { screenBrightness = brightness } }
    }
    fun jump(index: Int) { page = index.coerceIn(0, book.spine.lastIndex); save(page) }
    fun exit() { save(page); close() }
    BackHandler { if (dialog.isNotEmpty()) dialog = "" else if (!controls) controls = true else exit() }
    LaunchedEffect(page, layout) {
        if (layout != "Scroll") for (i in listOf(page + 1, page - 1, page + 2)) {
            if (i in book.spine.indices) try { cache.load(i, 3072) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) {}
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val spread = layout == "Spread" || (layout == "Auto" && maxWidth > maxHeight)
        val count = if (spread && page != 0 && page < book.spine.lastIndex) 2 else 1
        fun move(direction: Int) {
            val step = if (!spread) 1 else if (direction > 0) count else if (page <= 2) 1 else 2
            jump(page + direction * step)
        }
        if (layout == "Scroll") {
            val state = rememberLazyListState(page)
            LaunchedEffect(state) { snapshotFlow { state.firstVisibleItemIndex }.collect { jump(it) } }
            LaunchedEffect(page) { if (abs(state.firstVisibleItemIndex - page) > 0) state.scrollToItem(page) }
            LazyColumn(state = state, modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(onTap = { controls = !controls })
            }) {
                items(book.spine.size) { i -> ComicImage(cache, i, Modifier.fillMaxWidth(), side = 2048, fit = ContentScale.FillWidth, natural = true, paper = paper, contrast = contrast) }
            }
        } else {
            Box(Modifier.fillMaxSize().clipToBounds()
                .pointerInput(page, rtl, taps, count) {
                    detectTapGestures(onDoubleTap = {
                        zoom = if (zoom > 1f) 1f else 2.5f
                        offset = Offset.Zero
                    }, onTap = { p ->
                        val fraction = p.x / size.width
                        if (!taps || zoom > 1f || fraction in 0.30f..0.70f) controls = !controls
                        else move(if ((fraction > 0.70f) != rtl) 1 else -1)
                    })
                }
                .pointerInput(page, rtl, swipes, count, widthFit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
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
                                if (multi) zoom = (zoom * event.calculateZoom()).coerceIn(1f, 5f)
                                if (zoom > 1f || widthFit) {
                                    val limitX = size.width * (zoom - 1f) / 2f
                                    val limitY = size.height * (zoom - 1f) / 2f + if (widthFit) size.height.toFloat() else 0f
                                    offset = Offset((offset.x + pan.x).coerceIn(-limitX, limitX), (offset.y + pan.y).coerceIn(-limitY, limitY))
                                } else offset = Offset.Zero
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (!multi && zoom <= 1f && swipes && abs(drag.x) > 64.dp.toPx() && abs(drag.x) > abs(drag.y)) {
                            move(if ((drag.x < 0) != rtl) 1 else -1)
                        }
                    }
                }, contentAlignment = Alignment.Center) {
                Row(Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = offset.x, translationY = offset.y)) {
                    val indices = (page until page + count).toList().let { if (rtl) it.reversed() else it }
                    indices.forEach { i -> ComicImage(cache, i, Modifier.weight(1f).fillMaxHeight(), fit = if (widthFit) ContentScale.FillWidth else ContentScale.Fit, paper = paper, contrast = contrast) }
                }
            }
        }
        if (controls) {
            Surface(Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding(), color = Color(0xE6202620)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { exit() }) { Text("Back") }
                    Text(book.title, Modifier.weight(1f), maxLines = 1, color = Color.White)
                    TextButton(onClick = { marks = if (page in marks) marks - page else marks + page }) { Text(if (page in marks) "★" else "☆") }
                    TextButton(onClick = { dialog = "Settings" }) { Text("Settings") }
                }
            }
            Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding(), color = Color(0xE6202620)) {
                Column(Modifier.padding(horizontal = 12.dp)) {
                    Text("Page ${page + 1} / ${book.spine.size} · ${(page + 1) * 100 / book.spine.size}%")
                    if (book.spine.size > 1) Slider(value = page.toFloat(), onValueChange = { jump(it.roundToInt()) }, valueRange = 0f..book.spine.lastIndex.toFloat())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        TextButton(onClick = { move(-1) }) { Text("‹") }
                        TextButton(onClick = { dialog = "Pages" }) { Text("Pages") }
                        TextButton(onClick = { widthFit = !widthFit }) { Text(if (widthFit) "Width" else "Fit") }
                        TextButton(onClick = { dialog = "Settings" }) { Text(layout) }
                        TextButton(onClick = { move(1) }) { Text("›") }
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
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(taps, { taps = it }); Text("Tap zones") }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(swipes, { swipes = it }); Text("Swipe navigation") }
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
