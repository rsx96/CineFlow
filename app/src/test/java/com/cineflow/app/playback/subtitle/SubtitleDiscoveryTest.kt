package com.cineflow.app.playback.subtitle

import androidx.media3.common.MimeTypes
import com.cineflow.app.playback.player.CineFlowExoPlayerFactory
import com.cineflow.app.playback.player.HlsMediaSourceProvider
import com.cineflow.app.playback.player.RoutePlaybackController
import com.cineflow.app.playback.player.RouteScopedExoPlayerSession
import com.cineflow.app.playback.player.VidcoreHlsMediaSourceFactory
import com.cineflow.app.playback.source.PlaybackSourceResolutionResult
import com.cineflow.app.playback.source.VidcoreWebViewCaptureSession
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleDiscoveryTest {

    @Test
    fun `eligibility accepts exact wyzie https url and rejects other paths`() {
        assertEquals(
            "https://vidcore.io/wyzie/abc123",
            SubtitleEligibility.eligibleWyzieUrl("https://vidcore.io/wyzie/abc123"),
        )
        assertEquals(
            "https://vidcore.io/wyzie/abc123/file.srt",
            SubtitleEligibility.eligibleWyzieUrl("https://vidcore.io/wyzie/abc123/file.srt"),
        )
        assertNull(SubtitleEligibility.eligibleWyzieUrl("http://vidcore.io/wyzie/abc123"))
        assertNull(SubtitleEligibility.eligibleWyzieUrl("https://vidcore.io/subs/abc123.srt"))
        assertNull(SubtitleEligibility.eligibleWyzieUrl("https://example.com/wyzie/abc123"))
        assertNull(SubtitleEligibility.eligibleWyzieUrl("https://vidcore.io/wyzie/"))
        assertNull(SubtitleEligibility.eligibleWyzieUrl("https://vidcore.io/wyzie"))
        assertNull(SubtitleEligibility.eligibleWyzieUrl("https://vidcore.io/other/abc123"))
        assertNull(SubtitleEligibility.eligibleWyzieUrl(null))
        assertNull(SubtitleEligibility.eligibleWyzieUrl(""))
    }

    @Test
    fun `hls pairing extracts URI with NAME or LANGUAGE from same declaration and rejects incomplete`() {
        val playlist = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",LANGUAGE="en",URI="subs/en.m3u8"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="Spanish",URI="subs/es.m3u8"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",LANGUAGE="fr",URI="subs/fr.m3u8"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",URI="subs/none.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Main",LANGUAGE="en",URI="aud/en.m3u8"
        """.trimIndent()
        val base = "https://vidcore.io/stream/master.m3u8"
        val out = SubtitleStructureExtractor.fromHlsPlaylist(playlist, base)
        assertEquals(3, out.size)
        assertTrue(out.any { it.explicitLanguage == "en" && it.url == "https://vidcore.io/stream/subs/en.m3u8" })
        assertTrue(out.any { it.explicitLanguage == "Spanish" && it.url == "https://vidcore.io/stream/subs/es.m3u8" })
        assertTrue(out.any { it.explicitLanguage == "fr" && it.url == "https://vidcore.io/stream/subs/fr.m3u8" })
        assertTrue(out.none { it.url.endsWith("none.m3u8") })
        assertTrue(out.none { it.url.contains("aud/en.m3u8") })
    }

    @Test
    fun `html track pairing uses same element label or srclang and rejects missing`() {
        val ok = SubtitleStructureExtractor.fromTrackAttributes(
            src = "https://vidcore.io/wyzie/abc",
            label = "English",
            srclang = "en",
            kind = "subtitles",
        )
        assertNotNull(ok)
        assertEquals("en", ok!!.explicitLanguage)
        val okLabelOnly = SubtitleStructureExtractor.fromTrackAttributes(
            src = "/wyzie/def",
            label = "French",
            srclang = "",
            kind = "captions",
        )
        assertNotNull(okLabelOnly)
        assertEquals("French", okLabelOnly!!.explicitLanguage)
        assertNull(SubtitleStructureExtractor.fromTrackAttributes("https://vidcore.io/wyzie/x", "", null, "subtitles"))
        assertNull(SubtitleStructureExtractor.fromTrackAttributes("", "English", "en", "subtitles"))
        assertNull(SubtitleStructureExtractor.fromTrackAttributes("https://vidcore.io/wyzie/x", "English", "en", "metadata"))
    }

    @Test
    fun `dash pairing associates BaseURL with lang or Label from same adaptation context`() {
        val mpd = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011">
              <Period>
                <AdaptationSet mimeType="text/vtt" lang="en">
                  <Label>English</Label>
                  <Representation><BaseURL>subs/en.vtt</BaseURL></Representation>
                </AdaptationSet>
                <AdaptationSet contentType="text" lang="">
                  <Label>Spanish</Label>
                  <BaseURL>subs/es.vtt</BaseURL>
                </AdaptationSet>
                <AdaptationSet mimeType="text/vtt">
                  <Representation><BaseURL>subs/none.vtt</BaseURL></Representation>
                </AdaptationSet>
                <AdaptationSet mimeType="audio/mp4" lang="en">
                  <BaseURL>audio/en.m4s</BaseURL>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val out = SubtitleStructureExtractor.fromDashMpd(mpd, "https://vidcore.io/stream/manifest.mpd")
        assertEquals(2, out.size)
        assertTrue(out.any { it.explicitLanguage == "en" && it.url.endsWith("/subs/en.vtt") })
        assertTrue(out.any { it.explicitLanguage == "Spanish" && it.url.endsWith("/subs/es.vtt") })
        assertTrue(out.none { it.url.endsWith("none.vtt") })
    }

    @Test
    fun `json pairing supports same-object fields and language-key map and rejects ambiguous and incomplete`() {
        val sameObject = """
            {"subtitles":[{"url":"https://vidcore.io/wyzie/aaa","language":"en"},{"file":"https://vidcore.io/wyzie/bbb","label":"French"}]}
        """.trimIndent()
        val out1 = SubtitleStructureExtractor.fromJsonText(sameObject, "https://vidcore.io/page", subtitleContextHint = true)
        assertEquals(2, out1.size)
        assertTrue(out1.any { it.explicitLanguage == "en" && it.url.contains("/wyzie/aaa") })
        assertTrue(out1.any { it.explicitLanguage == "French" && it.url.contains("/wyzie/bbb") })

        val langKeyMap = """{"tracks":{"subtitles":{"en":"https://vidcore.io/wyzie/ccc","es":"https://vidcore.io/wyzie/ddd"}}}"""
        val out2 = SubtitleStructureExtractor.fromJsonText(langKeyMap, "https://vidcore.io/page", subtitleContextHint = false)
        assertTrue(out2.any { it.explicitLanguage == "en" && it.url.contains("/wyzie/ccc") })
        assertTrue(out2.any { it.explicitLanguage == "es" && it.url.contains("/wyzie/ddd") })

        val ambiguous = """{"subtitle":{"url":"https://vidcore.io/wyzie/aaa","src":"https://vidcore.io/wyzie/bbb","language":"en"}}"""
        val out3 = SubtitleStructureExtractor.fromJsonText(ambiguous, "https://vidcore.io/page", subtitleContextHint = true)
        assertTrue(out3.isEmpty())

        val incomplete = """{"subtitle":{"url":"https://vidcore.io/wyzie/aaa"}}"""
        val out4 = SubtitleStructureExtractor.fromJsonText(incomplete, "https://vidcore.io/page", subtitleContextHint = true)
        assertTrue(out4.isEmpty())
    }

    @Test
    fun `language normalization maps known codes and preserves unknown explicit code`() {
        val en = SubtitleLanguage.normalize("en")
        assertNotNull(en)
        assertEquals("en", en!!.tag)
        assertTrue(en.displayLabel.contains("English", ignoreCase = true))

        val ptBr = SubtitleLanguage.normalize("pt-BR")
        assertNotNull(ptBr)
        assertEquals("pt-BR", ptBr!!.tag)

        val unknown = SubtitleLanguage.normalize("x-klingon")
        assertNotNull(unknown)
        assertEquals("x-klingon", unknown!!.tag)
        assertEquals("x-klingon", unknown.displayLabel)
        assertNull(SubtitleLanguage.normalize(""))
        assertNull(SubtitleLanguage.normalize(null))
    }

    @Test
    fun `collector deduplicates identical url-language pairs and rejects ineligible or incomplete`() {
        val c = SubtitleDiscoveryCollector()
        assertTrue(c.offer(SubtitleDiscoveryCollector.RawCandidate("https://vidcore.io/wyzie/abc", "en")))
        assertFalse(c.offer(SubtitleDiscoveryCollector.RawCandidate("https://vidcore.io/wyzie/abc", "en")))
        assertFalse(c.offer(SubtitleDiscoveryCollector.RawCandidate("https://vidcore.io/wyzie/abc", null)))
        assertFalse(c.offer(SubtitleDiscoveryCollector.RawCandidate("https://vidcore.io/subs/abc.srt", "en")))
        assertEquals(1, c.snapshot().size)
        assertTrue(c.offer(SubtitleDiscoveryCollector.RawCandidate("https://vidcore.io/wyzie/def", "en")))
        assertEquals(2, c.snapshot().size)
    }

    @Test
    fun `discovery lifecycle continues after master url capture`() {
        val immediate = mutableListOf<Runnable>()
        val postFn: (() -> Unit) -> Unit = { immediate.add(Runnable { it() }) }
        val results = mutableListOf<PlaybackSourceResolutionResult>()
        val subtitleUpdates = mutableListOf<List<ConfirmedSubtitleTrack>>()
        val session = VidcoreWebViewCaptureSession(
            pageUri = URI("https://vidcore.io/movie/1263337"),
            postToMain = postFn,
            postDelayedToMain = { _, _ -> },
            removeCallbacksFromMain = { },
            isMainThread = { true },
            onResult = { results.add(it) },
            onSubtitlesUpdated = { subtitleUpdates.add(it) },
        )

        session.offer("https://cdn.example/master.m3u8")
        while (immediate.isNotEmpty()) immediate.removeAt(0).run()
        assertEquals(1, results.size)
        assertTrue(results[0] is PlaybackSourceResolutionResult.Resolved)
        assertTrue("session should remain active for subtitle discovery after master resolve", session.isActive())

        session.onSubtitleBridgeMessage(
            """{"t":"track","u":"https://vidcore.io/wyzie/abc","sl":"en","lb":"English","k":"subtitles"}""",
        )
        while (immediate.isNotEmpty()) immediate.removeAt(0).run()
        assertTrue(subtitleUpdates.isNotEmpty())
        assertEquals(1, subtitleUpdates.last().size)

        // Raw HLS structure delivered through the bridge is paired natively.
        session.onSubtitleBridgeMessage(
            """{"t":"hls","u":"https://vidcore.io/movie/1/master.m3u8","b":"#EXTM3U\n#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"s\",NAME=\"Spanish\",LANGUAGE=\"es\",URI=\"https://vidcore.io/wyzie/def\""}""",
        )
        while (immediate.isNotEmpty()) immediate.removeAt(0).run()
        assertEquals(2, subtitleUpdates.last().size)

        // Ineligible or incomplete page data is rejected before reaching the UI.
        session.onSubtitleBridgeMessage("""{"t":"track","u":"https://vidcore.io/subs/abc.srt","sl":"en","lb":"English","k":"subtitles"}""")
        while (immediate.isNotEmpty()) immediate.removeAt(0).run()
        assertEquals(2, subtitleUpdates.last().size)

        session.cancel()
        assertEquals(1, results.size) // no disruptive terminal result after resolve
    }

    @Test
    fun `srt mime type and language label configured on subtitle tracks`() {
        val tracks = listOf(
            ConfirmedSubtitleTrack(
                url = "https://vidcore.io/wyzie/abc",
                languageTag = "en",
                displayLabel = "English",
            ),
            ConfirmedSubtitleTrack(
                url = "https://vidcore.io/wyzie/def",
                languageTag = "es",
                displayLabel = "Spanish",
            ),
        )
        val specs = VidcoreHlsMediaSourceFactory.buildSubtitleConfigSpecs(tracks)
        assertEquals(2, specs.size)
        assertEquals(MimeTypes.APPLICATION_SUBRIP, specs[0].mimeType)
        assertEquals(MimeTypes.APPLICATION_SUBRIP, specs[1].mimeType)
        assertEquals("https://vidcore.io/wyzie/abc", specs[0].url)
        assertEquals("en", specs[0].language)
        assertEquals("English", specs[0].label)
        assertEquals(tracks[0].dedupeKey, specs[0].id)
        assertEquals("es", specs[1].language)
        assertEquals("Spanish", specs[1].label)
        assertEquals(tracks[1].dedupeKey, specs[1].id)

        // No discovered tracks -> no external subtitle configuration at all.
        assertTrue(VidcoreHlsMediaSourceFactory.buildSubtitleConfigSpecs(emptyList()).isEmpty())
    }

    @Test
    fun `subtitle selection and off behavior updates controller state`() {
        val session = RouteScopedExoPlayerSession(ThrowingFactory())
        val c = RoutePlaybackController(
            playerSession = session,
            mediaSourceFactory = UnusedHlsMediaSourceProvider(),
            postToMain = { it() },
            isMainThread = { true },
            onStateChanged = { },
        )
        val tracks = listOf(
            ConfirmedSubtitleTrack("https://vidcore.io/wyzie/abc", "en", "English"),
            ConfirmedSubtitleTrack("https://vidcore.io/wyzie/def", "es", "Spanish"),
        )
        c.updateSubtitleTracks(tracks)
        assertNull(c.selectedSubtitleKey())

        c.selectSubtitle(tracks[0].dedupeKey)
        assertEquals(tracks[0].dedupeKey, c.selectedSubtitleKey())

        c.selectSubtitle(null)
        assertNull(c.selectedSubtitleKey())

        c.selectSubtitle(tracks[1].dedupeKey)
        assertEquals(tracks[1].dedupeKey, c.selectedSubtitleKey())
        c.updateSubtitleTracks(listOf(tracks[0])) // selected track removed -> Off
        assertNull(c.selectedSubtitleKey())
    }
}

private class ThrowingFactory : CineFlowExoPlayerFactory {
    override fun create(): androidx.media3.exoplayer.ExoPlayer = throw RuntimeException("no player in jvm test")
}

private class UnusedHlsMediaSourceProvider : HlsMediaSourceProvider {
    override fun createMediaSource(
        resolvedHlsUri: String,
        subtitleTracks: List<ConfirmedSubtitleTrack>,
    ): androidx.media3.exoplayer.source.MediaSource {
        throw AssertionError("mediaSourceFactory must not be used in this test")
    }
}