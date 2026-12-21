package com.cineflow.app.data.tmdb.repository

import com.cineflow.app.data.tmdb.api.TmdbApi
import com.cineflow.app.data.tmdb.api.TmdbError
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.data.tmdb.api.TmdbTimeWindow
import com.cineflow.app.data.tmdb.api.map
import com.cineflow.app.domain.model.Episode
import com.cineflow.app.domain.model.Genre
import com.cineflow.app.domain.model.Movie
import com.cineflow.app.domain.model.MovieDetails
import com.cineflow.app.domain.model.PaginatedResult
import com.cineflow.app.domain.model.SeasonDetails
import com.cineflow.app.domain.model.TvShow
import com.cineflow.app.domain.model.TvShowDetails
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface TmdbRepository {
    suspend fun getTrendingMovies(
        timeWindow: TmdbTimeWindow,
        page: Int = 1,
    ): TmdbResult<PaginatedResult<Movie>>

    suspend fun getPopularMovies(page: Int = 1): TmdbResult<PaginatedResult<Movie>>

    suspend fun getMovieGenres(): TmdbResult<List<Genre>>

    suspend fun discoverMovies(
        page: Int = 1,
        genreId: Int? = null,
    ): TmdbResult<PaginatedResult<Movie>>

    suspend fun searchMovies(query: String, page: Int = 1): TmdbResult<PaginatedResult<Movie>>

    suspend fun getMovieDetails(movieId: Int): TmdbResult<MovieDetails>

    suspend fun getTrendingTv(
        timeWindow: TmdbTimeWindow,
        page: Int = 1,
    ): TmdbResult<PaginatedResult<TvShow>>

    suspend fun getPopularTv(page: Int = 1): TmdbResult<PaginatedResult<TvShow>>

    suspend fun getTvGenres(): TmdbResult<List<Genre>>

    suspend fun discoverTv(
        page: Int = 1,
        genreId: Int? = null,
    ): TmdbResult<PaginatedResult<TvShow>>

    suspend fun searchTv(query: String, page: Int = 1): TmdbResult<PaginatedResult<TvShow>>

    suspend fun getTvShowDetails(tvId: Int): TmdbResult<TvShowDetails>

    suspend fun getSeasonDetails(tvId: Int, seasonNumber: Int): TmdbResult<SeasonDetails>

    suspend fun getEpisodeDetails(
        tvId: Int,
        seasonNumber: Int,
        episodeNumber: Int,
    ): TmdbResult<Episode>
}

class DefaultTmdbRepository(
    private val api: TmdbApi,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) : TmdbRepository {

    private data class CacheEntry<T>(val value: T, val expiresAtMs: Long)
    private class InFlight<T>(val deferred: CompletableDeferred<TmdbResult<T>>)

    private val mutex = Mutex()
    private val cache = mutableMapOf<String, CacheEntry<Any>>()
    private val inFlight = mutableMapOf<String, InFlight<Any>>()

    private companion object {
        const val LIST_TTL_MS: Long = 5 * 60 * 1000L
        const val DETAILS_TTL_MS: Long = 30 * 60 * 1000L
        const val SEASON_EPISODE_TTL_MS: Long = 60 * 60 * 1000L
    }

    override suspend fun getTrendingMovies(
        timeWindow: TmdbTimeWindow,
        page: Int,
    ): TmdbResult<PaginatedResult<Movie>> = cached(
        key = "trending_movies:${timeWindow.value}:$page",
        ttlMs = LIST_TTL_MS,
    ) {
        api.trendingMovies(timeWindow, page).map { dto -> dto.toDomain { it.toDomain() } }
    }

    override suspend fun getPopularMovies(page: Int): TmdbResult<PaginatedResult<Movie>> = cached(
        key = "popular_movies:$page",
        ttlMs = LIST_TTL_MS,
    ) {
        api.popularMovies(page).map { dto -> dto.toDomain { it.toDomain() } }
    }

    override suspend fun getMovieGenres(): TmdbResult<List<Genre>> = cached(
        key = "movie_genres",
        ttlMs = LIST_TTL_MS,
    ) {
        api.movieGenres().map { it.toDomain() }
    }

    override suspend fun discoverMovies(
        page: Int,
        genreId: Int?,
    ): TmdbResult<PaginatedResult<Movie>> = cached(
        key = "discover_movies:${genreId ?: "all"}:$page",
        ttlMs = LIST_TTL_MS,
    ) {
        api.discoverMovies(page, genreId).map { dto -> dto.toDomain { it.toDomain() } }
    }

    override suspend fun searchMovies(
        query: String,
        page: Int,
    ): TmdbResult<PaginatedResult<Movie>> = uncached {
        api.searchMovies(query, page).map { dto -> dto.toDomain { it.toDomain() } }
    }

    override suspend fun getMovieDetails(movieId: Int): TmdbResult<MovieDetails> = cached(
        key = "movie_details:$movieId",
        ttlMs = DETAILS_TTL_MS,
    ) {
        api.movieDetails(movieId).map { it.toDomain() }
    }

    override suspend fun getTrendingTv(
        timeWindow: TmdbTimeWindow,
        page: Int,
    ): TmdbResult<PaginatedResult<TvShow>> = cached(
        key = "trending_tv:${timeWindow.value}:$page",
        ttlMs = LIST_TTL_MS,
    ) {
        api.trendingTv(timeWindow, page).map { dto -> dto.toDomain { it.toDomain() } }
    }

    override suspend fun getPopularTv(page: Int): TmdbResult<PaginatedResult<TvShow>> = cached(
        key = "popular_tv:$page",
        ttlMs = LIST_TTL_MS,
    ) {
        api.popularTv(page).map { dto -> dto.toDomain { it.toDomain() } }
    }

    override suspend fun getTvGenres(): TmdbResult<List<Genre>> = cached(
        key = "tv_genres",
        ttlMs = LIST_TTL_MS,
    ) {
        api.tvGenres().map { it.toDomain() }
    }

    override suspend fun discoverTv(
        page: Int,
        genreId: Int?,
    ): TmdbResult<PaginatedResult<TvShow>> = cached(
        key = "discover_tv:${genreId ?: "all"}:$page",
        ttlMs = LIST_TTL_MS,
    ) {
        api.discoverTv(page, genreId).map { dto -> dto.toDomain { it.toDomain() } }
    }

    override suspend fun searchTv(
        query: String,
        page: Int,
    ): TmdbResult<PaginatedResult<TvShow>> = uncached {
        api.searchTv(query, page).map { dto -> dto.toDomain { it.toDomain() } }
    }

    override suspend fun getTvShowDetails(tvId: Int): TmdbResult<TvShowDetails> = cached(
        key = "tv_details:$tvId",
        ttlMs = DETAILS_TTL_MS,
    ) {
        api.tvDetails(tvId).map { it.toDomain() }
    }

    override suspend fun getSeasonDetails(
        tvId: Int,
        seasonNumber: Int,
    ): TmdbResult<SeasonDetails> = cached(
        key = "season_details:$tvId:$seasonNumber",
        ttlMs = SEASON_EPISODE_TTL_MS,
    ) {
        api.seasonDetails(tvId, seasonNumber).map { it.toDomain() }
    }

    override suspend fun getEpisodeDetails(
        tvId: Int,
        seasonNumber: Int,
        episodeNumber: Int,
    ): TmdbResult<Episode> = cached(
        key = "episode_details:$tvId:$seasonNumber:$episodeNumber",
        ttlMs = SEASON_EPISODE_TTL_MS,
    ) {
        api.episodeDetails(tvId, seasonNumber, episodeNumber).map { it.toDomain() }
    }

    private suspend fun <T : Any> uncached(block: suspend () -> TmdbResult<T>): TmdbResult<T> = block()

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cached(
        key: String,
        ttlMs: Long,
        block: suspend () -> TmdbResult<T>,
    ): TmdbResult<T> {
        val now = nowMs()

        val existingDeferred: CompletableDeferred<TmdbResult<Any>>? = mutex.withLock {
            val entry = cache[key]
            if (entry != null && entry.expiresAtMs > now) {
                return TmdbResult.Success(entry.value as T)
            }
            if (entry != null) {
                cache.remove(key)
            }
            val existing = inFlight[key]?.deferred
            if (existing != null) {
                existing
            } else {
                val deferred = CompletableDeferred<TmdbResult<Any>>()
                inFlight[key] = InFlight(deferred)
                null
            }
        }

        if (existingDeferred != null) {
            return existingDeferred.await() as TmdbResult<T>
        }

        val result = try {
            block()
        } catch (cancelled: CancellationException) {
            // Cancellation is control flow, not a network failure. Propagate it unchanged after
            // cancelling any in-flight waiter so co-callers are not left suspended.
            mutex.withLock {
                inFlight.remove(key)?.deferred?.cancel(cancelled)
            }
            throw cancelled
        } catch (t: Throwable) {
            // Unexpected exceptions become the same typed failure the ViewModels already handle.
            // Returning it (instead of rethrowing) prevents a stuck loading state; failures are
            // never written to the success cache below.
            val failure = TmdbResult.Failure(TmdbError.Network(t.message ?: "Network request failed."))
            mutex.withLock {
                inFlight.remove(key)?.deferred?.complete(failure)
            }
            failure
        }

        mutex.withLock {
            inFlight.remove(key)?.let { inflight ->
                inflight.deferred.complete(result)
            }
            if (result is TmdbResult.Success) {
                cache[key] = CacheEntry(result.value, nowMs() + ttlMs)
            }
        }
        return result
    }
}
