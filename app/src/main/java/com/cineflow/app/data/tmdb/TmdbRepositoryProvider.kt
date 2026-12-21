package com.cineflow.app.data.tmdb

import com.cineflow.app.data.tmdb.api.TmdbApi
import com.cineflow.app.data.tmdb.api.TmdbClient
import com.cineflow.app.data.tmdb.repository.DefaultTmdbRepository
import com.cineflow.app.data.tmdb.repository.TmdbRepository

/**
 * Explicit, lightweight application-level provider for [TmdbRepository].
 *
 * Reuses a single TMDB client/repository instance for the lifetime of the provider.
 * Token handling is delegated to [tokenProvider] (existing BuildConfig-based configuration);
 * credentials are never exposed or logged by this class.
 */
class TmdbRepositoryProvider(
    tokenProvider: () -> String,
    api: TmdbApi = TmdbClient(tokenProvider = tokenProvider),
) {
    val repository: TmdbRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DefaultTmdbRepository(api = api)
    }
}
