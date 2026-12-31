package online.goblin.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@Composable
internal fun ReadingRoomTheme(appearance: String, content: @Composable () -> Unit) {
    val dark = appearance in setOf("night", "midnight", "slate") || (appearance == "system" && isSystemInDarkTheme())
    val base = if (dark) darkColorScheme(
        primary = Color(0xFFA8BF92), onPrimary = Color(0xFF182117),
        primaryContainer = Color(0xFF30442B), onPrimaryContainer = Color(0xFFD8EAC6),
        secondaryContainer = Color(0xFF303C2E), onSecondaryContainer = Color(0xFFE0EBD5),
        background = Color(0xFF141914), onBackground = Color(0xFFF1EEE5),
        surface = Color(0xFF1D241D), onSurface = Color(0xFFF1EEE5),
        surfaceVariant = Color(0xFF303B30), onSurfaceVariant = Color(0xFFB9C1B5),
        surfaceContainer = Color(0xFF202820), surfaceContainerHigh = Color(0xFF273127),
        outline = Color(0xFF899587), outlineVariant = Color(0xFF3A463A)
    ) else lightColorScheme(
        primary = Color(0xFF375B37), onPrimary = Color.White,
        primaryContainer = Color(0xFFDDEACD), onPrimaryContainer = Color(0xFF243E25),
        secondaryContainer = Color(0xFFE4EAD9), onSecondaryContainer = Color(0xFF31442B),
        background = Color(0xFFF8F5EE), onBackground = Color(0xFF262C25),
        surface = Color(0xFFFFFCF4), onSurface = Color(0xFF262C25),
        surfaceVariant = Color(0xFFE4E8DB), onSurfaceVariant = Color(0xFF515C4E),
        surfaceContainer = Color(0xFFF0EEE4), surfaceContainerHigh = Color(0xFFE8E8DC),
        outline = Color(0xFF717D6C), outlineVariant = Color(0xFFC9D0C2)
    )
    val colors = when (appearance) {
        "midnight" -> base.copy(primary = Color(0xFFBBC8F0), onPrimary = Color(0xFF1B294A),
            primaryContainer = Color(0xFF303C60), onPrimaryContainer = Color(0xFFE0E7FF),
            secondaryContainer = Color(0xFF30384E), onSecondaryContainer = Color(0xFFE0E7FF),
            background = Color(0xFF10131D), onBackground = Color(0xFFE6E8F0),
            surface = Color(0xFF191E2B), onSurface = Color(0xFFE6E8F0),
            surfaceVariant = Color(0xFF2C3448), onSurfaceVariant = Color(0xFFBFC6DA),
            surfaceContainer = Color(0xFF1D2333), surfaceContainerHigh = Color(0xFF282E40),
            outline = Color(0xFF8C96B0), outlineVariant = Color(0xFF3B455B))
        "slate" -> base.copy(primary = Color(0xFFC9CED3), onPrimary = Color(0xFF23282D),
            primaryContainer = Color(0xFF3B424A), onPrimaryContainer = Color(0xFFE7EAED),
            secondaryContainer = Color(0xFF373D43), onSecondaryContainer = Color(0xFFE3E7EB),
            background = Color(0xFF16191C), onBackground = Color(0xFFEDEEF0),
            surface = Color(0xFF22262A), onSurface = Color(0xFFEDEEF0),
            surfaceVariant = Color(0xFF363D43), onSurfaceVariant = Color(0xFFC3C8CC),
            surfaceContainer = Color(0xFF272B30), surfaceContainerHigh = Color(0xFF30353A),
            outline = Color(0xFF929AA2), outlineVariant = Color(0xFF454D54))
        else -> base
    }
    MaterialTheme(colorScheme = colors, shapes = Shapes(
        extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(10.dp), large = RoundedCornerShape(12.dp),
        extraLarge = RoundedCornerShape(16.dp)
    ), content = content)
}

internal fun roomTabTitle(index: Int) = when(index) {
    0 -> "The Den"
    1 -> "Library"
    2 -> "Settings"
    else -> "Sources"
}

@Composable
internal fun RoomHeading(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun RoomSection(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
internal fun RoomNavigation(tab: Int, enabled: Boolean, wide: Boolean, updateAvailable: Boolean = false, select: (Int) -> Unit) {
    val order = listOf(0, 1, 3, 2)
    if (wide) NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
        for (index in order) NavigationRailItem(
            modifier = Modifier.testTag("reader-tab-$index"), selected = tab == index,
            enabled = enabled, onClick = { select(index) },
            icon = { if (index == 2 && updateAvailable) BadgedBox(badge = { Badge(containerColor = RoomUpdateAccent) }) { RoomIcon(index) } else RoomIcon(index) },
            label = { Text(if (index == 2 && updateAvailable) "Update" else if (index == 0) "Den" else roomTabTitle(index)) }
        )
    } else NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        for (index in order) NavigationBarItem(
            modifier = Modifier.testTag("reader-tab-$index"), selected = tab == index,
            enabled = enabled, onClick = { select(index) },
            icon = { if (index == 2 && updateAvailable) BadgedBox(badge = { Badge(containerColor = RoomUpdateAccent) }) { RoomIcon(index) } else RoomIcon(index) },
            label = { Text(if (index == 2 && updateAvailable) "Update" else if (index == 0) "Den" else roomTabTitle(index)) }
        )
    }
}

internal val RoomUpdateAccent = Color(0xFFE6A456)

@Composable
private fun RoomIcon(index: Int) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        val u = size.width / 24f
        fun line(vararg points: Float) {
            val p = Path().apply {
                moveTo(points[0]*u, points[1]*u)
                for (i in 2 until points.size step 2) lineTo(points[i]*u, points[i+1]*u)
            }
            drawPath(p, color, style = Stroke(width = 1.65f*u, cap = StrokeCap.Round))
        }
        when(index) {
            0 -> { line(3f,4f,9f,4f,12f,7f,15f,4f,21f,4f,21f,19f,15f,19f,12f,21f,9f,19f,3f,19f,3f,4f); line(12f,7f,12f,21f) }
            1 -> { line(3f,4f,7f,4f,7f,20f,3f,20f,3f,4f); line(9f,4f,13f,4f,13f,20f,9f,20f,9f,4f); line(16f,5f,19f,4f,22f,19f,19f,20f,16f,5f) }
            2 -> { line(3f,6f,21f,6f); line(3f,12f,21f,12f); line(3f,18f,21f,18f); drawCircle(color,2.1f*u,androidx.compose.ui.geometry.Offset(8f*u,6f*u)); drawCircle(color,2.1f*u,androidx.compose.ui.geometry.Offset(16f*u,12f*u)); drawCircle(color,2.1f*u,androidx.compose.ui.geometry.Offset(10f*u,18f*u)) }
            else -> { line(3f,7f,21f,7f,17f,3f); line(21f,7f,17f,11f); line(21f,17f,3f,17f,7f,13f); line(3f,17f,7f,21f) }
        }
    }
}

@Composable
internal fun RoomProgress(progress: Float, modifier: Modifier = Modifier) {
    LinearProgressIndicator(progress = { progress.coerceIn(0f,1f) }, modifier = modifier.fillMaxWidth().height(3.dp),
        trackColor = MaterialTheme.colorScheme.outlineVariant)
}
