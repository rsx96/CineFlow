package com.cineflow.app.playback.source

import com.cineflow.app.domain.model.Episode
import com.cineflow.app.domain.model.MovieDetails
import com.cineflow.app.domain.model.TvShowDetails
import com.cineflow.app.playback.model.MoviePlaybackRequest
import com.cineflow.app.playback.model.PlaybackRequest
import com.cineflow.app.playback.model.SelectedEpisode
import com.cineflow.app.playback.model.toPlaybackRequest
import java.net.URI
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackResolutionContractsTest {

    private fun movieRequest(): PlaybackRequest.Movie =
        MoviePlaybackRequest.from(
            MovieDetails(
                id = 42,
                title = "The Odyssey",
                releaseDate = "2026-07-17",
                overview = "Overview",
                posterPath = "/p.jpg",
                backdropPath = "/b.jpg",
                runtime = 148,
            ),
        )!!.toPlaybackRequest() as PlaybackRequest.Movie

    private fun tvRequest(): PlaybackRequest.TvEpisode =
        SelectedEpisode.from(
            show = TvShowDetails(id = 100, name = "Show"),
            contextSeasonNumber = 0,
            episode = Episode(id = 200, name = "Special", seasonNumber = 0, episodeNumber = 1),
            seasonDisplayName = "Specials",
        )!!.toPlaybackRequest() as PlaybackRequest.TvEpisode

    @Test
    fun `initial idle state`() {
        val state: PlaybackResolutionState = PlaybackResolutionState.Idle
        assertSame(PlaybackResolutionState.Idle, state)
    }

    @Test
    fun `resolving state`() {
        val request = movieRequest()
        val state = PlaybackResolutionState.Resolving(request)
        assertTrue(state is PlaybackResolutionState.Resolving)
        assertSame(request, state.request)
    }

    @Test
    fun `typed failure states`() {
        val request = movieRequest()
        val notImplemented = PlaybackResolutionState.Failed(request, PlaybackResolutionError.NotImplemented)
        val invalid = PlaybackResolutionState.Failed(request, PlaybackResolutionError.InvalidRequest)
        val timeout = PlaybackResolutionState.Failed(request, PlaybackResolutionError.Timeout)

        assertEquals(PlaybackResolutionError.NotImplemented, notImplemented.error)
        assertEquals(PlaybackResolutionError.InvalidRequest, invalid.error)
        assertEquals(PlaybackResolutionError.Timeout, timeout.error)
        assertNotSame(notImplemented, invalid)
        assertTrue(PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.NotImplemented) is PlaybackSourceResolutionResult.Failed)
        assertEquals(
            PlaybackResolutionError.InvalidRequest,
            (PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.InvalidRequest) as PlaybackSourceResolutionResult.Failed).error,
        )
    }

    @Test
    fun `safe error representation contains no sensitive data`() {
        val errors = listOf(
            PlaybackResolutionError.NotImplemented,
            PlaybackResolutionError.InvalidRequest,
            PlaybackResolutionError.CaptureUnavailable,
            PlaybackResolutionError.Timeout,
            PlaybackResolutionError.MasterPlaylistNotDistinguished,
            PlaybackResolutionError.SecureConnectionFailed,
            PlaybackResolutionError.SourceCaptureFailed,
        )
        errors.forEach { error ->
            assertNoSecretOrExceptionFields(error)
            assertFalse(error.toString().contains("http", ignoreCase = true))
            assertFalse(error.toString().contains("vidcore", ignoreCase = true))
            assertFalse(error.toString().contains("cookie", ignoreCase = true))
            assertFalse(error.toString().contains("token", ignoreCase = true))
            assertFalse(error.toString().contains("header", ignoreCase = true))
            assertFalse(error.toString().contains("m3u8", ignoreCase = true))
        }
    }

    @Test
    fun `successful typed resolution result construction`() {
        val uri = URI.create("https://example.test/media/master.m3u8")
        val resolved = PlaybackSourceResolutionResult.Resolved(uri)
        val state = PlaybackResolutionState.Resolved(movieRequest(), resolved)
        assertSame(uri, resolved.sourceUri)
        assertTrue(state is PlaybackResolutionState.Resolved)
        assertSame(resolved, (state as PlaybackResolutionState.Resolved).result)
        // resolved contract is in-memory only and must not carry secrets/exception fields
        assertNoSecretOrExceptionFields(resolved)
        assertNoSecretOrExceptionFields(state)
    }

    @Test
    fun `cancellation handling is distinct from ordinary failure`() {
        val request = tvRequest()
        val cancelledState: PlaybackResolutionState = PlaybackResolutionState.Cancelled(request)
        val failedState: PlaybackResolutionState = PlaybackResolutionState.Failed(request, PlaybackResolutionError.NotImplemented)

        assertTrue(cancelledState is PlaybackResolutionState.Cancelled)
        assertFalse(cancelledState is PlaybackResolutionState.Failed)
        assertTrue(failedState is PlaybackResolutionState.Failed)
        assertFalse(failedState is PlaybackResolutionState.Cancelled)

        val cancelledResult: PlaybackSourceResolutionResult = PlaybackSourceResolutionResult.Cancelled
        val failedResult: PlaybackSourceResolutionResult =
            PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.NotImplemented)
        val resolvedResult: PlaybackSourceResolutionResult =
            PlaybackSourceResolutionResult.Resolved(URI.create("https://example.test/master.m3u8"))
        assertSame(PlaybackSourceResolutionResult.Cancelled, cancelledResult)
        assertTrue(cancelledResult is PlaybackSourceResolutionResult.Cancelled)
        assertFalse(cancelledResult is PlaybackSourceResolutionResult.Failed)
        assertFalse(cancelledResult is PlaybackSourceResolutionResult.Resolved)
        assertTrue(failedResult is PlaybackSourceResolutionResult.Failed)
        assertFalse(failedResult is PlaybackSourceResolutionResult.Cancelled)
        assertTrue(resolvedResult is PlaybackSourceResolutionResult.Resolved)
        assertFalse(resolvedResult is PlaybackSourceResolutionResult.Cancelled)
        assertNoSecretOrExceptionFields(cancelledResult)
    }

    @Test
    fun `unified movie and tv requests are compatible with the same boundary`() = runTest {
        val movie = movieRequest()
        val tv = tvRequest()
        val seen = mutableListOf<PlaybackRequest>()

        val resolver = PlaybackSourceResolver { request ->
            seen += request
            PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.NotImplemented)
        }

        val movieResult = resolver.resolve(movie)
        val tvResult = resolver.resolve(tv)

        assertEquals(listOf(movie, tv), seen)
        assertTrue(movieResult is PlaybackSourceResolutionResult.Failed)
        assertTrue(tvResult is PlaybackSourceResolutionResult.Failed)
    }

    @Test
    fun `movie id and tv episode identity are preserved`() {
        val movie = movieRequest()
        val tv = tvRequest()

        val resolvingMovie = PlaybackResolutionState.Resolving(movie)
        val failedTv = PlaybackResolutionState.Failed(tv, PlaybackResolutionError.InvalidRequest)
        val cancelledTv = PlaybackResolutionState.Cancelled(tv)
        val resolvedMovie = PlaybackResolutionState.Resolved(
            movie,
            PlaybackSourceResolutionResult.Resolved(URI.create("https://example.test/master.m3u8")),
        )

        val moviePayload = (resolvingMovie.request as PlaybackRequest.Movie).request
        assertEquals(42, moviePayload.movieId)
        assertEquals("The Odyssey", moviePayload.movieTitle)
        assertEquals(42, ((resolvedMovie.request as PlaybackRequest.Movie).request.movieId))

        val tvFailed = (failedTv.request as PlaybackRequest.TvEpisode).episode
        val tvCancelled = (cancelledTv.request as PlaybackRequest.TvEpisode).episode
        assertEquals(100, tvFailed.tvShowId)
        assertEquals(0, tvFailed.seasonNumber)
        assertEquals(1, tvFailed.episodeNumber)
        assertEquals(200, tvFailed.episodeId)
        assertEquals(tvFailed, tvCancelled)
    }

    @Test
    fun `state and boundary contracts contain no secret or exception fields`() {
        val movie = movieRequest()
        val resolvedResult = PlaybackSourceResolutionResult.Resolved(URI.create("https://example.test/master.m3u8"))
        val states: List<Any> = listOf(
            PlaybackResolutionState.Idle,
            PlaybackResolutionState.Resolving(movie),
            PlaybackResolutionState.Resolved(movie, resolvedResult),
            PlaybackResolutionState.Failed(movie, PlaybackResolutionError.NotImplemented),
            PlaybackResolutionState.Cancelled(movie),
            resolvedResult,
            PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.InvalidRequest),
            PlaybackSourceResolutionResult.Cancelled,
            PlaybackResolutionError.NotImplemented,
            PlaybackResolutionError.InvalidRequest,
            PlaybackResolutionError.CaptureUnavailable,
            PlaybackResolutionError.Timeout,
            PlaybackResolutionError.MasterPlaylistNotDistinguished,
            PlaybackResolutionError.SecureConnectionFailed,
            PlaybackResolutionError.SourceCaptureFailed,
        )
        states.forEach { assertNoSecretOrExceptionFields(it) }
        assertNoSecretOrExceptionFields(PlaybackSourceResolver { PlaybackSourceResolutionResult.Cancelled })
    }

    @Test
    fun `invalid or missing input handling at boundary is typed and safe`() = runTest {
        val resolver = PlaybackSourceResolver { request ->
            when (request) {
                is PlaybackRequest.Movie -> if (request.request.movieId > 0) {
                    PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.NotImplemented)
                } else {
                    PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.InvalidRequest)
                }
                is PlaybackRequest.TvEpisode -> if (request.episode.tvShowId > 0) {
                    PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.NotImplemented)
                } else {
                    PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.InvalidRequest)
                }
            }
        }

        val validMovie = resolver.resolve(movieRequest())
        val validTv = resolver.resolve(tvRequest())
        assertEquals(PlaybackResolutionError.NotImplemented, (validMovie as PlaybackSourceResolutionResult.Failed).error)
        assertEquals(PlaybackResolutionError.NotImplemented, (validTv as PlaybackSourceResolutionResult.Failed).error)

        val invalidState = PlaybackResolutionState.Failed(movieRequest(), PlaybackResolutionError.InvalidRequest)
        assertEquals(PlaybackResolutionError.InvalidRequest, invalidState.error)
        assertNoSecretOrExceptionFields(invalidState.error)
    }

    /**
     * Ensures contracts do not carry secrets, credentials, cookies, headers, tokens, or raw
     * exception details. Note: [PlaybackSourceResolutionResult.Resolved] intentionally holds an
     * in-memory [URI] field (`sourceUri`) as the captured source contract; callers must not log,
     * persist, or expose it. This check does not forbid that field but forbids secret/exception
     * fields and sensitive metadata fields beyond the typed contract.
     */
    private fun assertNoSecretOrExceptionFields(value: Any) {
        val forbidden = listOf(
            "cookie", "token", "header", "authorization", "credential", "secret", "signed",
            "exception", "throwable", "cause", "stacktrace",
        )
        val names = value.javaClass.declaredFields.map { it.name.lowercase() }
        forbidden.forEach { token ->
            assertFalse(
                "Unexpected forbidden field token '$token' in ${value.javaClass.name}: $names",
                names.any { it.contains(token) },
            )
        }
    }
}
