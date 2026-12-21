package com.cineflow.app.playback.subtitle

import androidx.media3.common.MimeTypes
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cineflow.app.playback.player.VidcoreHlsMediaSourceFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device verification of the Media3 subtitle wiring for M1.7.6.4.4.
 *
 * Confirms that only confirmed, eligible Wyzie entries become direct
 * `MimeTypes.APPLICATION_SUBRIP` subtitle configurations with a language and readable label,
 * and that plain playback items stay unchanged when no subtitles were discovered.
 */
@RunWith(AndroidJUnit4::class)
class SubtitleMedia3InstrumentationTest {

    private fun confirmed(url: String, language: String): ConfirmedSubtitleTrack? {
        val collector = SubtitleDiscoveryCollector()
        val accepted = collector.offer(
            SubtitleDiscoveryCollector.RawCandidate(url = url, explicitLanguage = language),
        )
        if (!accepted) return null
        return collector.snapshot().firstOrNull()
    }

    @Test
    fun eligibleWyzieTrackBecomesDirectSrtConfiguration() {
        val track = confirmed(
            url = "https://vidcore.io/wyzie/opaque-identifier",
            language = "tr",
        )
        assertNotNull("eligible Wyzie track must be confirmed", track)

        val specs = VidcoreHlsMediaSourceFactory.buildSubtitleConfigSpecs(listOf(track!!))
        assertEquals(1, specs.size)
        assertEquals(MimeTypes.APPLICATION_SUBRIP, specs[0].mimeType)
        assertEquals("tr", specs[0].language)
        assertEquals("Turkish", specs[0].label)
        assertEquals(track.dedupeKey, specs[0].id)

        val item = VidcoreHlsMediaSourceFactory.buildMediaItem("https://cdn.example/master.m3u8", listOf(track))
        val configs = item.localConfiguration?.subtitleConfigurations
        assertNotNull(configs)
        assertEquals(1, configs!!.size)
        assertEquals(MimeTypes.APPLICATION_SUBRIP, configs[0].mimeType)
        assertEquals("tr", configs[0].language)
        assertEquals("Turkish", configs[0].label)
        assertEquals(track.dedupeKey, configs[0].id)
    }

    @Test
    fun ineligibleAndIncompleteEntriesNeverReachMedia3() {
        val collector = SubtitleDiscoveryCollector()
        val rejected = listOf(
            SubtitleDiscoveryCollector.RawCandidate("https://vidcore.io/subs/abc.srt", "en"),
            SubtitleDiscoveryCollector.RawCandidate("https://example.com/wyzie/abc", "en"),
            SubtitleDiscoveryCollector.RawCandidate("https://vidcore.io/wyzie/abc", null),
            SubtitleDiscoveryCollector.RawCandidate(null, "en"),
            SubtitleDiscoveryCollector.RawCandidate("", "en"),
        )
        rejected.forEach { assertTrue("must reject $it", !collector.offer(it)) }
        assertTrue(collector.snapshot().isEmpty())
        assertTrue(VidcoreHlsMediaSourceFactory.buildSubtitleConfigSpecs(emptyList()).isEmpty())

        val plainItem = VidcoreHlsMediaSourceFactory.buildMediaItem("https://cdn.example/master.m3u8")
        assertTrue(
            plainItem.localConfiguration?.subtitleConfigurations.isNullOrEmpty(),
        )
    }

    @Test
    fun duplicateUrlLanguagePairsCollapseToOneConfiguration() {
        val collector = SubtitleDiscoveryCollector()
        val first = collector.offer(
            SubtitleDiscoveryCollector.RawCandidate("https://vidcore.io/wyzie/dup", "en"),
        )
        val second = collector.offer(
            SubtitleDiscoveryCollector.RawCandidate("https://vidcore.io/wyzie/dup", "EN"),
        )
        assertTrue(first)
        assertTrue("identical URL-language pair must be de-duplicated", !second)
        val tracks = collector.snapshot()
        assertEquals(1, tracks.size)
        assertEquals(1, VidcoreHlsMediaSourceFactory.buildSubtitleConfigSpecs(tracks).size)
    }
}
