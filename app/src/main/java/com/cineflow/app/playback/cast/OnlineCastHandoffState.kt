package com.cineflow.app.playback.cast

/** Redacted UI state for production online WVC handoff. Never contains URL/header values. */
internal sealed interface OnlineCastHandoffState {
    data object Idle : OnlineCastHandoffState
    data object AwaitingDisclosure : OnlineCastHandoffState
    data object Resolving : OnlineCastHandoffState
    data class ReadyToLaunch(val title: String) : OnlineCastHandoffState
    data object Launching : OnlineCastHandoffState
    data object Launched : OnlineCastHandoffState
    data object WvcNotInstalled : OnlineCastHandoffState
    data object Cancelled : OnlineCastHandoffState
    data class Failed(val reason: String) : OnlineCastHandoffState
}
