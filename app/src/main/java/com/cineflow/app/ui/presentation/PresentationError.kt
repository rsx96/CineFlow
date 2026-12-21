package com.cineflow.app.ui.presentation

import com.cineflow.app.data.tmdb.api.TmdbError

/**
 * Presentation-level error mapped from [TmdbError].
 * Keeps failures distinguishable for UI while avoiding sensitive details.
 */
sealed interface PresentationError {
    data object MissingConfiguration : PresentationError
    data object Network : PresentationError
    data object NotFound : PresentationError
    data class RateLimited(val retryAfterSeconds: Long? = null) : PresentationError
    data class Http(val code: Int) : PresentationError
    data object Parsing : PresentationError

    val isRetryable: Boolean
        get() = when (this) {
            MissingConfiguration, NotFound, Parsing -> false
            Network, is RateLimited, is Http -> true
        }
}

fun TmdbError.toPresentationError(): PresentationError = when (this) {
    TmdbError.MissingConfiguration -> PresentationError.MissingConfiguration
    is TmdbError.Network -> PresentationError.Network
    TmdbError.NotFound -> PresentationError.NotFound
    is TmdbError.RateLimited -> PresentationError.RateLimited(retryAfterSeconds)
    is TmdbError.Http -> PresentationError.Http(code)
    is TmdbError.Parsing -> PresentationError.Parsing
}
