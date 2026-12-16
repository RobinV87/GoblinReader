package online.goblin.reader

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ComicReader(file: File, book: Publication, initialPage: Int, save: (Int) -> Unit, close: () -> Unit) {
    var page by remember(book.id) { mutableIntStateOf(initialPage.coerceIn(0, book.spine.lastIndex)) }
    var widthFit by remember { mutableStateOf(false) }
    var rtl by remember { mutableStateOf(false) }
    var zoom by remember(page, widthFit) { mutableFloatStateOf(1f) }
    var x by remember(page, widthFit) { mutableFloatStateOf(0f) }
    var y by remember(page, widthFit) { mutableFloatStateOf(0f) }
    var error by remember(page) { mutableStateOf("") }
    val bitmap by produceState<Bitmap?>(null, book.id, page) {
        value = null
        try { value = withContext(Dispatchers.IO) { ComicArchive.decode(file, book.spine[page]) } }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "Cannot read page" }
    }
    fun move(delta: Int) { page = (page + delta).coerceIn(0, book.spine.lastIndex); save(page) }
    BackHandler { save(page); close() }
    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { save(page); close() }) { Text("Back") }
            Text(book.title, Modifier.weight(1f), color = Color.White, maxLines = 1)
            TextButton(onClick = { widthFit = !widthFit }) { Text(if (widthFit) "Width" else "Fit") }
            TextButton(onClick = { rtl = !rtl }) { Text(if (rtl) "RTL" else "LTR") }
        }
        Box(Modifier.weight(1f).fillMaxWidth()
            .pointerInput(page, rtl, zoom > 1f) {
                if (zoom <= 1f) {
                    var drag = 0f
                    detectHorizontalDragGestures(onDragStart = { drag = 0f }, onDragEnd = {
                        if (kotlin.math.abs(drag) > 80f) move(if ((drag < 0) != rtl) 1 else -1)
                    }) { _, amount -> drag += amount }
                }
            }
            .pointerInput(page, widthFit) {
                detectTransformGestures { _, pan, scale, _ ->
                    zoom = (zoom * scale).coerceIn(1f, 5f)
                    if (zoom > 1f || widthFit) {
                        x = (x + pan.x).coerceIn(-size.width * zoom, size.width * zoom)
                        y = (y + pan.y).coerceIn(-size.height * zoom, size.height * zoom)
                    } else { x = 0f; y = 0f }
                }
            }, contentAlignment = Alignment.Center) {
            val image = bitmap
            if (image != null) Image(image.asImageBitmap(), "Page " + (page + 1),
                Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = x, translationY = y),
                contentScale = if (widthFit) ContentScale.FillWidth else ContentScale.Fit)
            else if (error.isNotEmpty()) Text(error, color = Color.White)
            else CircularProgressIndicator()
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = page > 0, onClick = { move(-1) }) { Text("Previous") }
            Text("${page + 1} / ${book.spine.size}", color = Color.White)
            TextButton(enabled = page < book.spine.lastIndex, onClick = { move(1) }) { Text("Next") }
        }
    }
}
