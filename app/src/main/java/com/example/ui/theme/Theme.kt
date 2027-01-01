package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val CelFrameDarkColorScheme = darkColorScheme(
    primary = StudioAmber,
    onPrimary = StudioOnAmber,
    primaryContainer = StudioAmberDim,
    onPrimaryContainer = StudioAmber,
    secondary = StudioTeal,
    onSecondary = StudioVoid,
    secondaryContainer = StudioTealDim,
    onSecondaryContainer = StudioTeal,
    tertiary = StudioRose,
    onTertiary = StudioVoid,
    background = StudioVoid,
    onBackground = StudioTextPrimary,
    surface = StudioPanel,
    onSurface = StudioTextPrimary,
    surfaceVariant = StudioTrackBed,
    onSurfaceVariant = StudioTextSecondary,
    surfaceContainerLowest = StudioVoid,
    surfaceContainerLow = StudioPanel,
    surfaceContainer = StudioTrackBed,
    surfaceContainerHigh = StudioRaised,
    surfaceContainerHighest = StudioOutline,
    outline = StudioOutline,
    outlineVariant = StudioOutlineSubtle,
    error = StudioError,
    onError = StudioVoid,
    errorContainer = StudioErrorDim,
    onErrorContainer = StudioError
)

private val CelFrameShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun CelFrameTheme(
    content: @Composable () -> Unit
) {
    // Dedicated dark studio UI for accurate color & onion-skin perception
    MaterialTheme(
        colorScheme = CelFrameDarkColorScheme,
        typography = CelFrameTypography,
        shapes = CelFrameShapes,
        content = content
    )
}
