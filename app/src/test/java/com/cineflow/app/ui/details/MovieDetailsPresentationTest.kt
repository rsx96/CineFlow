package com.cineflow.app.ui.details

import com.cineflow.app.domain.model.Genre
import com.cineflow.app.domain.model.MovieDetails
import com.cineflow.app.ui.presentation.MovieDetailsUiState
import com.cineflow.app.ui.presentation.PresentationFormatting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MovieDetailsPresentationTest {

    @Test
    fun `formatReleaseYear extracts valid year and rejects invalid values`() {
        assertEquals("2026", PresentationFormatting.validatedYear("2026-07-17"))
        assertEquals("1999", PresentationFormatting.validatedYear("1999"))
        assertNull(PresentationFormatting.validatedYear(null))
        assertNull(PresentationFormatting.validatedYear(""))
        assertNull(PresentationFormatting.validatedYear("  "))
        assertNull(PresentationFormatting.validatedYear("abcd-01-01"))
        assertNull(PresentationFormatting.validatedYear("1700-01-01"))
        assertNull(PresentationFormatting.validatedYear("0-01-01"))
    }

    @Test
    fun `formatRuntime formats hours and minutes naturally without inventing values`() {
        assertEquals("2h 5m", PresentationFormatting.runtime(125))
        assertEquals("2h", PresentationFormatting.runtime(120))
        assertEquals("45m", PresentationFormatting.runtime(45))
        assertNull(PresentationFormatting.runtime(null))
        assertNull(PresentationFormatting.runtime(0))
        assertNull(PresentationFormatting.runtime(-10))
    }

    @Test
    fun `formatVoteRating hides missing zero and invalid ratings`() {
        assertEquals("8.4", PresentationFormatting.finiteCompactRating(8.43))
        assertEquals("8", PresentationFormatting.finiteCompactRating(8.0))
        assertEquals("7.5", PresentationFormatting.finiteCompactRating(7.46))
        assertNull(PresentationFormatting.finiteCompactRating(null))
        assertNull(PresentationFormatting.finiteCompactRating(0.0))
        assertNull(PresentationFormatting.finiteCompactRating(-1.0))
        assertNull(PresentationFormatting.finiteCompactRating(Double.NaN))
        assertNull(PresentationFormatting.finiteCompactRating(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `visible metadata items omit missing values in order`() {
        assertEquals(
            listOf("2026", "2h 5m", "8.4"),
            visibleMetadataItems(releaseYear = "2026", runtimeText = "2h 5m", rating = "8.4"),
        )
        assertEquals(
            listOf("2026", "8.4"),
            visibleMetadataItems(releaseYear = "2026", runtimeText = null, rating = "8.4"),
        )
        assertEquals(
            emptyList<String>(),
            visibleMetadataItems(releaseYear = null, runtimeText = "", rating = null),
        )
    }

    @Test
    fun `genres visibility and presentation mapping handle missing data`() {
        val details = MovieDetails(
            id = 1,
            title = "Sample",
            overview = "  Overview text  ",
            posterPath = "/p.jpg",
            backdropPath = null,
            releaseDate = "2024-05-01",
            runtime = 0,
            genres = listOf(Genre(1, "Action"), Genre(2, " "), Genre(3, "Drama")),
            tagline = "  ",
            voteAverage = 0.0,
        )

        val presentation = details.toPresentation()

        assertEquals("Sample", presentation.title)
        assertEquals("Overview text", presentation.overview)
        assertNull(presentation.tagline)
        assertEquals("/p.jpg", presentation.posterPath)
        assertNull(presentation.backdropPath)
        assertEquals("2024", presentation.releaseYear)
        assertNull(presentation.runtimeMinutes)
        assertNull(presentation.rating)
        assertEquals(listOf("Action", "Drama"), presentation.genres)
        assertTrue(shouldShowGenres(presentation.genres))
        assertFalse(shouldShowGenres(emptyList()))
    }

    @Test
    fun `state to content mapping shows play placeholder only for success`() {
        assertTrue(
            shouldShowPlayPlaceholder(
                MovieDetailsUiState.Success(movieId = 1, details = MovieDetails(id = 1, title = "T")),
            ),
        )
        assertFalse(shouldShowPlayPlaceholder(MovieDetailsUiState.Loading(movieId = 1)))
        assertFalse(shouldShowPlayPlaceholder(MovieDetailsUiState.NotFound(movieId = 1)))
        assertFalse(
            shouldShowPlayPlaceholder(
                MovieDetailsUiState.Error(movieId = 1, error = com.cineflow.app.ui.presentation.PresentationError.Network),
            ),
        )
    }
}
