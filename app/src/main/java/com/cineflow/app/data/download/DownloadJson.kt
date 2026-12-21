package com.cineflow.app.data.download

import kotlinx.serialization.json.Json

/** Download catalog JSON configuration, following the existing WatchlistJson convention. */
object DownloadJson {
    val instance: Json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        explicitNulls = false
        coerceInputValues = false
    }
}
