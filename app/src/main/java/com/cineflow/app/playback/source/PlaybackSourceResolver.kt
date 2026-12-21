package com.cineflow.app.playback.source

import com.cineflow.app.playback.model.PlaybackRequest

/**
 * Shared source-resolution boundary for all playback requests (movie and TV episode).
 *
 * Accepts the unified [PlaybackRequest] contract so future source-resolution work can pass
 * both content types through the same pipeline. Independent of Compose, Android UI, Activity,
 * WebView, Media3, and ExoPlayer. Implementations must be replaceable and testable.
 *
 * A successful result contains an in-memory captured HLS source URI. Callers must not log,
 * persist, or expose resolved URIs.
 */
fun interface PlaybackSourceResolver {
    suspend fun resolve(request: PlaybackRequest): PlaybackSourceResolutionResult
}
