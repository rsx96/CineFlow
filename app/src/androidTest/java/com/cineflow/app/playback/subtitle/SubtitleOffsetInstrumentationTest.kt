package com.cineflow.app.playback.subtitle

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.playback.player.VidcoreHlsMediaSourceFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Focused on-device verification of native Media3 1.12.0-beta01 subtitle offset propagation.
 *
 * Verifies that CineFlow writes the offset into the selected SubRip configuration, that it
 * survives configuration copying, and that the beta's merged HLS + sideloaded subtitle source
 * accepts an offset-only MediaItem update. Actual cue visibility timing requires a device with
 * a real subtitle resource and is not asserted here.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class SubtitleOffsetInstrumentationTest {

    private val tracks = listOf(
        ConfirmedSubtitleTrack("https://vidcore.io/wyzie/aaa", "en", "English"),
        ConfirmedSubtitleTrack("https://vidcore.io/wyzie/bbb", "tr", "Turkish"),
    )

    @Test
    fun selectedSubtitleConfigurationCarriesTheNativeOffset() {
        val offsetUs = 1_500_000L
        val item = VidcoreHlsMediaSourceFactory.buildMediaItem(
            "https://cdn.example/master.m3u8",
            tracks,
            tracks[1].dedupeKey,
            offsetUs,
        )
        val configs = item.localConfiguration!!.subtitleConfigurations
        assertEquals(2, configs.size)
        assertEquals(0L, configs[0].timeOffsetUs)
        assertEquals(offsetUs, configs[1].timeOffsetUs)
        assertEquals(tracks[1].dedupeKey, configs[1].id)
    }

    @Test
    fun offsetSurvivesSubtitleConfigurationCopy() {
        val config = VidcoreHlsMediaSourceFactory.buildSubtitleConfiguration(tracks[0], -500_000L)
        assertEquals(-500_000L, config.timeOffsetUs)
        assertEquals(-500_000L, config.buildUpon().build().timeOffsetUs)
    }

    @Test
    fun offsetOnlyMediaItemUpdateIsAcceptedByTheMergedSource() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val factory = VidcoreHlsMediaSourceFactory(context)
        val uri = "https://cdn.example/master.m3u8"
        val source = factory.createMediaSource(uri, tracks, tracks[0].dedupeKey, 0L)

        val offsetOnly = VidcoreHlsMediaSourceFactory.buildMediaItem(
            uri, tracks, tracks[0].dedupeKey, 500_000L,
        )
        assertTrue(source.canUpdateMediaItem(offsetOnly))

        val reordered = VidcoreHlsMediaSourceFactory.buildMediaItem(
            uri, tracks.reversed(), tracks[0].dedupeKey, 500_000L,
        )
        assertFalse(source.canUpdateMediaItem(reordered))
    }
}
