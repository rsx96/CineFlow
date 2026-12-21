package com.cineflow.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val CineFlowColorScheme = darkColorScheme(
    primary = CineFlowColors.Accent,
    onPrimary = CineFlowColors.TextPrimary,
    background = CineFlowColors.Background,
    onBackground = CineFlowColors.TextPrimary,
    surface = CineFlowColors.Surface,
    onSurface = CineFlowColors.TextPrimary,
    surfaceVariant = CineFlowColors.ElevatedSurface,
    onSurfaceVariant = CineFlowColors.TextSecondary,
    error = CineFlowColors.Error,
    onError = CineFlowColors.TextPrimary,
)

@Composable
fun CineFlowTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CineFlowColorScheme,
        typography = CineFlowTypography,
        shapes = CineFlowMaterialShapes,
        content = content,
    )
}
