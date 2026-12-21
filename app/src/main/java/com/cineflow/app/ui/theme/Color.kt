package com.cineflow.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * CineFlow palette (M0.3 values, unchanged). Semantic names are the token surface; the
 * top-level aliases below are kept so existing references remain source-compatible.
 */
object CineFlowColors {
    val Accent = Color(0xFFE50914)
    val Background = Color(0xFF0B0B0F)
    val Surface = Color(0xFF14141A)
    val ElevatedSurface = Color(0xFF1C1C24)
    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xFFB3B3BD)
    val TextMuted = Color(0xFF7A7A86)
    val Error = Color(0xFFFF5A5F)
}

// Existing aliases: exact same values, retained for call-site compatibility.
val CineFlowCanvas = CineFlowColors.Background
val CineFlowSurface = CineFlowColors.Surface
val CineFlowElevated = CineFlowColors.ElevatedSurface
val CineFlowTextPrimary = CineFlowColors.TextPrimary
val CineFlowTextSecondary = CineFlowColors.TextSecondary
val CineFlowTextMuted = CineFlowColors.TextMuted
val CineFlowAccent = CineFlowColors.Accent
val CineFlowError = CineFlowColors.Error
