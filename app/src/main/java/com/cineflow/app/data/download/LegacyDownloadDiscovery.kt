package com.cineflow.app.data.download

import com.cineflow.app.domain.download.DownloadMediaType
import com.cineflow.app.domain.download.DownloadedItem
import java.io.File

/** Parsed deterministic identity recovered from a legacy output filename only. */
internal data class LegacyIdentity(
    val mediaType: DownloadMediaType,
    val contentId: Int,
    val season: Int?,
    val episode: Int?,
)

private val MOVIE_NAME = Regex("^movie-([1-9][0-9]*)$")
private val EPISODE_NAME = Regex("^tv-([1-9][0-9]*)-s(0|[1-9][0-9]*)-e([1-9][0-9]*)$")
private val FORMATS = mapOf("mp4" to "FMP4", "ts" to "MPEG_TS")

/** Parses only canonical names; zero, leading zeros, signs, and overflow are rejected. */
internal fun parseLegacyBaseName(baseName: String): LegacyIdentity? {
    MOVIE_NAME.matchEntire(baseName)?.let { match ->
        val id = match.groupValues[1].toIntOrNull() ?: return null
        return LegacyIdentity(DownloadMediaType.MOVIE, id, null, null)
    }
    EPISODE_NAME.matchEntire(baseName)?.let { match ->
        val id = match.groupValues[1].toIntOrNull() ?: return null
        val season = match.groupValues[2].toIntOrNull() ?: return null
        val episode = match.groupValues[3].toIntOrNull() ?: return null
        return LegacyIdentity(DownloadMediaType.TV_EPISODE, id, season, episode)
    }
    return null
}

data class LegacyDiscoveryResult(
    val candidates: List<DownloadedItem>,
    val rejected: Int,
)

/**
 * Scans only direct children of [directory]. Final existence, regular-file, name-safety, extension,
 * and canonical containment checks are delegated to [validate] so no weaker duplicate validator is
 * introduced. No file content is read and no metadata service is consulted.
 */
internal fun discoverLegacyFiles(
    directory: File,
    validate: (File, String, String?) -> File?,
): LegacyDiscoveryResult {
    val candidates = mutableListOf<DownloadedItem>()
    var rejected = 0
    val entries = directory.listFiles() ?: return LegacyDiscoveryResult(emptyList(), 0)
    for (file in entries) {
        if (!file.isFile) continue
        val format = FORMATS[file.extension.lowercase()]
        if (format == null) {
            rejected++
            continue
        }
        val baseName = file.nameWithoutExtension
        val identity = parseLegacyBaseName(baseName)
        if (identity == null) {
            rejected++
            continue
        }
        if (validate(directory, baseName, format) == null) {
            rejected++
            continue
        }
        val record = runCatching {
            DownloadedItem(
                mediaType = identity.mediaType,
                contentId = identity.contentId,
                seasonNumber = identity.season,
                episodeNumber = identity.episode,
                fileName = baseName,
                format = format,
                sizeBytes = file.length(),
                completedAtMillis = 0L,
            )
        }.getOrNull()
        if (record == null) rejected++ else candidates += record
    }
    return LegacyDiscoveryResult(candidates, rejected)
}
