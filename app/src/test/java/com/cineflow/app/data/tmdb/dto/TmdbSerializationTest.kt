package com.cineflow.app.data.tmdb.dto

import com.cineflow.app.data.tmdb.api.TmdbJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbSerializationTest {

    @Test
    fun `movie page parses pagination and representative fields`() {
        val json = """
            {
              "page": 2,
              "results": [
                {
                  "id": 101,
                  "title": "Movie One",
                  "overview": "Overview",
                  "poster_path": "/p.jpg",
                  "backdrop_path": "/b.jpg",
                  "release_date": "2024-01-01",
                  "genre_ids": [1, 2],
                  "vote_average": 7.5,
                  "vote_count": 100,
                  "popularity": 12.3,
                  "adult": false,
                  "original_language": "en",
                  "original_title": "Movie One Original"
                }
              ],
              "total_pages": 50,
              "total_results": 1000
            }
        """.trimIndent()

        val page = TmdbJson.instance.decodeFromString<TmdbPageDto<TmdbMovieDto>>(json)

        assertEquals(2, page.page)
        assertEquals(50, page.totalPages)
        assertEquals(1000, page.totalResults)
        assertEquals(1, page.results.size)
        val movie = page.results.first()
        assertEquals(101, movie.id)
        assertEquals("Movie One", movie.title)
        assertEquals("/p.jpg", movie.posterPath)
        assertEquals(listOf(1, 2), movie.genreIds)
        assertEquals(7.5, movie.voteAverage!!, 0.0)
        assertEquals(false, movie.adult)
    }

    @Test
    fun `tv details parses representative fields seasons and genres`() {
        val json = """
            {
              "id": 201,
              "name": "Show",
              "overview": "Show overview",
              "poster_path": "/tp.jpg",
              "backdrop_path": "/tb.jpg",
              "first_air_date": "2020-05-05",
              "last_air_date": "2024-06-06",
              "genres": [{"id": 18, "name": "Drama"}],
              "seasons": [{
                "id": 301,
                "name": "Season 1",
                "overview": "S1",
                "season_number": 1,
                "episode_count": 8,
                "air_date": "2020-05-05",
                "poster_path": "/sp.jpg",
                "vote_average": 8.1
              }],
              "number_of_seasons": 2,
              "number_of_episodes": 16,
              "episode_run_time": [45, 50],
              "status": "Ended",
              "tagline": "Tag",
              "vote_average": 8.2,
              "vote_count": 500,
              "homepage": "https://example.com",
              "in_production": false,
              "original_language": "en",
              "original_name": "Show Original"
            }
        """.trimIndent()

        val details = TmdbJson.instance.decodeFromString<TmdbTvShowDetailsDto>(json)
        assertEquals(201, details.id)
        assertEquals("Show", details.name)
        assertEquals(1, details.genres.size)
        assertEquals("Drama", details.genres.first().name)
        assertEquals(1, details.seasons.size)
        assertEquals(8, details.seasons.first().episodeCount)
        assertEquals(listOf(45, 50), details.episodeRunTime)
        assertEquals(false, details.inProduction)
    }

    @Test
    fun `season details and episode details parse representative fields`() {
        val seasonJson = """
            {
              "id": 401,
              "name": "Season 2",
              "overview": "Season overview",
              "season_number": 2,
              "air_date": "2021-01-01",
              "poster_path": "/s2.jpg",
              "vote_average": 7.9,
              "episodes": [{
                "id": 501,
                "name": "Ep 1",
                "overview": "Ep overview",
                "episode_number": 1,
                "season_number": 2,
                "air_date": "2021-01-01",
                "runtime": 42,
                "still_path": "/e1.jpg",
                "vote_average": 7.1,
                "vote_count": 33
              }]
            }
        """.trimIndent()

        val season = TmdbJson.instance.decodeFromString<TmdbSeasonDetailsDto>(seasonJson)
        assertEquals(401, season.id)
        assertEquals(2, season.seasonNumber)
        assertEquals(1, season.episodes.size)
        assertEquals("Ep 1", season.episodes.first().name)
        assertEquals("/e1.jpg", season.episodes.first().stillPath)

        val episodeJson = """
            {
              "id": 502,
              "name": "Ep 2",
              "overview": null,
              "episode_number": 2,
              "season_number": 2,
              "air_date": "2021-01-08",
              "runtime": 41,
              "still_path": null,
              "vote_average": 7.0,
              "vote_count": 20
            }
        """.trimIndent()
        val episode = TmdbJson.instance.decodeFromString<TmdbEpisodeDto>(episodeJson)
        assertEquals(502, episode.id)
        assertNull(episode.overview)
        assertNull(episode.stillPath)
        assertEquals(2, episode.episodeNumber)
    }

    @Test
    fun `missing and nullable fields are handled safely`() {
        val json = """
            {
              "page": 1,
              "results": [
                { "id": 10 }
              ],
              "total_pages": 1,
              "total_results": 1
            }
        """.trimIndent()

        val page = TmdbJson.instance.decodeFromString<TmdbPageDto<TmdbMovieDto>>(json)
        val movie = page.results.first()
        assertEquals(10, movie.id)
        assertNull(movie.title)
        assertNull(movie.overview)
        assertNull(movie.posterPath)
        assertNull(movie.releaseDate)
        assertTrue(movie.genreIds.isEmpty())
        assertNull(movie.voteAverage)
    }

    @Test
    fun `unknown json fields are ignored`() {
        val json = """
            {
              "page": 1,
              "results": [
                {
                  "id": 11,
                  "title": "Known",
                  "unknown_field": "surprise",
                  "nested_unknown": { "a": 1 }
                }
              ],
              "total_pages": 1,
              "total_results": 1,
              "future_api_field": true
            }
        """.trimIndent()

        val page = TmdbJson.instance.decodeFromString<TmdbPageDto<TmdbMovieDto>>(json)
        assertEquals(11, page.results.first().id)
        assertEquals("Known", page.results.first().title)
    }

    @Test
    fun `genres response parses`() {
        val json = """{"genres":[{"id":28,"name":"Action"},{"id":35,"name":"Comedy"}]}"""
        val response = TmdbJson.instance.decodeFromString<TmdbGenresResponseDto>(json)
        assertEquals(2, response.genres.size)
        assertEquals(28, response.genres[0].id)
        assertEquals("Action", response.genres[0].name)
    }
}
