package com.cineflow.app.data.watchlist

import kotlinx.serialization.json.Json

/** Watchlist JSON configuration, following the existing `TmdbJson` object convention. */
object WatchlistJson {
    val instance: Json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        explicitNulls = false
        // Invalid individual entries must fail decoding so they can be skipped, not coerced.
        coerceInputValues = false
    }
}
