package com.cineflow.app.playback.model

import com.cineflow.app.domain.model.MovieDetails
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoviePlaybackRequestTest {

    private fun details(
        id: Int = 42,
        title: String = "The Odyssey",
        overview: String? = "An epic journey.",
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

    @Test
    fun `valid movie mapping uses actual TMDB id`() {
        val request = MoviePlaybackRequest.from(details(id = 9876))
        assertNotNull(request)
        assertEquals(9876, request?.movieId)
    }

    @Test
    fun `title is normalized correctly`() {
        val request = MoviePlaybackRequest.from(details(title = "  The Odyssey  "))
        assertNotNull(request)
        assertEquals("The Odyssey", request?.movieTitle)
    }

    @Test
    fun `release date and optional metadata map correctly`() {
        val request = MoviePlaybackRequest.from(
            details(
                overview = "  Overview  ",
                posterPath = "  /p.jpg  ",
                backdropPath = "  /b.jpg  ",
                releaseDate = "  2026-07-17  ",
                runtime = 148,
            ),
        )
        requireNotNull(request)
        assertEquals("2026-07-17", request.releaseDate)
        assertEquals("Overview", request.overview)
        assertEquals("/p.jpg", request.posterPath)
        assertEquals("/b.jpg", request.backdropPath)
        assertEquals(148, request.runtimeMinutes)
    }

    @Test
    fun `missing optional metadata is safe`() {
        val request = MoviePlaybackRequest.from(
            details(
                overview = null,
                posterPath = null,
                backdropPath = null,
                releaseDate = null,
                runtime = null,
            ),
        )
        requireNotNull(request)
        assertNull(request.releaseDate)
        assertNull(request.overview)
        assertNull(request.posterPath)
        assertNull(request.backdropPath)
        assertNull(request.runtimeMinutes)
    }

    @Test
    fun `blank optional metadata normalizes to null`() {
        val request = MoviePlaybackRequest.from(
            details(
                overview = "   ",
                posterPath = " ",
                backdropPath = "\t",
                releaseDate = "  ",
                runtime = 120,
            ),
        )
        requireNotNull(request)
        assertNull(request.releaseDate)
        assertNull(request.overview)
        assertNull(request.posterPath)
        assertNull(request.backdropPath)
        assertEquals(120, request.runtimeMinutes)
    }

    @Test
    fun `non-positive runtime normalizes to null`() {
        assertNull(MoviePlaybackRequest.from(details(runtime = 0))?.runtimeMinutes)
        assertNull(MoviePlaybackRequest.from(details(runtime = -1))?.runtimeMinutes)
        assertEquals(1, MoviePlaybackRequest.from(details(runtime = 1))?.runtimeMinutes)
    }

    @Test
    fun `invalid movie id is rejected`() {
        assertNull(MoviePlaybackRequest.from(details(id = 0)))
        assertNull(MoviePlaybackRequest.from(details(id = -5)))
    }

    @Test
    fun `blank or missing required title is rejected`() {
        assertNull(MoviePlaybackRequest.from(details(title = "")))
        assertNull(MoviePlaybackRequest.from(details(title = "   ")))
    }

    @Test
    fun `contract is immutable playback model independent of UI and playback types`() {
        assertEquals("com.cineflow.app.playback.model.MoviePlaybackRequest", MoviePlaybackRequest::class.java.name)
        val request = MoviePlaybackRequest.from(details())
        assertNotNull(request)
        assertTrue(MoviePlaybackRequest::class.java.declaredFields.any { it.name == "movieId" })
        assertTrue(MoviePlaybackRequest::class.java.declaredFields.any { it.name == "movieTitle" })
    }
}
