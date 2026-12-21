package com.cineflow.app.playback.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/**
 * Construction seam for a route-scoped [ExoPlayer] instance.
 *
 * Implementations must:
 * - create a fresh player instance (no singletons, no reuse of released players),
 * - bind to the intended application [Context] as appropriate,
 * - avoid configuring media items, sources, playback headers, or network behavior in this foundation.
 *
 * Kept separate from UI rendering and from TMDB/VidCore source-resolution concerns.
 */
fun interface CineFlowExoPlayerFactory {
    fun create(): ExoPlayer
}

/**
 * Default foundation factory: creates a plain [ExoPlayer] with default configuration only.
 *
 * Uses [appContext] (application context) for construction. Does not prepare/play media, set media
 * items/sources, configure request headers, or alter TLS/network security settings.
 */
class DefaultCineFlowExoPlayerFactory(
    appContext: Context,
) : CineFlowExoPlayerFactory {
    private val appContext: Context = appContext.applicationContext

    @OptIn(UnstableApi::class)
    override fun create(): ExoPlayer = ExoPlayer.Builder(appContext)
        // Media3 handles audio focus (including transient/permanent loss) and pauses when the
        // audio output becomes noisy (e.g. wired headset disconnected).
        .setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus = */ true)
        .setHandleAudioBecomingNoisy(true)
        .build()
}

