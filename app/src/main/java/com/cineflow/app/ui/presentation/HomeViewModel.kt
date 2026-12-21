package com.cineflow.app.ui.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.data.tmdb.api.TmdbTimeWindow
import com.cineflow.app.data.tmdb.repository.TmdbRepository
import com.cineflow.app.domain.model.Movie
import com.cineflow.app.domain.model.PaginatedResult
import com.cineflow.app.domain.model.TvShow
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class HomeViewModel(
    private val repository: TmdbRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var loadGeneration: Long = 0L

    init {
        refresh()
    }

    fun retry() = refresh()

    fun refresh() {
        if (loadJob?.isActive == true) return
        val generation = ++loadGeneration
        _uiState.value = HomeUiState()
        loadJob = viewModelScope.launch {
            launch {
                val result = repository.getTrendingMovies(TmdbTimeWindow.Day, page = 1)
                if (generation == loadGeneration) {
                    _uiState.update { it.copy(trendingMovies = result.toSectionState()) }
                }
            }
            launch {
                val result = repository.getPopularMovies(page = 1)
                if (generation == loadGeneration) {
                    _uiState.update { it.copy(popularMovies = result.toSectionState()) }
                }
            }
            launch {
                val result = repository.getTrendingTv(TmdbTimeWindow.Day, page = 1)
                if (generation == loadGeneration) {
                    _uiState.update { it.copy(trendingTv = result.toSectionState()) }
                }
            }
            launch {
                val result = repository.getPopularTv(page = 1)
                if (generation == loadGeneration) {
                    _uiState.update { it.copy(popularTv = result.toSectionState()) }
                }
            }
        }
    }

    companion object {
        fun factory(repository: TmdbRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(HomeViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return HomeViewModel(repository) as T
                }
            }
    }
}

private fun <T> TmdbResult<PaginatedResult<T>>.toSectionState(): HomeSectionUiState<T> = when (this) {
    is TmdbResult.Success -> {
        if (value.results.isEmpty()) HomeSectionUiState.Empty
        else HomeSectionUiState.Success(value.results)
    }
    is TmdbResult.Failure -> HomeSectionUiState.Error(error.toPresentationError())
}
