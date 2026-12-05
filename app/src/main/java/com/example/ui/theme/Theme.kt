package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val CutFlowDarkColorScheme = darkColorScheme(
    primary = ElectricViolet,
    onPrimary = CrispWhite,
    primaryContainer = VioletContainer,
    onPrimaryContainer = OnVioletContainer,
    secondary = CyanTeal,
    onSecondary = ObsidianBg,
    secondaryContainer = CyanContainer,
    onSecondaryContainer = OnCyanContainer,
    tertiary = AmberSpark,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = CrispWhite,
    surface = GraphiteSurface,
    onSurface = CrispWhite,
    surfaceVariant = SlateCard,
    onSurfaceVariant = SoftSilver,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = GraphiteSurface,
    surfaceContainer = SlateCard,
    surfaceContainerHigh = SlateElevated,
    outline = HairlineOutline,
    outlineVariant = SlateElevated,
    error = CoralError,
    onError = ObsidianBg
)

val CutFlowShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun CutFlowTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = CutFlowDarkColorScheme,
        typography = CutFlowTypography,
        shapes = CutFlowShapes,
        content = content
    )
}
