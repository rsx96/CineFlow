package com.cineflow.app.playback.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.cineflow.app.playback.subtitle.ConfirmedSubtitleTrack
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Thin, route-scoped controller for a validated local download. It never uses the HLS source
 * factory, WebView capture, subtitle discovery, or network headers. It reuses the existing
 * route-scoped ExoPlayer session and shared URL-free state/error mapping.
 */
@OptIn(UnstableApi::class)
internal class LocalPlaybackController internal constructor(
    private val playerSession: RouteScopedExoPlayerSession,
    private val sourceProvider: LocalSourceProvider,
    private val postToMain: (() -> Unit) -> Unit,
    private val isMainThread: () -> Boolean,
    private val onStateChanged: (PlaybackUiState) -> Unit,
) {
    constructor(
        appContext: Context,
        onStateChanged: (PlaybackUiState) -> Unit,
    ) : this(
        playerSession = RouteScopedExoPlayerSession(appContext.applicationContext),
        sourceProvider = LocalMediaSourceProvider(appContext.applicationContext),
        postToMain = { block -> Handler(Looper.getMainLooper()).post(block) },
        isMainThread = { Looper.myLooper() == Looper.getMainLooper() },
        onStateChanged = onStateChanged,
    )

    private val released = AtomicBoolean(false)
    private val prepared = AtomicBoolean(false)
    @Volatile private var player: ExoPlayer? = null
    private var listener: Player.Listener? = null
    @Volatile private var currentReady: LocalSourceResult.Ready? = null
    @Volatile private var uploadedSubtitle: ConfirmedSubtitleTrack? = null
    @Volatile private var selectedSubtitleKey: String? = null

    private val _seekability = MutableStateFlow(LocalSeekability.UNKNOWN)
    /** Authoritative current-item timeline seekability for the local route only. */
    val seekability: StateFlow<LocalSeekability> = _seekability.asStateFlow()

    fun currentPlayer(): ExoPlayer? = player

    fun hasPreparedOrPreparing(): Boolean = prepared.get()

    /** Attach or detach the single uploaded subtitle for this local playback session. */
    fun updateUploadedSubtitle(track: ConfirmedSubtitleTrack?, selected: Boolean) {
        if (released.get()) return
        uploadedSubtitle = track
        selectedSubtitleKey = if (selected) track?.dedupeKey else null
        val ready = currentReady ?: return
        postToMain {
            if (released.get()) return@postToMain
            val exo = player ?: return@postToMain
            val positionMs = try {
                exo.currentPosition.coerceAtLeast(0L)
            } catch (_: Throwable) {
                return@postToMain
            }
            val wasPlaying = try {
                exo.playWhenReady
            } catch (_: Throwable) {
                false
            }
            try {
                val mediaSource = sourceProvider.create(ready, subtitleConfigurations())
                exo.stop()
                exo.clearMediaItems()
                exo.setMediaSource(mediaSource)
                exo.prepare()
                exo.seekTo(positionMs)
                exo.playWhenReady = wasPlaying
            } catch (_: Throwable) {
                // Keep the current playback and selection; a failed attachment is not a new track.
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun subtitleConfigurations(): List<MediaItem.SubtitleConfiguration> {
        val track = uploadedSubtitle ?: return emptyList()
        if (selectedSubtitleKey != track.dedupeKey) return emptyList()
        return listOf(VidcoreHlsMediaSourceFactory.buildSubtitleConfiguration(track, 0L))
    }

    internal fun currentUploadedSubtitleForTest(): ConfirmedSubtitleTrack? = uploadedSubtitle
    internal fun currentSelectedSubtitleKeyForTest(): String? = selectedSubtitleKey

    /** Start once per route. Invalid files produce a safe resolution failure, never a player. */
    fun start(file: File) {
        if (released.get()) return
        if (!prepared.compareAndSet(false, true)) return
        // Never carry a decision over from a previous item; Media3 must confirm it first.
        _seekability.value = LocalSeekability.UNKNOWN
        when (val source = sourceProvider.prepare(file)) {
            is LocalSourceResult.Rejected -> postToMain {
                if (!released.get()) {
                    onStateChanged(PlaybackUiState.ResolutionFailed(safeLocalSourceMessage(source.reason)))
                }
            }
            is LocalSourceResult.Ready -> postToMain {
                if (released.get()) return@postToMain
                onStateChanged(PlaybackUiState.Preparing)
                try {
                    val exo = playerSession.acquirePlayer()
                    player = exo
                    ensureListener(exo)
                    currentReady = source
                    val mediaSource = sourceProvider.create(source, subtitleConfigurations())
                    exo.stop()
                    exo.clearMediaItems()
                    exo.setMediaSource(mediaSource)
                    exo.prepare()
                    exo.playWhenReady = true
                    onStateChanged(
                        mapPlaybackState(
                            playbackState = playbackStateSafe(exo),
                            isPlaying = isPlayingSafe(exo),
                            playWhenReady = playWhenReadySafe(exo),
                        ),
                    )
                } catch (_: Throwable) {
                    if (!released.get()) {
                        onStateChanged(PlaybackUiState.PlaybackFailed("Playback could not start."))
                    }
                }
            }
        }
    }

    private fun ensureListener(exo: ExoPlayer) {
        if (listener != null) return
        val l = object : Player.Listener {
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                handleTimelineChanged(timeline, currentWindowIndexSafe(exo))
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                handlePlaybackState(
                    playbackState,
                    isPlayingSafe(exo),
                    playWhenReadySafe(exo),
                )
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                handlePlaybackState(
                    playbackStateSafe(exo),
                    isPlaying,
                    playWhenReadySafe(exo),
                )
            }

            override fun onPlayerError(error: PlaybackException) {
                if (released.get()) return
                onStateChanged(PlaybackUiState.PlaybackFailed(safePlaybackMessage(error.errorCode)))
            }
        }
        listener = l
        exo.addListener(l)
    }

    internal fun handleTimelineChanged(timeline: Timeline, mediaItemIndex: Int) {
        if (released.get()) return
        _seekability.value = LocalPlaybackSeekability.from(timeline, mediaItemIndex)
    }

    internal fun handlePlaybackState(playbackState: Int, isPlaying: Boolean, playWhenReady: Boolean) {
        if (released.get()) return
        onStateChanged(mapPlaybackState(playbackState, isPlaying, playWhenReady))
    }

    internal fun handlePlayerError(errorCode: Int) {
        if (released.get()) return
        onStateChanged(PlaybackUiState.PlaybackFailed(safePlaybackMessage(errorCode)))
    }

    internal fun handlePlaybackStateForTest(
        playbackState: Int,
        isPlaying: Boolean,
        playWhenReady: Boolean,
    ): PlaybackUiState = mapPlaybackState(playbackState, isPlaying, playWhenReady)

    internal fun safePlaybackMessageForTest(errorCode: Int): String = safePlaybackMessage(errorCode)

    fun pause() {
        postToMain { if (!released.get()) player?.playWhenReady = false }
    }

    fun play() {
        postToMain { if (!released.get()) player?.playWhenReady = true }
    }

    fun seekTo(positionMs: Long) {
        if (_seekability.value != LocalSeekability.SEEKABLE) return
        postToMain { if (!released.get()) player?.seekTo(positionMs.coerceAtLeast(0L)) }
    }

    fun seekBy(deltaMs: Long) {
        if (_seekability.value != LocalSeekability.SEEKABLE) return
        postToMain {
            if (released.get()) return@postToMain
            val exo = player ?: return@postToMain
            try {
                exo.seekTo(relativeSeekTargetMs(exo.currentPosition, deltaMs))
            } catch (_: Throwable) {
            }
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        _seekability.value = LocalSeekability.UNKNOWN
        val p = player
        val l = listener
        player = null
        listener = null
        if (isMainThread()) {
            removeListenerAndRelease(p, l)
        } else {
            postToMain { removeListenerAndRelease(p, l) }
        }
    }

    private fun removeListenerAndRelease(p: ExoPlayer?, l: Player.Listener?) {
        try { if (p != null && l != null) p.removeListener(l) } catch (_: Throwable) {}
        playerSession.release()
    }

    private fun currentWindowIndexSafe(exo: ExoPlayer): Int =
        try { exo.currentMediaItemIndex } catch (_: Throwable) { -1 }

    private fun isPlayingSafe(exo: ExoPlayer): Boolean = try { exo.isPlaying } catch (_: Throwable) { false }
    private fun playWhenReadySafe(exo: ExoPlayer): Boolean =
        try { exo.playWhenReady } catch (_: Throwable) { false }
    private fun playbackStateSafe(exo: ExoPlayer): Int =
        try { exo.playbackState } catch (_: Throwable) { Player.STATE_IDLE }
}
