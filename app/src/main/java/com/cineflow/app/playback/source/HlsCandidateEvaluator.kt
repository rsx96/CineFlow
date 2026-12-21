package com.cineflow.app.playback.source

import java.net.URI
import java.util.Locale

/**
 * Pure validation/classification helpers for passively observed HLS candidates.
 * No network access, no response inspection, no logging of URLs.
 */
object HlsCandidateEvaluator {

    enum class Classification {
        /** Reliable evidence indicates a master playlist. */
        MASTER,
        /** Reliable evidence indicates a media/segment playlist. */
        MEDIA,
        /** Candidate is an .m3u8 URL but master/media role cannot be reliably distinguished. */
        UNKNOWN,
        /** Not a valid HLS candidate for this capture flow. */
        INVALID,
    }

    fun isHlsCandidateUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return false
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return false
        }
        val path = (uri.path ?: "").lowercase(Locale.ROOT)
        return path.endsWith(".m3u8")
    }

    fun classify(rawUrl: String): Classification {
        if (!isHlsCandidateUrl(rawUrl)) return Classification.INVALID
        val uri = try {
            URI(rawUrl.trim())
        } catch (_: Exception) {
            return Classification.INVALID
        }
        val path = (uri.path ?: "").lowercase(Locale.ROOT)
        val fileName = path.substringAfterLast('/')

        // Conservative heuristics: only claim master/media when evidence is reasonably strong.
        // "master" in the playlist filename is a common explicit convention.
        if (fileName.contains("master")) return Classification.MASTER
        // Common media/segment playlist indicators.
        if (fileName.contains("media") || fileName.contains("chunk") || fileName.contains("segment") || fileName.contains("seg_")) {
            return Classification.MEDIA
        }
        return Classification.UNKNOWN
    }

    /**
     * Selects a resolved master candidate when reliably distinguishable.
     * Returns null if no candidate can be reliably classified as a master playlist.
     */
    fun selectMasterCandidate(candidatesInOrder: List<String>): URI? {
        val seen = LinkedHashSet<String>()
        for (candidate in candidatesInOrder) {
            val trimmed = candidate.trim()
            if (!seen.add(trimmed)) continue
            if (classify(trimmed) == Classification.MASTER) {
                return try {
                    URI(trimmed)
                } catch (_: Exception) {
                    null
                }
            }
        }
        return null
    }

    fun hasAnyHlsCandidate(candidates: List<String>): Boolean =
        candidates.any { classify(it) != Classification.INVALID }
}
