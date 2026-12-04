
package com.tune.ringora.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8B85FF),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF292451),
    onPrimaryContainer = Color(0xFFE6E2FF),

    secondary = Color(0xFF63D6D0),
    onSecondary = Color(0xFF003735),

    background = Color(0xFF0B0D16),
    onBackground = Color(0xFFF4F3FA),

    surface = Color(0xFF151827),
    onSurface = Color(0xFFF4F3FA),

    surfaceVariant = Color(0xFF252A3B),
    onSurfaceVariant = Color(0xFFB8BCD0),

    outline = Color(0xFF444A60)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF5146D8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE8E5FF),
    onPrimaryContainer = Color(0xFF21176E),

    secondary = Color(0xFF087E78),
    onSecondary = Color.White,

    background = Color(0xFFF7F8FC),
    onBackground = Color(0xFF171827),

    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF171827),

    surfaceVariant = Color(0xFFEEF0F7),
    onSurfaceVariant = Color(0xFF62677A),

    outline = Color(0xFFD9DCE7)
)

@Composable
fun RingoraTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
