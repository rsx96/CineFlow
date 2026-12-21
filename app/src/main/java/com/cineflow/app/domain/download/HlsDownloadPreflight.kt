package com.cineflow.app.domain.download

import com.cineflow.app.domain.hls.ByteRange
import com.cineflow.app.domain.hls.IssueCode
import com.cineflow.app.domain.hls.MediaPlaylist
import com.cineflow.app.domain.playlist.MediaPlaylistView

enum class PreflightRejection {
    EMPTY_PLAYLIST,
    LIVE_PLAYLIST,
    ACTIVE_ENCRYPTION,
    UNSUPPORTED_ENCRYPTION,
    INVALID_INITIALIZATION_MAP,
    INVALID_BYTE_RANGE,
    UNSUPPORTED_CONTAINER,
    UNSUPPORTED_FEATURES,
}

data class PreflightResult(
    val format: OutputFormat?,
    val rejection: PreflightRejection?,
    val reasonCodes: List<IssueCode>,
) {
    val accepted: Boolean get() = format != null && rejection == null
}

/** VOD-only safety gate; nothing is downloaded unless this returns [PreflightResult.accepted]. */
object HlsDownloadPreflight {

    fun validate(playlist: MediaPlaylist, view: MediaPlaylistView): PreflightResult {
        if (playlist.segments.isEmpty()) {
            return rejected(PreflightRejection.EMPTY_PLAYLIST, view)
        }
        if (view.isLive) {
            return rejected(PreflightRejection.LIVE_PLAYLIST, view)
        }

        val codes = view.unsupportedFeatureCodes

        // Effective key state is per resource in the D5.0.1 model: METHOD=NONE clears it, while
        // every later resource carries the key active at that point. The engine has no decryption,
        // so any active key (including AES-128) is rejected. Aggregate methods are only a second
        // line of defence; they cannot by themselves prove a resource is unencrypted.
        val activeKeys = listOfNotNull(playlist.initializationMap?.key) + playlist.segments.mapNotNull { it.key }
        if (activeKeys.isNotEmpty() || view.encryptionMethods.isNotEmpty()) {
            return rejected(PreflightRejection.ACTIVE_ENCRYPTION, view)
        }
        if (codes.contains(IssueCode.UNSUPPORTED_KEY_METHOD) ||
            codes.contains(IssueCode.UNSUPPORTED_KEY_FORMAT) || !view.encryptionSupported
        ) {
            return rejected(PreflightRejection.UNSUPPORTED_ENCRYPTION, view)
        }

        val map = playlist.initializationMap
        if (!isSafeRange(map?.byteRange)) {
            return rejected(PreflightRejection.INVALID_INITIALIZATION_MAP, view)
        }
        if (playlist.segments.any { !isSafeRange(it.byteRange) }) {
            return rejected(PreflightRejection.INVALID_BYTE_RANGE, view)
        }

        val format = when {
            map != null -> OutputFormat.FMP4
            playlist.segments.all { it.uri.path.endsWith(".ts", ignoreCase = true) } -> OutputFormat.MPEG_TS
            else -> return rejected(PreflightRejection.UNSUPPORTED_CONTAINER, view)
        }
        if (codes.isNotEmpty()) {
            return rejected(PreflightRejection.UNSUPPORTED_FEATURES, view)
        }
        return PreflightResult(format, null, emptyList())
    }

    /** Offsets must be non-negative, lengths positive, and offset + length - 1 must not overflow. */
    internal fun isSafeRange(range: ByteRange?): Boolean {
        if (range == null) return true
        val offset = range.offset ?: return false
        if (offset < 0 || range.length <= 0) return false
        return try {
            Math.addExact(offset, Math.subtractExact(range.length, 1L)) >= offset
        } catch (_: ArithmeticException) {
            false
        }
    }

    private fun rejected(rejection: PreflightRejection, view: MediaPlaylistView) =
        PreflightResult(null, rejection, view.unsupportedFeatureCodes)
}
