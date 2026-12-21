package com.cineflow.app.debug.experiment

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cineflow.app.CineFlowApplication
import com.cineflow.app.data.tmdb.api.TmdbResult
import com.cineflow.app.data.tmdb.repository.TmdbRepository
import com.cineflow.app.playback.model.PlaybackRequest
import com.cineflow.app.playback.model.SelectedEpisode
import com.cineflow.app.playback.model.toPlaybackRequest
import com.cineflow.app.playback.source.PlaybackSourceResolver
import com.cineflow.app.playback.source.PlaybackSourceResolutionResult
import com.cineflow.app.playback.source.VidcorePlaybackSourceResolver
import java.net.URI
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class DebugWvcExperimentViewModel(
    private val repository: TmdbRepository,
    private val resolver: PlaybackSourceResolver,
    private val intentFactory: (URI) -> Intent = DebugWvcIntentFactory::buildIntent,
) : ViewModel() {

    private val _uiState = MutableStateFlow<DebugWvcExperimentState>(DebugWvcExperimentState.Idle)
    val uiState: StateFlow<DebugWvcExperimentState> = _uiState.asStateFlow()

    private val _loadingItem = MutableStateFlow(false)
    val loadingItem: StateFlow<Boolean> = _loadingItem.asStateFlow()

    private val _itemLoadError = MutableStateFlow<String?>(null)
    val itemLoadError: StateFlow<String?> = _itemLoadError.asStateFlow()

    /** Transient sensitive value; never exposed in UI state, never logged/persisted. */
    private val pendingResolvedUri = AtomicReference<URI?>(null)
    private var resolveJob: Job? = null
    private var launchInProgress: Boolean = false

    fun clearItemLoadError() {
        _itemLoadError.value = null
    }

    fun reset() {
        resolveJob?.cancel()
        resolveJob = null
        clearTransient()
        launchInProgress = false
        _loadingItem.value = false
        _itemLoadError.value = null
        _uiState.value = DebugWvcExperimentState.Idle
    }

    fun loadMovie(movieId: Int) {
        if (movieId <= 0) {
            _itemLoadError.value = "Enter a valid movie ID."
            return
        }
        if (_loadingItem.value) return
        viewModelScope.launch {
            _loadingItem.value = true
            _itemLoadError.value = null
            try {
                when (val result = repository.getMovieDetails(movieId)) {
                    is TmdbResult.Success -> {
                        val request = com.cineflow.app.playback.model.MoviePlaybackRequest.from(result.value)
                        if (request == null) {
                            _itemLoadError.value = "Catalog item could not be loaded."
                        } else {
                            clearTransient()
                            _uiState.value = DebugWvcExperimentState.ItemSelected(
                                request = request.toPlaybackRequest(),
                                label = request.movieTitle,
                            )
                        }
                    }
                    is TmdbResult.Failure -> {
                        _itemLoadError.value = "Catalog item could not be loaded."
                    }
                }
            } finally {
                _loadingItem.value = false
            }
        }
    }

    fun loadTvEpisode(tvId: Int, seasonNumber: Int, episodeNumber: Int) {
        if (tvId <= 0 || seasonNumber < 0 || episodeNumber <= 0) {
            _itemLoadError.value = "Enter valid TV show, season, and episode numbers."
            return
        }
        if (_loadingItem.value) return
        viewModelScope.launch {
            _loadingItem.value = true
            _itemLoadError.value = null
            try {
                val showResult = repository.getTvShowDetails(tvId)
                val episodeResult = repository.getEpisodeDetails(tvId, seasonNumber, episodeNumber)
                val show = (showResult as? TmdbResult.Success)?.value
                val episode = (episodeResult as? TmdbResult.Success)?.value
                if (show == null || episode == null) {
                    _itemLoadError.value = "Catalog item could not be loaded."
                    return@launch
                }
                val seasonName = show.seasons.firstOrNull { it.seasonNumber == seasonNumber }?.name
                val selected = SelectedEpisode.from(
                    show = show,
                    contextSeasonNumber = seasonNumber,
                    episode = episode,
                    seasonDisplayName = seasonName,
                )
                if (selected == null) {
                    _itemLoadError.value = "Catalog item could not be loaded."
                } else {
                    clearTransient()
                    val label = "${selected.tvShowName} S${selected.seasonNumber}E${selected.episodeNumber} - ${selected.episodeTitle}"
                    _uiState.value = DebugWvcExperimentState.ItemSelected(
                        request = selected.toPlaybackRequest(),
                        label = label,
                    )
                }
            } finally {
                _loadingItem.value = false
            }
        }
    }

    fun requestResolveConfirmation() {
        val current = _uiState.value
        if (current is DebugWvcExperimentState.ItemSelected) {
            _uiState.value = DebugWvcExperimentState.AwaitingResolveConfirmation(current.request, current.label)
        }
    }

    fun cancelResolveConfirmation() {
        val current = _uiState.value
        if (current is DebugWvcExperimentState.AwaitingResolveConfirmation) {
            _uiState.value = DebugWvcExperimentState.ItemSelected(current.request, current.label)
        }
    }

    fun confirmResolve() {
        val current = _uiState.value
        if (current !is DebugWvcExperimentState.AwaitingResolveConfirmation) return
        if (resolveJob?.isActive == true) return
        clearTransient()
        val request = current.request
        val label = current.label
        _uiState.value = DebugWvcExperimentState.Resolving(request, label)
        resolveJob = viewModelScope.launch {
            val result = try {
                resolver.resolve(request)
            } catch (_: Throwable) {
                PlaybackSourceResolutionResult.Failed(
                    com.cineflow.app.playback.source.PlaybackResolutionError.SourceCaptureFailed,
                )
            }
            if (_uiState.value !is DebugWvcExperimentState.Resolving) {
                return@launch
            }
            when (result) {
                is PlaybackSourceResolutionResult.Resolved -> {
                    pendingResolvedUri.set(result.sourceUri)
                    _uiState.value = DebugWvcExperimentState.ReadyToLaunch(request, label)
                }
                is PlaybackSourceResolutionResult.Failed -> {
                    clearTransient()
                    _uiState.value = DebugWvcExperimentState.ResolutionFailed(request, label)
                }
                PlaybackSourceResolutionResult.Cancelled -> {
                    clearTransient()
                    _uiState.value = DebugWvcExperimentState.ResolutionCancelled(request, label)
                }
            }
        }
    }

    /**
     * Second explicit action. Returns an Intent only when state is ReadyToLaunch and a transient
     * URI exists. Intent contains sensitive data; caller must not log/persist it.
     */
    fun consumeLaunchIntent(): Intent? {
        val current = _uiState.value
        if (current !is DebugWvcExperimentState.ReadyToLaunch) return null
        if (launchInProgress) return null
        val uri = pendingResolvedUri.get() ?: return null
        launchInProgress = true
        return try {
            intentFactory(uri)
        } catch (_: Throwable) {
            launchInProgress = false
            clearTransient()
            _uiState.value = DebugWvcExperimentState.LaunchFailed(current.request, current.label)
            null
        }
    }

    fun onLaunchSuccess(request: PlaybackRequest, label: String) {
        clearTransient()
        launchInProgress = false
        _uiState.value = DebugWvcExperimentState.Launched(request, label)
    }

    fun onLaunchMissingApp(request: PlaybackRequest, label: String) {
        clearTransient()
        launchInProgress = false
        _uiState.value = DebugWvcExperimentState.WvcNotInstalled(request, label)
    }

    fun onLaunchFailure(request: PlaybackRequest, label: String) {
        clearTransient()
        launchInProgress = false
        _uiState.value = DebugWvcExperimentState.LaunchFailed(request, label)
    }

    private fun clearTransient() {
        pendingResolvedUri.set(null)
    }

    override fun onCleared() {
        resolveJob?.cancel()
        resolveJob = null
        clearTransient()
        launchInProgress = false
        super.onCleared()
    }

    companion object {
        fun factory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(DebugWvcExperimentViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    val app = application as CineFlowApplication
                    return DebugWvcExperimentViewModel(
                        repository = app.tmdbRepository,
                        resolver = VidcorePlaybackSourceResolver(application.applicationContext),
                    ) as T
                }
            }
    }
}
