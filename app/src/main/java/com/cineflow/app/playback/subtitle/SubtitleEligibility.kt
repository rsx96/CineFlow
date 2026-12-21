package com.cineflow.app.playback.subtitle

import java.net.URI

internal object SubtitleEligibility {

    /**
     * Accept only exact `https://vidcore.io/wyzie/{opaque_identifier}` URLs.
     * Rejects other hosts/schemes/paths (including `/subs/...`) and missing/blank identifiers.
     * Returns the trimmed URL string when eligible.
     */
    fun eligibleWyzieUrl(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }
        if (!uri.isAbsolute) return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (!uri.host.equals("vidcore.io", ignoreCase = true)) return null
        val path = uri.rawPath ?: return null
        if (!path.startsWith("/wyzie/")) return null
        val id = path.removePrefix("/wyzie/")
        if (id.isBlank()) return null
        val firstSegment = id.substringBefore('/')
        if (firstSegment.isBlank()) return null
        return trimmed
    }
}