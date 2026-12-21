package com.cineflow.app.data.tmdb.api

import com.cineflow.app.data.tmdb.dto.TmdbEpisodeDto
import com.cineflow.app.data.tmdb.dto.TmdbGenresResponseDto
import com.cineflow.app.data.tmdb.dto.TmdbMovieDetailsDto
import com.cineflow.app.data.tmdb.dto.TmdbMovieDto
import com.cineflow.app.data.tmdb.dto.TmdbPageDto
import com.cineflow.app.data.tmdb.dto.TmdbSeasonDetailsDto
import com.cineflow.app.data.tmdb.dto.TmdbTvShowDetailsDto
import com.cineflow.app.data.tmdb.dto.TmdbTvShowDto

enum class TmdbTimeWindow(val value: String) {
    Day("day"),
    Week("week"),
}

interface TmdbApi {
    suspend fun trendingMovies(
        timeWindow: TmdbTimeWindow,
        page: Int = 1,
    ): TmdbResult<TmdbPageDto<TmdbMovieDto>>

    suspend fun popularMovies(page: Int = 1): TmdbResult<TmdbPageDto<TmdbMovieDto>>

    suspend fun movieGenres(): TmdbResult<TmdbGenresResponseDto>

    suspend fun discoverMovies(
        page: Int = 1,
        genreId: Int? = null,
    ): TmdbResult<TmdbPageDto<TmdbMovieDto>>

    suspend fun searchMovies(
        query: String,
        page: Int = 1,
    ): TmdbResult<TmdbPageDto<TmdbMovieDto>>

    suspend fun movieDetails(movieId: Int): TmdbResult<TmdbMovieDetailsDto>

    suspend fun trendingTv(
        timeWindow: TmdbTimeWindow,
        page: Int = 1,
    ): TmdbResult<TmdbPageDto<TmdbTvShowDto>>

    suspend fun popularTv(page: Int = 1): TmdbResult<TmdbPageDto<TmdbTvShowDto>>

    suspend fun tvGenres(): TmdbResult<TmdbGenresResponseDto>

    suspend fun discoverTv(
        page: Int = 1,
        genreId: Int? = null,
    ): TmdbResult<TmdbPageDto<TmdbTvShowDto>>

    suspend fun searchTv(
        query: String,
        page: Int = 1,
    ): TmdbResult<TmdbPageDto<TmdbTvShowDto>>

    suspend fun tvDetails(tvId: Int): TmdbResult<TmdbTvShowDetailsDto>

    suspend fun seasonDetails(
        tvId: Int,
        seasonNumber: Int,
    ): TmdbResult<TmdbSeasonDetailsDto>

    suspend fun episodeDetails(
        tvId: Int,
        seasonNumber: Int,
        episodeNumber: Int,
    ): TmdbResult<TmdbEpisodeDto>
}
