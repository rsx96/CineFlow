package com.cineflow.app.data.tmdb.api

import com.cineflow.app.data.tmdb.config.TmdbConfig
import com.cineflow.app.data.tmdb.dto.TmdbEpisodeDto
import com.cineflow.app.data.tmdb.dto.TmdbGenresResponseDto
import com.cineflow.app.data.tmdb.dto.TmdbMovieDetailsDto
import com.cineflow.app.data.tmdb.dto.TmdbMovieDto
import com.cineflow.app.data.tmdb.dto.TmdbPageDto
import com.cineflow.app.data.tmdb.dto.TmdbSeasonDetailsDto
import com.cineflow.app.data.tmdb.dto.TmdbTvShowDetailsDto
import com.cineflow.app.data.tmdb.dto.TmdbTvShowDto
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.serializer
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

class TmdbClient(
    private val tokenProvider: () -> String,
    private val transport: TmdbTransport = OkHttpTmdbTransport(defaultTmdbHttpClient(tokenProvider)),
    private val baseUrl: HttpUrl = TmdbConfig.API_BASE_URL.toTmdbBaseUrl(),
) : TmdbApi {

    override suspend fun trendingMovies(
        timeWindow: TmdbTimeWindow,
        page: Int,
    ): TmdbResult<TmdbPageDto<TmdbMovieDto>> = get(
        pathSegments = listOf("trending", "movie", timeWindow.value),
        queryParams = mapOf("page" to page.toString()),
    )

    override suspend fun popularMovies(page: Int): TmdbResult<TmdbPageDto<TmdbMovieDto>> = get(
        pathSegments = listOf("movie", "popular"),
        queryParams = mapOf("page" to page.toString()),
    )

    override suspend fun movieGenres(): TmdbResult<TmdbGenresResponseDto> = get(
        pathSegments = listOf("genre", "movie", "list"),
    )

    override suspend fun discoverMovies(
        page: Int,
        genreId: Int?,
    ): TmdbResult<TmdbPageDto<TmdbMovieDto>> = get(
        pathSegments = listOf("discover", "movie"),
        queryParams = buildMap {
            put("page", page.toString())
            if (genreId != null) put("with_genres", genreId.toString())
        },
    )

    override suspend fun searchMovies(
        query: String,
        page: Int,
    ): TmdbResult<TmdbPageDto<TmdbMovieDto>> = get(
        pathSegments = listOf("search", "movie"),
        queryParams = mapOf("query" to query, "page" to page.toString()),
    )

    override suspend fun movieDetails(movieId: Int): TmdbResult<TmdbMovieDetailsDto> = get(
        pathSegments = listOf("movie", movieId.toString()),
    )

    override suspend fun trendingTv(
        timeWindow: TmdbTimeWindow,
        page: Int,
    ): TmdbResult<TmdbPageDto<TmdbTvShowDto>> = get(
        pathSegments = listOf("trending", "tv", timeWindow.value),
        queryParams = mapOf("page" to page.toString()),
    )

    override suspend fun popularTv(page: Int): TmdbResult<TmdbPageDto<TmdbTvShowDto>> = get(
        pathSegments = listOf("tv", "popular"),
        queryParams = mapOf("page" to page.toString()),
    )

    override suspend fun tvGenres(): TmdbResult<TmdbGenresResponseDto> = get(
        pathSegments = listOf("genre", "tv", "list"),
    )

    override suspend fun discoverTv(
        page: Int,
        genreId: Int?,
    ): TmdbResult<TmdbPageDto<TmdbTvShowDto>> = get(
        pathSegments = listOf("discover", "tv"),
        queryParams = buildMap {
            put("page", page.toString())
            if (genreId != null) put("with_genres", genreId.toString())
        },
    )

    override suspend fun searchTv(
        query: String,
        page: Int,
    ): TmdbResult<TmdbPageDto<TmdbTvShowDto>> = get(
        pathSegments = listOf("search", "tv"),
        queryParams = mapOf("query" to query, "page" to page.toString()),
    )

    override suspend fun tvDetails(tvId: Int): TmdbResult<TmdbTvShowDetailsDto> = get(
        pathSegments = listOf("tv", tvId.toString()),
    )

    override suspend fun seasonDetails(
        tvId: Int,
        seasonNumber: Int,
    ): TmdbResult<TmdbSeasonDetailsDto> = get(
        pathSegments = listOf("tv", tvId.toString(), "season", seasonNumber.toString()),
    )

    override suspend fun episodeDetails(
        tvId: Int,
        seasonNumber: Int,
        episodeNumber: Int,
    ): TmdbResult<TmdbEpisodeDto> = get(
        pathSegments = listOf(
            "tv",
            tvId.toString(),
            "season",
            seasonNumber.toString(),
            "episode",
            episodeNumber.toString(),
        ),
    )

    private suspend inline fun <reified T> get(
        pathSegments: List<String>,
        queryParams: Map<String, String> = emptyMap(),
    ): TmdbResult<T> {
        val serializer = serializer<T>()
        if (tokenProvider().isBlank()) {
            return TmdbResult.Failure(TmdbError.MissingConfiguration)
        }

        val url = baseUrl.newBuilder().apply {
            pathSegments.forEach { addPathSegment(it) }
            addQueryParameter("language", TmdbConfig.DEFAULT_LANGUAGE)
            queryParams.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()

        val response = try {
            transport.get(url)
        } catch (cancelled: CancellationException) {
            // Cancellation must stay cancellation, never degrade into a Network failure.
            throw cancelled
        } catch (_: IOException) {
            return TmdbResult.Failure(TmdbError.Network())
        } catch (_: Exception) {
            return TmdbResult.Failure(TmdbError.Network())
        }

        return when (response.code) {
            200 -> decodeBody(response.body, serializer)
            401 -> TmdbResult.Failure(TmdbError.Http(401, "Unauthorized TMDB request."))
            404 -> TmdbResult.Failure(TmdbError.NotFound)
            429 -> TmdbResult.Failure(
                TmdbError.RateLimited(retryAfterSeconds = response.headers["Retry-After"]?.toLongOrNull())
            )
            else -> TmdbResult.Failure(TmdbError.Http(response.code, "TMDB HTTP ${response.code}."))
        }

    }

    private fun <T> decodeBody(body: String?, serializer: KSerializer<T>): TmdbResult<T> {
        if (body.isNullOrBlank()) {
            return TmdbResult.Failure(TmdbError.Parsing("Empty TMDB response body."))
        }
        return try {
            TmdbResult.Success(TmdbJson.instance.decodeFromString(serializer, body))
        } catch (_: SerializationException) {
            TmdbResult.Failure(TmdbError.Parsing())
        } catch (_: IllegalArgumentException) {
            TmdbResult.Failure(TmdbError.Parsing())
        }
    }
}
