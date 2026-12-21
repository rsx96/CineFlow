package com.cineflow.app.playback.source

import android.content.Context
import com.cineflow.app.playback.model.PlaybackRequest
import kotlinx.coroutines.sync.Mutex

/**
 * Android-specific [PlaybackSourceResolver] using passive hidden-WebView Vidcore source capture.
 *
 * Both movie and TV requests use the same pipeline: build source-page URL -> passive capture ->
 * return typed resolved/failed/cancelled outcome. Prevents overlapping capture jobs.
 */
class VidcorePlaybackSourceResolver(
    context: Context,
    private val capture: VidcoreWebViewSourceCapture = VidcoreWebViewSourceCapture(context.applicationContext),
) : PlaybackSourceResolver {

    private val mutex = Mutex()

    override suspend fun resolve(request: PlaybackRequest): PlaybackSourceResolutionResult {
        val pageUri = VidcoreSourcePageUrlBuilder.build(request)
            ?: return PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.InvalidRequest)

        // Avoid overlapping WebView capture jobs corrupting one another.
        if (!mutex.tryLock()) {
            return PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.CaptureUnavailable)
        }
        try {
            return when (val outcome = capture.capture(pageUri)) {
                is VidcoreWebViewSourceCapture.Outcome.Resolved ->
                    PlaybackSourceResolutionResult.Resolved(outcome.sourceUri)
                is VidcoreWebViewSourceCapture.Outcome.Failed ->
                    PlaybackSourceResolutionResult.Failed(outcome.error)
                VidcoreWebViewSourceCapture.Outcome.Cancelled ->
                    PlaybackSourceResolutionResult.Cancelled
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Preserve cancellation semantics; do not report as normal source-resolution failure.
            throw e
        } catch (_: Throwable) {
            return PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.SourceCaptureFailed)
        } finally {
            mutex.unlock()
        }
    }
}
