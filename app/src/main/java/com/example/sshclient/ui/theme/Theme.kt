package com.example.sshclient.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val AppColorScheme = darkColorScheme(
    primary = Amber,
    onPrimary = OnAmber,
    primaryContainer = AmberDim,
    onPrimaryContainer = AmberBright,
    inversePrimary = Amber,
    secondary = TextMid,
    onSecondary = Ink0,
    secondaryContainer = Ink4,
    onSecondaryContainer = TextHigh,
    tertiary = LedBlue,
    onTertiary = Ink0,
    tertiaryContainer = LedBlueDim,
    onTertiaryContainer = LedBlue,
    error = LedRed,
    onError = Ink0,
    errorContainer = LedRedDim,
    onErrorContainer = androidx.compose.ui.graphics.Color(0xFFFFC9CB),
    background = Ink0,
    onBackground = TextHigh,
    surface = Ink0,
    onSurface = TextHigh,
    surfaceVariant = Ink3,
    onSurfaceVariant = TextMid,
    surfaceTint = Amber,
    inverseSurface = TextHigh,
    inverseOnSurface = Ink1,
    outline = Outline,
    outlineVariant = LineSoft,
    scrim = androidx.compose.ui.graphics.Color.Black,
    surfaceBright = Ink4,
    surfaceDim = Ink0,
    surfaceContainerLowest = Ink0,
    surfaceContainerLow = Ink1,
    surfaceContainer = Ink2,
    surfaceContainerHigh = Ink3,
    surfaceContainerHighest = Ink4,
)

/** Material 3's own corner scale: 4, 8, 12, 16 and 28 dp. */
private val AppShapes = Shapes()

/**
 * The app ships a single fixed dark scheme. Wallpaper-derived dynamic
 * colour is deliberately not used: it made every install look different
 * and clashed with the status colours.
 */
@Composable
fun SshClientTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AppColorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
