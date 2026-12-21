package com.cineflow.app.ui.image

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import com.cineflow.app.data.tmdb.config.TmdbImageUrls

enum class TmdbImageType(
    val defaultAspectRatio: Float,
    val placeholderIcon: ImageVector,
) {
    /** Movie/TV poster (TMDB w342), typically ~2:3. */
    Poster(
        defaultAspectRatio = 2f / 3f,
        placeholderIcon = Icons.Outlined.Image,
    ),

    /** Backdrop (TMDB w780), typically ~16:9. */
    Backdrop(
        defaultAspectRatio = 16f / 9f,
        placeholderIcon = Icons.Outlined.Image,
    ),

    /** Episode still (TMDB w185), typically ~16:9. */
    EpisodeStill(
        defaultAspectRatio = 16f / 9f,
        placeholderIcon = Icons.Outlined.Image,
    ),
}

/**
 * Builds a TMDB image URL using [TmdbImageUrls] as the single source of truth.
 * Returns null for null/blank/"null" paths so malformed requests are avoided.
 */
fun tmdbImageUrl(type: TmdbImageType, path: String?): String? = when (type) {
    TmdbImageType.Poster -> TmdbImageUrls.poster(path)
    TmdbImageType.Backdrop -> TmdbImageUrls.backdrop(path)
    TmdbImageType.EpisodeStill -> TmdbImageUrls.still(path)
}

/**
 * Reusable TMDB image composable for posters, backdrops, and episode stills.
 *
 * - Uses [TmdbImageUrls] (no duplicated URL logic)
 * - Handles missing/invalid paths gracefully (no request)
 * - Shows loading and error placeholders
 * - Supports accessibility via [contentDescription]
 */
@Composable
fun CineFlowTmdbImage(
    imagePath: String?,
    type: TmdbImageType,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    aspectRatio: Float = type.defaultAspectRatio,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val url = tmdbImageUrl(type, imagePath)
    val containerModifier = modifier
        .aspectRatio(aspectRatio)
        .background(MaterialTheme.colorScheme.surfaceVariant)

    if (url == null) {
        TmdbImagePlaceholder(
            icon = type.placeholderIcon,
            contentDescription = contentDescription,
            modifier = containerModifier,
            isError = false,
        )
        return
    }

    SubcomposeAsyncImage(
        model = url,
        contentDescription = contentDescription,
        modifier = containerModifier,
        contentScale = contentScale,
        loading = {
            TmdbImagePlaceholder(
                icon = type.placeholderIcon,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                isLoading = true,
            )
        },
        error = {
            TmdbImagePlaceholder(
                icon = Icons.Outlined.BrokenImage,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                isError = true,
            )
        },
        success = {
            SubcomposeAsyncImageContent()
        },
    )
}

@Composable
private fun TmdbImagePlaceholder(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    isError: Boolean = false,
) {
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                strokeWidth = 2.dp,
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = if (isError) contentDescription else contentDescription,
                tint = if (isError) {
                    MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                },
                modifier = Modifier.size(28.dp),
            )
        }
    }
}
