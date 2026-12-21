package com.cineflow.app.ui.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.data.tmdb.repository.TmdbRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Debounce interval for typed search queries (no existing app convention; ~300 ms chosen). */
internal const val SEARCH_DEBOUNCE_MS: Long = 300L

/**
 * Search application state using the project's existing ViewModel/StateFlow conventions.
 * Only the selected category is queried; repository APIs, caching and error mapping are reused.
 */
class SearchViewModel(
    private val repository: TmdbRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var searchGeneration: Long = 0L

    fun onQueryChange(query: String) {
        _uiState.update { it.copy(query = query) }
        startSearch(debounceMs = SEARCH_DEBOUNCE_MS)
    }

    fun selectCategory(category: SearchCategory) {
        if (_uiState.value.category == category) return
        _uiState.update { it.copy(category = category) }
        // Explicit category change is not typing: search immediately with the current query.
        startSearch(debounceMs = 0L)
    }

    private fun startSearch(debounceMs: Long) {
        searchJob?.cancel()
        val generation = ++searchGeneration
        val query = _uiState.value.query.trim()

        // Obsolete results are cleared for every new query/category. A blank query also clears
        // loading/error state and never reaches the repository.
        _uiState.update {
            it.copy(
                movieResults = emptyList(),
                tvResults = emptyList(),
                isLoading = false,
                error = null,
                hasSearched = false,
                movieCurrentPage = 0,
                movieTotalPages = 0,
                tvCurrentPage = 0,
                tvTotalPages = 0,
            )
        }
        if (query.isEmpty()) return

        searchJob = viewModelScope.launch {
            try {
                if (debounceMs > 0L) delay(debounceMs)
                if (generation != searchGeneration) return@launch

                _uiState.update { it.copy(isLoading = true, error = null) }
                val category = _uiState.value.category

                // Each branch keeps its result type intact so page.results stays List<Movie> or
                // List<TvShow>. A superseded response never overwrites newer state, even if a
                // repository implementation ignores cancellation.
                when (category) {
                    SearchCategory.Movies -> when (val result = repository.searchMovies(query, page = 1)) {
                        is TmdbResult.Success -> {
                            val page = result.value
                            _uiState.update { current ->
                                if (generation != searchGeneration) current
                                else current.copy(
                                    movieResults = page.results,
                                    movieCurrentPage = page.page,
                                    movieTotalPages = page.totalPages,
                                    isLoading = false,
                                    error = null,
                                    hasSearched = true,
                                )
                            }
                        }
                        is TmdbResult.Failure -> applyFailure(result, generation)
                    }
                    SearchCategory.TvShows -> when (val result = repository.searchTv(query, page = 1)) {
                        is TmdbResult.Success -> {
                            val page = result.value
                            _uiState.update { current ->
                                if (generation != searchGeneration) current
                                else current.copy(
                                    tvResults = page.results,
                                    tvCurrentPage = page.page,
                                    tvTotalPages = page.totalPages,
                                    isLoading = false,
                                    error = null,
                                    hasSearched = true,
                                )
                            }
                        }
                        is TmdbResult.Failure -> applyFailure(result, generation)
                    }
                }
            } catch (cancelled: CancellationException) {
                // Cancellation is control flow, never a displayed error.
                throw cancelled
            } finally {
                // A superseded job must not clear the newer query's loading flag.
                if (generation == searchGeneration) {
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    private fun applyFailure(failure: TmdbResult.Failure, generation: Long) {
        _uiState.update { current ->
            if (generation != searchGeneration) current
            else current.copy(
                isLoading = false,
                error = failure.error.toPresentationError(),
                hasSearched = true,
            )
        }
    }

    companion object {
        fun factory(repository: TmdbRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(SearchViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return SearchViewModel(repository) as T
                }
            }
    }
}
