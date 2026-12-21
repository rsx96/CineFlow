package com.cineflow.app.ui.presentation

import com.cineflow.app.data.download.DownloadError

/** Safe, path-free presentation of one explicit legacy recovery attempt. */
sealed interface RecoveryPresentation {
    data object Idle : RecoveryPresentation
    data object Running : RecoveryPresentation
    data object AlreadyCompleted : RecoveryPresentation
    data class Completed(
        val discovered: Int,
        val imported: Int,
        val skipped: Int,
        val alreadyPresent: Int,
    ) : RecoveryPresentation
    data class Failed(val message: String) : RecoveryPresentation
}

/** Safe reason codes for a rejected or failed deletion; never carries paths or exception text. */
enum class DeletionFailure {
    UNKNOWN_ID,
    ACTIVE_DOWNLOAD,
    ACTIVE_PLAYBACK,
    UNSAFE_TARGET,
    FILE_DELETION,
    REPOSITORY,
    UNEXPECTED,
}

/** Typed, path-free presentation of one explicit deletion attempt. */
sealed interface DeletionPresentation {
    data object Idle : DeletionPresentation
    data class Running(val id: String) : DeletionPresentation
    data class Success(val id: String) : DeletionPresentation
    data class Failed(val id: String, val failure: DeletionFailure) : DeletionPresentation
    data class Summary(val deleted: Int, val failed: Int) : DeletionPresentation
}

enum class DownloadsSort { RECENT, SIZE, NAME }

/** UI-safe view of one catalog record; no absolute path, URL, header, or token. */
data class DownloadsEntry(
    val id: String,
    val title: String,
    val designation: String,
    val posterPath: String?,
    val sizeLabel: String?,
    val sizeBytes: Long?,
    val completedAtMillis: Long,
    val fileName: String,
    val available: Boolean,
)

/**
 * Immutable Downloads presentation state. [entries] mirrors the repository snapshot with a
 * filesystem availability check; the repository remains the single source of truth.
 */
data class DownloadsUiState(
    val isLoading: Boolean = true,
    val entries: List<DownloadsEntry> = emptyList(),
    val error: DownloadError? = null,
    val recovery: RecoveryPresentation = RecoveryPresentation.Idle,
    val recoveryBannerDismissed: Boolean = false,
    val recoverySummaryDismissed: Boolean = false,
    val deletion: DeletionPresentation = DeletionPresentation.Idle,
    val sort: DownloadsSort = DownloadsSort.RECENT,
) {
    /** Successful, loaded but empty — distinct from loading and from failure. */
    val isEmpty: Boolean
        get() = !isLoading && error == null && entries.isEmpty()
}
