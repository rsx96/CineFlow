package com.cineflow.app.ui.watchlist

import com.cineflow.app.data.watchlist.WatchlistError
import com.cineflow.app.domain.model.Genre
import com.cineflow.app.domain.model.MovieDetails
import com.cineflow.app.domain.model.SavedContentType
import com.cineflow.app.domain.model.TvShowDetails
import com.cineflow.app.navigation.CineFlowDestination
import com.cineflow.app.ui.navigation.backFromMovieDetails
import com.cineflow.app.ui.navigation.backFromTvDetails
import com.cineflow.app.ui.navigation.openMovieDetails
import com.cineflow.app.ui.navigation.openTvDetails
import com.cineflow.app.ui.presentation.WatchlistUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class WatchlistIntegrationTest {

    private fun movieDetails(id: Int) = MovieDetails(
        id = id,
        title = "Movie $id",
        overview = "Overview",
        posterPath = "/movie.jpg",
        releaseDate = "2024-03-01",
        runtime = 120,
        genres = listOf(Genre(12, "Adventure")),
        voteAverage = 8.4,
    )

    private fun tvDetails(id: Int) = TvShowDetails(
        id = id,
        name = "Show $id",
        overview = "Overview",
        posterPath = "/tv.jpg",
        firstAirDate = "2020-05-06",
        numberOfSeasons = 2,
        numberOfEpisodes = 20,
        voteAverage = 7.3,
    )

    @Test
    fun `saved movie mapping keeps movie identity and display fields`() {
        val item = savedMovie(movieDetails(7), 1_000L)

        assertEquals(SavedContentType.MOVIE, item.contentType)
        assertEquals(7, item.contentId)
        assertEquals("movie:7", item.key)
        assertEquals("Movie 7", item.title)
        assertEquals("/movie.jpg", item.posterPath)
        assertEquals("2024", item.year)
        assertEquals(8.4, item.rating!!, 0.0)
        assertEquals(1_000L, item.addedAtMillis)
    }

    @Test
    fun `saved tv mapping keeps tv identity and display fields`() {
        val item = savedTvShow(tvDetails(7), 2_000L)

        assertEquals(SavedContentType.TV, item.contentType)
        assertEquals(7, item.contentId)
        assertEquals("tv:7", item.key)
        assertEquals("Show 7", item.title)
        assertEquals("2020", item.year)
        assertEquals(7.3, item.rating!!, 0.0)
    }

    @Test
    fun `identical numeric movie and tv ids produce distinct composite keys`() {
        val movie = savedMovie(movieDetails(42), 100L)
        val show = savedTvShow(tvDetails(42), 200L)

        assertFalse(movie.key == show.key)
        assertEquals("movie:42", movie.key)
        assertEquals("tv:42", show.key)
    }

    @Test
    fun `grouping separates movies from tv shows while preserving order`() {
        val movie = savedMovie(movieDetails(1), 300L)
        val show = savedTvShow(tvDetails(2), 200L)
        val otherMovie = savedMovie(movieDetails(3), 100L)

        val sections = groupSavedItems(listOf(movie, show, otherMovie))

        assertEquals(listOf(movie, otherMovie), sections.movies)
        assertEquals(listOf(show), sections.tvShows)
    }

    @Test
    fun `derived ui state distinguishes loading empty error and content`() {
        assertTrue(WatchlistUiState().isLoading)
        assertFalse(WatchlistUiState().isEmpty)

        val loadedEmpty = WatchlistUiState(isLoading = false)
        assertTrue(loadedEmpty.isEmpty)
        assertFalse(loadedEmpty.hasContent)

        val failed = WatchlistUiState(
            isLoading = false,
            error = WatchlistError.Storage(IOException("disk")),
        )
        assertFalse(failed.isEmpty)
        assertTrue(watchlistErrorRetryable(failed.error!!))

        val content = WatchlistUiState(
            isLoading = false,
            items = listOf(savedMovie(movieDetails(1), 100L)),
        )
        assertFalse(content.isEmpty)
        assertTrue(content.hasContent)
        assertFalse(watchlistErrorRetryable(WatchlistError.InvalidInput("bad id")))
        assertNull(content.error)
    }

    @Test
    fun `movie opened from watchlist returns to watchlist on back`() {
        val route = openMovieDetails(movieId = 11, origin = CineFlowDestination.Watchlist)!!
        assertEquals(CineFlowDestination.Watchlist, route.origin)

        val (detail, destination) = backFromMovieDetails(route, CineFlowDestination.Watchlist)
        assertNull(detail)
        assertEquals(CineFlowDestination.Watchlist, destination)
    }

    @Test
    fun `tv opened from watchlist returns to watchlist on back`() {
        val route = openTvDetails(tvId = 12, origin = CineFlowDestination.Watchlist)!!
        assertEquals(CineFlowDestination.Watchlist, route.origin)

        val (detail, destination) = backFromTvDetails(route, CineFlowDestination.Watchlist)
        assertNull(detail)
        assertEquals(CineFlowDestination.Watchlist, destination)
    }

    @Test
    fun `existing search origin behavior remains intact`() {
        val movieRoute = openMovieDetails(13, CineFlowDestination.Search)!!
        val tvRoute = openTvDetails(14, CineFlowDestination.Search)!!

        assertEquals(
            CineFlowDestination.Search,
            backFromMovieDetails(movieRoute, CineFlowDestination.Search).second,
        )
        assertEquals(
            CineFlowDestination.Search,
            backFromTvDetails(tvRoute, CineFlowDestination.Search).second,
        )
        assertNull(openMovieDetails(0, CineFlowDestination.Watchlist))
        assertNull(openTvDetails(-1, CineFlowDestination.Watchlist))
    }
}
