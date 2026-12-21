package com.cineflow.app.playback.player

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player

/** Shared, URL-free playback state/error mapping used by streaming and local playback. */
internal fun mapPlaybackState(
    playbackState: Int,
    isPlaying: Boolean,
    playWhenReady: Boolean,
): PlaybackUiState = when (playbackState) {
    Player.STATE_BUFFERING -> PlaybackUiState.Buffering
    Player.STATE_READY -> when {
        isPlaying -> PlaybackUiState.Playing
        playWhenReady -> PlaybackUiState.Ready
        else -> PlaybackUiState.Paused
    }
    Player.STATE_ENDED -> PlaybackUiState.Ended
    Player.STATE_IDLE -> PlaybackUiState.Preparing
    else -> PlaybackUiState.Preparing
}

internal fun safePlaybackMessage(errorCode: Int): String = when (errorCode) {
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
    PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
    PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
    PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ->
        "Playback failed due to a network or source error."
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ->
        "Playback failed because the media could not be read."
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
        "Playback failed because this media is not supported on this device."
    else -> "Playback failed."
}
