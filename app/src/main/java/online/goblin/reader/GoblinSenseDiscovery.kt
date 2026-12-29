package online.goblin.reader

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Presentation preferences only. Never grants learning or module consent. */
internal class SenseDiscovery(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("goblin_sense_ui_v1", Context.MODE_PRIVATE))

    val homeShortcut: Boolean get() = prefs.getBoolean("homeShortcut", false)
    val readerShortcut: Boolean get() = prefs.getBoolean("readerShortcut", false)

    fun setShortcuts(home: Boolean, reader: Boolean) {
        prefs.edit().putBoolean("homeShortcut", home).putBoolean("readerShortcut", reader).apply()
    }
}

internal fun senseStatus(sense: GoblinSense): String = when {
    !sense.enabled -> "Learning off"
    sense.paused -> "Adaptation locked"
    else -> sense.mode.name.lowercase().replaceFirstChar { it.uppercase() }
}

@Composable
internal fun SenseHomeShortcut(status: String, busy: Boolean, onOpen: () -> Unit) {
    Surface(onClick = onOpen, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("sense-home-shortcut"),
        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("GoblinSense", style = MaterialTheme.typography.titleSmall)
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Opened only on request. Bounded summaries reuse the existing private learning profile. */
@Composable
internal fun SenseDiscoveryDialog(
    sense: GoblinSense, shortcuts: SenseDiscovery, revision: Int, book: Publication?,
    onChange: () -> Unit, onDismiss: () -> Unit, onOpenReader: () -> Unit
) {
    val status = remember(revision) { senseStatus(sense) }
    val sessionCount = remember(revision) { if (sense.enabled) sense.sessions().size else 0 }
    val suggestionCount = remember(revision) { if (sense.enabled && sense.mode != SenseMode.OBSERVE) sense.suggestions().size else 0 }
    val rate = remember(revision, book?.id) { if (sense.paceEnabled && book != null) sense.paceRate(book.id) else null }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("GoblinSense") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Optional, offline reading intelligence. No account or automatic opt-in. The reader works normally without it.")
                Text(status, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                if (sense.enabled) {
                    Text("$sessionCount active reading intervals in the last 30 days", style = MaterialTheme.typography.bodySmall)
                    if (sense.mode != SenseMode.OBSERVE) Text(
                        if (suggestionCount == 0) "Appearance learning · no confident suggestions yet" else "$suggestionCount appearance suggestions for this time of day",
                        style = MaterialTheme.typography.bodySmall)
                    Text("Pace · " + if (!sense.paceEnabled) "Off" else if (rate == null) "Learning / unavailable" else "~${rate.wpm} words/min · ${if (rate.bookSpecific) "Selected EPUB" else "Across books"}")
                    Text("Environment · " + if (sense.environmentEnabled) "Enabled" else "Off")
                    Text("Memory · " + if (sense.memoryEnabled) "Enabled" else "Off")
                } else {
                    Text("Learning is off. Open the reader controls to enable it and choose any additional modules.", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
                Text("Shortcut visibility", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Show on Home", Modifier.weight(1f))
                    Switch(checked = shortcuts.homeShortcut, onCheckedChange = { shortcuts.setShortcuts(it, shortcuts.readerShortcut); onChange() },
                        modifier = Modifier.testTag("sense-pin-home"))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Show in reader toolbar", Modifier.weight(1f))
                    Switch(checked = shortcuts.readerShortcut, onCheckedChange = { shortcuts.setShortcuts(shortcuts.homeShortcut, it); onChange() },
                        modifier = Modifier.testTag("sense-pin-reader"))
                }
                Text("Both are off by default. Shortcuts do not enable learning. The reader shortcut hides in focus mode and on narrow screens. You can always find GoblinSense in Reading settings.", style = MaterialTheme.typography.bodySmall)
                if (book != null) Text("Reader controls: ${book.title}", maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                else Text("Import an EPUB to open the full reader controls.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = { if (book != null) TextButton(onClick = onOpenReader) { Text("Reader controls") } }
    )
}
