package com.cineflow.app.ui.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cineflow.app.data.tmdb.api.TmdbError
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.data.tmdb.repository.TmdbRepository
import com.cineflow.app.domain.model.Episode
import com.cineflow.app.domain.model.Season
import com.cineflow.app.domain.model.TvShowDetails
import com.cineflow.app.playback.model.SelectedEpisode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class TvDetailsViewModel(
    private val repository: TmdbRepository,
    private val tvId: Int,
) : ViewModel() {

    private val _uiState = MutableStateFlow<TvDetailsUiState>(TvDetailsUiState.Loading(tvId))
    val uiState: StateFlow<TvDetailsUiState> = _uiState.asStateFlow()

    private val _selectedSeasonNumber = MutableStateFlow<Int?>(null)
    val selectedSeasonNumber: StateFlow<Int?> = _selectedSeasonNumber.asStateFlow()

    private val _seasonUiState = MutableStateFlow<TvSeasonUiState>(TvSeasonUiState.None)
    val seasonUiState: StateFlow<TvSeasonUiState> = _seasonUiState.asStateFlow()

    private val _selectedEpisodeHandoff = MutableStateFlow<SelectedEpisode?>(null)
    val selectedEpisodeHandoff: StateFlow<SelectedEpisode?> = _selectedEpisodeHandoff.asStateFlow()

    private var loadJob: Job? = null
    private var seasonLoadJob: Job? = null
    private var seasonRequestGeneration: Long = 0L

    init {
        load()
    }

    fun retry() {
        load()
    }

    fun selectSeason(seasonNumber: Int) {
        val details = (uiState.value as? TvDetailsUiState.Success)?.details ?: return
        if (!isSelectableProvidedSeason(details.seasons, seasonNumber)) return
        if (_selectedSeasonNumber.value == seasonNumber && seasonLoadJob?.isActive == true) return
        loadSeason(seasonNumber)
    }

    fun retrySeason() {
        val seasonNumber = _selectedSeasonNumber.value ?: return
        if (seasonLoadJob?.isActive == true) return
        loadSeason(seasonNumber)
    }

    fun selectEpisode(episode: Episode) {
        val showState = _uiState.value as? TvDetailsUiState.Success ?: return
        val seasonNumber = _selectedSeasonNumber.value ?: return
        val seasonState = _seasonUiState.value as? TvSeasonUiState.Success ?: return
        if (seasonState.seasonNumber != seasonNumber) return
        val belongsToDisplayedSeason = seasonState.episodes.any { displayed ->
            if (episode.id > 0 && displayed.id > 0) {
                displayed.id == episode.id
            } else {
                displayed === episode || displayed == episode
            }
        }
        if (!belongsToDisplayedSeason) return

        val seasonName = showState.details.seasons.firstOrNull { it.seasonNumber == seasonNumber }
            ?.let(::seasonDisplayName)
        _selectedEpisodeHandoff.value = SelectedEpisode.from(
            show = showState.details,
            contextSeasonNumber = seasonNumber,
            episode = episode,
            seasonDisplayName = seasonName,
        )
    }

    private fun load() {
        if (tvId <= 0) {
            loadJob = null
            clearSeasonState()
            _uiState.value = TvDetailsUiState.NotFound(tvId)
            return
        }
        if (loadJob?.isActive == true) return

        seasonLoadJob?.cancel()
        seasonLoadJob = null
        seasonRequestGeneration++
        clearSeasonState()
        _uiState.value = TvDetailsUiState.Loading(tvId)
        loadJob = viewModelScope.launch {
            try {
                when (val result = repository.getTvShowDetails(tvId)) {
                    is TmdbResult.Success -> {
                        _uiState.value = TvDetailsUiState.Success(
                            tvId = tvId,
                            details = result.value,
                        )
                        onShowDetailsLoaded(result.value)
                    }

                    is TmdbResult.Failure -> {
                        clearSeasonState()
                        _uiState.value = when (result.error) {
                            TmdbError.NotFound -> TvDetailsUiState.NotFound(tvId)
                            else -> TvDetailsUiState.Error(
                                tvId = tvId,
                                error = result.error.toPresentationError(),
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    private fun onShowDetailsLoaded(details: TvShowDetails) {
        val defaultSeason = selectDefaultSeasonNumber(details.seasons)
        if (defaultSeason == null) {
            clearSeasonState()
            return
        }
        loadSeason(defaultSeason)
    }

    private fun loadSeason(seasonNumber: Int) {
        if (tvId <= 0) return
        if (seasonLoadJob?.isActive == true &&
            _selectedSeasonNumber.value == seasonNumber &&
            _seasonUiState.value is TvSeasonUiState.Loading
        ) {
            return
        }

        seasonLoadJob?.cancel()
        seasonRequestGeneration++
        val generation = seasonRequestGeneration
        _selectedSeasonNumber.value = seasonNumber
        clearEpisodeSelection()
        _seasonUiState.value = TvSeasonUiState.Loading(seasonNumber)
        seasonLoadJob = viewModelScope.launch {
            try {
                val result = repository.getSeasonDetails(tvId, seasonNumber)
                if (generation != seasonRequestGeneration || _selectedSeasonNumber.value != seasonNumber) return@launch
                _seasonUiState.value = when (result) {
                    is TmdbResult.Success -> {
                        val episodes = result.value.episodes
                        if (episodes.isEmpty()) {
                            TvSeasonUiState.Empty(seasonNumber)
                        } else {
                            TvSeasonUiState.Success(seasonNumber = seasonNumber, episodes = episodes)
                        }
                    }

                    is TmdbResult.Failure -> when (result.error) {
                        TmdbError.NotFound -> TvSeasonUiState.Error(
                            seasonNumber = seasonNumber,
                            error = PresentationError.NotFound,
                        )
                        else -> TvSeasonUiState.Error(
                            seasonNumber = seasonNumber,
                            error = result.error.toPresentationError(),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    private fun clearSeasonState() {
        _selectedSeasonNumber.value = null
        clearEpisodeSelection()
        _seasonUiState.value = TvSeasonUiState.None
    }

    private fun clearEpisodeSelection() {
        _selectedEpisodeHandoff.value = null
    }

    private fun isSelectableProvidedSeason(seasons: List<Season>, seasonNumber: Int): Boolean =
        seasons.any { it.seasonNumber == seasonNumber }

    companion object {
        fun factory(
            repository: TmdbRepository,
            tvId: Int,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(TvDetailsViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return TvDetailsViewModel(repository, tvId) as T
            }
        }
    }
}
