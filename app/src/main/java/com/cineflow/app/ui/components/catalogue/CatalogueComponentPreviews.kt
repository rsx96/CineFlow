package com.cineflow.app.ui.components.catalogue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.cineflow.app.ui.theme.CineFlowTheme

private data class PreviewItem(val id: Int, val title: String, val year: String?, val rating: String?)

@Preview(name = "SectionHeader", showBackground = true, backgroundColor = 0xFF0B0B0F)
@Composable
private fun SectionHeaderPreview() {
    CineFlowTheme {
        SectionHeader(
            title = "Trending Movies",
            supportingText = "Popular right now",
            trailingAction = { TextButton(onClick = {}) { Text("See all") } },
        )
    }
}

@Preview(name = "PosterCard - full metadata", showBackground = true, backgroundColor = 0xFF0B0B0F)
@Composable
private fun PosterCardFullPreview() {
    CineFlowTheme {
        PosterCard(
            title = "The Example Movie",
            posterPath = null, // missing imagery path -> graceful placeholder, title/metadata still visible
            year = "2026",
            rating = "8.4",
            onClick = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Preview(name = "PosterCard - no optional metadata", showBackground = true, backgroundColor = 0xFF0B0B0F)
@Composable
private fun PosterCardMinimalPreview() {
    CineFlowTheme {
        PosterCard(
            title = "Untitled Show",
            posterPath = null,
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Preview(name = "ContentRail - populated", showBackground = true, backgroundColor = 0xFF0B0B0F)
@Composable
private fun ContentRailPopulatedPreview() {
    val items = listOf(
        PreviewItem(1, "Alpha", "2024", "7.1"),
        PreviewItem(2, "Beta", "2025", null),
        PreviewItem(3, "Gamma", null, "8.0"),
    )
    CineFlowTheme {
        ContentRail(
            title = "Popular TV",
            items = items,
            key = { it.id },
        ) { item ->
            PosterCard(
                title = item.title,
                posterPath = null,
                year = item.year,
                rating = item.rating,
                cardWidth = 120.dp,
            )
        }
    }
}

@Preview(name = "ContentRail - empty", showBackground = true, backgroundColor = 0xFF0B0B0F)
@Composable
private fun ContentRailEmptyPreview() {
    CineFlowTheme {
        ContentRail(
            title = "Empty Rail",
            supportingText = "No items",
            items = emptyList<PreviewItem>(),
            key = { it.id },
        ) { }
    }
}

@Preview(name = "HeroSection - with overview", showBackground = true, backgroundColor = 0xFF0B0B0F)
@Composable
private fun HeroSectionPreview() {
    CineFlowTheme {
        HeroSection(
            title = "Featured Title",
            backdropPath = null, // missing backdrop -> graceful fallback, text remains readable
            overview = "A cinematic overview goes here with enough text to demonstrate truncation and readable contrast over the scrim.",
            action = { TextButton(onClick = {}) { Text("More info") } },
        )
    }
}

@Preview(name = "HeroSection - missing backdrop/overview", showBackground = true, backgroundColor = 0xFF0B0B0F)
@Composable
private fun HeroSectionMinimalPreview() {
    CineFlowTheme {
        HeroSection(
            title = "No Backdrop Available",
            backdropPath = null,
        )
    }
}

@Preview(name = "Catalogue states", showBackground = true, backgroundColor = 0xFF0B0B0F)
@Composable
private fun CatalogueStatesPreview() {
    CineFlowTheme {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CatalogueLoadingState()
            CatalogueErrorState(onRetry = {})
            CatalogueEmptyState()
            CatalogueInlineLoadingState()
            CatalogueInlineErrorState(onRetry = {})
        }
    }
}
