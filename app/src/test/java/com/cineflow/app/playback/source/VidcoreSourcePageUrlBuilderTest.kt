package com.cineflow.app.playback.source

import com.cineflow.app.domain.model.Episode
import com.cineflow.app.domain.model.MovieDetails
import com.cineflow.app.domain.model.TvShowDetails
import com.cineflow.app.playback.model.MoviePlaybackRequest
import com.cineflow.app.playback.model.PlaybackRequest
import com.cineflow.app.playback.model.SelectedEpisode
import com.cineflow.app.playback.model.toPlaybackRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VidcoreSourcePageUrlBuilderTest {

    @Test
    fun `movie source page url uses fixed vidcore origin and numeric movie id`() {
        val request = MoviePlaybackRequest.from(
            MovieDetails(id = 123, title = "A/B?title=&x", releaseDate = null, overview = null),
        )!!.toPlaybackRequest() as PlaybackRequest.Movie
        val uri = requireNotNull(VidcoreSourcePageUrlBuilder.build(request))
        assertEquals("https://vidcore.io/movie/123", uri.toString())
        assertEquals("vidcore.io", uri.host)
        assertNull(uri.query)
    }

    @Test
    fun `tv episode source page url uses numeric identity and preserves season 0`() {
        val request = SelectedEpisode.from(
            show = TvShowDetails(id = 55, name = "Show/Name?x=1"),
            contextSeasonNumber = 0,
            episode = Episode(id = 9, name = "Special #1", seasonNumber = 0, episodeNumber = 7),
            seasonDisplayName = "Specials",
        )!!.toPlaybackRequest() as PlaybackRequest.TvEpisode
        val uri = requireNotNull(VidcoreSourcePageUrlBuilder.build(request))
        assertEquals("https://vidcore.io/tv/55/0/7", uri.toString())
        assertEquals("vidcore.io", uri.host)
        assertNull(uri.query)
    }

    @Test
    fun `invalid identities are rejected`() {
        assertNull(VidcoreSourcePageUrlBuilder.buildMovie(0))
        assertNull(VidcoreSourcePageUrlBuilder.buildMovie(-1))
        assertNull(VidcoreSourcePageUrlBuilder.buildEpisode(tvId = 0, seasonNumber = 1, episodeNumber = 1))
        assertNull(VidcoreSourcePageUrlBuilder.buildEpisode(tvId = 1, seasonNumber = -1, episodeNumber = 1))
        assertNull(VidcoreSourcePageUrlBuilder.buildEpisode(tvId = 1, seasonNumber = 1, episodeNumber = 0))
        assertNull(VidcoreSourcePageUrlBuilder.buildEpisode(tvId = -5, seasonNumber = 0, episodeNumber = 1))
    }

    @Test
    fun `tv url preserves actual season and episode numbers without defaults`() {
        assertEquals(
            "https://vidcore.io/tv/10/2/3",
            VidcoreSourcePageUrlBuilder.buildEpisode(10, 2, 3).toString(),
        )
        assertEquals(
            "https://vidcore.io/tv/10/0/1",
            VidcoreSourcePageUrlBuilder.buildEpisode(10, 0, 1).toString(),
        )
        // missing/invalid identity rejected rather than defaulted
        assertNull(VidcoreSourcePageUrlBuilder.buildEpisode(10, 1, -1))
    }
}
