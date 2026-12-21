package com.cineflow.app.debug.experiment

import android.app.Application
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cineflow.app.CineFlowApplication
import com.cineflow.app.data.download.DownloadRepository
import com.cineflow.app.domain.download.DownloadedItem
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Debug-only local download -> WVC handoff state machine.
 *
 * No raw filesystem path or content URI is exposed to UI/logs/persistence. Pending intent is
 * transient in-memory only and consumed by an explicit second action.
 */
internal class DebugLocalDownloadHandoffViewModel(
    private val repository: DownloadRepository,
    private val downloadsDir: File,
    private val handoffIntentBuilder: (File) -> Intent,
) : ViewModel() {

    private val _uiState = MutableStateFlow<DebugLocalDownloadHandoffState>(DebugLocalDownloadHandoffState.Idle)
    val uiState: StateFlow<DebugLocalDownloadHandoffState> = _uiState.asStateFlow()

    private val pendingIntent = AtomicReference<Intent?>(null)
    private val _handoffArmed = MutableStateFlow(false)
    /** Debug-only in-memory indicator for this process/session; not connected to production deletion logic. */
    val handoffArmed: StateFlow<Boolean> = _handoffArmed.asStateFlow()

    private var selectedRecord: DownloadedItem? = null

    fun loadCompletedRecords() {
        if (_uiState.value is DebugLocalDownloadHandoffState.Loading) return
        _uiState.value = DebugLocalDownloadHandoffState.Loading()
        viewModelScope.launch {
            runCatching { repository.load() }
                .onFailure { failure ->
                    if (failure is CancellationException) throw failure
                    _uiState.value = DebugLocalDownloadHandoffState.Failed(
                        selection = selectedRecord?.toDebugSelection(),
                        reason = "Could not load completed downloads.",
                    )
                }
                .onSuccess {
                    val records = repository.items.value.map { it.toDebugSelection() }
                    _uiState.value = DebugLocalDownloadHandoffState.RecordsLoaded(records)
                }
        }
    }

    fun selectRecord(recordId: String) {
        val record = repository.items.value.firstOrNull { it.id == recordId }
        if (record == null) {
            _uiState.value = DebugLocalDownloadHandoffState.Failed(
                selection = null,
                reason = "Selected download record was not found.",
            )
            return
        }
        clearPending()
        selectedRecord = record
        _uiState.value = DebugLocalDownloadHandoffState.Selected(record.toDebugSelection())
    }

    fun requestShareConfirmation() {
        val record = selectedRecord ?: return
        val current = _uiState.value
        if (current is DebugLocalDownloadHandoffState.Selected || current is DebugLocalDownloadHandoffState.Failed) {
            _uiState.value = DebugLocalDownloadHandoffState.AwaitingShareConfirmation(record.toDebugSelection())
        }
    }

    fun cancelShareConfirmation() {
        val record = selectedRecord ?: return
        if (_uiState.value is DebugLocalDownloadHandoffState.AwaitingShareConfirmation) {
            _uiState.value = DebugLocalDownloadHandoffState.Selected(record.toDebugSelection())
        }
    }

    fun confirmPrepareHandoff() {
        val record = selectedRecord ?: return
        if (_uiState.value !is DebugLocalDownloadHandoffState.AwaitingShareConfirmation) return
        val selection = record.toDebugSelection()
        _uiState.value = DebugLocalDownloadHandoffState.Preparing(selection)
        viewModelScope.launch {
            val result = runCatching { prepareHandoff(record) }
            result.fold(
                onSuccess = { intent ->
                    pendingIntent.set(intent)
                    _handoffArmed.value = true
                    _uiState.value = DebugLocalDownloadHandoffState.ReadyToLaunch(
                        selection = selection,
                        handoffArmed = true,
                    )
                },
                onFailure = { failure ->
                    if (failure is CancellationException) throw failure
                    clearPending()
                    _handoffArmed.value = false
                    val reason = (failure as? DebugLocalHandoffValidationException)?.reason
                        ?: "Could not prepare the local handoff."
                    _uiState.value = DebugLocalDownloadHandoffState.Failed(
                        selection = selection,
                        reason = reason,
                    )
                },
            )
        }
    }

    private fun prepareHandoff(record: DownloadedItem): Intent {
        return when (val validation = DebugLocalDownloadValidator.validate(record, downloadsDir)) {
            is DebugLocalDownloadValidation.Rejected ->
                throw DebugLocalHandoffValidationException(validation.reason)
            is DebugLocalDownloadValidation.Ready -> handoffIntentBuilder(validation.file)
        }
    }

    /** Consumes the pending intent for the explicit second action. Returns null when not ready. */
    fun consumeLaunchIntent(): Intent? = pendingIntent.getAndSet(null)

    fun onLaunchSuccess() {
        val record = selectedRecord ?: return
        _uiState.value = DebugLocalDownloadHandoffState.Launched(
            selection = record.toDebugSelection(),
            handoffArmed = _handoffArmed.value,
        )
    }

    fun onLaunchMissingApp() {
        val record = selectedRecord ?: return
        clearPending()
        _uiState.value = DebugLocalDownloadHandoffState.WvcNotInstalled(
            selection = record.toDebugSelection(),
            handoffArmed = _handoffArmed.value,
        )
    }

    fun onLaunchFailure() {
        val record = selectedRecord ?: return
        clearPending()
        _uiState.value = DebugLocalDownloadHandoffState.LaunchFailed(
            selection = record.toDebugSelection(),
            handoffArmed = _handoffArmed.value,
        )
    }

    fun reset() {
        clearPending()
        selectedRecord = null
        _handoffArmed.value = false
        _uiState.value = DebugLocalDownloadHandoffState.Idle
    }

    fun clearArmedWarning() {
        // Debug-only in-memory indicator reset. Does not affect production deletion logic.
        _handoffArmed.value = false
        val current = _uiState.value
        _uiState.value = when (current) {
            is DebugLocalDownloadHandoffState.ReadyToLaunch -> current.copy(handoffArmed = false)
            is DebugLocalDownloadHandoffState.Launched -> current.copy(handoffArmed = false)
            is DebugLocalDownloadHandoffState.WvcNotInstalled -> current.copy(handoffArmed = false)
            is DebugLocalDownloadHandoffState.LaunchFailed -> current.copy(handoffArmed = false)
            else -> current
        }
    }

    private fun clearPending() {
        pendingIntent.set(null)
    }

    companion object {
        fun factory(application: Application): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = application as CineFlowApplication
                val authority = debugLocalDownloadProviderAuthority(application.packageName)
                return DebugLocalDownloadHandoffViewModel(
                    repository = app.downloadRepository,
                    downloadsDir = File(application.filesDir, "downloads"),
                    handoffIntentBuilder = { file ->
                        val uri = FileProvider.getUriForFile(application, authority, file)
                        DebugLocalDownloadIntentFactory.buildIntent(uri)
                    },
                ) as T
            }
        }
    }
}

private class DebugLocalHandoffValidationException(val reason: String) : IllegalStateException(reason)

