package com.cineflow.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * CineFlow shape tokens. Values mirror Material 3 defaults exactly (small 8dp, medium 12dp,
 * large 16dp), so wiring these into [CineFlowTheme] preserves every currently rendered corner.
 */
object CineFlowShapes {
    val small = RoundedCornerShape(8.dp)
    val medium = RoundedCornerShape(12.dp)
    val large = RoundedCornerShape(16.dp)
}

internal val CineFlowMaterialShapes = Shapes(
    small = CineFlowShapes.small,
    medium = CineFlowShapes.medium,
    large = CineFlowShapes.large,
)
