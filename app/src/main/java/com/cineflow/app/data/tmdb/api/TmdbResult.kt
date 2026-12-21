package com.cineflow.app.data.tmdb.api

sealed interface TmdbResult<out T> {
    data class Success<T>(val value: T) : TmdbResult<T>
    data class Failure(val error: TmdbError) : TmdbResult<Nothing>
}

inline fun <T, R> TmdbResult<T>.map(transform: (T) -> R): TmdbResult<R> = when (this) {
    is TmdbResult.Success -> TmdbResult.Success(transform(value))
    is TmdbResult.Failure -> this
}

inline fun <T> TmdbResult<T>.onSuccess(block: (T) -> Unit): TmdbResult<T> {
    if (this is TmdbResult.Success) block(value)
    return this
}

inline fun <T> TmdbResult<T>.onFailure(block: (TmdbError) -> Unit): TmdbResult<T> {
    if (this is TmdbResult.Failure) block(error)
    return this
}

fun <T> TmdbResult<T>.getOrNull(): T? = (this as? TmdbResult.Success)?.value

fun <T> TmdbResult<T>.errorOrNull(): TmdbError? = (this as? TmdbResult.Failure)?.error
