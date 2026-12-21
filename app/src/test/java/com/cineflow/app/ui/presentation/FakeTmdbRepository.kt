package com.cineflow.app.ui.presentation

import com.cineflow.app.data.tmdb.api.TmdbError
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.data.tmdb.api.TmdbTimeWindow
import com.cineflow.app.data.tmdb.repository.TmdbRepository
import com.cineflow.app.domain.model.Episode
import com.cineflow.app.domain.model.Genre
import com.cineflow.app.domain.model.Movie
import com.cineflow.app.domain.model.MovieDetails
import com.cineflow.app.domain.model.PaginatedResult
import com.cineflow.app.domain.model.SeasonDetails
import com.cineflow.app.domain.model.TvShow
import com.cineflow.app.domain.model.TvShowDetails
import kotlinx.coroutines.CompletableDeferred

class FakeTmdbRepository : TmdbRepository {
    var trendingMoviesResult: TmdbResult<PaginatedResult<Movie>> =
        TmdbResult.Success(PaginatedResult(1, emptyList(), 0, 0))
    var popularMoviesResult: TmdbResult<PaginatedResult<Movie>> =
        TmdbResult.Success(PaginatedResult(1, emptyList(), 0, 0))
    var trendingTvResult: TmdbResult<PaginatedResult<TvShow>> =
        TmdbResult.Success(PaginatedResult(1, emptyList(), 0, 0))
    var popularTvResult: TmdbResult<PaginatedResult<TvShow>> =
        TmdbResult.Success(PaginatedResult(1, emptyList(), 0, 0))

    var movieGenresResult: TmdbResult<List<Genre>> = TmdbResult.Success(emptyList())
    var tvGenresResult: TmdbResult<List<Genre>> = TmdbResult.Success(emptyList())

    var discoverMoviesHandler: suspend (page: Int, genreId: Int?) -> TmdbResult<PaginatedResult<Movie>> =
        { page, _ -> TmdbResult.Success(PaginatedResult(page, emptyList(), 0, 0)) }
    var discoverTvHandler: suspend (page: Int, genreId: Int?) -> TmdbResult<PaginatedResult<TvShow>> =
        { page, _ -> TmdbResult.Success(PaginatedResult(page, emptyList(), 0, 0)) }

    var trendingMoviesCalls = 0
    var popularMoviesCalls = 0
    var trendingTvCalls = 0
    var popularTvCalls = 0
    var movieGenresCalls = 0
    var tvGenresCalls = 0
    var discoverMoviesCalls = mutableListOf<Pair<Int, Int?>>()
    var discoverTvCalls = mutableListOf<Pair<Int, Int?>>()
    var movieDetailsCalls = mutableListOf<Int>()
    var tvDetailsCalls = mutableListOf<Int>()
    var seasonDetailsCalls = mutableListOf<Pair<Int, Int>>()

    var searchMoviesHandler: suspend (query: String, page: Int) -> TmdbResult<PaginatedResult<Movie>> =
        { _, _ -> TmdbResult.Failure(TmdbError.Network()) }
    var searchTvHandler: suspend (query: String, page: Int) -> TmdbResult<PaginatedResult<TvShow>> =
        { _, _ -> TmdbResult.Failure(TmdbError.Network()) }
    var searchMovieCalls = mutableListOf<Pair<String, Int>>()
    var searchTvCalls = mutableListOf<Pair<String, Int>>()

    var movieDetailsHandler: suspend (movieId: Int) -> TmdbResult<MovieDetails> =
        { TmdbResult.Failure(TmdbError.Network()) }
    var tvDetailsHandler: suspend (tvId: Int) -> TmdbResult<TvShowDetails> =
        { TmdbResult.Failure(TmdbError.Network("not implemented")) }
    var seasonDetailsHandler: suspend (tvId: Int, seasonNumber: Int) -> TmdbResult<SeasonDetails> =
        { _, _ -> TmdbResult.Failure(TmdbError.Network("not implemented")) }

    val trendingMoviesGate = CompletableDeferred<Unit>()
    var gateTrendingMovies = false

    val movieDetailsGate = CompletableDeferred<Unit>()
    var gateMovieDetails = false

    val tvDetailsGate = CompletableDeferred<Unit>()
    var gateTvDetails = false

    val seasonDetailsGates = mutableMapOf<Pair<Int, Int>, CompletableDeferred<Unit>>()
    var gateSeasonDetails: ((Int, Int) -> Boolean) = { _, _ -> false }

    override suspend fun getTrendingMovies(timeWindow: TmdbTimeWindow, page: Int): TmdbResult<PaginatedResult<Movie>> {
        trendingMoviesCalls++
        if (gateTrendingMovies) trendingMoviesGate.await()
        return trendingMoviesResult
    }

    override suspend fun getPopularMovies(page: Int): TmdbResult<PaginatedResult<Movie>> {
        popularMoviesCalls++
        return popularMoviesResult
    }

    override suspend fun getMovieGenres(): TmdbResult<List<Genre>> {
        movieGenresCalls++
        return movieGenresResult
    }

    override suspend fun discoverMovies(page: Int, genreId: Int?): TmdbResult<PaginatedResult<Movie>> {
        discoverMoviesCalls += page to genreId
        return discoverMoviesHandler(page, genreId)
    }

    override suspend fun searchMovies(query: String, page: Int): TmdbResult<PaginatedResult<Movie>> {
        searchMovieCalls += query to page
        return searchMoviesHandler(query, page)
    }

    override suspend fun getMovieDetails(movieId: Int): TmdbResult<MovieDetails> {
        movieDetailsCalls += movieId
        if (gateMovieDetails) movieDetailsGate.await()
        return movieDetailsHandler(movieId)
    }

    override suspend fun getTrendingTv(timeWindow: TmdbTimeWindow, page: Int): TmdbResult<PaginatedResult<TvShow>> {
        trendingTvCalls++
        return trendingTvResult
    }

    override suspend fun getPopularTv(page: Int): TmdbResult<PaginatedResult<TvShow>> {
        popularTvCalls++
        return popularTvResult
    }

    override suspend fun getTvGenres(): TmdbResult<List<Genre>> {
        tvGenresCalls++
        return tvGenresResult
    }

    override suspend fun discoverTv(page: Int, genreId: Int?): TmdbResult<PaginatedResult<TvShow>> {
        discoverTvCalls += page to genreId
        return discoverTvHandler(page, genreId)
    }

    override suspend fun searchTv(query: String, page: Int): TmdbResult<PaginatedResult<TvShow>> {
        searchTvCalls += query to page
        return searchTvHandler(query, page)
    }

    override suspend fun getTvShowDetails(tvId: Int): TmdbResult<TvShowDetails> {
        tvDetailsCalls += tvId
        if (gateTvDetails) tvDetailsGate.await()
        return tvDetailsHandler(tvId)
    }

    override suspend fun getSeasonDetails(tvId: Int, seasonNumber: Int): TmdbResult<SeasonDetails> {
        seasonDetailsCalls += tvId to seasonNumber
        if (gateSeasonDetails(tvId, seasonNumber)) {
            seasonDetailsGates[tvId to seasonNumber]?.await()
        }
        return seasonDetailsHandler(tvId, seasonNumber)
    }

    override suspend fun getEpisodeDetails(tvId: Int, seasonNumber: Int, episodeNumber: Int): TmdbResult<Episode> =
        TmdbResult.Failure(TmdbError.Network())
}
