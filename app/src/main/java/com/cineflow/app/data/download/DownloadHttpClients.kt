package com.cineflow.app.data.download

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

/**
 * Builds the single shared download HTTP client. Values match the pre-existing per-call clients:
 * 10 s connect, 15 s read, redirects followed, connection-failure retry disabled, platform TLS.
 * Write/call timeouts remain at OkHttp defaults.
 */
internal object DownloadHttpClients {
    fun create(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10_000, TimeUnit.MILLISECONDS)
        .readTimeout(15_000, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(false)
        .build()
}
