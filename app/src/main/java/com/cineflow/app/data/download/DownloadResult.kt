package com.cineflow.app.data.download

/** Result shape for local download-catalog operations, mirroring WatchlistResult. */
sealed interface DownloadResult<out T> {
    data class Success<T>(val value: T) : DownloadResult<T>
    data class Failure(val error: DownloadError) : DownloadResult<Nothing>
}

sealed interface DownloadError {
    data class InvalidInput(val message: String) : DownloadError
    data class Storage(val cause: Throwable) : DownloadError
}
