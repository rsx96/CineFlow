package com.cineflow.app.data.tmdb.api

import kotlinx.serialization.json.Json

object TmdbJson {
    val instance: Json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        explicitNulls = false
        coerceInputValues = true
    }
}
