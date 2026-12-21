package com.cineflow.app.playback.subtitle

import android.content.Context
import androidx.media3.common.MimeTypes
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.playback.player.VidcoreHlsMediaSourceFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device verification of ordinary Media3 subtitle-source integration.
 *
 * Confirms that [VidcoreHlsMediaSourceFactory] attaches every confirmed track to the HLS media
 * item as an external SubRip configuration (with its stable id, language and label), and that no
 * subtitle configuration is attached when no tracks are confirmed. Subtitle bytes are fetched and
 * parsed by Media3 unchanged.
 */
@RunWith(AndroidJUnit4::class)
class SubtitleMedia3SourceIntegrationTest {

    @Test
    fun everyConfirmedTrackIsAttachedToTheMediaSource() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val factory = VidcoreHlsMediaSourceFactory(context)
        val tracks = listOf(
            ConfirmedSubtitleTrack("https://vidcore.io/wyzie/aaa", "tr", "Turkish"),
            ConfirmedSubtitleTrack("https://vidcore.io/wyzie/bbb", "en", "English"),
        )

        val withSubtitles = factory.createMediaSource("https://cdn.example/master.m3u8", tracks)
        val configs = withSubtitles.mediaItem.localConfiguration?.subtitleConfigurations
        assertNotNull(configs)
        assertEquals(2, configs!!.size)
        assertEquals(tracks.map { it.dedupeKey }, configs.map { it.id })
        assertEquals(
            listOf(MimeTypes.APPLICATION_SUBRIP, MimeTypes.APPLICATION_SUBRIP),
            configs.map { it.mimeType },
        )
        assertEquals(listOf("tr", "en"), configs.map { it.language })
        assertEquals(listOf("Turkish", "English"), configs.map { it.label })

        val withoutSubtitles = factory.createMediaSource("https://cdn.example/master.m3u8", emptyList())
        assertTrue(
            withoutSubtitles.mediaItem.localConfiguration?.subtitleConfigurations.isNullOrEmpty(),
        )
    }
}
