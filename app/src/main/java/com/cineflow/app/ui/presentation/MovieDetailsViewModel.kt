package com.cineflow.app.ui.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cineflow.app.data.tmdb.api.TmdbError
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.data.tmdb.repository.TmdbRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MovieDetailsViewModel(
    private val repository: TmdbRepository,
    private val movieId: Int,
) : ViewModel() {

    private val _uiState = MutableStateFlow<MovieDetailsUiState>(MovieDetailsUiState.Loading(movieId))
    val uiState: StateFlow<MovieDetailsUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        load()
    }

    fun retry() {
        load()
    }

    private fun load() {
        if (movieId <= 0) {
            loadJob = null
            _uiState.value = MovieDetailsUiState.NotFound(movieId)
            return
        }
        if (loadJob?.isActive == true) return

        _uiState.value = MovieDetailsUiState.Loading(movieId)
        loadJob = viewModelScope.launch {
            try {
                when (val result = repository.getMovieDetails(movieId)) {
                    is TmdbResult.Success -> {
                        _uiState.value = MovieDetailsUiState.Success(
                            movieId = movieId,
                            details = result.value,
                        )
                    }

                    is TmdbResult.Failure -> {
                        _uiState.value = when (result.error) {
                            TmdbError.NotFound -> MovieDetailsUiState.NotFound(movieId)
                            else -> MovieDetailsUiState.Error(
                                movieId = movieId,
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

    companion object {
        fun factory(
            repository: TmdbRepository,
            movieId: Int,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(MovieDetailsViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return MovieDetailsViewModel(repository, movieId) as T
            }
        }
    }
}
