package com.cineflow.app.ui.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.data.tmdb.repository.TmdbRepository
import com.cineflow.app.domain.model.Movie
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MoviesViewModel(
    private val repository: TmdbRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(MoviesUiState())
    val uiState: StateFlow<MoviesUiState> = _uiState.asStateFlow()

    private var genresJob: Job? = null
    private var contentJob: Job? = null
    private var contentGeneration: Long = 0L
    private var loadingPage: Int? = null

    init {
        loadGenres()
        loadInitialContent()
    }

    fun retry() {
        if (_uiState.value.genres.isEmpty()) {
            loadGenres(force = true)
        }
        loadInitialContent(force = true)
    }

    fun selectGenre(genreId: Int?) {
        if (_uiState.value.selectedGenreId == genreId && _uiState.value.error == null &&
            (_uiState.value.items.isNotEmpty() || _uiState.value.isEmpty || _uiState.value.isInitialLoading)
        ) {
            // No-op for same selection when content is already valid/loading for it.
            if (_uiState.value.selectedGenreId == genreId && !_uiState.value.isInitialLoading && _uiState.value.items.isEmpty() && !_uiState.value.isEmpty && _uiState.value.error == null) {
                loadInitialContent(force = true)
            }
            return
        }
        _uiState.update { it.copy(selectedGenreId = genreId) }
        loadInitialContent(force = true)
    }

    fun loadNextPage() {
        val state = _uiState.value
        if (!state.canLoadMore) return
        val nextPage = state.currentPage + 1
        if (loadingPage == nextPage) return
        val generation = contentGeneration
        val genreId = state.selectedGenreId
        loadingPage = nextPage
        _uiState.update { it.copy(isLoadingMore = true, appendError = null) }
        viewModelScope.launch {
            try {
                val result = repository.discoverMovies(page = nextPage, genreId = genreId)
                if (generation != contentGeneration || genreId != _uiState.value.selectedGenreId) return@launch
                when (result) {
                    is TmdbResult.Success -> {
                        val page = result.value
                        _uiState.update { current ->
                            if (generation != contentGeneration || genreId != current.selectedGenreId) current
                            else current.copy(
                                items = current.items + page.results,
                                isEmpty = (current.items + page.results).isEmpty(),
                                isLoadingMore = false,
                                appendError = null,
                                currentPage = page.page,
                                totalPages = page.totalPages,
                            )
                        }
                    }
                    is TmdbResult.Failure -> {
                        _uiState.update { current ->
                            if (generation != contentGeneration || genreId != current.selectedGenreId) current
                            else current.copy(
                                isLoadingMore = false,
                                appendError = result.error.toPresentationError(),
                            )
                        }
                    }
                }
            } finally {
                if (loadingPage == nextPage) loadingPage = null
            }
        }
    }

    fun retryAppend() {
        val state = _uiState.value
        if (state.appendError == null || state.isLoadingMore) return
        _uiState.update { it.copy(appendError = null) }
        loadNextPage()
    }

    private fun loadGenres(force: Boolean = false) {
        if (!force && _uiState.value.genres.isNotEmpty()) return
        if (genresJob?.isActive == true) return
        genresJob = viewModelScope.launch {
            when (val result = repository.getMovieGenres()) {
                is TmdbResult.Success -> _uiState.update { it.copy(genres = result.value, genreError = null) }
                is TmdbResult.Failure -> {
                    // Genres are supporting data: record a non-blocking notice instead of an
                    // `isInitialLoading`-gated full error, so loaded catalogue content is never
                    // replaced and the failure is no longer silently hidden during initial load.
                    _uiState.update { it.copy(genreError = result.error.toPresentationError()) }
                }
            }
        }
    }

    private fun loadInitialContent(force: Boolean = false) {
        if (!force && contentJob?.isActive == true) return
        contentJob?.cancel()
        val generation = ++contentGeneration
        loadingPage = null
        val genreId = _uiState.value.selectedGenreId
        _uiState.update {
            it.copy(
                isInitialLoading = true,
                items = emptyList(),
                isEmpty = false,
                error = null,
                appendError = null,
                currentPage = 0,
                totalPages = 0,
                isLoadingMore = false,
            )
        }
        contentJob = viewModelScope.launch {
            val result = repository.discoverMovies(page = 1, genreId = genreId)
            if (generation != contentGeneration) return@launch
            when (result) {
                is TmdbResult.Success -> {
                    val page = result.value
                    _uiState.update { current ->
                        if (generation != contentGeneration) current
                        else current.copy(
                            isInitialLoading = false,
                            items = page.results,
                            isEmpty = page.results.isEmpty(),
                            error = null,
                            currentPage = page.page,
                            totalPages = page.totalPages,
                            isLoadingMore = false,
                            appendError = null,
                        )
                    }
                }
                is TmdbResult.Failure -> {
                    _uiState.update { current ->
                        if (generation != contentGeneration) current
                        else current.copy(
                            isInitialLoading = false,
                            items = emptyList(),
                            isEmpty = false,
                            error = result.error.toPresentationError(),
                            currentPage = 0,
                            totalPages = 0,
                            isLoadingMore = false,
                            appendError = null,
                        )
                    }
                }
            }
        }
    }

    companion object {
        fun factory(repository: TmdbRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(MoviesViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return MoviesViewModel(repository) as T
                }
            }
    }
}
