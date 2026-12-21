package com.cineflow.app.data.download

/** Safe counts for one explicit legacy recovery run. No filesystem paths are exposed. */
data class RecoverySummary(
    val discovered: Int,
    val imported: Int,
    val skipped: Int,
    val alreadyPresent: Int,
)

sealed interface RecoveryResult {
    data class Completed(val summary: RecoverySummary) : RecoveryResult
    data object AlreadyCompleted : RecoveryResult
    data class Failed(val error: DownloadError) : RecoveryResult
}
