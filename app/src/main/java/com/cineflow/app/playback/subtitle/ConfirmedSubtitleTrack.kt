package com.cineflow.app.playback.subtitle

import java.security.MessageDigest
import java.util.Locale

/**
 * A confirmed, eligible subtitle entry that may reach the player UI and Media3.
 *
 * For Wyzie tracks [url] is a validated `https://vidcore.io/wyzie/{id}` URL string. For uploaded
 * tracks it is an in-memory document URI string. Either way it is never logged or displayed.
 */
data class ConfirmedSubtitleTrack(
    val url: String,
    val languageTag: String,
    val displayLabel: String,
    val sourceKind: SubtitleSourceKind = SubtitleSourceKind.WYZIE,
    val mimeType: String = UploadedSubtitleSupport.MIME_SRT,
) {
    /**
     * Stable identity for de-duplication and exact Media3 track selection.
     *
     * The source component is hashed so this identifier can pass through Media3/UI state without
     * echoing a potentially signed resource URL or a local document URI. Uploaded tracks use a
     * separate prefix so they cannot collide with Wyzie identities even with the same string.
     */
    val dedupeKey: String = when (sourceKind) {
        SubtitleSourceKind.UPLOADED -> UploadedSubtitleSupport.identityFor(url)
        SubtitleSourceKind.WYZIE -> "${hashedUrl(url)}|${languageTag.lowercase(Locale.ROOT)}"
    }

    private companion object {
        fun hashedUrl(url: String): String = try {
            val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
            digest.take(16).joinToString("") { "%02x".format(it) }
        } catch (_: Throwable) {
            url.hashCode().toUInt().toString(16)
        }
    }
}
