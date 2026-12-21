package com.cineflow.app.playback.player

import android.content.Context
import androidx.media3.exoplayer.ExoPlayer

/**
 * Owns at most one [ExoPlayer] instance for an individual playback route/session.
 *
 * Lifecycle/ownership contract:
 * - [acquirePlayer] is the explicit creation/access boundary: it creates a single player on first
 *   successful call and returns the same instance on subsequent calls while active.
 * - [release] is the explicit release boundary: it releases the owned player (if any) exactly once,
 *   is safe to call repeatedly, and prevents future acquisition/use.
 * - A released session cannot provide a usable/active player and a released player is never reused.
 * - No global singleton and no Activity/View references are retained.
 *
 * This foundation does not attach to UI, set media items/sources, prepare/play, or integrate with
 * source resolution. Construction is separated from rendering.
 */
class RouteScopedExoPlayerSession(
    private val factory: CineFlowExoPlayerFactory,
) {
    constructor(context: Context) : this(DefaultCineFlowExoPlayerFactory(context))

    private val lock = Any()

    private var player: ExoPlayer? = null
    private var released: Boolean = false

    /**
     * Returns the owned [ExoPlayer], creating it once if needed.
     *
     * @throws IllegalStateException if this session has been released.
     * @throws RuntimeException if player construction fails (propagated; no player is cached).
     */
    fun acquirePlayer(): ExoPlayer = synchronized(lock) {
        check(!released) { "Route-scoped player session has been released" }
        player?.let { return it }
        val created = factory.create()
        player = created
        created
    }

    /** True if a player instance has been created and not yet released. */
    fun hasActivePlayer(): Boolean = synchronized(lock) { !released && player != null }

    /** True once [release] has been called (terminal state for this session). */
    fun isReleased(): Boolean = synchronized(lock) { released }

    /**
     * Releases the owned player if present and marks this session released.
     * Idempotent and safe to call multiple times or before any player is created.
     */
    fun release() {
        val toRelease: ExoPlayer? = synchronized(lock) {
            if (released) return
            released = true
            val current = player
            player = null
            current
        }
        toRelease?.release()
    }
}

