package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val BootForgeDarkScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = OnElectricCyan,
    primaryContainer = DeepCyanContainer,
    onPrimaryContainer = ElectricCyan,
    secondary = AmberPulse,
    onSecondary = ObsidianBg,
    secondaryContainer = AmberContainer,
    onSecondaryContainer = AmberPulse,
    tertiary = EmeraldReady,
    onTertiary = ObsidianBg,
    tertiaryContainer = EmeraldContainer,
    onTertiaryContainer = EmeraldReady,
    error = CrimsonError,
    onError = IceWhite,
    errorContainer = CrimsonContainer,
    onErrorContainer = CrimsonError,
    background = ObsidianBg,
    onBackground = IceWhite,
    surface = SlateSurface,
    onSurface = IceWhite,
    surfaceVariant = SlateSurfaceElevated,
    onSurfaceVariant = SlateTextSecondary,
    surfaceContainerLow = SlateSurface,
    surfaceContainer = SlateSurfaceElevated,
    surfaceContainerHigh = SlateSurfaceHigh,
    outline = SteelBorder,
    outlineVariant = SlateSurfaceHigh,
)

@Composable
fun BootForgeTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = BootForgeDarkScheme,
        typography = Typography,
        content = content,
    )
}
