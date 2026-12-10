package com.tsl.fsd.visionlab.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val BgDark = Color(0xFF090D16)
val CardDark = Color(0xFF151C29)
val CardElevated = Color(0xFF202A3B)
val BorderLine = Color(0xFF303B4D)
val TextPrimary = Color(0xFFF1F5FF)
val TextSecondary = Color(0xFFACB9CC)
val AccentCyan = Color(0xFFC0DCFF)
val AccentGreenBg = Color(0xFF21364C)
val WarnAmber = Color(0xFFFFD28E)
val WarnAmberBg = Color(0xFF32291C)
val DangerRed = Color(0xFFFF8A8A)
val DangerRedBg = Color(0xFF3A1D22)

private val VisionDarkScheme = darkColorScheme(
    primary = AccentCyan,
    onPrimary = Color(0xFF0D1B2D),
    secondary = WarnAmber,
    onSecondary = Color(0xFF2B1D06),
    secondaryContainer = Color(0xFF2A4160),
    onSecondaryContainer = TextPrimary,
    background = BgDark,
    onBackground = TextPrimary,
    surface = CardDark,
    onSurface = TextPrimary,
    surfaceVariant = CardElevated,
    onSurfaceVariant = TextSecondary,
    outline = BorderLine,
    error = DangerRed
)

internal fun Modifier.glassSurface(radius: Dp, elevation: Dp = 0.dp): Modifier {
    val shape = RoundedCornerShape(radius)
    return shadow(elevation, shape)
        .clip(shape)
        .background(
            Brush.verticalGradient(
                listOf(Color(0xD925354F), Color(0xF0131B2A), Color(0xF4101725))
            )
        )
        .border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                listOf(Color(0x75CADFFF), Color(0x1ACADFFF), Color(0x30CADFFF))
            ),
            shape = shape
        )
}

@Composable
fun VisionLabTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VisionDarkScheme,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(26.dp)
        ),
        content = content
    )
}
