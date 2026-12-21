package com.cineflow.app.data.tmdb.config

/**
 * Pure TMDB image URL helpers. No UI/image-loading dependencies.
 */
object TmdbImageUrls {
    const val POSTER_SIZE: String = "w342"
    const val BACKDROP_SIZE: String = "w780"
    const val STILL_SIZE: String = "w185"

    fun poster(path: String?): String? = build(path, POSTER_SIZE)

    fun backdrop(path: String?): String? = build(path, BACKDROP_SIZE)

    fun still(path: String?): String? = build(path, STILL_SIZE)

    fun build(path: String?, size: String): String? {
        val normalized = path?.trim().orEmpty()
        if (normalized.isBlank() || normalized == "null") return null
        val file = if (normalized.startsWith("/")) normalized else "/$normalized"
        return "${TmdbConfig.IMAGE_BASE_URL}$size$file"
    }
}
