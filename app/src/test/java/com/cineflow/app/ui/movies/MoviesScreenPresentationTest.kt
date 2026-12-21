package com.cineflow.app.ui.movies

import com.cineflow.app.domain.model.Movie
import com.cineflow.app.ui.presentation.MoviesUiState
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.presentation.PresentationFormatting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoviesScreenPresentationTest {

    @Test
    fun `all movies selection maps to null genre id`() {
        assertTrue(isGenreSelected(selectedGenreId = null, genreId = null))
        assertFalse(isGenreSelected(selectedGenreId = 28, genreId = null))
    }

    @Test
    fun `specific genre selection mapping`() {
        assertTrue(isGenreSelected(selectedGenreId = 28, genreId = 28))
        assertFalse(isGenreSelected(selectedGenreId = 28, genreId = 35))
        assertFalse(isGenreSelected(selectedGenreId = null, genreId = 28))
    }

    @Test
    fun `poster metadata mapping for movie cards`() {
        val movie = Movie(
            id = 10,
            title = "Mapped Movie",
            posterPath = "/p.jpg",
            releaseDate = "2024-07-04",
            voteAverage = 7.96,
        )
        assertEquals("2024", PresentationFormatting.displayYear(movie.releaseDate))
        assertEquals("8.0".let { "8" }, PresentationFormatting.compactRating(movie.voteAverage)) // 7.96 -> 8.0 -> "8"
        assertEquals("Mapped Movie", movie.title)
        assertEquals("/p.jpg", movie.posterPath)
    }

    @Test
    fun `poster metadata formatting handles missing and invalid values`() {
        assertNull(PresentationFormatting.displayYear(null))
        assertNull(PresentationFormatting.displayYear(""))
        assertNull(PresentationFormatting.displayYear("abcd"))
        assertNull(PresentationFormatting.compactRating(null))
        assertNull(PresentationFormatting.compactRating(0.0))
        assertNull(PresentationFormatting.compactRating(-2.0))
        assertEquals("6.5", PresentationFormatting.compactRating(6.54))
    }

    @Test
    fun `pagination state presentation allows load more only when valid`() {
        val base = MoviesUiState(
            items = listOf(Movie(id = 1, title = "A")),
            isInitialLoading = false,
            isLoadingMore = false,
            error = null,
            appendError = null,
            currentPage = 1,
            totalPages = 3,
            isEmpty = false,
        )
        assertTrue(shouldShowLoadMore(base))
        assertFalse(shouldShowLoadMore(base.copy(isLoadingMore = true)))
        assertFalse(shouldShowLoadMore(base.copy(appendError = PresentationError.Network)))
        assertFalse(shouldShowLoadMore(base.copy(error = PresentationError.Http(500))))
        assertFalse(shouldShowLoadMore(base.copy(currentPage = 3, totalPages = 3)))
        assertFalse(shouldShowLoadMore(base.copy(items = emptyList(), isEmpty = true)))
    }

    @Test
    fun `append error state preserves content context for retry presentation`() {
        val state = MoviesUiState(
            items = listOf(Movie(id = 1, title = "Loaded")),
            currentPage = 1,
            totalPages = 2,
            appendError = PresentationError.RateLimited(30),
            isLoadingMore = false,
        )
        assertFalse(shouldShowLoadMore(state))
        assertEquals(PresentationError.RateLimited(30), state.appendError)
        assertEquals(1, state.items.size)
    }

    @Test
    fun `movies poster callback passes correct movie id`() {
        var clicked: Int? = null
        val handler = moviePosterClickHandler(77) { clicked = it }
        requireNotNull(handler).invoke()
        assertEquals(77, clicked)
    }

    @Test
    fun `movies poster callback is disabled for invalid ids`() {
        assertNull(moviePosterClickHandler(0) { })
        assertNull(moviePosterClickHandler(-10) { })
    }
}
