package com.cineflow.app.playback.source

import android.content.Context
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cineflow.app.playback.model.MoviePlaybackRequest
import com.cineflow.app.playback.model.PlaybackRequest
import com.cineflow.app.playback.model.SelectedEpisode
import com.cineflow.app.playback.model.toPlaybackRequest
import java.net.URI
import java.util.Locale
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * D5.0.18-B1: on-device validation of the standalone VidCore source resolver, with no player,
 * ExoPlayer, download engine, or Compose navigation involved.
 *
 * The capture instance is injected through the resolver's supported constructor. Only safe,
 * URL-free facts are logged or asserted: result class, typed error class, elapsed time, and whether
 * the resolver released its capture lock. The captured URI value is never printed, persisted, or
 * included in a failure message.
 */
@RunWith(AndroidJUnit4::class)
class IndependentVidcoreCaptureInstrumentationTest {

    private val appContext: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext

    /**
     * Test-only observation of the resolver's class-owned capture lock. The capture's WebView and
     * finished flag are suspend-lambda locals, not class fields, so they are observed at source
     * level (cleanupOnMain destroys the WebView) rather than by reflection.
     */
    private fun resolverLockReleased(resolver: VidcorePlaybackSourceResolver): Boolean {
        val field = VidcorePlaybackSourceResolver::class.java
            .getDeclaredField("mutex").apply { isAccessible = true }
        return !(field.get(resolver) as Mutex).isLocked
    }

    /** Safe label only: never includes a URL, query, header, or token. */
    private fun safeOutcome(result: PlaybackSourceResolutionResult): String = when (result) {
        is PlaybackSourceResolutionResult.Resolved -> "Resolved"
        is PlaybackSourceResolutionResult.Failed ->
            "Failed:${result.error::class.simpleName ?: "UnknownTypedError"}"
        PlaybackSourceResolutionResult.Cancelled -> "Cancelled"
    }

    /**
     * Structural gate derived from HlsCandidateEvaluator: a resolved master must be HTTPS, have a
     * host, end in .m3u8, and carry "master" in the playlist filename. Uses path/shape only.
     */
    private fun assertMasterHlsShape(uri: URI) {
        assertEquals("captured source must be HTTPS", "https", uri.scheme?.lowercase(Locale.ROOT))
        assertTrue("captured source must have a host", !uri.host.isNullOrEmpty())
        val path = uri.path ?: ""
        assertTrue("captured source must be an HLS playlist path", path.lowercase(Locale.ROOT).endsWith(".m3u8"))
        val fileName = path.substringAfterLast('/').lowercase(Locale.ROOT)
        assertTrue("captured source must be a master playlist", fileName.contains("master"))
    }

    /** Local, network-free proof that the structural gate can reject a wrong source shape. */
    @Test
    fun structuralGateAcceptsMasterAndRejectsMediaPlaylist() {
        assertMasterHlsShape(URI.create("https://cdn.example.invalid/path/master.m3u8?opaque=redacted"))
        var rejected = false
        try {
            assertMasterHlsShape(URI.create("https://cdn.example.invalid/path/media.m3u8"))
        } catch (_: AssertionError) {
            rejected = true
        }
        assertTrue("a media playlist must not satisfy the master gate", rejected)
    }

    private fun runCapture(
        mediaType: String,
        request: PlaybackRequest,
        resolver: VidcorePlaybackSourceResolver,
    ) {
        val startedAt = System.currentTimeMillis()
        val result = runBlocking { withTimeout(CAPTURE_LIMIT_MS) { resolver.resolve(request) } }
        val elapsedMs = System.currentTimeMillis() - startedAt

        // Cleanup callbacks are posted to the main looper; wait for idle before observing state.
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        val lockReleased = resolverLockReleased(resolver)
        val outcome = safeOutcome(result)
        Log.i(
            TAG,
            "$mediaType capture elapsed=${elapsedMs}ms outcome=$outcome resolverLockReleased=$lockReleased",
        )

        assertTrue("$mediaType capture must release the resolver capture lock", lockReleased)
        assertTrue("$mediaType capture must respect the bounded timeout", elapsedMs <= CAPTURE_LIMIT_MS)

        when (result) {
            is PlaybackSourceResolutionResult.Resolved -> assertMasterHlsShape(result.sourceUri)
            is PlaybackSourceResolutionResult.Failed ->
                fail("$mediaType capture returned typed failure $outcome after ${elapsedMs}ms")
            PlaybackSourceResolutionResult.Cancelled ->
                fail("$mediaType capture was cancelled after ${elapsedMs}ms")
        }
    }

    /** Single controlled movie capture. Known-good identity from D5.0.11 device evidence. */
    @Test
    fun movieRequestResolvesWithoutPlayerAndReleasesWebView() {
        val capture = VidcoreWebViewSourceCapture(appContext)
        val resolver = VidcorePlaybackSourceResolver(appContext, capture)
        val request = PlaybackRequest.Movie(
            MoviePlaybackRequest(
                movieId = 1480665,
                movieTitle = "The Hunchback, Soul of Paris",
                releaseDate = null,
                overview = null,
                posterPath = null,
                backdropPath = null,
                runtimeMinutes = null,
            ),
        )
        runCapture("movie", request, resolver)
    }

    /** Single controlled TV-episode capture; run only after the movie capture succeeds. */
    @Test
    fun tvEpisodeRequestResolvesWithoutPlayerAndReleasesWebView() {
        val capture = VidcoreWebViewSourceCapture(appContext)
        val resolver = VidcorePlaybackSourceResolver(appContext, capture)
        val episode = SelectedEpisode(
            tvShowId = 42009,
            seasonNumber = 1,
            episodeNumber = 1,
            // Fixture episode id: capture/page URL uses only show/season/episode numbers.
            episodeId = 1,
            tvShowName = "Black Mirror",
            seasonDisplayName = "Season 1",
            episodeTitle = "The National Anthem",
            episodeOverview = null,
            episodeStillPath = null,
            episodeRuntimeMinutes = 44,
            episodeAirDate = "2011-12-04",
        )
        runCapture("tv-episode", episode.toPlaybackRequest(), resolver)
    }

    private companion object {
        const val TAG = "D518B1Capture"
        const val CAPTURE_LIMIT_MS = 45_000L
    }
}
