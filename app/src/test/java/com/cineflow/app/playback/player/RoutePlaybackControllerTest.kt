package com.cineflow.app.playback.player

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

/**
 * Focused tests for playback state/error mapping and controller guards that are verifiable in
 * plain JVM unit tests (no Android runtime / no real ExoPlayer instance).
 *
 * End-to-end HLS preparation, single real ExoPlayer acquisition, Media3 callback delivery, and
 * PlayerView binding are validated by build/device verification in this milestone.
 */
class RoutePlaybackControllerTest {

    private fun controller(
        session: RouteScopedExoPlayerSession = RouteScopedExoPlayerSession(ThrowingFactory()),
        states: MutableList<PlaybackUiState> = mutableListOf(),
        runPosted: Boolean = false,
    ): Pair<RoutePlaybackController, MutableList<PlaybackUiState>> {
        val post: ((() -> Unit) -> Unit) = if (runPosted) ({ it() }) else ({ /* drop */ })
        val c = RoutePlaybackController(
            playerSession = session,
            mediaSourceFactory = UnusedHlsMediaSourceProvider(),
            postToMain = post,
            isMainThread = { true },
            onStateChanged = { states += it },
        )
        return c to states
    }

    private class ThrowingFactory : CineFlowExoPlayerFactory {
        override fun create(): androidx.media3.exoplayer.ExoPlayer = throw RuntimeException("no player in jvm test")
    }

    /** Must not be invoked in guard/mapping tests. */
    private class UnusedHlsMediaSourceProvider : HlsMediaSourceProvider {
        override fun createMediaSource(
            resolvedHlsUri: String,
            subtitleTracks: List<com.cineflow.app.playback.subtitle.ConfirmedSubtitleTrack>,
        ): androidx.media3.exoplayer.source.MediaSource {
            throw AssertionError("mediaSourceFactory must not be used in this test")
        }
    }

    @Test
    fun `state mapping reflects actual player states`() {
        val session = RouteScopedExoPlayerSession(ThrowingFactory())
        val (c, _) = controller(session)
        assertEquals(PlaybackUiState.Buffering, c.mapPlaybackUiState(Player.STATE_BUFFERING, false, true))
        assertEquals(PlaybackUiState.Playing, c.mapPlaybackUiState(Player.STATE_READY, true, true))
        assertEquals(PlaybackUiState.Ready, c.mapPlaybackUiState(Player.STATE_READY, false, true))
        assertEquals(PlaybackUiState.Paused, c.mapPlaybackUiState(Player.STATE_READY, false, false))
        assertEquals(PlaybackUiState.Ended, c.mapPlaybackUiState(Player.STATE_ENDED, false, false))
        assertEquals(PlaybackUiState.Preparing, c.mapPlaybackUiState(Player.STATE_IDLE, false, false))
    }

    @Test
    fun `error mapping is safe and category based`() {
        val session = RouteScopedExoPlayerSession(ThrowingFactory())
        val (c, _) = controller(session)
        val network = c.safePlaybackErrorMessage(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        val manifest = c.safePlaybackErrorMessage(PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED)
        val decoder = c.safePlaybackErrorMessage(PlaybackException.ERROR_CODE_DECODING_FAILED)
        val other = c.safePlaybackErrorMessage(PlaybackException.ERROR_CODE_UNSPECIFIED)
        assertEquals("Playback failed due to a network or source error.", network)
        assertEquals("Playback failed because the media could not be read.", manifest)
        assertEquals("Playback failed because this media is not supported on this device.", decoder)
        assertEquals("Playback failed.", other)
        listOf(network, manifest, decoder, other).forEach {
            assertFalse(it.contains("http", ignoreCase = true))
            assertFalse(it.contains("vidcore", ignoreCase = true))
            assertFalse(it.contains("m3u8", ignoreCase = true))
            assertFalse(it.contains("Exception", ignoreCase = false))
        }
    }

    @Test
    fun `released controller rejects stale playback start`() {
        val session = RouteScopedExoPlayerSession(ThrowingFactory())
        val (c, _) = controller(session)
        c.release()
        c.startPlayback(URI.create("https://example.invalid/master.m3u8"))
        assertFalse(c.hasPreparedOrPreparing())
    }

    @Test
    fun `startPlayback is ignored after release even if prepared key absent`() {
        val session = RouteScopedExoPlayerSession(ThrowingFactory())
        val states = mutableListOf<PlaybackUiState>()
        val c = RoutePlaybackController(
            playerSession = session,
            mediaSourceFactory = UnusedHlsMediaSourceProvider(),
            postToMain = { it() },
            isMainThread = { true },
            onStateChanged = { states += it },
        )
        c.release()
        c.startPlayback(URI.create("https://example.invalid/a.m3u8"))
        assertTrue(states.none { it == PlaybackUiState.Preparing })
        assertFalse(c.hasPreparedOrPreparing())
    }

    @Test
    fun `duplicate start for same session does not prepare twice`() {
        // Direct executor: first call enters main block, sets Preparing, then fails acquisition
        // (no real ExoPlayer in JVM) and reports safe failure; prepared key remains set so a
        // second call is a no-op (no duplicate preparation).
        val session = RouteScopedExoPlayerSession(ThrowingFactory())
        val states = mutableListOf<PlaybackUiState>()
        val c = RoutePlaybackController(
            playerSession = session,
            mediaSourceFactory = UnusedHlsMediaSourceProvider(),
            postToMain = { it() },
            isMainThread = { true },
            onStateChanged = { states += it },
        )
        val uri = URI.create("https://example.invalid/master.m3u8")
        c.startPlayback(uri)
        val countAfterFirst = states.size
        assertTrue(c.hasPreparedOrPreparing())
        c.startPlayback(uri)
        assertEquals(countAfterFirst, states.size)
    }

    @Test
    fun `release is idempotent and safe before playback start`() {
        val session = RouteScopedExoPlayerSession(ThrowingFactory())
        val (c, _) = controller(session)
        c.release()
        c.release()
        c.release()
        assertFalse(c.hasPreparedOrPreparing())
        // Session release is idempotent (verified in RouteScopedExoPlayerSessionTest).
    }

    @Test
    fun `each playback route starts with zero offset`() {
        val (first, _) = controller(RouteScopedExoPlayerSession(ThrowingFactory()))
        val (second, _) = controller(RouteScopedExoPlayerSession(ThrowingFactory()))
        assertEquals(0L, first.currentSubtitleOffsetMs())
        assertEquals(0L, second.currentSubtitleOffsetMs())
    }

    @Test
    fun `offset is stored before a player exists and reset returns to zero`() {
        val (c, _) = controller(RouteScopedExoPlayerSession(ThrowingFactory()))
        assertTrue(c.adjustSubtitleOffset(-500L))
        assertEquals(-500L, c.currentSubtitleOffsetMs())
        assertTrue(c.resetSubtitleOffset())
        assertEquals(0L, c.currentSubtitleOffsetMs())
        assertFalse(c.resetSubtitleOffset())
    }

    @Test
    fun `controller adjustments never exceed bounds`() {
        val (c, _) = controller(RouteScopedExoPlayerSession(ThrowingFactory()))
        repeat(200) { c.adjustSubtitleOffset(500L) }
        assertEquals(60_000L, c.currentSubtitleOffsetMs())
        repeat(300) { c.adjustSubtitleOffset(-500L) }
        assertEquals(-60_000L, c.currentSubtitleOffsetMs())
    }

    @Test
    fun `switching tracks and subtitle Off preserve the session offset`() {
        val (c, _) = controller(RouteScopedExoPlayerSession(ThrowingFactory()))
        c.adjustSubtitleOffset(-1_500L)
        c.selectSubtitle("key-en")
        assertEquals(-1_500L, c.currentSubtitleOffsetMs())
        c.selectSubtitle("key-tr")
        assertEquals(-1_500L, c.currentSubtitleOffsetMs())
        c.selectSubtitle(null)
        assertEquals(-1_500L, c.currentSubtitleOffsetMs())
        c.selectSubtitle("key-en")
        assertEquals(-1_500L, c.currentSubtitleOffsetMs())
    }

    @Test
    fun `new discovery results preserve the session offset`() {
        val (c, _) = controller(RouteScopedExoPlayerSession(ThrowingFactory()))
        c.adjustSubtitleOffset(1_000L)
        c.updateSubtitleTracks(
            listOf(com.cineflow.app.playback.subtitle.ConfirmedSubtitleTrack("https://vidcore.io/wyzie/a", "en", "English")),
        )
        assertEquals(1_000L, c.currentSubtitleOffsetMs())
    }

    @Test
    fun `release clears the session offset`() {
        val (c, _) = controller(RouteScopedExoPlayerSession(ThrowingFactory()))
        c.adjustSubtitleOffset(2_000L)
        c.release()
        assertEquals(0L, c.currentSubtitleOffsetMs())
    }

    @Test
    fun `release clears selection and keeps controller terminal`() {
        val (c, _) = controller(RouteScopedExoPlayerSession(ThrowingFactory()))
        c.selectSubtitle("key-en")
        c.release()
        assertNull(c.selectedSubtitleKey())
        assertEquals(0L, c.currentSubtitleOffsetMs())
        assertFalse(c.hasPreparedOrPreparing())
        // Repeated release from another route-exit path is a no-op.
        c.release()
    }

    @Test
    fun `pause play and seek are safe after release`() {
        val (c, _) = controller(RouteScopedExoPlayerSession(ThrowingFactory()))
        c.release()
        // Background/lifecycle callbacks can still arrive briefly after teardown; they must be inert.
        c.pause()
        c.play()
        c.seekTo(1_000L)
        c.seekBy(-10_000L)
        c.adjustSubtitleOffset(500L)
        c.resetSubtitleOffset()
        assertFalse(c.hasPreparedOrPreparing())
        assertEquals(0L, c.currentSubtitleOffsetMs())
    }
}
