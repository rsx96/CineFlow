package com.cineflow.app.ui.player

import com.cineflow.app.playback.player.PlaybackUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerControlVisibilityPolicyTest {

    @Test
    fun `mark interaction reveals controls and increments the tick`() {
        val result = PlayerControlVisibilityPolicy.markInteraction(4L)
        assertTrue(result.controlsVisible)
        assertEquals(5L, result.interactionTick)
    }

    @Test
    fun `surface tap hides controls only while playing`() {
        val result = PlayerControlVisibilityPolicy.toggleFromSurface(true, 2L, PlaybackUiState.Playing)
        assertFalse(result.controlsVisible)
        assertEquals(2L, result.interactionTick)
    }

    @Test
    fun `surface tap never hides controls in paused or buffering states`() {
        val paused = PlayerControlVisibilityPolicy.toggleFromSurface(true, 2L, PlaybackUiState.Paused)
        val buffering = PlayerControlVisibilityPolicy.toggleFromSurface(true, 2L, PlaybackUiState.Buffering)
        assertTrue(paused.controlsVisible)
        assertTrue(buffering.controlsVisible)
        assertEquals(2L, paused.interactionTick)
        assertEquals(2L, buffering.interactionTick)
    }

    @Test
    fun `surface tap reveals hidden controls and bumps the tick`() {
        val result = PlayerControlVisibilityPolicy.toggleFromSurface(false, 2L, PlaybackUiState.Playing)
        assertTrue(result.controlsVisible)
        assertEquals(3L, result.interactionTick)
    }

    @Test
    fun `non playing states reveal controls while playing leaves them unchanged`() {
        assertTrue(PlayerControlVisibilityPolicy.revealForState(PlaybackUiState.Buffering, false))
        assertTrue(PlayerControlVisibilityPolicy.revealForState(PlaybackUiState.PlaybackFailed("safe"), false))
        assertTrue(PlayerControlVisibilityPolicy.revealForState(PlaybackUiState.Paused, false))
        assertFalse(PlayerControlVisibilityPolicy.revealForState(PlaybackUiState.Playing, false))
        assertTrue(PlayerControlVisibilityPolicy.revealForState(PlaybackUiState.Playing, true))
    }
}
