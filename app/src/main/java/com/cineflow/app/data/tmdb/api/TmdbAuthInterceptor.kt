package com.cineflow.app.data.tmdb.api

import com.cineflow.app.data.tmdb.config.TmdbConfig
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Attaches the TMDB bearer token only to requests targeting the TMDB API host.
 * Tokens/headers must never be attached to other hosts or logged.
 */
class TmdbAuthInterceptor(
    private val tokenProvider: () -> String,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host
        if (!host.equals(TmdbConfig.API_HOST, ignoreCase = true)) {
            return chain.proceed(request)
        }

        val token = tokenProvider().trim()
        if (token.isBlank()) {
            return chain.proceed(request)
        }

        val authenticated = request.newBuilder()
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .build()
        return chain.proceed(authenticated)
    }
}
