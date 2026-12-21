package com.cineflow.app.data.tmdb.api

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class TmdbHttpResponse(
    val code: Int,
    val body: String?,
    val headers: Map<String, String> = emptyMap(),
)

interface TmdbTransport {
    suspend fun get(url: HttpUrl): TmdbHttpResponse
}

class OkHttpTmdbTransport(
    private val client: OkHttpClient,
) : TmdbTransport {
    override suspend fun get(url: HttpUrl): TmdbHttpResponse = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val headers = buildMap {
                response.headers["Retry-After"]?.let { put("Retry-After", it) }
            }
            TmdbHttpResponse(
                code = response.code,
                body = response.body?.string(),
                headers = headers,
            )
        }
    }
}

fun defaultTmdbHttpClient(tokenProvider: () -> String): OkHttpClient =
    OkHttpClient.Builder()
        .addInterceptor(TmdbAuthInterceptor(tokenProvider))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

fun String.toTmdbBaseUrl(): HttpUrl = this.toHttpUrl()
