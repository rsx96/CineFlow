package com.cineflow.app.data.tmdb.repository

import com.cineflow.app.data.tmdb.api.TmdbApi
import com.cineflow.app.data.tmdb.api.TmdbError
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.data.tmdb.api.TmdbTimeWindow
import com.cineflow.app.data.tmdb.dto.TmdbEpisodeDto
import com.cineflow.app.data.tmdb.dto.TmdbGenresResponseDto
import com.cineflow.app.data.tmdb.dto.TmdbMovieDetailsDto
import com.cineflow.app.data.tmdb.dto.TmdbMovieDto
import com.cineflow.app.data.tmdb.dto.TmdbPageDto
import com.cineflow.app.data.tmdb.dto.TmdbSeasonDetailsDto
import com.cineflow.app.data.tmdb.dto.TmdbTvShowDetailsDto
import com.cineflow.app.data.tmdb.dto.TmdbTvShowDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbRepositoryTest {

    private class FakeApi : TmdbApi {
        var trendingMovieCalls = 0
        var movieDetailsCalls = 0
        var seasonCalls = 0
        var searchMovieCalls = 0

        var nextMoviePageResult: TmdbResult<TmdbPageDto<TmdbMovieDto>> =
            TmdbResult.Success(TmdbPageDto(page = 1, results = listOf(TmdbMovieDto(id = 1, title = "A")), totalPages = 1, totalResults = 1))
        var nextMovieDetailsResult: TmdbResult<TmdbMovieDetailsDto> =
            TmdbResult.Success(TmdbMovieDetailsDto(id = 1, title = "A"))
        var movieDetailsThrowable: Throwable? = null
        var nextSeasonResult: TmdbResult<TmdbSeasonDetailsDto> =
            TmdbResult.Success(TmdbSeasonDetailsDto(id = 1, name = "S1", seasonNumber = 1, episodes = emptyList()))
        var nextSearchResult: TmdbResult<TmdbPageDto<TmdbMovieDto>> =
            TmdbResult.Success(TmdbPageDto(page = 1, results = listOf(TmdbMovieDto(id = 2, title = "B")), totalPages = 1, totalResults = 1))

        override suspend fun trendingMovies(timeWindow: TmdbTimeWindow, page: Int): TmdbResult<TmdbPageDto<TmdbMovieDto>> {
            trendingMovieCalls++
            return nextMoviePageResult
        }
        override suspend fun popularMovies(page: Int) = error("unused")
        override suspend fun movieGenres(): TmdbResult<TmdbGenresResponseDto> = error("unused")
        override suspend fun discoverMovies(page: Int, genreId: Int?) = error("unused")
        override suspend fun searchMovies(query: String, page: Int): TmdbResult<TmdbPageDto<TmdbMovieDto>> {
            searchMovieCalls++
            return nextSearchResult
        }
        override suspend fun movieDetails(movieId: Int): TmdbResult<TmdbMovieDetailsDto> {
            movieDetailsCalls++
            movieDetailsThrowable?.let { throw it }
            return nextMovieDetailsResult
        }
        override suspend fun trendingTv(timeWindow: TmdbTimeWindow, page: Int) = error("unused")
        override suspend fun popularTv(page: Int) = error("unused")
        override suspend fun tvGenres(): TmdbResult<TmdbGenresResponseDto> = error("unused")
        override suspend fun discoverTv(page: Int, genreId: Int?) = error("unused")
        override suspend fun searchTv(query: String, page: Int) = error("unused")
        override suspend fun tvDetails(tvId: Int): TmdbResult<TmdbTvShowDetailsDto> = error("unused")
        override suspend fun seasonDetails(tvId: Int, seasonNumber: Int): TmdbResult<TmdbSeasonDetailsDto> {
            seasonCalls++
            return nextSeasonResult
        }
        override suspend fun episodeDetails(tvId: Int, seasonNumber: Int, episodeNumber: Int): TmdbResult<TmdbEpisodeDto> = error("unused")
    }

    @Test
    fun `list responses are cached within ttl`() = runBlocking {
        var now = 1_000L
        val api = FakeApi()
        val repo = DefaultTmdbRepository(api, nowMs = { now })

        val first = repo.getTrendingMovies(TmdbTimeWindow.Day, 1)
        val second = repo.getTrendingMovies(TmdbTimeWindow.Day, 1)

        assertTrue(first is TmdbResult.Success)
        assertTrue(second is TmdbResult.Success)
        assertEquals(1, api.trendingMovieCalls)

        now += 5 * 60 * 1000L - 1
        repo.getTrendingMovies(TmdbTimeWindow.Day, 1)
        assertEquals(1, api.trendingMovieCalls)
    }

    @Test
    fun `cache expires after ttl`() = runBlocking {
        var now = 10_000L
        val api = FakeApi()
        val repo = DefaultTmdbRepository(api, nowMs = { now })

        repo.getMovieDetails(1)
        repo.getMovieDetails(1)
        assertEquals(1, api.movieDetailsCalls)

        now += 30 * 60 * 1000L + 1
        repo.getMovieDetails(1)
        assertEquals(2, api.movieDetailsCalls)
    }

    @Test
    fun `season responses use longer ttl`() = runBlocking {
        var now = 5_000L
        val api = FakeApi()
        val repo = DefaultTmdbRepository(api, nowMs = { now })

        repo.getSeasonDetails(10, 1)
        now += 30 * 60 * 1000L + 1
        repo.getSeasonDetails(10, 1)
        assertEquals(1, api.seasonCalls, )

        now += 30 * 60 * 1000L
        repo.getSeasonDetails(10, 1)
        assertEquals(2, api.seasonCalls)
    }

    @Test
    fun `failed responses are not cached`() = runBlocking {
        var now = 1_000L
        val api = FakeApi().apply {
            nextMovieDetailsResult = TmdbResult.Failure(TmdbError.Http(500, "fail"))
        }
        val repo = DefaultTmdbRepository(api, nowMs = { now })

        val first = repo.getMovieDetails(1)
        val second = repo.getMovieDetails(1)

        assertTrue(first is TmdbResult.Failure)
        assertTrue(second is TmdbResult.Failure)
        assertEquals(2, api.movieDetailsCalls)
    }

    @Test
    fun `search results are not cached`() = runBlocking {
        val api = FakeApi()
        val repo = DefaultTmdbRepository(api)

        repo.searchMovies("batman", 1)
        repo.searchMovies("batman", 1)
        assertEquals(2, api.searchMovieCalls)
    }

    @Test
    fun `repository maps dto to domain and preserves pagination`() = runBlocking {
        val api = FakeApi().apply {
            nextMoviePageResult = TmdbResult.Success(
                TmdbPageDto(
                    page = 2,
                    results = listOf(TmdbMovieDto(id = 7, title = "Mapped", posterPath = "/p.jpg")),
                    totalPages = 9,
                    totalResults = 99,
                ),
            )
        }
        val repo = DefaultTmdbRepository(api)

        val result = repo.getTrendingMovies(TmdbTimeWindow.Week, 2)
        assertTrue(result is TmdbResult.Success)
        val page = (result as TmdbResult.Success).value
        assertEquals(2, page.page)
        assertEquals(9, page.totalPages)
        assertEquals(99, page.totalResults)
        assertEquals(7, page.results.first().id)
        assertEquals("Mapped", page.results.first().title)
        assertEquals("/p.jpg", page.results.first().posterPath)
    }

    @Test
    fun `unexpected exception becomes typed network failure instead of propagating`() = runBlocking {
        val api = FakeApi().apply { movieDetailsThrowable = RuntimeException("boom") }
        val repo = DefaultTmdbRepository(api)

        val result = repo.getMovieDetails(1)

        assertTrue(result is TmdbResult.Failure)
        val error = (result as TmdbResult.Failure).error
        assertTrue(error is TmdbError.Network)
        assertEquals("boom", (error as TmdbError.Network).message)
    }

    @Test
    fun `cancellation propagates unchanged and never becomes a network failure`() = runBlocking {
        val cancelled = CancellationException("stop")
        val api = FakeApi().apply { movieDetailsThrowable = cancelled }
        val repo = DefaultTmdbRepository(api)

        var thrown: Throwable? = null
        try {
            repo.getMovieDetails(1)
        } catch (t: Throwable) {
            thrown = t
        }

        assertSame(cancelled, thrown)
    }

    @Test
    fun `failed result is not cached and a later request can succeed`() = runBlocking {
        var now = 1_000L
        val api = FakeApi().apply {
            nextMovieDetailsResult = TmdbResult.Failure(TmdbError.Http(503, "fail"))
        }
        val repo = DefaultTmdbRepository(api, nowMs = { now })

        assertTrue(repo.getMovieDetails(1) is TmdbResult.Failure)
        api.nextMovieDetailsResult = TmdbResult.Success(TmdbMovieDetailsDto(id = 1, title = "A"))
        val second = repo.getMovieDetails(1)

        assertTrue(second is TmdbResult.Success)
        assertEquals(2, api.movieDetailsCalls)
    }
}
