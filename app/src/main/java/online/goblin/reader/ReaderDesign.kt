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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

@Composable
internal fun ReadingRoomTheme(appearance: String, content: @Composable () -> Unit) {
    val dark = appearance == "night" || (appearance == "system" && isSystemInDarkTheme())
    val colors = if (dark) darkColorScheme(
        primary = Color(0xFFB5D39B), onPrimary = Color(0xFF203318),
        primaryContainer = Color(0xFF30442B), onPrimaryContainer = Color(0xFFD8EAC6),
        secondaryContainer = Color(0xFF3C3529), onSecondaryContainer = Color(0xFFF0DABB),
        background = Color(0xFF121712), onBackground = Color(0xFFE9E9DF),
        surface = Color(0xFF1B221B), onSurface = Color(0xFFE9E9DF),
        surfaceVariant = Color(0xFF303A30), onSurfaceVariant = Color(0xFFBCC7B8),
        surfaceContainer = Color(0xFF1E281E), surfaceContainerHigh = Color(0xFF293329),
        outline = Color(0xFF899786), outlineVariant = Color(0xFF3C493D)
    ) else lightColorScheme(
        primary = Color(0xFF375B37), onPrimary = Color.White,
        primaryContainer = Color(0xFFDDEACD), onPrimaryContainer = Color(0xFF243E25),
        secondaryContainer = Color(0xFFF0DFC5), onSecondaryContainer = Color(0xFF503B20),
        background = Color(0xFFF8F5EC), onBackground = Color(0xFF262C25),
        surface = Color(0xFFFFFCF4), onSurface = Color(0xFF262C25),
        surfaceVariant = Color(0xFFE4E8DB), onSurfaceVariant = Color(0xFF515C4E),
        surfaceContainer = Color(0xFFF0EEE4), surfaceContainerHigh = Color(0xFFE8E8DC),
        outline = Color(0xFF717D6C), outlineVariant = Color(0xFFC9D0C2)
    )
    MaterialTheme(colorScheme = colors, shapes = Shapes(
        extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(20.dp),
        extraLarge = RoundedCornerShape(26.dp)
    ), content = content)
}

internal fun roomTabTitle(index: Int) = when(index) {
    0 -> "Reading room"
    1 -> "Library"
    2 -> "Settings"
    else -> "Sources"
}

@Composable
internal fun RoomHeading(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Serif))
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun RoomSection(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif))
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
internal fun RoomNavigation(tab: Int, enabled: Boolean, wide: Boolean, select: (Int) -> Unit) {
    val order = listOf(0, 1, 3, 2)
    if (wide) NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
        for (index in order) NavigationRailItem(
            modifier = Modifier.testTag("reader-tab-$index"), selected = tab == index,
            enabled = enabled, onClick = { select(index) },
            icon = { RoomIcon(index) }, label = { Text(if (index == 0) "Home" else roomTabTitle(index)) }
        )
    } else NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
        for (index in order) NavigationBarItem(
            modifier = Modifier.testTag("reader-tab-$index"), selected = tab == index,
            enabled = enabled, onClick = { select(index) },
            icon = { RoomIcon(index) }, label = { Text(if (index == 0) "Home" else roomTabTitle(index)) }
        )
    }
}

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
    LinearProgressIndicator(progress = { progress.coerceIn(0f,1f) }, modifier = modifier.fillMaxWidth().height(4.dp),
        trackColor = MaterialTheme.colorScheme.outlineVariant)
}
