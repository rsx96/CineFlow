package com.cineflow.app.ui.components.catalogue

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cineflow.app.ui.image.CineFlowTmdbImage
import com.cineflow.app.ui.image.TmdbImageType

/**
 * Reusable catalogue poster card.
 *
 * Fixed poster aspect ratio is 2:3. Sizing contract:
 * - [cardWidth] non-null applies an explicit fixed card width (e.g. horizontal rails).
 * - [cardWidth] null defers width to the caller/layout (e.g. grid cells via [modifier]).
 *
 * Image failures/missing imagery are handled by [CineFlowTmdbImage] without hiding title/metadata.
 */
@Composable
fun PosterCard(
    title: String,
    posterPath: String?,
    modifier: Modifier = Modifier,
    year: String? = null,
    rating: String? = null,
    cardWidth: Dp? = 140.dp,
    contentDescription: String? = title,
    onClick: (() -> Unit)? = null,
) {
    val clickModifier = if (onClick != null) {
        Modifier.clickable(onClick = onClick, role = Role.Button)
    } else {
        Modifier
    }

    Column(
        modifier = modifier
            .then(resolvePosterCardWidthModifier(cardWidth))
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .then(clickModifier),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CineFlowTmdbImage(
            imagePath = posterPath,
            type = TmdbImageType.Poster,
            contentDescription = contentDescription,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f),
        )

        Column(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            val metadata = listOfNotNull(year?.takeIf { it.isNotBlank() }, rating?.takeIf { it.isNotBlank() })
            if (metadata.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    metadata.forEach { value ->
                        Text(
                            text = value,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

internal fun resolvePosterCardWidthModifier(cardWidth: Dp?): Modifier =
    if (cardWidth != null) Modifier.width(cardWidth) else Modifier
