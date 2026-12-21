package com.cineflow.app.ui.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cineflow.app.data.watchlist.WatchlistRepository
import com.cineflow.app.data.watchlist.WatchlistResult
import com.cineflow.app.domain.model.SavedContentType
import com.cineflow.app.domain.model.SavedItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Watchlist application layer. The [repository] is the single source of truth: this ViewModel
 * observes its [WatchlistRepository.items] flow once and never keeps a separate saved-items store.
 */
class WatchlistViewModel(
    private val repository: WatchlistRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(WatchlistUiState())
    val uiState: StateFlow<WatchlistUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var observeJob: Job? = null
    private var loadGeneration: Long = 0L
    private var operationGeneration: Long = 0L

    init {
        observeRepository()
        load()
    }

    /** Explicit load/reload entry point; no automatic retry is performed internally. */
    fun load() {
        if (loadJob?.isActive == true) return
        val generation = ++loadGeneration
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            when (val result = repository.load()) {
                is WatchlistResult.Success -> _uiState.update { current ->
                    if (generation != loadGeneration) current
                    else current.copy(
                        isLoading = false,
                        items = repository.items.value,
                        error = null,
                    )
                }
                is WatchlistResult.Failure -> _uiState.update { current ->
                    if (generation != loadGeneration) current
                    else current.copy(isLoading = false, error = result.error)
                }
            }
        }
    }

    fun clearOperationError() {
        _uiState.update { it.copy(operationError = null) }
    }

    suspend fun add(item: SavedItem): WatchlistResult<Unit> =
        applyOperation { repository.add(item) }

    suspend fun remove(contentType: SavedContentType, contentId: Int): WatchlistResult<Unit> =
        applyOperation { repository.remove(contentType, contentId) }

    suspend fun isSaved(contentType: SavedContentType, contentId: Int): WatchlistResult<Boolean> =
        repository.isSaved(contentType, contentId)

    suspend fun find(
        contentType: SavedContentType,
        contentId: Int,
    ): WatchlistResult<SavedItem?> = repository.find(contentType, contentId)

    /**
     * Status flow for a single saved item, for future detail screens to collect. It is derived from
     * the one observed snapshot, so it cannot disagree with the Watchlist grid.
     */
    fun savedItem(contentType: SavedContentType, contentId: Int): StateFlow<SavedItem?> {
        val key = SavedItem.key(contentType, contentId)
        return _uiState
            .map { state -> state.items.firstOrNull { it.key == key } }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(OBSERVER_STOP_TIMEOUT_MS),
                initialValue = _uiState.value.items.firstOrNull { it.key == key },
            )
    }

    private fun observeRepository() {
        if (observeJob?.isActive == true) return
        observeJob = viewModelScope.launch {
            repository.items.collect { items ->
                _uiState.update { current ->
                    current.copy(
                        items = items,
                        // Recovered data clears a previous load error; empty data never hides it.
                        error = if (items.isNotEmpty()) null else current.error,
                    )
                }
            }
        }
    }

    private suspend fun applyOperation(
        operation: suspend () -> WatchlistResult<Unit>,
    ): WatchlistResult<Unit> {
        val generation = ++operationGeneration
        val result = operation()
        _uiState.update { current ->
            if (generation != operationGeneration) current
            else current.copy(
                operationError = when (result) {
                    is WatchlistResult.Success -> null
                    is WatchlistResult.Failure -> result.error
                },
            )
        }
        return result
    }

    companion object {
        private const val OBSERVER_STOP_TIMEOUT_MS = 5_000L

        fun factory(repository: WatchlistRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(WatchlistViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return WatchlistViewModel(repository) as T
                }
            }
    }
}
