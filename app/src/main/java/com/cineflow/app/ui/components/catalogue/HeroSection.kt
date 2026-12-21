package com.cineflow.app.ui.components.catalogue

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cineflow.app.ui.image.CineFlowTmdbImage
import com.cineflow.app.ui.image.TmdbImageType

/**
 * Cinematic hero section for catalogue screens.
 *
 * Displays a backdrop image with a readable scrim and foreground text. Image failures or
 * missing backdrops are handled gracefully by [CineFlowTmdbImage] while keeping title/overview visible.
 *
 * Hero uses a 16:9 presentation up to [maxHeight] to avoid excessively tall heroes on wide screens.
 */
@Composable
fun HeroSection(
    title: String,
    backdropPath: String?,
    modifier: Modifier = Modifier,
    overview: String? = null,
    contentDescription: String? = title,
    action: (@Composable () -> Unit)? = null,
    maxHeight: Dp = DefaultHeroMaxHeight,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val heroHeight = calculateHeroHeight(availableWidth = maxWidth, maxHeight = maxHeight)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(heroHeight),
        ) {
            CineFlowTmdbImage(
                imagePath = backdropPath,
                type = TmdbImageType.Backdrop,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                aspectRatio = 16f / 9f,
                contentScale = ContentScale.Crop,
            )

            // Gradient scrim for text legibility over imagery or fallback placeholders.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.35f to Color.Black.copy(alpha = 0.20f),
                                1.0f to Color.Black.copy(alpha = 0.82f),
                            ),
                        ),
                    ),
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )

                if (!overview.isNullOrBlank()) {
                    Text(
                        text = overview,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (action != null) {
                    Row(
                        modifier = Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        action()
                    }
                }
            }
        }
    }
}

internal val DefaultHeroMaxHeight: Dp = 420.dp

internal fun calculateHeroHeight(availableWidth: Dp, maxHeight: Dp = DefaultHeroMaxHeight): Dp {
    val ratioHeight = availableWidth * 9f / 16f
    return if (ratioHeight <= maxHeight) ratioHeight else maxHeight
}
