package com.cineflow.app.playback.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.cineflow.app.playback.subtitle.ConfirmedSubtitleTrack
import com.cineflow.app.playback.subtitle.SubtitleSync
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Debug-only, default-off gate for the video-track snapshot in [RoutePlaybackController].
 * Compile-time `false`: no log call is produced until this is deliberately changed and rebuilt.
 */
private const val VIDEO_TRACK_DIAGNOSTICS_ENABLED = false
private const val VIDEO_TRACK_DIAGNOSTICS_TAG = "CineFlowVideoTracks"

/**
 * Route-scoped playback controller: owns player acquisition via [RouteScopedExoPlayerSession],
 * prepares/starts HLS playback, manages direct external SRT subtitle tracks/selection, maps
 * Media3 callbacks to [PlaybackUiState], and releases safely.
 *
 * No source URIs, subtitle URLs, headers, tokens, or signed params are stored in UI-facing state or logs.
 */
@OptIn(UnstableApi::class)
internal class RoutePlaybackController internal constructor(
    private val playerSession: RouteScopedExoPlayerSession,
    private val mediaSourceFactory: HlsMediaSourceProvider,
    private val postToMain: ((() -> Unit) -> Unit),
    private val isMainThread: () -> Boolean,
    private val onStateChanged: (PlaybackUiState) -> Unit,
) {
    constructor(
        appContext: Context,
        playerSession: RouteScopedExoPlayerSession = RouteScopedExoPlayerSession(appContext),
        onStateChanged: (PlaybackUiState) -> Unit,
    ) : this(
        playerSession = playerSession,
        mediaSourceFactory = VidcoreHlsMediaSourceFactory(appContext.applicationContext),
        postToMain = { block -> Handler(Looper.getMainLooper()).post { block() } },
        isMainThread = { Looper.myLooper() == Looper.getMainLooper() },
        onStateChanged = onStateChanged,
    )

    private val released = AtomicBoolean(false)
    private val preparedSourceKey = AtomicReference<String?>(null)
    @Volatile
    private var player: ExoPlayer? = null
    private var listener: Player.Listener? = null
    @Volatile
    private var currentSourceKey: String? = null
    @Volatile
    private var currentSubtitleTracks: List<ConfirmedSubtitleTrack> = emptyList()
    @Volatile
    private var selectedSubtitleKey: String? = null // null => Off
    @Volatile
    private var subtitleOffsetMs: Long = SubtitleSync.initialOffsetMs()

    private val _videoQualityState = MutableStateFlow(VideoQualityState())
    val videoQualityState: StateFlow<VideoQualityState> = _videoQualityState.asStateFlow()
    @Volatile
    private var videoQualityOptions: List<VideoQualityOption> = emptyList()
    @Volatile
    private var videoOverrides: Map<String, TrackSelectionOverride> = emptyMap()
    @Volatile
    private var selectedQualityKey: String? = null
    // Diagnostic-only dedupe: avoids repeating an identical track snapshot. Unused when disabled.
    @Volatile
    private var lastVideoTrackLogSignature: String? = null

    fun currentPlayer(): ExoPlayer? = player
    fun hasPreparedOrPreparing(): Boolean = preparedSourceKey.get() != null

    /** Start playback for an already-resolved in-memory HLS [sourceUri]. */
    fun startPlayback(sourceUri: URI) {
        if (released.get()) return
        val key = sourceUri.toString()
        if (preparedSourceKey.get() != null) {
            // Already started for this controller lifetime.
            return
        }
        if (!preparedSourceKey.compareAndSet(null, key)) return
        currentSourceKey = key
        prepareInternal(key, currentSubtitleTracks, preservePosition = false)
    }

    /** Update available subtitle tracks (confirmed only). May rebuild media source to attach late discoveries. */
    fun updateSubtitleTracks(tracks: List<ConfirmedSubtitleTrack>) {
        if (released.get()) return
        val source = currentSourceKey ?: run {
            currentSubtitleTracks = tracks
            // If a selected track disappeared, reset to Off.
            if (selectedSubtitleKey != null && tracks.none { it.dedupeKey == selectedSubtitleKey }) {
                selectedSubtitleKey = null
            }
            return
        }
        if (tracks == currentSubtitleTracks) return
        currentSubtitleTracks = tracks
        if (selectedSubtitleKey != null && tracks.none { it.dedupeKey == selectedSubtitleKey }) {
            selectedSubtitleKey = null
        }
        // Rebuild to include newly discovered external subtitle configs while preserving playback position.
        prepareInternal(source, tracks, preservePosition = true)
    }

    /** Select a confirmed subtitle by [dedupeKey], or null for Off. Does not trigger discovery. */
    fun selectSubtitle(dedupeKey: String?) {
        if (released.get()) return
        selectedSubtitleKey = dedupeKey
        runOnMain {
            val exo = player
            if (exo != null) {
                try {
                    // Move the session offset to the newly selected track (offset-only change).
                    applyOffsetToCurrentMediaItem(exo, subtitleOffsetMs)
                    refreshTextTrackForCues(exo)
                } catch (_: Throwable) {
                }
            }
            applySubtitleSelection(exo)
        }
    }

    fun selectedSubtitleKey(): String? = selectedSubtitleKey

    fun currentSubtitleOffsetMs(): Long = subtitleOffsetMs

    /**
     * Shifts subtitles earlier ([deltaMs] < 0) or later ([deltaMs] > 0). Returns true only when
     * the player accepted the change, so callers never display an offset that was not applied.
     */
    fun adjustSubtitleOffset(deltaMs: Long): Boolean {
        if (released.get()) return false
        val next = SubtitleSync.adjustOffsetMs(subtitleOffsetMs, deltaMs)
        if (next == subtitleOffsetMs) return false
        return setSubtitleOffset(next)
    }

    /** Returns the session offset to zero. Returns false when already zero or not applied. */
    fun resetSubtitleOffset(): Boolean {
        if (released.get()) return false
        if (subtitleOffsetMs == 0L) return false
        return setSubtitleOffset(SubtitleSync.resetOffsetMs())
    }

    private fun setSubtitleOffset(nextMs: Long): Boolean {
        var applied = false
        runOnMain {
            if (released.get()) return@runOnMain
            val exo = player
            if (exo == null) {
                // No player yet; remember the value and apply it when the source is built.
                subtitleOffsetMs = nextMs
                applied = true
                return@runOnMain
            }
            applied = try {
                applyOffsetToCurrentMediaItem(exo, nextMs)
                refreshTextTrackForCues(exo)
                true
            } catch (_: Throwable) {
                false
            }
            if (applied) subtitleOffsetMs = nextMs
        }
        return applied
    }

    /**
     * Applies the session offset to the selected subtitle configuration using Media3's native
     * runtime update mechanism. Only `timeOffsetUs` values change, so the beta's
     * `SideloadedSubtitlesMediaSource` accepts the update without re-preparing the HLS source.
     */
    @OptIn(UnstableApi::class)
    private fun applyOffsetToCurrentMediaItem(exo: ExoPlayer, offsetMs: Long) {
        val current = exo.currentMediaItem ?: return
        val configs = current.localConfiguration?.subtitleConfigurations ?: return
        if (configs.isEmpty()) return
        val index = exo.currentMediaItemIndex
        if (index < 0 || !exo.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS)) return
        val offsets = SubtitleSync.offsetsForConfigs(
            configs.map { it.id },
            selectedSubtitleKey,
            SubtitleSync.millisToMicros(offsetMs),
        )
        val updated = configs.mapIndexed { i, config ->
            config.takeIf { it.timeOffsetUs == offsets[i] }
                ?: config.buildUpon().setTimeOffsetUs(offsets[i]).build()
        }
        if (updated == configs) return
        exo.replaceMediaItem(index, current.buildUpon().setSubtitleConfigurations(updated).build())
    }

    /**
     * Re-reads the currently displayed cues with the new offset, without turning Subtitle Off:
     * the exact previous track-selection parameters (including the selected track override) are
     * restored immediately after a brief text-type disable.
     */
    private fun refreshTextTrackForCues(exo: ExoPlayer) {
        if (selectedSubtitleKey == null) return
        val previous = exo.trackSelectionParameters
        exo.trackSelectionParameters = previous.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        exo.trackSelectionParameters = previous
    }

    internal fun currentSubtitleTracksForTest(): List<ConfirmedSubtitleTrack> = currentSubtitleTracks

    private fun prepareInternal(
        sourceKey: String,
        subtitleTracks: List<ConfirmedSubtitleTrack>,
        preservePosition: Boolean,
    ) {
        runOnMain {
            if (released.get()) return@runOnMain
            if (!preservePosition) onStateChanged(PlaybackUiState.Preparing)
            try {
                val exo = playerSession.acquirePlayer()
                player = exo
                ensureListener(exo)

                var resumePositionMs = 0L
                var resumePlayWhenReady = true
                if (preservePosition) {
                    try {
                        resumePositionMs = exo.currentPosition.coerceAtLeast(0L)
                        resumePlayWhenReady = exo.playWhenReady
                    } catch (_: Throwable) {
                    }
                }

                val mediaSource = mediaSourceFactory.createMediaSource(
                    sourceKey,
                    subtitleTracks,
                    selectedSubtitleKey,
                    SubtitleSync.millisToMicros(subtitleOffsetMs),
                )
                exo.stop()
                exo.clearMediaItems()
                exo.setMediaSource(mediaSource)
                applySubtitleSelection(exo)
                exo.prepare()
                if (preservePosition) {
                    exo.seekTo(resumePositionMs)
                    exo.playWhenReady = resumePlayWhenReady
                } else {
                    exo.playWhenReady = true
                }
                onStateChanged(
                    mapPlaybackUiState(
                        playbackState = playbackStateSafe(exo),
                        isPlaying = isPlayingSafe(exo),
                        playWhenReady = playWhenReadySafe(exo),
                    ),
                )
            } catch (_: IllegalStateException) {
                if (!released.get()) onStateChanged(PlaybackUiState.PlaybackFailed("Playback could not start."))
            } catch (_: Throwable) {
                if (!released.get()) onStateChanged(PlaybackUiState.PlaybackFailed("Playback could not start."))
            }
        }
    }

    private fun ensureListener(exo: ExoPlayer) {
        if (listener != null) return
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (released.get()) return
                onStateChanged(
                    mapPlaybackUiState(
                        playbackState = playbackState,
                        isPlaying = isPlayingSafe(exo),
                        playWhenReady = playWhenReadySafe(exo),
                    ),
                )
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (released.get()) return
                onStateChanged(
                    mapPlaybackUiState(
                        playbackState = playbackStateSafe(exo),
                        isPlaying = isPlaying,
                        playWhenReady = playWhenReadySafe(exo),
                    ),
                )
            }

            override fun onPlayerError(error: PlaybackException) {
                if (released.get()) return
                onStateChanged(PlaybackUiState.PlaybackFailed(safePlaybackErrorMessage(error)))
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (released.get()) return
                // Quality discovery must run even when there is no subtitle selection.
                updateVideoQualities(tracks, exo)
                logVideoTrackDiagnostics(tracks, exo)
                val selected = selectedSubtitleKey ?: return
                val match = tracks.groups.firstOrNull { g ->
                    g.type == C.TRACK_TYPE_TEXT &&
                        (0 until g.length).any { i -> g.getTrackFormat(i).id == selected }
                } ?: return
                if (match.isSelected) return
                // Tracks became available after selection: apply exact-match override now.
                applySubtitleSelection(exo)
            }
        }
        listener = l
        exo.addListener(l)
    }

    /** Selects Auto (`null`) or an available resolution key. Returns false when not applicable. */
    fun selectVideoQuality(key: String?): Boolean {
        if (released.get()) return false
        if (key != null && videoOverrides.keys.none { it == key }) return false
        selectedQualityKey = key
        publishVideoQualityState()
        runOnMain { player?.let { applyVideoQuality(it) } }
        return true
    }

    private fun updateVideoQualities(tracks: Tracks, exo: ExoPlayer) {
        val candidates = mutableListOf<VideoTrackCandidate>()
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_VIDEO || !group.isSupported) continue
            val groupKey = System.identityHashCode(group.mediaTrackGroup).toString()
            for (index in 0 until group.length) {
                if (!group.isTrackSupported(index)) continue
                val format = group.getTrackFormat(index)
                candidates += VideoTrackCandidate(
                    groupKey = groupKey,
                    index = index,
                    width = format.width,
                    height = format.height,
                    bitrate = format.bitrate,
                    frameRate = format.frameRate,
                    codecs = format.codecs,
                )
            }
        }

        val options = buildVideoQualityChoices(candidates)
        val overrides = linkedMapOf<String, TrackSelectionOverride>()
        for (option in options) {
            val group = tracks.groups.firstOrNull { candidate ->
                candidate.type == C.TRACK_TYPE_VIDEO &&
                    System.identityHashCode(candidate.mediaTrackGroup).toString() == option.groupKey
            } ?: continue
            overrides[option.key] = TrackSelectionOverride(group.mediaTrackGroup, option.indices)
        }

        videoQualityOptions = options
        videoOverrides = overrides
        if (selectedQualityKey != null && options.none { it.key == selectedQualityKey }) {
            // The chosen resolution disappeared: fall back honestly to Auto.
            selectedQualityKey = null
        }
        publishVideoQualityState()
        // Re-apply only if the current override differs; identical parameters are skipped.
        runOnMain { applyVideoQuality(exo) }
    }

    private fun applyVideoQuality(exo: ExoPlayer) {
        if (released.get()) return
        try {
            val desired = selectedQualityKey?.let { videoOverrides[it] }
            val updated = buildVideoQualityParameters(exo.trackSelectionParameters, desired) ?: return
            exo.trackSelectionParameters = updated
        } catch (_: Throwable) {
            // Quality is optional; a rejected track switch must never fail playback.
        }
    }

    private fun publishVideoQualityState() {
        _videoQualityState.value = VideoQualityState(
            isAvailable = videoQualityOptions.isNotEmpty(),
            options = videoQualityOptions,
            selectedKey = selectedQualityKey?.takeIf { key -> videoQualityOptions.any { it.key == key } },
        )
    }

    /**
     * Emits one concise, read-only snapshot of Media3's actual video track state from the [Tracks]
     * instance supplied to [Player.Listener.onTracksChanged]. Selected/supported flags come from
     * Media3's [Tracks.Group] APIs, never from CineFlow's menu state. No identifiers, URLs, headers
     * or credentials are logged; no player state is written. Inert when the gate is false.
     */
    private fun logVideoTrackDiagnostics(tracks: Tracks, exo: ExoPlayer) {
        if (!VIDEO_TRACK_DIAGNOSTICS_ENABLED) return
        try {
            val snapshot = StringBuilder()
            var videoTrackCount = 0
            for (groupIndex in tracks.groups.indices) {
                val group = tracks.groups[groupIndex]
                if (group.type != C.TRACK_TYPE_VIDEO) continue
                snapshot.append("group=").append(groupIndex)
                    .append(" identity=").append(System.identityHashCode(group.mediaTrackGroup))
                    .append(" groupSupported=").append(group.isSupported)
                    .append('\n')
                for (trackIndex in 0 until group.length) {
                    val format = group.getTrackFormat(trackIndex)
                    videoTrackCount++
                    snapshot.append("  track=").append(trackIndex)
                        .append(" supported=").append(group.isTrackSupported(trackIndex))
                        .append(" selected=").append(group.isTrackSelected(trackIndex))
                        .append(" w=").append(format.width)
                        .append(" h=").append(format.height)
                        .append(" bitrate=").append(format.bitrate)
                        .append(" fps=").append(format.frameRate)
                        .append(" codec=").append(format.codecs)
                        .append('\n')
                }
            }
            val body = snapshot.toString()
            if (body == lastVideoTrackLogSignature) return
            lastVideoTrackLogSignature = body
            val videoOverride = exo.trackSelectionParameters.overrides.values
                .firstOrNull { it.type == C.TRACK_TYPE_VIDEO }
            Log.d(
                VIDEO_TRACK_DIAGNOSTICS_TAG,
                "onTracksChanged hasVideo=${videoTrackCount > 0} videoTracks=$videoTrackCount " +
                    "videoOverride=${videoOverride != null} " +
                    "requestedKey=${selectedQualityKey ?: "auto"}\n$body",
            )
        } catch (_: Throwable) {
            // Diagnostics must never affect playback.
        }
    }

    private fun applySubtitleSelection(target: ExoPlayer? = player) {
        val exo = target ?: return
        runOnMain {
            if (released.get()) return@runOnMain
            try {
                val selected = selectedSubtitleKey
                val builder = exo.trackSelectionParameters.buildUpon()
                builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
                if (selected == null) {
                    builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                } else {
                    val track = currentSubtitleTracks.firstOrNull { it.dedupeKey == selected }
                    if (track == null) {
                        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    } else {
                        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        // Prefer exact track match via the stable configuration id (Format.id).
                        val group = exo.currentTracks.groups.firstOrNull { g ->
                            g.type == C.TRACK_TYPE_TEXT &&
                                (0 until g.length).any { i -> g.getTrackFormat(i).id == track.dedupeKey }
                        }
                        if (group != null) {
                            builder.setOverrideForType(
                                TrackSelectionOverride(group.mediaTrackGroup, 0),
                            )
                        } else {
                            // Tracks may not be reported yet; fall back to explicit language preference.
                            builder.setPreferredTextLanguage(track.languageTag)
                            builder.setSelectUndeterminedTextLanguage(false)
                        }
                    }
                }
                exo.trackSelectionParameters = builder.build()
            } catch (_: Throwable) {
            }
        }
    }

    fun pause() { runOnMain { if (!released.get()) player?.playWhenReady = false } }
    fun play() { runOnMain { if (!released.get()) player?.playWhenReady = true } }
    fun seekTo(positionMs: Long) { runOnMain { if (!released.get()) player?.seekTo(positionMs.coerceAtLeast(0L)) } }

    /** Relative seek used by the player overlay; reads the live player position on the player thread. */
    fun seekBy(deltaMs: Long) {
        if (released.get()) return
        runOnMain {
            val exo = player ?: return@runOnMain
            try {
                exo.seekTo((exo.currentPosition + deltaMs).coerceAtLeast(0L))
            } catch (_: Throwable) {
            }
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        val p = player
        val l = listener
        player = null
        listener = null
        currentSourceKey = null
        currentSubtitleTracks = emptyList()
        selectedSubtitleKey = null
        subtitleOffsetMs = SubtitleSync.initialOffsetMs()
        selectedQualityKey = null
        videoOverrides = emptyMap()
        videoQualityOptions = emptyList()
        _videoQualityState.value = VideoQualityState()
        if (isMainThread()) {
            removeListenerAndReleaseSession(p, l)
        } else {
            postToMain { removeListenerAndReleaseSession(p, l) }
        }
    }

    private fun removeListenerAndReleaseSession(p: ExoPlayer?, l: Player.Listener?) {
        try { if (p != null && l != null) p.removeListener(l) } catch (_: Throwable) {}
        try { p?.stop(); p?.clearMediaItems() } catch (_: Throwable) {}
        try { playerSession.release() } catch (_: Throwable) {}
    }

    private fun runOnMain(block: () -> Unit) { if (isMainThread()) block() else postToMain(block) }

    private fun isPlayingSafe(exo: ExoPlayer): Boolean = try { exo.isPlaying } catch (_: Throwable) { false }
    private fun playWhenReadySafe(exo: ExoPlayer): Boolean = try { exo.playWhenReady } catch (_: Throwable) { false }
    private fun playbackStateSafe(exo: ExoPlayer): Int = try { exo.playbackState } catch (_: Throwable) { Player.STATE_IDLE }

    internal fun mapPlaybackUiState(
        playbackState: Int,
        isPlaying: Boolean,
        playWhenReady: Boolean,
    ): PlaybackUiState = mapPlaybackState(playbackState, isPlaying, playWhenReady)

    internal fun safePlaybackErrorMessage(error: PlaybackException): String = safePlaybackMessage(error.errorCode)

    internal fun safePlaybackErrorMessage(errorCode: Int): String = safePlaybackMessage(errorCode)
}