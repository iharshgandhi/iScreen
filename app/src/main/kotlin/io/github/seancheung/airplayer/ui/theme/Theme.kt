package io.github.seancheung.airplayer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val FireTvDarkColorScheme = darkColorScheme(
    primary = Color(0xFF8CF5CA),
    onPrimary = Color(0xFF08110E),
    primaryContainer = Color(0xFF17382C),
    onPrimaryContainer = Color(0xFF8CF5CA),
    secondary = Color(0xFF8CF5CA),
    onSecondary = Color(0xFF08110E),
    background = Color(0xFF0B1015),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF131920),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF1B232C),
    onSurfaceVariant = Color(0xFFB4C0CC),
    surfaceContainerHigh = Color(0xFF161E26),
    outline = Color(0xFF2B3642),
    outlineVariant = Color(0xFF1E2630)
)

// Always use a dark color scheme for 10-foot TV playback and menus.
@Composable
fun AirPlayTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FireTvDarkColorScheme,
        content = content
    )
}
