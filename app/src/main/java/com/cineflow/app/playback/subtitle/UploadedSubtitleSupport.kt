package com.cineflow.app.playback.subtitle

import java.security.MessageDigest
import java.util.Locale

/** Distinguishes the untouched Wyzie discovery path from a user-selected external file. */
enum class SubtitleSourceKind {
    WYZIE,
    UPLOADED,
}

/**
 * Pure helpers for user-uploaded `.srt` / `.vtt` files. No Android dependency, no file contents,
 * no logging. Display labels are derived only from a document display name; the document URI is
 * retained in memory in [ConfirmedSubtitleTrack.url] and never written to logs or preferences.
 */
internal object UploadedSubtitleSupport {
    const val MIME_SRT: String = "application/x-subrip"
    const val MIME_VTT: String = "text/vtt"

    /** SAF mime hints; extension validation remains authoritative. */
    val PICKER_MIME_TYPES: Array<String> = arrayOf(MIME_SRT, MIME_VTT, "text/plain")

    private const val UNDETERMINED_LANGUAGE = "und"
    private const val UNKNOWN_LABEL = "Uploaded subtitle"

    fun mimeTypeFor(documentName: String?): String? = when (extensionOf(documentName)) {
        "srt" -> MIME_SRT
        "vtt" -> MIME_VTT
        else -> null
    }

    fun isSupported(documentName: String?): Boolean = mimeTypeFor(documentName) != null

    /** Safe, path-free label for the existing selection menu. */
    fun safeDisplayLabel(documentName: String?): String {
        val stem = basename(documentName).substringBeforeLast('.', basename(documentName))
        val cleaned = stem.trim()
            .replace(Regex("[^\\p{L}\\p{N}._-]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val useful = cleaned.take(48)
        return if (useful.isBlank() || useful.all { it == '.' || it == '-' || it == '_' }) {
            UNKNOWN_LABEL
        } else {
            useful
        }
    }

    /** Stable identity for an uploaded document that never exposes the URI itself. */
    fun identityFor(uriString: String): String = "u|${sha256Prefix(uriString)}"

    /** Builds an uploaded track, or null when the document type or URI is unusable. */
    fun buildTrack(uriString: String?, documentName: String?): ConfirmedSubtitleTrack? {
        val mime = mimeTypeFor(documentName) ?: return null
        if (uriString.isNullOrBlank()) return null
        return ConfirmedSubtitleTrack(
            url = uriString,
            languageTag = UNDETERMINED_LANGUAGE,
            displayLabel = safeDisplayLabel(documentName),
            sourceKind = SubtitleSourceKind.UPLOADED,
            mimeType = mime,
        )
    }

    internal fun sha256Prefix(value: String): String = try {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        digest.take(16).joinToString("") { "%02x".format(it) }
    } catch (_: Throwable) {
        value.hashCode().toUInt().toString(16)
    }

    private fun basename(name: String?): String {
        val raw = name?.trim().orEmpty()
        val noQuery = raw.substringBefore('?')
        val afterSlash = noQuery.substringAfterLast('/', noQuery)
        val afterBackslash = afterSlash.substringAfterLast('\\', afterSlash)
        return afterBackslash.ifBlank { UNKNOWN_LABEL }
    }

    private fun extensionOf(name: String?): String? {
        val base = basename(name)
        val dot = base.lastIndexOf('.')
        if (dot < 0 || dot == base.length - 1) return null
        return base.substring(dot + 1).lowercase(Locale.ROOT)
    }
}
