package com.cineflow.app.ui.presentation

import com.cineflow.app.data.tmdb.api.TmdbError
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.domain.model.Episode
import com.cineflow.app.domain.model.Season
import com.cineflow.app.domain.model.SeasonDetails
import com.cineflow.app.domain.model.TvShowDetails
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TvDetailsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun details(
        id: Int,
        name: String = "Show $id",
        seasons: List<Season> = emptyList(),
    ): TvShowDetails = TvShowDetails(
        id = id,
        name = name,
        overview = "Overview $id",
        seasons = seasons,
    )

    private fun season(number: Int, name: String = "Season $number", episodeCount: Int? = 10): Season = Season(
        id = number + 1000,
        name = name,
        seasonNumber = number,
        episodeCount = episodeCount,
    )

    private fun episode(id: Int, seasonNumber: Int, episodeNumber: Int, name: String = "Ep $episodeNumber"): Episode = Episode(
        id = id,
        name = name,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
    )

    private fun seasonDetails(tvId: Int, seasonNumber: Int, episodes: List<Episode>): SeasonDetails = SeasonDetails(
        id = tvId * 100 + seasonNumber,
        name = "Season $seasonNumber",
        seasonNumber = seasonNumber,
        episodes = episodes,
    )

    @Test
    fun `valid tv id loads details successfully`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { tvId ->
                assertEquals(42, tvId)
                TmdbResult.Success(details(tvId, "Loaded Show"))
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 42)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is TvDetailsUiState.Success)
        state as TvDetailsUiState.Success
        assertEquals(42, state.tvId)
        assertEquals(42, state.details.id)
        assertEquals("Loaded Show", state.details.name)
        assertNull(vm.selectedSeasonNumber.value)
        assertEquals(TvSeasonUiState.None, vm.seasonUiState.value)
    }

    @Test
    fun `requested id is passed unchanged to the repository`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id -> TmdbResult.Success(details(id)) }
        }

        TvDetailsViewModel(repository = repo, tvId = 98765)
        advanceUntilIdle()

        assertEquals(listOf(98765), repo.tvDetailsCalls)
    }

    @Test
    fun `loading state is observable`() = runTest(mainDispatcherRule.dispatcher) {
        val gate = CompletableDeferred<TmdbResult<TvShowDetails>>()
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { gate.await() }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 7)
        runCurrent()

        assertEquals(TvDetailsUiState.Loading(tvId = 7), vm.uiState.value)

        gate.complete(TmdbResult.Success(details(7)))
        advanceUntilIdle()
        assertTrue(vm.uiState.value is TvDetailsUiState.Success)
    }

    @Test
    fun `not-found result produces the explicit not-found state`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { TmdbResult.Failure(TmdbError.NotFound) }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 404)
        advanceUntilIdle()

        assertEquals(TvDetailsUiState.NotFound(tvId = 404), vm.uiState.value)
    }

    @Test
    fun `network error maps correctly`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { TmdbResult.Failure(TmdbError.Network("offline")) }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 1)
        advanceUntilIdle()

        assertEquals(
            TvDetailsUiState.Error(tvId = 1, error = PresentationError.Network),
            vm.uiState.value,
        )
    }

    @Test
    fun `missing TMDB configuration maps correctly`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { TmdbResult.Failure(TmdbError.MissingConfiguration) }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 2)
        advanceUntilIdle()

        assertEquals(
            TvDetailsUiState.Error(tvId = 2, error = PresentationError.MissingConfiguration),
            vm.uiState.value,
        )
    }

    @Test
    fun `http error maps correctly`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { TmdbResult.Failure(TmdbError.Http(code = 503, message = "down")) }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 3)
        advanceUntilIdle()

        assertEquals(
            TvDetailsUiState.Error(tvId = 3, error = PresentationError.Http(503)),
            vm.uiState.value,
        )
    }

    @Test
    fun `retry succeeds after an initial failure`() = runTest(mainDispatcherRule.dispatcher) {
        var calls = 0
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id ->
                calls++
                if (calls == 1) TmdbResult.Failure(TmdbError.Network())
                else TmdbResult.Success(details(id, "Recovered"))
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 8)
        advanceUntilIdle()
        assertEquals(
            TvDetailsUiState.Error(tvId = 8, error = PresentationError.Network),
            vm.uiState.value,
        )
        assertEquals(1, repo.tvDetailsCalls.size)

        vm.retry()
        advanceUntilIdle()

        assertEquals(listOf(8, 8), repo.tvDetailsCalls)
        val state = vm.uiState.value
        assertTrue(state is TvDetailsUiState.Success)
        assertEquals("Recovered", (state as TvDetailsUiState.Success).details.name)
        assertEquals(2, calls)
    }

    @Test
    fun `invalid ids do not trigger repository requests`() = runTest(mainDispatcherRule.dispatcher) {
        val zeroRepo = FakeTmdbRepository()
        val zeroVm = TvDetailsViewModel(repository = zeroRepo, tvId = 0)
        advanceUntilIdle()
        assertEquals(TvDetailsUiState.NotFound(tvId = 0), zeroVm.uiState.value)
        assertTrue(zeroRepo.tvDetailsCalls.isEmpty())
        zeroVm.retry()
        advanceUntilIdle()
        assertTrue(zeroRepo.tvDetailsCalls.isEmpty())

        val negativeRepo = FakeTmdbRepository()
        val negativeVm = TvDetailsViewModel(repository = negativeRepo, tvId = -5)
        advanceUntilIdle()
        assertEquals(TvDetailsUiState.NotFound(tvId = -5), negativeVm.uiState.value)
        assertTrue(negativeRepo.tvDetailsCalls.isEmpty())
    }

    @Test
    fun `duplicate concurrent load protection`() = runTest(mainDispatcherRule.dispatcher) {
        val gate = CompletableDeferred<TmdbResult<TvShowDetails>>()
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { gate.await() }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 11)
        runCurrent()
        assertEquals(1, repo.tvDetailsCalls.size)
        assertEquals(TvDetailsUiState.Loading(tvId = 11), vm.uiState.value)

        vm.retry()
        vm.retry()
        runCurrent()
        assertEquals(1, repo.tvDetailsCalls.size)

        gate.complete(TmdbResult.Success(details(11)))
        advanceUntilIdle()
        assertTrue(vm.uiState.value is TvDetailsUiState.Success)
        assertEquals(1, repo.tvDetailsCalls.size)
    }

    @Test
    fun `coroutine cancellation is not converted into a normal error`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { _ -> throw CancellationException("cancelled") }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 12)
        advanceUntilIdle()

        assertEquals(TvDetailsUiState.Loading(tvId = 12), vm.uiState.value)
    }

    @Test
    fun `correct state after retry succeeds`() = runTest(mainDispatcherRule.dispatcher) {
        var calls = 0
        val gate = CompletableDeferred<TmdbResult<TvShowDetails>>()
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id ->
                calls++
                if (calls == 1) TmdbResult.Failure(TmdbError.Http(500))
                else gate.await()
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 20)
        advanceUntilIdle()
        assertEquals(
            TvDetailsUiState.Error(tvId = 20, error = PresentationError.Http(500)),
            vm.uiState.value,
        )

        vm.retry()
        runCurrent()
        assertEquals(TvDetailsUiState.Loading(tvId = 20), vm.uiState.value)

        gate.complete(TmdbResult.Success(details(20, "After Retry")))
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is TvDetailsUiState.Success)
        assertEquals("After Retry", (state as TvDetailsUiState.Success).details.name)
        assertEquals(2, calls)
    }

    @Test
    fun `default selection chooses first non-special season with episodes`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id ->
                TmdbResult.Success(
                    details(
                        id,
                        seasons = listOf(
                            season(0, "Specials", episodeCount = 5),
                            season(1, "Season 1", episodeCount = 0),
                            season(2, "Season 2", episodeCount = 8),
                        ),
                    ),
                )
            }
            seasonDetailsHandler = { tvId, seasonNumber ->
                TmdbResult.Success(seasonDetails(tvId, seasonNumber, listOf(episode(1, seasonNumber, 1))))
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 10)
        advanceUntilIdle()

        assertEquals(2, vm.selectedSeasonNumber.value)
        assertEquals(listOf(10 to 2), repo.seasonDetailsCalls)
        assertTrue(vm.seasonUiState.value is TvSeasonUiState.Success)
    }

    @Test
    fun `default selection falls back to first listed season when no regular season has episodes`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id ->
                TmdbResult.Success(
                    details(
                        id,
                        seasons = listOf(
                            season(0, "Specials", episodeCount = 0),
                            season(1, "Season 1", episodeCount = 0),
                        ),
                    ),
                )
            }
            seasonDetailsHandler = { tvId, seasonNumber ->
                TmdbResult.Success(seasonDetails(tvId, seasonNumber, emptyList()))
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 11)
        advanceUntilIdle()

        assertEquals(0, vm.selectedSeasonNumber.value)
        assertEquals(listOf(11 to 0), repo.seasonDetailsCalls)
        assertEquals(TvSeasonUiState.Empty(0), vm.seasonUiState.value)
    }

    @Test
    fun `season 0 remains selectable`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id ->
                TmdbResult.Success(details(id, seasons = listOf(season(0, "Specials", 2), season(1, "Season 1", 8))))
            }
            seasonDetailsHandler = { tvId, seasonNumber ->
                TmdbResult.Success(seasonDetails(tvId, seasonNumber, listOf(episode(seasonNumber * 10 + 1, seasonNumber, 1))))
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 12)
        advanceUntilIdle()
        assertEquals(1, vm.selectedSeasonNumber.value)

        vm.selectSeason(0)
        advanceUntilIdle()

        assertEquals(0, vm.selectedSeasonNumber.value)
        assertEquals(listOf(12 to 1, 12 to 0), repo.seasonDetailsCalls)
        assertTrue(vm.seasonUiState.value is TvSeasonUiState.Success)
    }

    @Test
    fun `no seasons means no season repository request`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id -> TmdbResult.Success(details(id, seasons = emptyList())) }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 13)
        advanceUntilIdle()

        assertTrue(repo.seasonDetailsCalls.isEmpty())
        assertNull(vm.selectedSeasonNumber.value)
        assertEquals(TvSeasonUiState.None, vm.seasonUiState.value)
    }

    @Test
    fun `selecting a season calls correct tv id and season number and displays episodes`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id -> TmdbResult.Success(details(id, seasons = listOf(season(1), season(2)))) }
            seasonDetailsHandler = { tvId, seasonNumber ->
                TmdbResult.Success(
                    seasonDetails(
                        tvId,
                        seasonNumber,
                        listOf(episode(201, seasonNumber, 1, "Pilot"), episode(202, seasonNumber, 2, "Next")),
                    ),
                )
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 55)
        advanceUntilIdle()
        vm.selectSeason(2)
        advanceUntilIdle()

        assertEquals(listOf(55 to 1, 55 to 2), repo.seasonDetailsCalls)
        val state = vm.seasonUiState.value
        assertTrue(state is TvSeasonUiState.Success)
        state as TvSeasonUiState.Success
        assertEquals(2, state.seasonNumber)
        assertEquals(2, state.episodes.size)
        assertEquals("Pilot", state.episodes[0].name)
    }

    @Test
    fun `empty episode list handling`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id -> TmdbResult.Success(details(id, seasons = listOf(season(1)))) }
            seasonDetailsHandler = { tvId, seasonNumber -> TmdbResult.Success(seasonDetails(tvId, seasonNumber, emptyList())) }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 14)
        advanceUntilIdle()

        assertEquals(TvSeasonUiState.Empty(1), vm.seasonUiState.value)
    }

    @Test
    fun `season not found and other error mappings`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id -> TmdbResult.Success(details(id, seasons = listOf(season(1), season(2)))) }
            seasonDetailsHandler = { _, seasonNumber ->
                when (seasonNumber) {
                    1 -> TmdbResult.Failure(TmdbError.NotFound)
                    2 -> TmdbResult.Failure(TmdbError.Http(503))
                    else -> TmdbResult.Failure(TmdbError.Network())
                }
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 15)
        advanceUntilIdle()
        assertEquals(TvSeasonUiState.Error(1, PresentationError.NotFound), vm.seasonUiState.value)

        vm.selectSeason(2)
        advanceUntilIdle()
        assertEquals(TvSeasonUiState.Error(2, PresentationError.Http(503)), vm.seasonUiState.value)
    }

    @Test
    fun `retry season after failure preserves selected season`() = runTest(mainDispatcherRule.dispatcher) {
        var calls = 0
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id -> TmdbResult.Success(details(id, seasons = listOf(season(1)))) }
            seasonDetailsHandler = { tvId, seasonNumber ->
                calls++
                if (calls == 1) TmdbResult.Failure(TmdbError.Network())
                else TmdbResult.Success(seasonDetails(tvId, seasonNumber, listOf(episode(1, seasonNumber, 1))))
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 16)
        advanceUntilIdle()
        assertEquals(TvSeasonUiState.Error(1, PresentationError.Network), vm.seasonUiState.value)
        assertEquals(1, vm.selectedSeasonNumber.value)

        vm.retrySeason()
        advanceUntilIdle()

        assertEquals(listOf(16 to 1, 16 to 1), repo.seasonDetailsCalls)
        assertTrue(vm.seasonUiState.value is TvSeasonUiState.Success)
        assertEquals(2, calls)
    }

    @Test
    fun `duplicate concurrent season request protection for same active selection`() = runTest(mainDispatcherRule.dispatcher) {
        val gate = CompletableDeferred<TmdbResult<SeasonDetails>>()
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id -> TmdbResult.Success(details(id, seasons = listOf(season(1)))) }
            seasonDetailsHandler = { _, _ -> gate.await() }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 17)
        runCurrent()
        assertEquals(1, repo.seasonDetailsCalls.size)
        assertEquals(TvSeasonUiState.Loading(1), vm.seasonUiState.value)

        vm.retrySeason()
        vm.selectSeason(1)
        runCurrent()
        assertEquals(1, repo.seasonDetailsCalls.size)

        gate.complete(TmdbResult.Success(seasonDetails(17, 1, listOf(episode(1, 1, 1)))))
        advanceUntilIdle()
        assertTrue(vm.seasonUiState.value is TvSeasonUiState.Success)
    }

    @Test
    fun `switching seasons prevents stale results from replacing current content`() = runTest(mainDispatcherRule.dispatcher) {
        val gate1 = CompletableDeferred<TmdbResult<SeasonDetails>>()
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id -> TmdbResult.Success(details(id, seasons = listOf(season(1), season(2)))) }
            seasonDetailsHandler = { tvId, seasonNumber ->
                when (seasonNumber) {
                    1 -> gate1.await()
                    2 -> TmdbResult.Success(seasonDetails(tvId, 2, listOf(episode(201, 2, 1, "Season 2 Ep"))))
                    else -> TmdbResult.Failure(TmdbError.Network())
                }
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 18)
        runCurrent()
        assertEquals(TvSeasonUiState.Loading(1), vm.seasonUiState.value)

        vm.selectSeason(2)
        advanceUntilIdle()
        assertEquals(2, vm.selectedSeasonNumber.value)
        assertEquals(listOf(18 to 1, 18 to 2), repo.seasonDetailsCalls)
        val current = vm.seasonUiState.value
        assertTrue(current is TvSeasonUiState.Success)
        assertEquals(2, (current as TvSeasonUiState.Success).seasonNumber)

        gate1.complete(TmdbResult.Success(seasonDetails(18, 1, listOf(episode(101, 1, 1, "Season 1 Ep")))))
        advanceUntilIdle()

        val afterStale = vm.seasonUiState.value
        assertTrue(afterStale is TvSeasonUiState.Success)
        assertEquals(2, (afterStale as TvSeasonUiState.Success).seasonNumber)
        assertEquals("Season 2 Ep", afterStale.episodes.first().name)
    }

    @Test
    fun `season request cancellation is not converted into a normal error`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id -> TmdbResult.Success(details(id, seasons = listOf(season(1), season(2)))) }
            var first = true
            seasonDetailsHandler = { _, seasonNumber ->
                if (seasonNumber == 1 && first) {
                    first = false
                    throw CancellationException("cancelled")
                } else {
                    TmdbResult.Success(seasonDetails(19, seasonNumber, listOf(episode(1, seasonNumber, 1))))
                }
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 19)
        advanceUntilIdle()

        assertEquals(TvSeasonUiState.Loading(1), vm.seasonUiState.value)
        assertNull(vm.seasonUiState.value as? TvSeasonUiState.Error)
    }

    @Test
    fun `selecting an episode uses actual TMDB IDs and creates correct handoff`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id ->
                TmdbResult.Success(details(id, name = "My Show", seasons = listOf(season(1, "Season 1", 2))))
            }
            seasonDetailsHandler = { tvId, seasonNumber ->
                TmdbResult.Success(
                    seasonDetails(
                        tvId,
                        seasonNumber,
                        listOf(
                            episode(501, 1, 3, "Pilot").copy(overview = "Intro", stillPath = "/s.jpg", runtime = 45, airDate = "2024-01-01"),
                        ),
                    ),
                )
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 77)
        advanceUntilIdle()

        val loaded = (vm.seasonUiState.value as TvSeasonUiState.Success).episodes.first()
        vm.selectEpisode(loaded)

        val handoff = vm.selectedEpisodeHandoff.value
        requireNotNull(handoff)
        assertEquals(77, handoff.tvShowId)
        assertEquals(1, handoff.seasonNumber)
        assertEquals(3, handoff.episodeNumber)
        assertEquals(501, handoff.episodeId)
        assertEquals("My Show", handoff.tvShowName)
        assertEquals("Season 1", handoff.seasonDisplayName)
        assertEquals("Pilot", handoff.episodeTitle)
        assertEquals("Intro", handoff.episodeOverview)
        assertEquals("/s.jpg", handoff.episodeStillPath)
        assertEquals(45, handoff.episodeRuntimeMinutes)
        assertEquals("2024-01-01", handoff.episodeAirDate)
    }

    @Test
    fun `season 0 selection is preserved in handoff`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id -> TmdbResult.Success(details(id, seasons = listOf(season(0, "Specials", 1), season(1)))) }
            seasonDetailsHandler = { tvId, seasonNumber ->
                TmdbResult.Success(seasonDetails(tvId, seasonNumber, listOf(episode(900 + seasonNumber, seasonNumber, 1, "Special Ep"))))
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 40)
        advanceUntilIdle()
        vm.selectSeason(0)
        advanceUntilIdle()
        val ep = (vm.seasonUiState.value as TvSeasonUiState.Success).episodes.first()
        vm.selectEpisode(ep)

        val handoff = vm.selectedEpisodeHandoff.value
        requireNotNull(handoff)
        assertEquals(0, handoff.seasonNumber)
        assertEquals(900, handoff.episodeId)
        assertEquals("Specials", handoff.seasonDisplayName)
    }

    @Test
    fun `episode selection does not trigger repository or network requests`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id -> TmdbResult.Success(details(id, seasons = listOf(season(1)))) }
            seasonDetailsHandler = { tvId, seasonNumber ->
                TmdbResult.Success(seasonDetails(tvId, seasonNumber, listOf(episode(10, 1, 1), episode(11, 1, 2))))
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 5)
        advanceUntilIdle()
        val callsAfterLoad = repo.seasonDetailsCalls.size to repo.tvDetailsCalls.size

        val episodes = (vm.seasonUiState.value as TvSeasonUiState.Success).episodes
        vm.selectEpisode(episodes[0])
        vm.selectEpisode(episodes[1])
        advanceUntilIdle()

        assertEquals(callsAfterLoad, repo.seasonDetailsCalls.size to repo.tvDetailsCalls.size)
    }

    @Test
    fun `switching seasons clears previous selection and handoff`() = runTest(mainDispatcherRule.dispatcher) {
        val gate2 = CompletableDeferred<TmdbResult<SeasonDetails>>()
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id -> TmdbResult.Success(details(id, seasons = listOf(season(1), season(2)))) }
            seasonDetailsHandler = { tvId, seasonNumber ->
                when (seasonNumber) {
                    1 -> TmdbResult.Success(seasonDetails(tvId, 1, listOf(episode(101, 1, 1))))
                    2 -> gate2.await()
                    else -> TmdbResult.Failure(TmdbError.Network())
                }
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 6)
        advanceUntilIdle()
        vm.selectEpisode((vm.seasonUiState.value as TvSeasonUiState.Success).episodes.first())
        assertTrue(vm.selectedEpisodeHandoff.value != null)

        vm.selectSeason(2)
        runCurrent()
        assertEquals(TvSeasonUiState.Loading(2), vm.seasonUiState.value)
        assertNull(vm.selectedEpisodeHandoff.value)

        gate2.complete(TmdbResult.Success(seasonDetails(6, 2, listOf(episode(201, 2, 1)))))
        advanceUntilIdle()
        assertNull(vm.selectedEpisodeHandoff.value)
    }

    @Test
    fun `selecting another episode replaces previous selection`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id -> TmdbResult.Success(details(id, seasons = listOf(season(1)))) }
            seasonDetailsHandler = { tvId, seasonNumber ->
                TmdbResult.Success(seasonDetails(tvId, seasonNumber, listOf(episode(10, 1, 1, "A"), episode(11, 1, 2, "B"))))
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 7)
        advanceUntilIdle()
        val episodes = (vm.seasonUiState.value as TvSeasonUiState.Success).episodes
        vm.selectEpisode(episodes[0])
        assertEquals(10, vm.selectedEpisodeHandoff.value?.episodeId)
        vm.selectEpisode(episodes[1])
        assertEquals(11, vm.selectedEpisodeHandoff.value?.episodeId)
        assertEquals("B", vm.selectedEpisodeHandoff.value?.episodeTitle)
    }

    @Test
    fun `stale episode cannot be selected from a previous season`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id -> TmdbResult.Success(details(id, seasons = listOf(season(1), season(2)))) }
            seasonDetailsHandler = { tvId, seasonNumber ->
                when (seasonNumber) {
                    1 -> TmdbResult.Success(seasonDetails(tvId, 1, listOf(episode(101, 1, 1, "S1"))))
                    2 -> TmdbResult.Success(seasonDetails(tvId, 2, listOf(episode(201, 2, 1, "S2"))))
                    else -> TmdbResult.Failure(TmdbError.Network())
                }
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 8)
        advanceUntilIdle()
        val season1Episodes = (vm.seasonUiState.value as TvSeasonUiState.Success).episodes
        vm.selectSeason(2)
        advanceUntilIdle()
        assertEquals(2, vm.selectedSeasonNumber.value)

        vm.selectEpisode(season1Episodes.first()) // from previous season, should be ignored
        assertNull(vm.selectedEpisodeHandoff.value)
    }

    @Test
    fun `invalid episode selection does not create handoff`() = runTest(mainDispatcherRule.dispatcher) {
        val repo = FakeTmdbRepository().apply {
            tvDetailsHandler = { id -> TmdbResult.Success(details(id, seasons = listOf(season(1)))) }
            seasonDetailsHandler = { tvId, seasonNumber ->
                TmdbResult.Success(
                    seasonDetails(
                        tvId,
                        seasonNumber,
                        listOf(episode(0, 1, 1, "BadId"), episode(12, 1, 0, "BadEpNum").copy(episodeNumber = null)),
                    ),
                )
            }
        }

        val vm = TvDetailsViewModel(repository = repo, tvId = 9)
        advanceUntilIdle()
        val episodes = (vm.seasonUiState.value as TvSeasonUiState.Success).episodes
        vm.selectEpisode(episodes[0])
        assertNull(vm.selectedEpisodeHandoff.value)
        vm.selectEpisode(episodes[1])
        assertNull(vm.selectedEpisodeHandoff.value)
    }

}
