package com.cineflow.app.debug.experiment

import com.cineflow.app.playback.model.PlaybackRequest

/** Redacted UI state for the debug-only WVC experiment harness. Never contains URL/header values. */
internal sealed interface DebugWvcExperimentState {
    data object Idle : DebugWvcExperimentState

    data class ItemSelected(
        val request: PlaybackRequest,
        val label: String,
    ) : DebugWvcExperimentState

    data class AwaitingResolveConfirmation(
        val request: PlaybackRequest,
        val label: String,
    ) : DebugWvcExperimentState

    data class Resolving(
        val request: PlaybackRequest,
        val label: String,
    ) : DebugWvcExperimentState

    /** Stream resolved in transient memory; URL/headers are intentionally not exposed here. */
    data class ReadyToLaunch(
        val request: PlaybackRequest,
        val label: String,
    ) : DebugWvcExperimentState

    data class Launched(
        val request: PlaybackRequest,
        val label: String,
    ) : DebugWvcExperimentState

    data class WvcNotInstalled(
        val request: PlaybackRequest,
        val label: String,
    ) : DebugWvcExperimentState

    data class LaunchFailed(
        val request: PlaybackRequest,
        val label: String,
    ) : DebugWvcExperimentState

    data class ResolutionFailed(
        val request: PlaybackRequest,
        val label: String,
    ) : DebugWvcExperimentState

    data class ResolutionCancelled(
        val request: PlaybackRequest,
        val label: String,
    ) : DebugWvcExperimentState
}
