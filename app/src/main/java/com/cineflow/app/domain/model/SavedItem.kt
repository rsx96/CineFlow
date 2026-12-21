package com.cineflow.app.domain.model

import kotlinx.serialization.Serializable

/** Explicit discriminator: TMDB movie and TV IDs are separate numeric namespaces. */
@Serializable
enum class SavedContentType {
    MOVIE,
    TV,
}

/**
 * Minimal, immutable snapshot of a locally saved title.
 *
 * This is a domain-level model, not a TMDB DTO: only the fields needed to render a poster card and
 * to open the existing detail screen are stored. The composite [key] is derived, never persisted,
 * so a Movie and a TV Show with the same numeric TMDB ID remain distinct.
 */
@Serializable
data class SavedItem(
    val contentType: SavedContentType,
    val contentId: Int,
    val title: String,
    val addedAtMillis: Long,
    val posterPath: String? = null,
    val year: String? = null,
    val rating: Double? = null,
) {
    init {
        require(contentId > 0) { "TMDB id must be positive: $contentId" }
        require(title.isNotBlank()) { "Saved title must not be blank" }
        require(addedAtMillis >= 0L) { "addedAtMillis must not be negative: $addedAtMillis" }
        require(rating == null || (rating.isFinite() && rating >= 0.0)) { "Invalid rating: $rating" }
    }

    /** Stable composite identity, e.g. `movie:123` or `tv:123`. */
    val key: String get() = key(contentType, contentId)

    companion object {
        fun key(contentType: SavedContentType, contentId: Int): String =
            "${contentType.name.lowercase()}:$contentId"
    }
}
