package com.cineflow.app.data.tmdb.api

/**
 * Typed failures for TMDB operations. Messages must not include secrets.
 */
sealed interface TmdbError {
    data object MissingConfiguration : TmdbError
    data class Network(val message: String = "Network request failed.") : TmdbError
    data class Http(val code: Int, val message: String = "HTTP error $code.") : TmdbError
    data object NotFound : TmdbError
    data class RateLimited(val retryAfterSeconds: Long? = null) : TmdbError
    data class Parsing(val message: String = "Failed to parse TMDB response.") : TmdbError
}
