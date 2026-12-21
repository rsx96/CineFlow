package com.cineflow.app.playback.model

import com.cineflow.app.domain.model.Episode
import com.cineflow.app.domain.model.MovieDetails
import com.cineflow.app.domain.model.TvShowDetails
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRequestTest {

    private fun movieDetails(
        id: Int = 42,
        title: String = "The Odyssey",
        overview: String? = "Overview",
        posterPath: String? = "/poster.jpg",
        backdropPath: String? = "/backdrop.jpg",
        releaseDate: String? = "2026-07-17",
        runtime: Int? = 148,
    ): MovieDetails = MovieDetails(
        id = id,
        title = title,
        overview = overview,
        posterPath = posterPath,
        backdropPath = backdropPath,
        releaseDate = releaseDate,
        runtime = runtime,
    )

    private fun show(id: Int = 100, name: String = "Show Name"): TvShowDetails = TvShowDetails(id = id, name = name)

    private fun episode(
        id: Int = 200,
        name: String = "Episode Title",
        seasonNumber: Int? = 1,
        episodeNumber: Int? = 3,
        overview: String? = "Ep overview",
        stillPath: String? = "/still.jpg",
        runtime: Int? = 42,
        airDate: String? = "2024-01-02",
    ): Episode = Episode(
        id = id,
        name = name,
        overview = overview,
        episodeNumber = episodeNumber,
        seasonNumber = seasonNumber,
        airDate = airDate,
        runtime = runtime,
        stillPath = stillPath,
    )

    @Test
    fun `movie request converts to the correct unified variant`() {
        val movie = MoviePlaybackRequest.from(movieDetails(id = 77, title = "Movie"))
        requireNotNull(movie)
        val unified = movie.toPlaybackRequest()
        assertTrue(unified is PlaybackRequest.Movie)
        unified as PlaybackRequest.Movie
        assertSame(movie, unified.request)
        assertEquals(77, unified.request.movieId)
        assertEquals("Movie", unified.request.movieTitle)
    }

    @Test
    fun `tv episode converts to the correct unified variant`() {
        val episode = SelectedEpisode.from(
            show = show(id = 55),
            contextSeasonNumber = 2,
            episode = episode(id = 501, seasonNumber = 2, episodeNumber = 7),
            seasonDisplayName = "Season 2",
        )
        requireNotNull(episode)
        val unified = episode.toPlaybackRequest()
        assertTrue(unified is PlaybackRequest.TvEpisode)
        unified as PlaybackRequest.TvEpisode
        assertSame(episode, unified.episode)
    }

    @Test
    fun `tv season 0 is preserved`() {
        val episode = SelectedEpisode.from(
            show = show(id = 10),
            contextSeasonNumber = 0,
            episode = episode(id = 900, seasonNumber = 0, episodeNumber = 1),
            seasonDisplayName = "Specials",
        )
        requireNotNull(episode)
        val unified = episode.toPlaybackRequest() as PlaybackRequest.TvEpisode
        assertEquals(0, unified.episode.seasonNumber)
        assertEquals("Specials", unified.episode.seasonDisplayName)
    }

    @Test
    fun `all existing tv identity and metadata remain unchanged`() {
        val episode = SelectedEpisode.from(
            show = show(id = 55, name = "  Show Name  "),
            contextSeasonNumber = 2,
            episode = episode(
                id = 501,
                name = "  Ep  ",
                seasonNumber = 2,
                episodeNumber = 7,
                overview = "  Ov  ",
                stillPath = "/s.jpg",
                runtime = 30,
                airDate = "  2024-01-01  ",
            ),
            seasonDisplayName = "  Season 2  ",
        )
        requireNotNull(episode)
        val unified = episode.toPlaybackRequest() as PlaybackRequest.TvEpisode
        assertEquals(55, unified.episode.tvShowId)
        assertEquals(2, unified.episode.seasonNumber)
        assertEquals(7, unified.episode.episodeNumber)
        assertEquals(501, unified.episode.episodeId)
        assertEquals("Show Name", unified.episode.tvShowName)
        assertEquals("Season 2", unified.episode.seasonDisplayName)
        assertEquals("Ep", unified.episode.episodeTitle)
        assertEquals("Ov", unified.episode.episodeOverview)
        assertEquals("/s.jpg", unified.episode.episodeStillPath)
        assertEquals(30, unified.episode.episodeRuntimeMinutes)
        assertEquals("2024-01-01", unified.episode.episodeAirDate)
    }

    @Test
    fun `invalid movie request cannot become a unified request`() {
        assertNull(MoviePlaybackRequest.from(movieDetails(id = 0)))
        assertNull(MoviePlaybackRequest.from(movieDetails(id = -1)))
        assertNull(MoviePlaybackRequest.from(movieDetails(title = " ")))
        assertNull(MoviePlaybackRequest.from(movieDetails(title = "")))
    }

    @Test
    fun `unified requests contain no source or stream url fields`() {
        val movie = MoviePlaybackRequest.from(movieDetails())!!.toPlaybackRequest()
        val tv = SelectedEpisode.from(show(), 1, episode())!!.toPlaybackRequest()
        assertNoUrlLikeFields(movie)
        assertNoUrlLikeFields(tv)
        assertNoUrlLikeFields((movie as PlaybackRequest.Movie).request)
        assertNoUrlLikeFields((tv as PlaybackRequest.TvEpisode).episode)
    }

    private fun assertNoUrlLikeFields(value: Any) {
        val forbidden = listOf(
            "url", "stream", "m3u8", "hls", "sourcepage", "source_page",
            "vidcore", "cookie", "token", "header", "credential", "secret", "auth", "signed",
        )
        val names = value.javaClass.declaredFields.map { it.name.lowercase() }
        forbidden.forEach { token ->
            assertFalse("Unexpected forbidden field token '$token' in ${value.javaClass.name}: $names", names.any { it.contains(token) })
        }
    }
}
