package com.cineflow.app.playback.player

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import com.cineflow.app.playback.subtitle.UploadedSubtitleSupport
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalPlaybackControllerTest {

    private class ThrowingFactory : CineFlowExoPlayerFactory {
        override fun create(): androidx.media3.exoplayer.ExoPlayer =
            throw RuntimeException("no player in jvm test")
    }

    private class FakeProvider : LocalSourceProvider {
        var result: LocalSourceResult = LocalSourceResult.Rejected(LocalSourceError.MISSING_FILE)
        var prepareCalls = 0

        override fun prepare(file: File?): LocalSourceResult {
            prepareCalls++
            return result
        }

        override fun create(ready: LocalSourceResult.Ready): MediaSource =
            throw AssertionError("MediaSource creation is not available in JVM tests")
    }

    private fun controller(
        provider: LocalSourceProvider = FakeProvider(),
        session: RouteScopedExoPlayerSession = RouteScopedExoPlayerSession(ThrowingFactory()),
        states: MutableList<PlaybackUiState> = mutableListOf(),
    ): Triple<LocalPlaybackController, RouteScopedExoPlayerSession, MutableList<PlaybackUiState>> {
        val c = LocalPlaybackController(
            playerSession = session,
            sourceProvider = provider,
            postToMain = { it() },
            isMainThread = { true },
            onStateChanged = { states += it },
        )
        return Triple(c, session, states)
    }

    @Test
    fun `released controller ignores local playback start`() {
        val (c, session, _) = controller()
        c.release()

        c.start(File("movie-101.mp4"))

        assertFalse(c.hasPreparedOrPreparing())
        assertFalse(session.hasActivePlayer())
    }

    @Test
    fun `invalid source reports a safe resolution failure without acquiring a player`() {
        val provider = FakeProvider()
        val (c, session, states) = controller(provider)

        c.start(File("movie-101.mp4"))

        assertTrue(states.any { it is PlaybackUiState.ResolutionFailed })
        assertEquals(
            "This download is no longer available on this device.",
            (states.first { it is PlaybackUiState.ResolutionFailed } as PlaybackUiState.ResolutionFailed).safeMessage,
        )
        assertFalse(session.hasActivePlayer())
        assertEquals(1, provider.prepareCalls)
    }

    @Test
    fun `duplicate start never prepares twice`() {
        val provider = FakeProvider()
        val (c, _, states) = controller(provider)
        val invalid = File("movie-101.mp4")

        c.start(invalid)
        val first = states.size
        c.start(invalid)

        assertEquals(first, states.size)
        assertEquals(1, provider.prepareCalls)
    }

    @Test
    fun `uploaded local subtitle is stored and selection can be cleared`() {
        val (c, _, _) = controller()
        val track = UploadedSubtitleSupport.buildTrack("content://doc/1", "movie.srt")!!

        c.updateUploadedSubtitle(track, true)
        assertEquals(track, c.currentUploadedSubtitleForTest())
        assertEquals(track.dedupeKey, c.currentSelectedSubtitleKeyForTest())

        c.updateUploadedSubtitle(track, false)
        assertEquals(track, c.currentUploadedSubtitleForTest())
        assertNull(c.currentSelectedSubtitleKeyForTest())
    }

    @Test
    fun `callbacks after release are ignored`() {
        val (c, _, states) = controller()
        c.release()

        c.handlePlaybackState(Player.STATE_READY, isPlaying = true, playWhenReady = true)
        c.handlePlayerError(PlaybackException.ERROR_CODE_DECODING_FAILED)

        assertTrue(states.isEmpty())
    }

    @Test
    fun `state and error presentation matches the streaming controller conventions`() {
        val (local, _, _) = controller()

        assertEquals(
            PlaybackUiState.Playing,
            local.handlePlaybackStateForTest(Player.STATE_READY, true, true),
        )
        assertEquals(
            "Playback failed because this media is not supported on this device.",
            local.safePlaybackMessageForTest(PlaybackException.ERROR_CODE_DECODING_FAILED),
        )
    }

    @OptIn(UnstableApi::class)
    private fun timeline(seekable: Boolean): Timeline = SinglePeriodTimeline(
        /* durationUs= */ 60_000_000L,
        /* isSeekable= */ seekable,
        /* isDynamic= */ false,
        /* useLiveConfiguration= */ false,
        /* manifest= */ null,
        /* tag= */ null,
    )

    private fun controllerWithPosts(): Pair<LocalPlaybackController, MutableList<Int>> {
        val posts = mutableListOf<Int>()
        val c = LocalPlaybackController(
            playerSession = RouteScopedExoPlayerSession(ThrowingFactory()),
            sourceProvider = FakeProvider(),
            postToMain = { posts += 1; it() },
            isMainThread = { true },
            onStateChanged = {},
        )
        return c to posts
    }

    @Test
    fun `fresh controller seekability is unknown and no seek callback is posted`() {
        val (c, posts) = controllerWithPosts()

        assertEquals(LocalSeekability.UNKNOWN, c.seekability.value)
        c.seekTo(1_000L)
        c.seekBy(10_000L)

        assertEquals(0, posts.size)
    }

    @Test
    fun `seekable timeline publishes seekable and allows seek callbacks`() {
        val (c, posts) = controllerWithPosts()

        c.handleTimelineChanged(timeline(seekable = true), 0)
        assertEquals(LocalSeekability.SEEKABLE, c.seekability.value)
        c.seekTo(1_000L)
        c.seekBy(10_000L)

        assertEquals(2, posts.size)
    }

    @Test
    fun `unseekable timeline blocks every seek callback`() {
        val (c, posts) = controllerWithPosts()

        c.handleTimelineChanged(timeline(seekable = false), 0)
        assertEquals(LocalSeekability.UNSEEKABLE, c.seekability.value)
        c.seekTo(1_000L)
        c.seekBy(10_000L)
        c.seekBy(-10_000L)

        assertEquals(0, posts.size)
    }

    @Test
    fun `replaced timeline does not leak previous seekability`() {
        val (c, _) = controllerWithPosts()

        c.handleTimelineChanged(timeline(seekable = true), 0)
        assertEquals(LocalSeekability.SEEKABLE, c.seekability.value)

        c.handleTimelineChanged(Timeline.EMPTY, 0)
        assertEquals(LocalSeekability.UNKNOWN, c.seekability.value)

        c.handleTimelineChanged(timeline(seekable = false), 0)
        assertEquals(LocalSeekability.UNSEEKABLE, c.seekability.value)
    }

    @Test
    fun `release clears seekability`() {
        val (c, _) = controllerWithPosts()
        c.handleTimelineChanged(timeline(seekable = true), 0)
        assertEquals(LocalSeekability.SEEKABLE, c.seekability.value)

        c.release()

        assertEquals(LocalSeekability.UNKNOWN, c.seekability.value)
    }

    @Test
    fun `unknown timeline after start does not enable seeks`() {
        val (c, posts) = controllerWithPosts()

        c.start(File("movie-101.mp4"))
        assertEquals(LocalSeekability.UNKNOWN, c.seekability.value)
        // start() posts a resolution-failure state on this fake provider; only count seek posts.
        posts.clear()
        c.seekTo(1_000L)
        c.seekBy(10_000L)

        assertEquals(0, posts.size)
    }
}
