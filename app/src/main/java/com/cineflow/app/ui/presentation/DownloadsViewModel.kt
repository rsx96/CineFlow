package com.cineflow.app.ui.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cineflow.app.data.download.DownloadError
import com.cineflow.app.data.download.DownloadRepository
import com.cineflow.app.data.download.DownloadResult
import com.cineflow.app.data.download.RecoveryResult
import com.cineflow.app.domain.download.DownloadMediaType
import com.cineflow.app.domain.download.DownloadedItem
import com.cineflow.app.playback.player.LocalPlaybackRegistration
import com.cineflow.app.ui.download.ActiveDownloadQuery
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SAFE_FILE_NAME = Regex("^[A-Za-z0-9._-]+$")

/** Engine-owned format label to final extension; unknown formats produce no path. */
internal fun downloadExtension(format: String?): String? = when (format) {
    "FMP4" -> ".mp4"
    "MPEG_TS" -> ".ts"
    else -> null
}

/**
 * Resolves a recorded app-private file without scanning unrelated directories. Returns null for
 * unsafe names, unknown formats, paths outside [directory], and missing files.
 */
internal fun resolveDownloadFile(
    directory: File,
    fileName: String,
    format: String?,
    candidateName: String = fileName,
): File? {
    val extension = downloadExtension(format) ?: return null
    if (!candidateName.matches(SAFE_FILE_NAME) || ".." in candidateName) return null
    val file = File(directory, candidateName + extension)
    return try {
        val root = directory.canonicalPath + File.separator
        if (!file.canonicalPath.startsWith(root)) return null
        file.takeIf { it.exists() && it.isFile }
    } catch (_: Throwable) {
        null
    }
}

/**
 * Resolves the file to delete from a validated repository record. Unlike [resolveDownloadFile],
 * the target need not exist. `candidateName` exists for safety tests; production callers always use
 * the record's own identity and a UI-supplied name is never accepted.
 */
internal fun resolveDownloadDeletionTarget(
    directory: File,
    record: DownloadedItem,
    candidateName: String = record.fileName,
): File? {
    val extension = downloadExtension(record.format) ?: return null
    if (candidateName != record.fileName) return null
    if (!candidateName.matches(SAFE_FILE_NAME) || ".." in candidateName) return null
    val file = File(directory, candidateName + extension)
    return try {
        val root = directory.canonicalPath + File.separator
        if (!file.canonicalPath.startsWith(root)) return null
        file
    } catch (_: Throwable) {
        null
    }
}

internal fun formatDownloadSize(bytes: Long): String = when {
    bytes < 1_024L -> "$bytes B"
    bytes < 1_048_576L -> String.format(Locale.US, "%.1f KB", bytes / 1_024.0)
    bytes < 1_073_741_824L -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
    else -> String.format(Locale.US, "%.1f GB", bytes / 1_073_741_824.0)
}

/** Maps a catalog record to a UI-safe entry. Missing files are shown, not deleted or hidden. */
internal fun downloadEntryFor(record: DownloadedItem, directory: File): DownloadsEntry {
    val extension = downloadExtension(record.format)
    val file = resolveDownloadFile(directory, record.fileName, record.format)
    val title = record.title?.takeIf { it.isNotBlank() } ?: record.id
    val designation = when (record.mediaType) {
        DownloadMediaType.MOVIE -> "Movie"
        DownloadMediaType.TV_EPISODE -> "S${record.seasonNumber} E${record.episodeNumber}"
    }
    // Size is reported only from recorded metadata; no size is inferred from a test/placeholder file.
    val size = record.sizeBytes
    return DownloadsEntry(
        id = record.id,
        title = title,
        designation = designation,
        posterPath = record.posterPath?.takeIf { it.isNotBlank() },
        sizeLabel = size?.let(::formatDownloadSize),
        sizeBytes = size,
        completedAtMillis = record.completedAtMillis,
        fileName = record.fileName + (extension ?: ""),
        available = file != null,
    )
}

/** Downloads application layer; the repository is the single source of truth. */
class DownloadsViewModel(
    private val repository: DownloadRepository,
    private val directory: File,
    private val activeDownloads: ActiveDownloadQuery,
    private val playbackRegistration: LocalPlaybackRegistration,
    initialRecoveryBannerDismissed: Boolean = false,
    private val persistRecoveryBannerDismissed: (Boolean) -> Unit = {},
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        DownloadsUiState(recoveryBannerDismissed = initialRecoveryBannerDismissed),
    )
    val uiState: StateFlow<DownloadsUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var observeJob: Job? = null
    private var recoverJob: Job? = null
    private var deleteJob: Job? = null

    init {
        observeRepository()
        load()
    }

    /** Explicit load/reload entry point; no polling or automatic retry. */
    fun load() {
        if (loadJob?.isActive == true) return
        loadJob = viewModelScope.launch(mainDispatcher) {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                when (val result = repository.load()) {
                    is DownloadResult.Success -> _uiState.update { current ->
                        current.copy(
                            isLoading = false,
                            entries = sortEntries(repository.items.value.map { downloadEntryFor(it, directory) }, current.sort),
                            error = null,
                        )
                    }
                    is DownloadResult.Failure -> _uiState.update { current ->
                        current.copy(isLoading = false, error = result.error)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                _uiState.update { it.copy(isLoading = false, error = DownloadError.Storage(failure)) }
            }
        }
    }

    /** Explicit legacy recovery only; never called from init, no polling and no automatic retry. */
    fun recover() {
        if (recoverJob?.isActive == true) return
        recoverJob = viewModelScope.launch(mainDispatcher) {
            _uiState.update {
                it.copy(
                    recovery = RecoveryPresentation.Running,
                    recoverySummaryDismissed = false,
                )
            }
            try {
                val presentation = when (val result = repository.recoverLegacy(directory, ::resolveDownloadFile)) {
                    is RecoveryResult.Completed -> RecoveryPresentation.Completed(
                        discovered = result.summary.discovered,
                        imported = result.summary.imported,
                        skipped = result.summary.skipped,
                        alreadyPresent = result.summary.alreadyPresent,
                    )
                    RecoveryResult.AlreadyCompleted -> RecoveryPresentation.AlreadyCompleted
                    is RecoveryResult.Failed -> RecoveryPresentation.Failed(RECOVERY_FAILED_MESSAGE)
                }
                val autoDismissSummary =
                    presentation is RecoveryPresentation.Completed && presentation.imported > 0
                _uiState.update { current ->
                    current.copy(
                        recovery = presentation,
                        recoverySummaryDismissed = current.recoverySummaryDismissed || autoDismissSummary,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                _uiState.update { it.copy(recovery = RecoveryPresentation.Failed(RECOVERY_FAILED_MESSAGE)) }
            }
        }
    }

    /**
     * Deletes one completed download. Order: validate → active download → active playback → safe
     * target → file → record. The file step is first because the engine refuses to overwrite an
     * orphaned final file; a failed record write leaves an honest "file unavailable" record.
     */
    fun delete(id: String) {
        if (id.isBlank() || deleteJob?.isActive == true) return
        deleteJob = viewModelScope.launch(mainDispatcher) {
            _uiState.update { it.copy(deletion = DeletionPresentation.Running(id)) }
            try {
                val record = repository.items.value.firstOrNull { it.id == id }
                if (record == null) {
                    fail(id, DeletionFailure.UNKNOWN_ID)
                    return@launch
                }
                if (activeDownloads.isActive(id)) {
                    fail(id, DeletionFailure.ACTIVE_DOWNLOAD)
                    return@launch
                }
                if (playbackRegistration.isActive(id)) {
                    fail(id, DeletionFailure.ACTIVE_PLAYBACK)
                    return@launch
                }
                val target = resolveDownloadDeletionTarget(directory, record)
                if (target == null) {
                    fail(id, DeletionFailure.UNSAFE_TARGET)
                    return@launch
                }
                val fileDeleted = withContext(ioDispatcher) {
                    if (!target.exists()) true else runCatching { target.delete() }.getOrDefault(false)
                }
                if (!fileDeleted) {
                    fail(id, DeletionFailure.FILE_DELETION)
                    return@launch
                }
                when (val result = repository.remove(id)) {
                    is DownloadResult.Success ->
                        _uiState.update { it.copy(deletion = DeletionPresentation.Success(id)) }
                    is DownloadResult.Failure -> fail(id, DeletionFailure.REPOSITORY)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                fail(id, DeletionFailure.UNEXPECTED)
            }
        }
    }

    /** Clears transient deletion feedback without touching the catalog. */
    fun clearDeletion() {
        _uiState.update { it.copy(deletion = DeletionPresentation.Idle) }
    }

    fun dismissRecoveryBanner() {
        if (_uiState.value.recoveryBannerDismissed) return
        _uiState.update { it.copy(recoveryBannerDismissed = true) }
        persistRecoveryBannerDismissed(true)
    }

    /** Hides the current recovery summary without changing the persistent Idle banner preference. */
    fun dismissRecoverySummary() {
        if (_uiState.value.recoverySummaryDismissed) return
        _uiState.update { it.copy(recoverySummaryDismissed = true) }
    }

    fun setSort(sort: DownloadsSort) {
        _uiState.update { it.copy(sort = sort, entries = sortEntries(it.entries, sort)) }
    }

    fun deleteSelected(ids: Set<String>) {
        if (ids.isEmpty() || deleteJob?.isActive == true) return
        deleteJob = viewModelScope.launch(mainDispatcher) {
            var deleted = 0
            var failed = 0
            var firstFailure: DeletionFailure? = null
            for (id in ids) {
                _uiState.update { it.copy(deletion = DeletionPresentation.Running(id)) }
                val error = deleteOne(id)
                if (error == null) {
                    deleted++
                } else {
                    failed++
                    if (firstFailure == null) firstFailure = error
                }
            }
            _uiState.update {
                it.copy(
                    deletion = when {
                        failed == 0 -> DeletionPresentation.Summary(deleted = deleted, failed = 0)
                        deleted == 0 -> DeletionPresentation.Failed(ids.first(), firstFailure ?: DeletionFailure.UNEXPECTED)
                        else -> DeletionPresentation.Summary(deleted = deleted, failed = failed)
                    },
                )
            }
        }
    }

    private fun sortEntries(entries: List<DownloadsEntry>, sort: DownloadsSort): List<DownloadsEntry> =
        when (sort) {
            DownloadsSort.RECENT -> entries.sortedByDescending { it.completedAtMillis }
            DownloadsSort.SIZE -> entries.sortedByDescending { it.sizeBytes ?: -1L }
            DownloadsSort.NAME -> entries.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        }

    private suspend fun deleteOne(id: String): DeletionFailure? {
        return try {
            val record = repository.items.value.firstOrNull { it.id == id }
                ?: return DeletionFailure.UNKNOWN_ID
            if (activeDownloads.isActive(id)) return DeletionFailure.ACTIVE_DOWNLOAD
            if (playbackRegistration.isActive(id)) return DeletionFailure.ACTIVE_PLAYBACK
            val target = resolveDownloadDeletionTarget(directory, record)
                ?: return DeletionFailure.UNSAFE_TARGET
            val fileDeleted = withContext(ioDispatcher) {
                if (!target.exists()) true else runCatching { target.delete() }.getOrDefault(false)
            }
            if (!fileDeleted) return DeletionFailure.FILE_DELETION
            when (repository.remove(id)) {
                is DownloadResult.Success -> null
                is DownloadResult.Failure -> DeletionFailure.REPOSITORY
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            DeletionFailure.UNEXPECTED
        }
    }

    private fun fail(id: String, failure: DeletionFailure) {
        _uiState.update { it.copy(deletion = DeletionPresentation.Failed(id, failure)) }
    }

    private fun observeRepository() {
        if (observeJob?.isActive == true) return
        observeJob = viewModelScope.launch(mainDispatcher) {
            repository.items.collect { records ->
                _uiState.update { current ->
                    current.copy(
                        entries = sortEntries(records.map { downloadEntryFor(it, directory) }, current.sort),
                        isLoading = false,
                        error = if (records.isNotEmpty()) null else current.error,
                    )
                }
            }
        }
    }

    companion object {
        private const val RECOVERY_FAILED_MESSAGE = "Older downloads could not be searched. Try again."

        fun factory(
            repository: DownloadRepository,
            directory: File,
            activeDownloads: ActiveDownloadQuery,
            playbackRegistration: LocalPlaybackRegistration,
            initialRecoveryBannerDismissed: Boolean = false,
            persistRecoveryBannerDismissed: (Boolean) -> Unit = {},
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                DownloadsViewModel(
                    repository = repository,
                    directory = directory,
                    activeDownloads = activeDownloads,
                    playbackRegistration = playbackRegistration,
                    initialRecoveryBannerDismissed = initialRecoveryBannerDismissed,
                    persistRecoveryBannerDismissed = persistRecoveryBannerDismissed,
                ) as T
        }
    }
}
