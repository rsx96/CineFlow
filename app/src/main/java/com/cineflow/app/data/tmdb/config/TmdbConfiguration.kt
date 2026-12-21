package com.cineflow.app.data.tmdb.config

import com.cineflow.app.BuildConfig

/**
 * Access to the build-time TMDB read access token. The token value is never
 * logged or exposed; only configuration state may be surfaced to callers.
 */
object TmdbConfiguration {

    fun token(): String = BuildConfig.TMDB_READ_ACCESS_TOKEN

    fun isConfigured(): Boolean = token().isNotBlank()
}
