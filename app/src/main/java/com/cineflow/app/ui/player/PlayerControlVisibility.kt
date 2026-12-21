package com.cineflow.app.ui.player

import com.cineflow.app.playback.player.PlaybackUiState

internal data class PlayerControlInteraction(
    val controlsVisible: Boolean,
    val interactionTick: Long,
)

/**
 * Shared, pure control-visibility policy used by both the online and local player screens.
 * It owns no state: the owning screen keeps the single `controlsVisible`/`interactionTick` pair and
 * applies the returned values. Timing (3 s auto-hide while playing) and the 200 ms fade remain in
 * the shared [PlayerSurface].
 */
internal object PlayerControlVisibilityPolicy {

    fun markInteraction(interactionTick: Long): PlayerControlInteraction =
        PlayerControlInteraction(controlsVisible = true, interactionTick = interactionTick + 1)

    fun toggleFromSurface(
        controlsVisible: Boolean,
        interactionTick: Long,
        state: PlaybackUiState,
    ): PlayerControlInteraction = when {
        hideControlsOnSurfaceTap(controlsVisible, state) ->
            PlayerControlInteraction(controlsVisible = false, interactionTick = interactionTick)
        !controlsVisible ->
            PlayerControlInteraction(controlsVisible = true, interactionTick = interactionTick + 1)
        else -> PlayerControlInteraction(controlsVisible = true, interactionTick = interactionTick)
    }

    fun revealForState(state: PlaybackUiState, controlsVisible: Boolean): Boolean =
        if (state !is PlaybackUiState.Playing) true else controlsVisible
}

/**
 * A video-surface tap hides controls only while they could auto-hide (actively playing).
 * Paused/buffering/error states must keep controls visible, so those taps are a no-op.
 */
internal fun hideControlsOnSurfaceTap(controlsVisible: Boolean, state: PlaybackUiState): Boolean =
    controlsVisible && state is PlaybackUiState.Playing

/**
 * Without a video surface there is no tap layer to stop touches reaching screens composed below
 * the player overlay (e.g. the TV episode list). In that case a full-area consuming layer is used.
 */
internal fun shouldConsumeSurfaceTouches(showSurface: Boolean, playerPresent: Boolean): Boolean =
    !showSurface || !playerPresent
