package com.cineflow.app.data.watchlist

/**
 * Result shape for local Watchlist operations, mirroring the project's existing
 * `TmdbResult.Success`/`TmdbResult.Failure` convention without depending on TMDB types.
 */
sealed interface WatchlistResult<out T> {
    data class Success<T>(val value: T) : WatchlistResult<T>
    data class Failure(val error: WatchlistError) : WatchlistResult<Nothing>
}

/** Invalid input is distinct from a storage failure so callers can react differently. */
sealed interface WatchlistError {
    data class InvalidInput(val message: String) : WatchlistError
    data class Storage(val cause: Throwable) : WatchlistError
}
