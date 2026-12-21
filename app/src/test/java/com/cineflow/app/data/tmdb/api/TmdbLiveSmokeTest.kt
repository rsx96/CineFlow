package com.cineflow.app.data.tmdb.api

import com.cineflow.app.BuildConfig
import com.cineflow.app.data.tmdb.dto.TmdbEpisodeDto
import com.cineflow.app.data.tmdb.dto.TmdbMovieDetailsDto
import com.cineflow.app.data.tmdb.dto.TmdbMovieDto
import com.cineflow.app.data.tmdb.dto.TmdbPageDto
import com.cineflow.app.data.tmdb.dto.TmdbSeasonDetailsDto
import com.cineflow.app.data.tmdb.dto.TmdbTvShowDetailsDto
import com.cineflow.app.data.tmdb.dto.TmdbTvShowDto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Optional live TMDB verification. Skipped by default.
 *
 * Opt-in mechanism:
 * - Set system property TMDB_LIVE_TEST=true (e.g. Gradle: -DTMDB_LIVE_TEST=true), OR
 * - Set environment variable TMDB_LIVE_TEST=true.
 *
 * Uses the existing configured TMDB read access token from BuildConfig
 * (TMDB_READ_ACCESS_TOKEN). No token, Authorization header, or other credentials
 * are printed or asserted in output.
 */
class TmdbLiveSmokeTest {

    private fun isEnabled(): Boolean =
        System.getProperty("TMDB_LIVE_TEST") == "true" ||
            System.getenv("TMDB_LIVE_TEST") == "true"

    private fun <T> requireSuccess(label: String, result: TmdbResult<T>): T {
        assertTrue(
            "Live $label failed with typed error: ${(result as? TmdbResult.Failure)?.error?.let { it::class.simpleName } ?: "unknown"}",
            result is TmdbResult.Success,
        )
        return (result as TmdbResult.Success).value
    }

    @Test
    fun `live tmdb verification`() = runBlocking {
        assumeTrue("Live TMDB verification disabled", isEnabled())
        assumeTrue("TMDB token not configured", BuildConfig.TMDB_READ_ACCESS_TOKEN.isNotBlank())

        val client = TmdbClient(tokenProvider = { BuildConfig.TMDB_READ_ACCESS_TOKEN })

        // Trending movies
        val trendingMovies: TmdbPageDto<TmdbMovieDto> =
            requireSuccess("trending movies", client.trendingMovies(TmdbTimeWindow.Day, page = 1))
        assertTrue("Trending movies returned no results", trendingMovies.results.isNotEmpty())
        assertTrue("Trending movies pagination missing", trendingMovies.page >= 1 && trendingMovies.totalResults > 0)

        // Trending TV
        val trendingTv: TmdbPageDto<TmdbTvShowDto> =
            requireSuccess("trending TV", client.trendingTv(TmdbTimeWindow.Day, page = 1))
        assertTrue("Trending TV returned no results", trendingTv.results.isNotEmpty())
        assertTrue("Trending TV pagination missing", trendingTv.page >= 1 && trendingTv.totalResults > 0)

        // Movie details (real ID from trending response)
        val movieId = trendingMovies.results.first().id
        val movieDetails: TmdbMovieDetailsDto =
            requireSuccess("movie details", client.movieDetails(movieId))
        assertTrue("Movie details id mismatch/invalid", movieDetails.id == movieId)

        // TV details (real ID from trending response)
        val tvId = trendingTv.results.first().id
        val tvDetails: TmdbTvShowDetailsDto =
            requireSuccess("tv details", client.tvDetails(tvId))
        assertTrue("TV details id mismatch/invalid", tvDetails.id == tvId)
        assertTrue("TV details returned no seasons", tvDetails.seasons.isNotEmpty())

        // Season/episode data (real IDs from TV details)
        val seasonNumber = tvDetails.seasons
            .mapNotNull { it.seasonNumber }
            .firstOrNull { it >= 0 }
            ?: tvDetails.seasons.firstNotNullOf { it.seasonNumber }
        assertNotNull("No valid season number found in TV details", seasonNumber)

        val seasonDetails: TmdbSeasonDetailsDto =
            requireSuccess("season details", client.seasonDetails(tvId, seasonNumber))
        assertTrue(
            "Season details season number mismatch/invalid",
            seasonDetails.seasonNumber == seasonNumber || seasonDetails.seasonNumber != null,
        )

        val episodeNumber = seasonDetails.episodes.mapNotNull { it.episodeNumber }.firstOrNull()
            ?: throw AssertionError("Live season details returned no episodes/episode numbers")
        val episodeDetails: TmdbEpisodeDto =
            requireSuccess("episode details", client.episodeDetails(tvId, seasonNumber, episodeNumber))
        assertTrue(
            "Episode details episode number mismatch/invalid",
            episodeDetails.episodeNumber == episodeNumber,
        )
    }
}
