package online.goblin.reader

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.html.cssSelector

internal data class StorySparkAnchor(val bookId: String, val raw: String)

@OptIn(ExperimentalReadiumApi::class)
private fun loadStorySpark(context: Context, anchor: StorySparkAnchor): List<MemoryPassage> {
    if (!anchor.bookId.matches(Regex("[a-f0-9]{64}")) || !BackupPreferences.validLocator(anchor.raw)) return emptyList()
    val prefs = context.getSharedPreferences("reader", Context.MODE_PRIVATE)
    fun valid() = prefs.getBoolean(StorySparkRules.PREFERENCE, false) &&
        prefs.getString("locator:${anchor.bookId}", null) == anchor.raw
    if (!valid()) return emptyList()
    val locator = Locator.fromJSON(JSONObject(anchor.raw)) ?: return emptyList()
    val file = File(context.filesDir, "books/${anchor.bookId}.epub")
    if (!file.isFile || !context.getDatabasePath("book_brain.db").exists()) return emptyList()
    // Reuse the existing extracted index only. No indexing, graph construction, or network.
    val passages = BookBrainStore(context).withOpenStore { store ->
        val snapshot = store.load(anchor.bookId, store.fileHash(file), includeGraph = false)
            ?: return@withOpenStore emptyList<MemoryPassage>()
        StorySparkRules.passages(snapshot.elements, snapshot.descriptors, locator.href.toString(), locator.locations.cssSelector)
    }
    return if (valid()) passages else emptyList()
}

@Composable
internal fun StorySparkPreview(anchor: StorySparkAnchor) {
    val context = LocalContext.current.applicationContext
    // Reset both result and expansion immediately if the saved position or book changes.
    key(anchor) {
        val passages by produceState(emptyList<MemoryPassage>(), anchor, context) {
            value = withContext(Dispatchers.IO) {
                try { loadStorySpark(context, anchor) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { emptyList() }
            }
        }
        var expanded by remember { mutableStateOf(false) }
        if (passages.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.fillMaxWidth().testTag("spark-preview"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("A moment from your story", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
                Text("“${passages.first().text}”", style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Serif))
                if (expanded) passages.drop(1).forEach { passage ->
                    Text("“${passage.text}”", style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Serif))
                }
                Text("From before your saved reading position", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (passages.size > 1) TextButton(onClick = { expanded = !expanded },
                    modifier = Modifier.testTag("spark-expand")) {
                    Text(if (expanded) "Show less" else "Refresh my memory")
                }
            }
        }
    }
}
