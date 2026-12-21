package com.cineflow.app

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.cineflow.app.data.download.DefaultDownloadRepository
import com.cineflow.app.data.download.DownloadRepository
import com.cineflow.app.data.download.SharedPreferencesDownloadStorage
import com.cineflow.app.data.tmdb.TmdbRepositoryProvider
import com.cineflow.app.data.tmdb.repository.TmdbRepository
import com.cineflow.app.data.watchlist.DefaultWatchlistRepository
import com.cineflow.app.data.watchlist.SharedPreferencesWatchlistStorage
import com.cineflow.app.data.watchlist.WatchlistRepository
import com.cineflow.app.playback.player.LocalPlaybackRegistration
import com.cineflow.app.ui.download.DownloadLaunchCoordinator
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

@OptIn(UnstableApi::class)
class CineFlowApplication : Application(), SingletonImageLoader.Factory {

    private val tmdbRepositoryProvider: TmdbRepositoryProvider by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        TmdbRepositoryProvider(tokenProvider = { BuildConfig.TMDB_READ_ACCESS_TOKEN })
    }

    val tmdbRepository: TmdbRepository
        get() = tmdbRepositoryProvider.repository

    /** Local Watchlist store; uses only platform SharedPreferences and the existing JSON library. */
    private val watchlistRepositoryInstance: WatchlistRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DefaultWatchlistRepository(SharedPreferencesWatchlistStorage(this))
    }

    val watchlistRepository: WatchlistRepository
        get() = watchlistRepositoryInstance

    /** Single app-scoped download catalog shared by completion recording and the Downloads tab. */
    private val downloadRepositoryInstance: DownloadRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DefaultDownloadRepository(SharedPreferencesDownloadStorage(this))
    }

    val downloadRepository: DownloadRepository
        get() = downloadRepositoryInstance

    /**
     * Single app-scoped owner for details-initiated downloads. It survives navigation and screen
     * disposal, but not process death; no foreground service or WorkManager is involved.
     */
    val downloadLaunchCoordinator: DownloadLaunchCoordinator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DownloadLaunchCoordinator.create(this, downloadRepository)
    }

    /** App-scoped identity of the local download currently open in the player. */
    val localPlaybackRegistration: LocalPlaybackRegistration by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LocalPlaybackRegistration()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { imageOkHttpClient() },
                    ),
                )
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizePercent(0.02)
                    .build()
            }
            .crossfade(true)
            .build()
    }

    companion object {
        /**
         * Dedicated OkHttp client for TMDB image loading only.
         *
         * Intentionally does NOT use [com.cineflow.app.data.tmdb.api.defaultTmdbHttpClient]
         * or [com.cineflow.app.data.tmdb.api.TmdbAuthInterceptor], so TMDB Bearer tokens
         * are never attached to image requests or non-API hosts.
         */
        fun imageOkHttpClient(): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
    }
}
