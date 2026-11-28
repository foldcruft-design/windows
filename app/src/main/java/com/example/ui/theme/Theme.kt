package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val BootForgeMonochromeGlassScheme = lightColorScheme(
    primary = InkBlack,
    onPrimary = GlassWhite,
    primaryContainer = GlassMist,
    onPrimaryContainer = InkBlack,
    secondary = InkCharcoal,
    onSecondary = GlassWhite,
    secondaryContainer = GlassStone,
    onSecondaryContainer = InkBlack,
    tertiary = InkSecondary,
    onTertiary = GlassWhite,
    tertiaryContainer = GlassMist,
    onTertiaryContainer = InkBlack,
    error = InkCharcoal,
    onError = GlassWhite,
    errorContainer = GlassStone,
    onErrorContainer = InkBlack,
    background = CanvasAlabaster,
    onBackground = InkBlack,
    surface = GlassWhite,
    onSurface = InkBlack,
    surfaceVariant = GlassMist,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLow = CanvasAlabaster,
    surfaceContainer = GlassMist,
    surfaceContainerHigh = GlassStone,
    outline = HairlineBorder,
    outlineVariant = GlassStone,
)

@Composable
fun BootForgeTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = BootForgeMonochromeGlassScheme,
        typography = Typography,
        content = content,
    )
}
