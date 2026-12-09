package app.remotecontrolforpc.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Rose = Color(0xFFFF8FA3)
val Plum = Color(0xFF1A0F1F)
val PlumSurface = Color(0xFF24162B)
val PlumRaised = Color(0xFF3A2140)
val Dusk = Color(0xFFC3B4CC)
val Good = Color(0xFF4CD08A)
val Warn = Color(0xFFF2B84B)
val Bad = Color(0xFFFF6B6B)

private val scheme = darkColorScheme(
    primary = Rose,
    onPrimary = Plum,
    secondary = Dusk,
    background = Plum,
    onBackground = Color(0xFFF6EEF8),
    surface = PlumSurface,
    onSurface = Color(0xFFF6EEF8),
    surfaceVariant = PlumRaised,
    onSurfaceVariant = Dusk,
    error = Bad,
)

@Composable
fun RemoteControlForPcTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
