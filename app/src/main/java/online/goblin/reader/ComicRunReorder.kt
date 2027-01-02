package online.goblin.reader

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.abs

/** Keep rows stable while a gesture is active; highlight the target row.
 * Apply only on drop, then persist the whole preview only on Save. */
@Composable
internal fun ComicRunReorder(run: ComicRun, onClose: () -> Unit, onSave: (List<String>) -> Unit) {
    val original = remember(run.id, run.modified) { run.slots.map { it.id } }
    var order by remember(run.id, run.modified) { mutableStateOf(original) }
    val byId = remember(run.id, run.modified) { run.slots.associateBy { it.id } }
    val list = rememberLazyListState()
    var dragging by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableIntStateOf(-1) }
    var dragY by remember { mutableFloatStateOf(0f) }

    fun clearDrag() { dragging = null; target = -1; dragY = 0f }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Reorder issues", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClick = onClose) { Text("Cancel") }
                    Button(onClick = { onSave(order) }, enabled = dragging == null && order != original) { Text("Save") }
                }
                Text("Hold and drag the grip to a visible row, then release. Scroll between drags or use the arrows. Nothing changes until Save.",
                    style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.weight(1f), state = list,
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(order, key = { _, id -> id }) { index, id ->
                        val active = dragging == id
                        val destination = dragging != null && target == index
                        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                            color = when {
                                destination -> MaterialTheme.colorScheme.primaryContainer
                                active -> MaterialTheme.colorScheme.secondaryContainer
                                else -> MaterialTheme.colorScheme.surfaceContainer
                            }) {
                            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(48.dp).testTag("run-drag-$id")
                                    .pointerInput(id, order) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }
                                                if (row != null) {
                                                    dragging = id
                                                    target = index
                                                    dragY = row.offset + row.size / 2f
                                                }
                                            },
                                            onDrag = { change, amount ->
                                                if (dragging == id) {
                                                    change.consume()
                                                    dragY += amount.y
                                                    val nearest = list.layoutInfo.visibleItemsInfo.minByOrNull {
                                                        abs(it.offset + it.size / 2f - dragY)
                                                    }
                                                    if (nearest != null && nearest.index in order.indices) target = nearest.index
                                                }
                                            },
                                            onDragEnd = {
                                                if (dragging == id && target in order.indices)
                                                    order = ComicRunRules.moveTo(order, id, target)
                                                clearDrag()
                                            },
                                            onDragCancel = { clearDrag() }
                                        )
                                    }, contentAlignment = Alignment.Center) {
                                    Text("⠿", style = MaterialTheme.typography.headlineSmall)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text("${index + 1}. ${byId.getValue(id).label}", style = MaterialTheme.typography.titleMedium)
                                    if (destination) Text("Drop here", style = MaterialTheme.typography.labelSmall)
                                }
                                Column {
                                    TextButton(onClick = { order = ComicRunRules.moveTo(order, id, index - 1) },
                                        enabled = dragging == null && index > 0) { Text("↑") }
                                    TextButton(onClick = { order = ComicRunRules.moveTo(order, id, index + 1) },
                                        enabled = dragging == null && index < order.lastIndex) { Text("↓") }
                                }
                            }
                        }
                    }
                }
                TextButton(onClick = { order = original }, enabled = dragging == null && order != original) {
                    Text("Reset preview")
                }
            }
        }
    }
}
