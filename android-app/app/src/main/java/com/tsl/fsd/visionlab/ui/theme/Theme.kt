package com.tsl.fsd.visionlab.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class AppTheme(val key: String, val title: String) {
    NIGHT("night", "暗夜精灵"),
    MOON("moon", "皎白月光");

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: NIGHT
    }
}

val LocalAppTheme = staticCompositionLocalOf { AppTheme.NIGHT }
val Moonlight @Composable get() = LocalAppTheme.current == AppTheme.MOON
val BgDark @Composable get() = MaterialTheme.colorScheme.background
val CardDark @Composable get() = MaterialTheme.colorScheme.surface
val CardElevated @Composable get() = MaterialTheme.colorScheme.surfaceVariant
val BorderLine @Composable get() = MaterialTheme.colorScheme.outline
val TextPrimary @Composable get() = MaterialTheme.colorScheme.onSurface
val TextSecondary @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val AccentCyan @Composable get() = MaterialTheme.colorScheme.primary
val WarnAmber @Composable get() = MaterialTheme.colorScheme.secondary
val DangerRed @Composable get() = MaterialTheme.colorScheme.error
val VideoPanel @Composable get() = if (Moonlight) BgDark else Color(0xFF0C1420)

// Contrast against camera footage is independent of the surrounding interface.
val HudBlue = Color(0xFFC0DCFF)
val HudAmber = Color(0xFFFFD28E)

private val VisionDarkScheme = darkColorScheme(
    primary = HudBlue,
    onPrimary = Color(0xFF0D1B2D),
    secondary = HudAmber,
    onSecondary = Color(0xFF2B1D06),
    secondaryContainer = Color(0xFF2A4160),
    onSecondaryContainer = Color(0xFFF1F5FF),
    background = Color(0xFF090D16),
    onBackground = Color(0xFFF1F5FF),
    surface = Color(0xFF151C29),
    onSurface = Color(0xFFF1F5FF),
    surfaceVariant = Color(0xFF202A3B),
    onSurfaceVariant = Color(0xFFACB9CC),
    outline = Color(0xFF303B4D),
    error = Color(0xFFFF8A8A)
)

private val VisionLightScheme = lightColorScheme(
    primary = Color(0xFF1858A8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEBFF),
    onPrimaryContainer = Color(0xFF0A336B),
    secondary = Color(0xFF895000),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCEBFF),
    onSecondaryContainer = Color(0xFF103F80),
    background = Color(0xFFF6F8FC),
    onBackground = Color(0xFF14243B),
    surface = Color.White,
    onSurface = Color(0xFF14243B),
    surfaceVariant = Color(0xFFEBF0F8),
    onSurfaceVariant = Color(0xFF475971),
    outline = Color(0xFFBDCBDE),
    outlineVariant = Color(0xFFD4DFED),
    error = Color(0xFFB31C32)
)

@Composable
internal fun Modifier.glassSurface(radius: Dp, elevation: Dp = 0.dp): Modifier {
    val shape = RoundedCornerShape(radius)
    val light = Moonlight
    return shadow(elevation, shape)
        .clip(shape)
        .background(
            Brush.verticalGradient(
                if (light) listOf(Color.White, Color(0xFFF1F6FE))
                else listOf(Color(0xD925354F), Color(0xF0131B2A), Color(0xF4101725))
            )
        )
        .border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                if (light) listOf(Color.White, Color(0xFFCAD8EB))
                else listOf(Color(0x75CADFFF), Color(0x1ACADFFF), Color(0x30CADFFF))
            ),
            shape = shape
        )
}

@Composable
fun VisionLabTheme(theme: AppTheme, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (theme == AppTheme.MOON) VisionLightScheme else VisionDarkScheme,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(26.dp)
        ),
        content = { CompositionLocalProvider(LocalAppTheme provides theme, content = content) }
    )
}
