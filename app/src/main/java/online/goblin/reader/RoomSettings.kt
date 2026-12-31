package online.goblin.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.text.font.FontFamily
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

private data class AppThemeChoice(val value: String, val label: String, val description: String)
private val appThemes = listOf(
    AppThemeChoice("night", "Night", "Forest green · original"),
    AppThemeChoice("paper", "Paper", "Warm cream · light"),
    AppThemeChoice("midnight", "Midnight", "Deep indigo · dark"),
    AppThemeChoice("slate", "Slate", "Soft monochrome · dark"),
    AppThemeChoice("system", "System", "Follow your device")
)

@Composable
internal fun SettingsAppearance(appearance: String, enabled: Boolean, onSelect: (String) -> Unit) {
    Column(Modifier.padding(12.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Choose your reading room", style = MaterialTheme.typography.titleMedium)
        Text("Preview each app theme. Tap to apply immediately. Book page colors are independent.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val selected = appThemes.firstOrNull { it.value == appearance } ?: appThemes.first()
        ReadingRoomTheme(selected.value) { ThemeSample(large = true) }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 500.dp) 2 else 1
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                appThemes.chunked(columns).forEach { choices ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        choices.forEach { choice ->
                            Surface(Modifier.weight(1f).selectable(selected = appearance == choice.value,
                                enabled = enabled, role = Role.RadioButton, onClick = { onSelect(choice.value) })
                                .testTag("app-theme-" + choice.value), shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(if (appearance == choice.value) 2.dp else 1.dp,
                                    if (appearance == choice.value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                                color = MaterialTheme.colorScheme.surfaceContainer) {
                                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Box(Modifier.width(90.dp)) {
                                        ReadingRoomTheme(choice.value) { ThemeSample(large = false) }
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(choice.label, style = MaterialTheme.typography.titleSmall)
                                        Text(choice.description, style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    RadioButton(selected = appearance == choice.value, onClick = null, enabled = enabled)
                                }
                            }
                        }
                        repeat(columns - choices.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeSample(large: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.background, contentColor = colors.onBackground, shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column(Modifier.padding(if (large) 14.dp else 6.dp), verticalArrangement = Arrangement.spacedBy(if (large) 10.dp else 4.dp)) {
            if (large) Text("The Den", style = MaterialTheme.typography.titleMedium)
            Surface(color = colors.surfaceContainer, contentColor = colors.onSurface, shape = MaterialTheme.shapes.small) {
                Row(Modifier.fillMaxWidth().padding(if (large) 10.dp else 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = colors.primaryContainer, shape = MaterialTheme.shapes.extraSmall, modifier = Modifier.width(if (large) 38.dp else 16.dp).aspectRatio(0.66f)) {}
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (large) {
                            Text("Your next chapter", style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Serif))
                            Text("Your current read", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        } else {
                            Surface(color = colors.onSurfaceVariant, modifier = Modifier.fillMaxWidth().height(3.dp)) {}
                            Surface(color = colors.outline, modifier = Modifier.fillMaxWidth(.65f).height(2.dp)) {}
                        }
                        RoomProgress(.45f)
                    }
                }
            }
            Surface(color = colors.primary, contentColor = colors.onPrimary, shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().height(if (large) 34.dp else 9.dp)) {
                if (large) Box(contentAlignment = Alignment.Center) { Text("Continue reading", style = MaterialTheme.typography.labelMedium) }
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
