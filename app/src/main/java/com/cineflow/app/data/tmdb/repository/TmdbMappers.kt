package com.cineflow.app.data.tmdb.repository

import com.cineflow.app.data.tmdb.dto.TmdbEpisodeDto
import com.cineflow.app.data.tmdb.dto.TmdbGenreDto
import com.cineflow.app.data.tmdb.dto.TmdbGenresResponseDto
import com.cineflow.app.data.tmdb.dto.TmdbMovieDetailsDto
import com.cineflow.app.data.tmdb.dto.TmdbMovieDto
import com.cineflow.app.data.tmdb.dto.TmdbPageDto
import com.cineflow.app.data.tmdb.dto.TmdbSeasonDetailsDto
import com.cineflow.app.data.tmdb.dto.TmdbSeasonDto
import com.cineflow.app.data.tmdb.dto.TmdbTvShowDetailsDto
import com.cineflow.app.data.tmdb.dto.TmdbTvShowDto
import com.cineflow.app.domain.model.Episode
import com.cineflow.app.domain.model.Genre
import com.cineflow.app.domain.model.Movie
import com.cineflow.app.domain.model.MovieDetails
import com.cineflow.app.domain.model.PaginatedResult
import com.cineflow.app.domain.model.Season
import com.cineflow.app.domain.model.SeasonDetails
import com.cineflow.app.domain.model.TvShow
import com.cineflow.app.domain.model.TvShowDetails

internal fun TmdbGenreDto.toDomain(): Genre = Genre(id = id, name = name.orEmpty().ifBlank { name })

internal fun TmdbGenresResponseDto.toDomain(): List<Genre> = genres.map { it.toDomain() }

internal fun TmdbMovieDto.toDomain(): Movie = Movie(
    id = id,
    title = title.orEmpty(),
    overview = overview,
    posterPath = posterPath,
    backdropPath = backdropPath,
    releaseDate = releaseDate,
    genreIds = genreIds,
    voteAverage = voteAverage,
    voteCount = voteCount,
    popularity = popularity,
    adult = adult,
    originalLanguage = originalLanguage,
    originalTitle = originalTitle,
)

internal fun TmdbMovieDetailsDto.toDomain(): MovieDetails = MovieDetails(
    id = id,
    title = title.orEmpty(),
    overview = overview,
    posterPath = posterPath,
    backdropPath = backdropPath,
    releaseDate = releaseDate,
    runtime = runtime,
    genres = genres.map { it.toDomain() },
    tagline = tagline,
    status = status,
    voteAverage = voteAverage,
    voteCount = voteCount,
    homepage = homepage,
    imdbId = imdbId,
    originalLanguage = originalLanguage,
    originalTitle = originalTitle,
)

internal fun TmdbTvShowDto.toDomain(): TvShow = TvShow(
    id = id,
    name = name.orEmpty(),
    overview = overview,
    posterPath = posterPath,
    backdropPath = backdropPath,
    firstAirDate = firstAirDate,
    genreIds = genreIds,
    voteAverage = voteAverage,
    voteCount = voteCount,
    popularity = popularity,
    originCountry = originCountry,
    originalLanguage = originalLanguage,
    originalName = originalName,
)

internal fun TmdbSeasonDto.toDomain(): Season = Season(
    id = id,
    name = name.orEmpty(),
    overview = overview,
    seasonNumber = seasonNumber,
    episodeCount = episodeCount,
    airDate = airDate,
    posterPath = posterPath,
    voteAverage = voteAverage,
)

internal fun TmdbEpisodeDto.toDomain(): Episode = Episode(
    id = id,
    name = name.orEmpty(),
    overview = overview,
    episodeNumber = episodeNumber,
    seasonNumber = seasonNumber,
    airDate = airDate,
    runtime = runtime,
    stillPath = stillPath,
    voteAverage = voteAverage,
    voteCount = voteCount,
)

internal fun TmdbTvShowDetailsDto.toDomain(): TvShowDetails = TvShowDetails(
    id = id,
    name = name.orEmpty(),
    overview = overview,
    posterPath = posterPath,
    backdropPath = backdropPath,
    firstAirDate = firstAirDate,
    lastAirDate = lastAirDate,
    genres = genres.map { it.toDomain() },
    seasons = seasons.map { it.toDomain() },
    numberOfSeasons = numberOfSeasons,
    numberOfEpisodes = numberOfEpisodes,
    episodeRunTime = episodeRunTime,
    status = status,
    tagline = tagline,
    voteAverage = voteAverage,
    voteCount = voteCount,
    homepage = homepage,
    inProduction = inProduction,
    originalLanguage = originalLanguage,
    originalName = originalName,
)

internal fun TmdbSeasonDetailsDto.toDomain(): SeasonDetails = SeasonDetails(
    id = id,
    name = name.orEmpty(),
    overview = overview,
    seasonNumber = seasonNumber,
    airDate = airDate,
    posterPath = posterPath,
    episodes = episodes.map { it.toDomain() },
    voteAverage = voteAverage,
)

internal fun <T, R> TmdbPageDto<T>.toDomain(mapItem: (T) -> R): PaginatedResult<R> =
    PaginatedResult(
        page = page,
        results = results.map(mapItem),
        totalPages = totalPages,
        totalResults = totalResults,
    )
