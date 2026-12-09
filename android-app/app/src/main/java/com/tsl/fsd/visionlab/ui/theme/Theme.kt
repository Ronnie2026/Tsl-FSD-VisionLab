package com.tsl.fsd.visionlab.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgDark = Color(0xFF0D131D)
val CardDark = Color(0xFF151E2A)
val CardElevated = Color(0xFF1B2736)
val BorderLine = Color(0xFF2C3A4B)
val TextPrimary = Color(0xFFEEF4FA)
val TextSecondary = Color(0xFFA8B6C6)
val AccentCyan = Color(0xFF77E2CE)
val AccentGreenBg = Color(0xFF183A35)
val WarnAmber = Color(0xFFFFD28E)
val WarnAmberBg = Color(0xFF32291C)
val DangerRed = Color(0xFFFF8A8A)
val DangerRedBg = Color(0xFF3A1D22)

private val VisionDarkScheme = darkColorScheme(
    primary = AccentCyan,
    onPrimary = Color(0xFF06231E),
    secondary = WarnAmber,
    onSecondary = Color(0xFF2B1D06),
    background = BgDark,
    onBackground = TextPrimary,
    surface = CardDark,
    onSurface = TextPrimary,
    surfaceVariant = CardElevated,
    onSurfaceVariant = TextSecondary,
    outline = BorderLine,
    error = DangerRed
)

@Composable
fun VisionLabTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VisionDarkScheme,
        content = content
    )
}
