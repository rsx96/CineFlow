package com.cineflow.app.playback.subtitle

import java.util.LinkedHashMap

/**
 * Collects raw discovery findings and retains only confirmed, eligible, deduplicated subtitle tracks.
 * Thread-safe for concurrent/native-callback updates.
 */
internal class SubtitleDiscoveryCollector {

    private val lock = Any()
    private val confirmedByKey = LinkedHashMap<String, ConfirmedSubtitleTrack>()

    data class RawCandidate(
        /** Raw URL string as observed/extracted; never logged. */
        val url: String?,
        /** Explicit language value from the same source structure; blank/missing -> rejected. */
        val explicitLanguage: String?,
    )

    /**
     * Accept a candidate only if URL is eligible wyzie, language is explicit/non-empty,
     * and the pair can be normalized into a confirmed track. Returns true if added as new.
     */
    fun offer(candidate: RawCandidate): Boolean {
        val url = SubtitleEligibility.eligibleWyzieUrl(candidate.url) ?: return false
        val lang = candidate.explicitLanguage?.trim().orEmpty()
        if (lang.isEmpty()) return false
        val normalized = SubtitleLanguage.normalize(lang) ?: return false
        val track = ConfirmedSubtitleTrack(
            url = url,
            languageTag = normalized.tag,
            displayLabel = normalized.displayLabel,
        )
        synchronized(lock) {
            if (confirmedByKey.containsKey(track.dedupeKey)) return false
            confirmedByKey[track.dedupeKey] = track
            return true
        }
    }

    fun snapshot(): List<ConfirmedSubtitleTrack> = synchronized(lock) {
        confirmedByKey.values.toList()
    }

    fun clear() {
        synchronized(lock) { confirmedByKey.clear() }
    }
}