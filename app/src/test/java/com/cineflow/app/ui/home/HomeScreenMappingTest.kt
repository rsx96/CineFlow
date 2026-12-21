package com.cineflow.app.ui.home

import com.cineflow.app.R
import com.cineflow.app.domain.model.Movie
import com.cineflow.app.ui.presentation.HomeSectionUiState
import com.cineflow.app.ui.presentation.PresentationError
import com.cineflow.app.ui.presentation.PresentationFormatting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeScreenMappingTest {

    @Test
    fun `selectHomeHero uses first trending movie when available`() {
        val movie = Movie(
            id = 42,
            title = "Hero Movie",
            overview = "Concise overview",
            backdropPath = "/backdrop.jpg",
            posterPath = "/poster.jpg",
            releaseDate = "2026-05-20",
            voteAverage = 8.43,
        )
        val hero = selectHomeHero(HomeSectionUiState.Success(listOf(movie)))

        assertEquals("Hero Movie", hero?.title)
        assertEquals("/backdrop.jpg", hero?.backdropPath)
        assertEquals("Concise overview", hero?.overview)
    }

    @Test
    fun `selectHomeHero falls back when trending movies are empty`() {
        assertNull(selectHomeHero(HomeSectionUiState.Empty))
    }

    @Test
    fun `selectHomeHero falls back when trending movies fail or loading`() {
        assertNull(selectHomeHero(HomeSectionUiState.Error(PresentationError.Network)))
        assertNull(selectHomeHero(HomeSectionUiState.Loading))
    }

    @Test
    fun `selectHomeHero drops blank overview`() {
        val movie = Movie(id = 1, title = "No Overview", overview = "   ", backdropPath = "/b.jpg")
        val hero = selectHomeHero(HomeSectionUiState.Success(listOf(movie)))
        assertNull(hero?.overview)
    }

    @Test
    fun `formatYear extracts year from release and air dates`() {
        assertEquals("2026", PresentationFormatting.displayYear("2026-11-15"))
        assertEquals("1999", PresentationFormatting.displayYear("1999-01-01"))
        assertNull(PresentationFormatting.displayYear(null))
        assertNull(PresentationFormatting.displayYear(""))
        assertNull(PresentationFormatting.displayYear("abcd-01-01"))
    }

    @Test
    fun `formatRating formats movie and tv vote averages for poster cards`() {
        assertEquals("8.4", PresentationFormatting.compactRating(8.43))
        assertEquals("7", PresentationFormatting.compactRating(7.0))
        assertNull(PresentationFormatting.compactRating(null))
        assertNull(PresentationFormatting.compactRating(0.0))
        assertNull(PresentationFormatting.compactRating(-1.0))
    }

    @Test
    fun `home error message mapping covers all presentation error variants`() {
        assertEquals(R.string.home_error_missing_configuration, homeErrorMessageRes(PresentationError.MissingConfiguration))
        assertEquals(R.string.home_error_network, homeErrorMessageRes(PresentationError.Network))
        assertEquals(R.string.home_error_not_found, homeErrorMessageRes(PresentationError.NotFound))
        assertEquals(R.string.home_error_rate_limited, homeErrorMessageRes(PresentationError.RateLimited(null)))
        assertEquals(R.string.home_error_rate_limited, homeErrorMessageRes(PresentationError.RateLimited(30)))
        assertEquals(R.string.home_error_http, homeErrorMessageRes(PresentationError.Http(500)))
        assertEquals(R.string.home_error_parsing, homeErrorMessageRes(PresentationError.Parsing))
    }

    @Test
    fun `compact home section empty message mapping`() {
        assertEquals(R.string.home_section_empty, homeSectionEmptyMessageRes())
    }

    @Test
    fun `home movie poster callback passes correct movie id`() {
        var clicked: Int? = null
        val handler = moviePosterClickHandler(123) { clicked = it }
        requireNotNull(handler).invoke()
        assertEquals(123, clicked)
    }

    @Test
    fun `home movie poster callback is disabled for invalid ids`() {
        assertNull(moviePosterClickHandler(0) { })
        assertNull(moviePosterClickHandler(-5) { })
    }

    @Test
    fun `home tv poster callback passes correct tv id`() {
        var clicked: Int? = null
        val handler = tvPosterClickHandler(456) { clicked = it }
        requireNotNull(handler).invoke()
        assertEquals(456, clicked)
    }

    @Test
    fun `home tv poster callback is disabled for invalid ids or null callback`() {
        assertNull(tvPosterClickHandler(0) { })
        assertNull(tvPosterClickHandler(-7) { })
        assertNull(tvPosterClickHandler(10, null))
    }
}
