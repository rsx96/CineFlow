package com.cineflow.app.playback.source

/**
 * Typed, user-safe playback source-resolution errors.
 *
 * Must not expose raw URLs, credentials, cookies, headers, signed tokens, raw URLs, or sensitive
 * exception contents. Presentation code can map these to safe UI messages without
 * understanding networking/WebView internals.
 */
sealed interface PlaybackResolutionError {

    /**
     * Resolution boundary exists but no source-resolution implementation is available yet.
     * This is an expected non-success state when no resolver is configured (not a claim of resolution).
     */
    data object NotImplemented : PlaybackResolutionError

    /**
     * Defensive guard for invalid or missing request identity/context at the boundary.
     * Playback request contracts should already validate identity; this avoids exposing internals.
     */
    data object InvalidRequest : PlaybackResolutionError

    /** Source page/capture could not be started or completed due to unavailable capture resources. */
    data object CaptureUnavailable : PlaybackResolutionError

    /** Passive observation did not yield a verified resolvable HLS source within the bounded timeout. */
    data object Timeout : PlaybackResolutionError

    /**
     * HLS candidates were observed but a master playlist could not be reliably distinguished
     * from media playlists based on available evidence. No unverified master is claimed.
     */
    data object MasterPlaylistNotDistinguished : PlaybackResolutionError

    /**
     * Main-document navigation encountered a TLS/SSL validation failure under standard platform
     * validation. The request was not proceeded; no certificate details or URLs are exposed.
     */
    data object SecureConnectionFailed : PlaybackResolutionError

    /** Source capture failed for a safe, non-sensitive reason. */
    data object SourceCaptureFailed : PlaybackResolutionError
}
