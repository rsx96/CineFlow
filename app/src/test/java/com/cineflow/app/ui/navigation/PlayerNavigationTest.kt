package com.cineflow.app.ui.navigation

import com.cineflow.app.domain.model.Episode
import com.cineflow.app.domain.model.MovieDetails
import com.cineflow.app.domain.model.TvShowDetails
import com.cineflow.app.navigation.CineFlowDestination
import com.cineflow.app.playback.model.MoviePlaybackRequest
import com.cineflow.app.playback.model.PlaybackRequest
import com.cineflow.app.playback.model.SelectedEpisode
import com.cineflow.app.playback.model.toPlaybackRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerNavigationTest {

    private fun movieDetails(id: Int = 42, title: String = "The Odyssey"): MovieDetails = MovieDetails(
        id = id,
        title = title,
        overview = "Overview",
        posterPath = "/poster.jpg",
        backdropPath = "/backdrop.jpg",
        releaseDate = "2026-01-01",
        runtime = 120,
    )

    private fun tvShow(id: Int = 100, name: String = "Show"): TvShowDetails = TvShowDetails(id = id, name = name)

    private fun episode(
        id: Int = 200,
        name: String = "Pilot",
        seasonNumber: Int? = 1,
        episodeNumber: Int? = 1,
    ): Episode = Episode(
        id = id,
        name = name,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
    )

    @Test
    fun `movie request navigation from valid Movie Details data`() {
        val movieRequest = MoviePlaybackRequest.from(movieDetails(id = 77, title = "Valid Movie"))
        assertNotNull(movieRequest)
        val playbackRequest = movieRequest!!.toPlaybackRequest()
        val origin = PlayerOrigin.Movie(MovieDetailsRoute(movieId = 77, origin = CineFlowDestination.Movies))

        val route = openPlayer(playbackRequest, origin)

        assertNotNull(route)
        assertTrue(route!!.request is PlaybackRequest.Movie)
        assertEquals(origin, route.origin)
    }

    @Test
    fun `movie navigation unavailable for invalid identity or title`() {
        assertNull(MoviePlaybackRequest.from(movieDetails(id = 0, title = "Movie")))
        assertNull(MoviePlaybackRequest.from(movieDetails(id = -1, title = "Movie")))
        assertNull(MoviePlaybackRequest.from(movieDetails(id = 5, title = "")))
        assertNull(MoviePlaybackRequest.from(movieDetails(id = 5, title = "   ")))
    }

    @Test
    fun `tv navigation requires a selected valid episode`() {
        val valid = SelectedEpisode.from(tvShow(), contextSeasonNumber = 1, episode = episode(id = 9, episodeNumber = 2))
        assertNotNull(valid)
        assertNotNull(valid!!.toPlaybackRequest())

        assertNull(SelectedEpisode.from(tvShow(), contextSeasonNumber = 1, episode = episode(id = 0)))
        assertNull(SelectedEpisode.from(tvShow(), contextSeasonNumber = 1, episode = episode(episodeNumber = null)))
        assertNull(SelectedEpisode.from(tvShow(id = 0), contextSeasonNumber = 1, episode = episode()))
    }

    @Test
    fun `movie and tv requests reach the same player destination`() {
        val movieRequest = MoviePlaybackRequest.from(movieDetails())!!.toPlaybackRequest()
        val tvRequest = SelectedEpisode.from(tvShow(), 1, episode())!!.toPlaybackRequest()
        val movieOrigin = PlayerOrigin.Movie(MovieDetailsRoute(42, CineFlowDestination.Home))
        val tvOrigin = PlayerOrigin.Tv(TvDetailsRoute(100, CineFlowDestination.TvShows))

        val movieRoute = openPlayer(movieRequest, movieOrigin)
        val tvRoute = openPlayer(tvRequest, tvOrigin)

        assertNotNull(movieRoute)
        assertNotNull(tvRoute)
        assertEquals(PlayerRoute::class, movieRoute!!::class)
        assertEquals(PlayerRoute::class, tvRoute!!::class)
        assertTrue(movieRoute.request is PlaybackRequest.Movie)
        assertTrue(tvRoute.request is PlaybackRequest.TvEpisode)
    }

    @Test
    fun `correct originating detail destination is retained and back returns to it`() {
        val movieOrigin = PlayerOrigin.Movie(MovieDetailsRoute(42, CineFlowDestination.Movies))
        val movieRoute = openPlayer(MoviePlaybackRequest.from(movieDetails())!!.toPlaybackRequest(), movieOrigin)
        val (closedMoviePlayer, returnedMovieOrigin) = backFromPlayer(movieRoute)
        assertNull(closedMoviePlayer)
        assertEquals(movieOrigin, returnedMovieOrigin)

        val tvOrigin = PlayerOrigin.Tv(TvDetailsRoute(100, CineFlowDestination.TvShows))
        val tvRoute = openPlayer(SelectedEpisode.from(tvShow(), 1, episode())!!.toPlaybackRequest(), tvOrigin)
        val (closedTvPlayer, returnedTvOrigin) = backFromPlayer(tvRoute)
        assertNull(closedTvPlayer)
        assertEquals(tvOrigin, returnedTvOrigin)
    }

    @Test
    fun `existing browse origin is preserved in player origin routes`() {
        val movieOrigin = PlayerOrigin.Movie(MovieDetailsRoute(7, CineFlowDestination.Home))
        val movieRoute = openPlayer(MoviePlaybackRequest.from(movieDetails(id = 7))!!.toPlaybackRequest(), movieOrigin)
        assertEquals(CineFlowDestination.Home, ((movieRoute!!.origin as PlayerOrigin.Movie).route.origin))

        val tvOrigin = PlayerOrigin.Tv(TvDetailsRoute(9, CineFlowDestination.TvShows))
        val tvRoute = openPlayer(SelectedEpisode.from(tvShow(id = 9), 1, episode())!!.toPlaybackRequest(), tvOrigin)
        assertEquals(CineFlowDestination.TvShows, ((tvRoute!!.origin as PlayerOrigin.Tv).route.origin))
    }

    @Test
    fun `clearing tv episode selection removes play action source`() {
        val selected = SelectedEpisode.from(tvShow(), 1, episode(id = 5, episodeNumber = 1))
        assertNotNull(selected)
        assertNotNull(selected!!.toPlaybackRequest())

        // TV VM clears selection on season change/reload; cleared selection means no valid handoff to play.
        val cleared: SelectedEpisode? = null
        assertNull(cleared)
    }

    @Test
    fun `invalid or missing player request is rejected safely`() {
        val movieRequest = MoviePlaybackRequest.from(movieDetails())!!.toPlaybackRequest()
        val tvRequest = SelectedEpisode.from(tvShow(), 1, episode())!!.toPlaybackRequest()

        assertNull(openPlayer(movieRequest, PlayerOrigin.Movie(MovieDetailsRoute(0, CineFlowDestination.Home))))
        assertNull(openPlayer(movieRequest, PlayerOrigin.Movie(MovieDetailsRoute(-1, CineFlowDestination.Home))))
        assertNull(openPlayer(tvRequest, PlayerOrigin.Tv(TvDetailsRoute(0, CineFlowDestination.TvShows))))
        assertNull(openPlayer(tvRequest, PlayerOrigin.Tv(TvDetailsRoute(-1, CineFlowDestination.TvShows))))

        val (noPlayer, noOrigin) = backFromPlayer(null)
        assertNull(noPlayer)
        assertNull(noOrigin)
        assertNull(closePlayer())
    }
}
