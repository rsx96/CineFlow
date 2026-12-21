package com.cineflow.app.domain.download

import kotlinx.serialization.Serializable

/** Explicit discriminator: movie and TV TMDB identities are separate namespaces. */
@Serializable
enum class DownloadMediaType {
    MOVIE,
    TV_EPISODE,
}

/**
 * Immutable, persisted record for one successfully completed download.
 *
 * Only app-private identity and safe display metadata are stored. No URL, Referer, header, token,
 * cookie, absolute file path, or device-specific location is persisted. [fileName] is the
 * deterministic base name from the existing download pipeline; the engine supplies the extension.
 * Optional display fields stay nullable until a future integration can supply them reliably.
 */
@Serializable
data class DownloadedItem(
    val mediaType: DownloadMediaType,
    val contentId: Int,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val fileName: String,
    val format: String? = null,
    val sizeBytes: Long? = null,
    val completedAtMillis: Long,
    val title: String? = null,
    val posterPath: String? = null,
    val qualityIndex: Int? = null,
) {
    init {
        require(contentId > 0) { "TMDB id must be positive: $contentId" }
        require(completedAtMillis >= 0L) { "Completion time must not be negative: $completedAtMillis" }
        require(fileName.matches(SAFE_FILE_NAME) && ".." !in fileName) {
            "File name must be a safe app-private base name: $fileName"
        }
        require(fileName == expectedBaseName()) { "File name must match content identity: $fileName" }
        require(format == null || format in SUPPORTED_FORMATS) { "Unsupported output format: $format" }
        require(sizeBytes == null || sizeBytes >= 0L) { "Size must not be negative: $sizeBytes" }
        require(qualityIndex == null || qualityIndex >= 0) { "Quality index must not be negative: $qualityIndex" }
        require(title == null || title.isNotBlank()) { "Title must not be blank when present" }
        require(posterPath == null || posterPath.isNotBlank()) { "Poster path must not be blank when present" }
        when (mediaType) {
            DownloadMediaType.MOVIE -> require(seasonNumber == null && episodeNumber == null) {
                "Movie records must not carry season or episode numbers"
            }
            DownloadMediaType.TV_EPISODE -> require(
                seasonNumber != null && seasonNumber >= 0 && episodeNumber != null && episodeNumber > 0,
            ) {
                "TV episode records require a non-negative season and a positive episode"
            }
        }
    }

    /** Stable identity: identical to the deterministic output base name. Not separately persisted. */
    val id: String get() = expectedBaseName()

    private fun expectedBaseName(): String = when (mediaType) {
        DownloadMediaType.MOVIE -> "movie-$contentId"
        DownloadMediaType.TV_EPISODE -> "tv-$contentId-s$seasonNumber-e$episodeNumber"
    }
}

private val SAFE_FILE_NAME = Regex("^[A-Za-z0-9._-]+$")
private val SUPPORTED_FORMATS = setOf("FMP4", "MPEG_TS")
