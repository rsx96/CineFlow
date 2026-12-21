@file:Suppress("UnsafeOptInUsageError")

package com.cineflow.app.playback.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters

/** Pure, UI-facing description of one selectable video resolution. */
data class VideoQualityOption(
    val key: String,
    val label: String,
    val detail: String?,
    val groupKey: String,
    val indices: List<Int>,
    val width: Int,
    val height: Int,
)

/** Observable quality state for a playback route. `selectedKey == null` means Auto. */
data class VideoQualityState(
    val isAvailable: Boolean = false,
    val options: List<VideoQualityOption> = emptyList(),
    val selectedKey: String? = null,
)

/** Minimal, Android-free description of one Media3 video track, derived from its `Format`. */
internal data class VideoTrackCandidate(
    val groupKey: String,
    val index: Int,
    val width: Int,
    val height: Int,
    val bitrate: Int,
    val frameRate: Float,
    val codecs: String?,
    val supported: Boolean = true,
)

private fun resolutionKey(width: Int, height: Int): String = "${width}x${height}"

private fun qualityLabel(height: Int): String = "${height}p"

/**
 * Builds one menu choice per distinct usable resolution.
 *
 * Variants sharing a resolution are merged only when they belong to the same `TrackGroup`, because
 * a single `TrackSelectionOverride` cannot safely span different groups. A resolution split across
 * multiple groups is omitted rather than risking an unintended codec/track switch.
 */
internal fun buildVideoQualityChoices(candidates: List<VideoTrackCandidate>): List<VideoQualityOption> {
    val byResolution = LinkedHashMap<String, MutableList<VideoTrackCandidate>>()
    candidates
        .filter { it.supported && it.width > 0 && it.height > 0 }
        .forEach { candidate ->
            byResolution.getOrPut(resolutionKey(candidate.width, candidate.height)) { mutableListOf() }
                .add(candidate)
        }

    val options = mutableListOf<VideoQualityOption>()
    byResolution.forEach { (key, variants) ->
        if (variants.map { it.groupKey }.toSet().size != 1) return@forEach
        val best = variants.maxWithOrNull(compareBy<VideoTrackCandidate> { it.bitrate }.thenBy { it.frameRate })
            ?: return@forEach
        val detail = buildString {
            append(best.width).append('×').append(best.height)
            if (best.bitrate > 0) append(" · ").append(best.bitrate / 1000).append(" kbps")
            best.codecs?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
        }
        options += VideoQualityOption(
            key = key,
            label = qualityLabel(best.height),
            detail = detail,
            groupKey = best.groupKey,
            indices = variants.map { it.index }.distinct().sorted(),
            width = best.width,
            height = best.height,
        )
    }
    return options.sortedWith(
        compareByDescending<VideoQualityOption> { it.height }
            .thenByDescending { it.width }
            .thenBy { it.key },
    )
}

/** Content-based signature so an identical override is not reapplied after a track update. */
internal fun qualityOverrideSignature(override: TrackSelectionOverride?): String? {
    if (override == null) return null
    val group = override.mediaTrackGroup
    val formats = (0 until group.length).joinToString(";") { index ->
        val format: Format = group.getFormat(index)
        "${format.id}|${format.width}|${format.height}|${format.bitrate}|${format.codecs}"
    }
    return "${group.type}:$formats:${override.trackIndices.joinToString(",")}"
}

/**
 * Builds updated track-selection parameters, changing only video settings.
 *
 * Returns `null` when nothing would change, so callers never reapply an identical override. Text
 * (subtitle) overrides and all unrelated parameters are preserved in both Auto and fixed modes.
 */
internal fun buildVideoQualityParameters(
    current: TrackSelectionParameters,
    desired: TrackSelectionOverride?,
): TrackSelectionParameters? {
    val currentVideo = current.overrides.values.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }
    if (desired == null) {
        if (currentVideo == null) return null
        return current.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .clearVideoSizeConstraints()
            .build()
    }
    if (qualityOverrideSignature(currentVideo) == qualityOverrideSignature(desired)) return null
    return current.buildUpon()
        .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        .setOverrideForType(desired)
        .build()
}
