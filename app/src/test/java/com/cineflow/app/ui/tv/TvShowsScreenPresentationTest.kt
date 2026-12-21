package com.cineflow.app.ui.tv

import com.cineflow.app.domain.model.TvShow
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.presentation.PresentationFormatting
import com.cineflow.app.ui.presentation.TvShowsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvShowsScreenPresentationTest {

    @Test
    fun `all tv shows selection maps to null genre id`() {
        assertTrue(isTvGenreSelected(selectedGenreId = null, genreId = null))
        assertFalse(isTvGenreSelected(selectedGenreId = 18, genreId = null))
    }

    @Test
    fun `specific tv genre selection mapping`() {
        assertTrue(isTvGenreSelected(selectedGenreId = 18, genreId = 18))
        assertFalse(isTvGenreSelected(selectedGenreId = 18, genreId = 35))
        assertFalse(isTvGenreSelected(selectedGenreId = null, genreId = 18))
    }

    @Test
    fun `tv poster metadata mapping and year formatting`() {
        val show = TvShow(
            id = 10,
            name = "Mapped Show",
            posterPath = "/p.jpg",
            firstAirDate = "2022-09-01",
            voteAverage = 8.44,
        )
        assertEquals("Mapped Show", show.name)
        assertEquals("/p.jpg", show.posterPath)
        assertEquals("2022", PresentationFormatting.displayYear(show.firstAirDate))
        assertEquals("8.4", PresentationFormatting.compactRating(show.voteAverage))
    }

    @Test
    fun `missing or invalid tv metadata handled`() {
        assertNull(PresentationFormatting.displayYear(null))
        assertNull(PresentationFormatting.displayYear(""))
        assertNull(PresentationFormatting.displayYear("abcd-01-01"))
        assertNull(PresentationFormatting.compactRating(null))
        assertNull(PresentationFormatting.compactRating(0.0))
        assertNull(PresentationFormatting.compactRating(-1.0))
        assertEquals("7", PresentationFormatting.compactRating(7.0))
    }

    @Test
    fun `load more visibility and gating for tv shows`() {
        val base = TvShowsUiState(
            items = listOf(TvShow(id = 1, name = "A")),
            isInitialLoading = false,
            isLoadingMore = false,
            error = null,
            appendError = null,
            currentPage = 1,
            totalPages = 3,
            isEmpty = false,
        )
        assertTrue(shouldShowTvLoadMore(base))
        assertFalse(shouldShowTvLoadMore(base.copy(isLoadingMore = true)))
        assertFalse(shouldShowTvLoadMore(base.copy(appendError = PresentationError.Network)))
        assertFalse(shouldShowTvLoadMore(base.copy(error = PresentationError.Http(500))))
        assertFalse(shouldShowTvLoadMore(base.copy(currentPage = 3, totalPages = 3)))
        assertFalse(shouldShowTvLoadMore(base.copy(items = emptyList(), isEmpty = true)))
    }

    @Test
    fun `append error preserves existing tv content for retry presentation`() {
        val state = TvShowsUiState(
            items = listOf(TvShow(id = 1, name = "Loaded")),
            currentPage = 1,
            totalPages = 2,
            appendError = PresentationError.Parsing,
            isLoadingMore = false,
        )
        assertFalse(shouldShowTvLoadMore(state))
        assertEquals(PresentationError.Parsing, state.appendError)
        assertEquals(1, state.items.size)
        assertEquals("Loaded", state.items.first().name)
    }

    @Test
    fun `tv shows poster callback passes correct tv id`() {
        var clicked: Int? = null
        val handler = tvPosterClickHandler(789) { clicked = it }
        requireNotNull(handler).invoke()
        assertEquals(789, clicked)
    }

    @Test
    fun `tv shows poster callback is disabled for invalid ids or null callback`() {
        assertNull(tvPosterClickHandler(0) { })
        assertNull(tvPosterClickHandler(-3) { })
        assertNull(tvPosterClickHandler(10, null))
    }
}
