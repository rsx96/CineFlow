package com.cineflow.app.playback.source

import android.content.Context
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cineflow.app.playback.model.SelectedEpisode
import com.cineflow.app.playback.model.toPlaybackRequest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * D5.0.18-E Path A: direct resolver invocation with safe, test-only stage observations.
 *
 * This is a characterization instrument, not a pass/fail assertion about capture success: a typed
 * timeout is a valid observation and must be preserved. Only result class names, elapsed time, and
 * mutex state are logged. No URL, query, header, token, cookie, or page content is emitted.
 */
@RunWith(AndroidJUnit4::class)
class PairedTvCaptureDiagnosticsInstrumentationTest {

    private val appContext: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext

    private fun isResolverMutexLocked(resolver: VidcorePlaybackSourceResolver): Boolean {
        val field = VidcorePlaybackSourceResolver::class.java
            .getDeclaredField("mutex").apply { isAccessible = true }
        return (field.get(resolver) as Mutex).isLocked
    }

    private fun safeOutcome(result: PlaybackSourceResolutionResult): String = when (result) {
        is PlaybackSourceResolutionResult.Resolved -> "Resolved"
        is PlaybackSourceResolutionResult.Failed ->
            "Failed:${result.error::class.simpleName ?: "UnknownTypedError"}"
        PlaybackSourceResolutionResult.Cancelled -> "Cancelled"
    }

    @Test
    fun directTvInvocationRecordsSafeStageDiagnostics() {
        val startedNs = System.nanoTime()
        val capture = VidcoreWebViewSourceCapture(appContext)
        val resolver = VidcorePlaybackSourceResolver(appContext, capture)
        val mutexBefore = isResolverMutexLocked(resolver)
        assertFalse("fresh resolver mutex must be free", mutexBefore)
        Log.i(TAG, "path=A stage=resolver_call_start mutexBefore=$mutexBefore")

        val episode = SelectedEpisode(
            tvShowId = 42009,
            seasonNumber = 1,
            episodeNumber = 1,
            // Non-authoritative fixture; source-page URL uses show/season/episode only.
            episodeId = 1,
            tvShowName = "Black Mirror",
            seasonDisplayName = "Season 1",
            episodeTitle = "The National Anthem",
            episodeOverview = null,
            episodeStillPath = null,
            episodeRuntimeMinutes = 44,
            episodeAirDate = "2011-12-04",
        )
        val result = runBlocking { withTimeout(CAPTURE_LIMIT_MS) { resolver.resolve(episode.toPlaybackRequest()) } }
        val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000L
        Log.i(TAG, "path=A stage=terminal elapsedMs=$elapsedMs outcome=${safeOutcome(result)}")

        // Cleanup callbacks are posted to the main looper; wait for idle before observing the lock.
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        val mutexAfter = isResolverMutexLocked(resolver)
        Log.i(TAG, "path=A stage=cleanup_observed mutexAfter=$mutexAfter")

        assertFalse("resolver mutex must be released after a terminal result", mutexAfter)
        assertTrue("elapsed must respect the test guard", elapsedMs <= CAPTURE_LIMIT_MS)
    }

    private companion object {
        const val TAG = "D518EPaired"
        const val CAPTURE_LIMIT_MS = 45_000L
    }
}
