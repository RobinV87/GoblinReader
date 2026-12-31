package online.goblin.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity

@Composable
internal fun RoomSettingsPage(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState())
             .padding(top = 8.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            content()
        }
    }
}

@Composable
internal fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onBackground)
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
            Column(content = content)
        }
    }
}

@Composable
internal fun SettingsNote(message: String) {
    Text(message, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun SettingsRule() {
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun SettingsAction(title: String, subtitle: String? = null, modifier: Modifier = Modifier,
    enabled: Boolean = true, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.small) {
        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.titleLarge,
                color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun SettingsAppearance(appearance: String, enabled: Boolean, onSelect: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("App theme", style = MaterialTheme.typography.bodyLarge)
        Text("Does not change book page colors.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        val choices = listOf("night" to "Night", "paper" to "Paper", "system" to "System")
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val fontScale = LocalDensity.current.fontScale
            if (maxWidth < 260.dp || fontScale > 1.3f) Column {
                choices.forEach { (value, label) ->
                    FilterChip(selected = appearance == value, enabled = enabled, onClick = { onSelect(value) },
                        label = { Text(label) }, modifier = Modifier.fillMaxWidth())
                }
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { (value, label) ->
                    FilterChip(selected = appearance == value, enabled = enabled, onClick = { onSelect(value) },
                        label = { Text(label) }, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

internal enum class SettingsPage(val title: String, val summary: String) {
    HOME("Settings", ""),
    APPEARANCE("Appearance", "App theme"),
    READING("Reading & discovery", "Sanctuary, story reminders, mood and GoblinSense"),
    WIDGET("Home screen widget", "Widget and privacy"),
    LANGUAGE("Language tools", "Vocabulary and dictionaries"),
    STORAGE("Storage & backup", "GoblinSync, export and restore"),
    UPDATES("About & updates", "Version and software updates")
}

@Composable
internal fun SettingsIndex(appearance: String, version: String, updateTag: String?, enabled: Boolean,
    select: (SettingsPage) -> Unit) {
    if (updateTag != null) {
        RoomUpdateNotice(updateTag, enabled) { select(SettingsPage.UPDATES) }
    }
    SettingsGroup("Personalise") {
        SettingsAction(SettingsPage.APPEARANCE.title, "Theme · " + appearance.replaceFirstChar { it.uppercase() },
            modifier = Modifier.testTag("settings-appearance"), enabled = enabled) { select(SettingsPage.APPEARANCE) }
        SettingsRule()
        SettingsAction(SettingsPage.READING.title, SettingsPage.READING.summary,
            modifier = Modifier.testTag("settings-reading"), enabled = enabled) { select(SettingsPage.READING) }
        SettingsRule()
        SettingsAction(SettingsPage.WIDGET.title, SettingsPage.WIDGET.summary,
            modifier = Modifier.testTag("settings-widget"), enabled = enabled) { select(SettingsPage.WIDGET) }
        SettingsRule()
        SettingsAction(SettingsPage.LANGUAGE.title, SettingsPage.LANGUAGE.summary,
            modifier = Modifier.testTag("settings-language"), enabled = enabled) { select(SettingsPage.LANGUAGE) }
    }
    SettingsGroup("Manage") {
        SettingsAction(SettingsPage.STORAGE.title, SettingsPage.STORAGE.summary,
            modifier = Modifier.testTag("settings-storage"), enabled = enabled) { select(SettingsPage.STORAGE) }
        SettingsRule()
        SettingsAction(SettingsPage.UPDATES.title, if (updateTag != null) "Update available · $updateTag" else "Installed · $version",
            modifier = Modifier.testTag("settings-updates"), enabled = enabled) { select(SettingsPage.UPDATES) }
    }
}

@Composable
internal fun SettingsToggle(title: String, subtitle: String, checked: Boolean,
    modifier: Modifier = Modifier, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun RoomUpdateNotice(version: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag("reader-update-notice"),
        color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.medium) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Badge(containerColor = RoomUpdateAccent)
            Column(Modifier.weight(1f)) {
                Text("Update available", style = MaterialTheme.typography.titleSmall)
                Text(version, style = MaterialTheme.typography.bodySmall)
            }
            Text("View ›", style = MaterialTheme.typography.labelLarge)
        }
    }
}
