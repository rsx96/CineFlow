package com.cineflow.app.domain.hls

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsMasterPlaylistParserTest {

    private val base = URI("https://hls.example.test/catalog/master.m3u8?sig=SYNTHETIC_TOKEN")

    @Test
    fun `multiple master variants preserve source order and quality metadata`() {
        val text = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,AVERAGE-BANDWIDTH=700000,RESOLUTION=640x360,FRAME-RATE=24.0
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,AVERAGE-BANDWIDTH=2100000,RESOLUTION=1280x720,FRAME-RATE=30.0
            mid/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
            high/index.m3u8
        """.trimIndent()

        val result = HlsMasterPlaylistParser.parse(text, base)

        assertNull(result.fatalIssue)
        assertEquals(3, result.variants.size)
        assertEquals(URI("https://hls.example.test/catalog/low/index.m3u8"), result.variants[0].uri)
        assertEquals(800_000L, result.variants[0].bandwidth)
        assertEquals(700_000L, result.variants[0].averageBandwidth)
        assertEquals(Resolution(640, 360), result.variants[0].resolution)
        assertEquals(24.0, result.variants[0].frameRate!!, 0.0001)
        assertEquals(URI("https://hls.example.test/catalog/mid/index.m3u8"), result.variants[1].uri)
        assertEquals(2_400_000L, result.variants[1].bandwidth)
        assertEquals(URI("https://hls.example.test/catalog/high/index.m3u8"), result.variants[2].uri)
        assertNull(result.variants[2].averageBandwidth)
        assertEquals(Resolution(1920, 1080), result.variants[2].resolution)
    }

    @Test
    fun `quoted codecs containing commas is preserved and following attributes parse`() {
        val text = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=1500000,CODECS="avc1.4d401f,mp4a.40.2",FRAME-RATE=23.976,RESOLUTION=1280x720
            variant.m3u8
        """.trimIndent()

        val result = HlsMasterPlaylistParser.parse(text, base)

        assertEquals(1, result.variants.size)
        assertEquals("avc1.4d401f,mp4a.40.2", result.variants[0].codecs)
        assertEquals(23.976, result.variants[0].frameRate!!, 0.0001)
        assertEquals(Resolution(1280, 720), result.variants[0].resolution)
        assertFalse(result.issues.any { it.code == IssueCode.MALFORMED_ATTRIBUTE_LIST })
    }

    @Test
    fun `relative and absolute variant urIs resolve against playlist uri`() {
        val text = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=1000000
            ./variant.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2000000
            https://cdn.example.test/absolute/index.m3u8?sig=SYNTHETIC_TOKEN
        """.trimIndent()

        val result = HlsMasterPlaylistParser.parse(text, base)

        assertEquals(URI("https://hls.example.test/catalog/variant.m3u8"), result.variants[0].uri)
        assertEquals(
            URI("https://cdn.example.test/absolute/index.m3u8?sig=SYNTHETIC_TOKEN"),
            result.variants[1].uri,
        )
    }

    @Test
    fun `rendition group references and flags are exposed`() {
        val text = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",LANGUAGE="en",DEFAULT=YES,AUTOSELECT=YES,URI="audio/en.m3u8"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="French",LANGUAGE="fr",FORCED=NO,URI="subs/fr.m3u8"
            #EXT-X-MEDIA:TYPE=CLOSED-CAPTIONS,GROUP-ID="cc",NAME="None",INSTREAM-ID="CC1"
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,AUDIO="audio",SUBTITLES="subs"
            variant.m3u8
        """.trimIndent()

        val result = HlsMasterPlaylistParser.parse(text, base)

        assertEquals("audio", result.variants[0].audioGroup)
        assertEquals("subs", result.variants[0].subtitleGroup)
        assertEquals(3, result.renditions.size)
        assertEquals(RenditionType.AUDIO, result.renditions[0].type)
        assertEquals("audio", result.renditions[0].groupId)
        assertEquals(URI("https://hls.example.test/catalog/audio/en.m3u8"), result.renditions[0].uri)
        assertTrue(result.renditions[0].isDefault)
        assertTrue(result.renditions[0].autoSelect)
        assertEquals(RenditionType.SUBTITLES, result.renditions[1].type)
        assertFalse(result.renditions[1].forced)
        assertEquals(RenditionType.CLOSED_CAPTIONS, result.renditions[2].type)
        assertNull(result.renditions[2].uri)
    }

    @Test
    fun `i frame stream inf is identified but explicitly unsupported`() {
        val text = """
            #EXTM3U
            #EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=120000,URI="iframe.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=1000000
            variant.m3u8
        """.trimIndent()

        val result = HlsMasterPlaylistParser.parse(text, base)

        assertTrue(result.hasIFrameVariants)
        assertTrue(result.issues.any { it.code == IssueCode.I_FRAME_STREAM_INF_UNSUPPORTED })
        assertEquals(1, result.variants.size)
    }

    @Test
    fun `empty and malformed master playlists produce structured errors without throwing`() {
        val empty = HlsMasterPlaylistParser.parse("#EXTM3U", base)
        assertEquals(IssueCode.EMPTY_PLAYLIST, empty.fatalIssue?.code)
        assertTrue(empty.variants.isEmpty())

        val garbage = HlsMasterPlaylistParser.parse("this is not a playlist", base)
        assertEquals(IssueCode.MISSING_EXTM3U, garbage.fatalIssue?.code)

        val missingBandwidth = HlsMasterPlaylistParser.parse(
            "#EXTM3U\n#EXT-X-STREAM-INF:RESOLUTION=1280x720\nvariant.m3u8",
            base,
        )
        assertTrue(missingBandwidth.variants.isEmpty())
        assertTrue(missingBandwidth.issues.any { it.code == IssueCode.MISSING_REQUIRED_ATTRIBUTE })

        val malformedAttributes = HlsMasterPlaylistParser.parse(
            "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=\"unterminated\nvariant.m3u8",
            base,
        )
        assertTrue(malformedAttributes.issues.any { it.code == IssueCode.MALFORMED_ATTRIBUTE_LIST })
    }

    @Test
    fun `bom and crlf input parse equivalently to lf input`() {
        val lf = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000000\nvariant.m3u8"
        val crlf = "\uFEFF#EXTM3U\r\n#EXT-X-STREAM-INF:BANDWIDTH=1000000\r\nvariant.m3u8"

        val a = HlsMasterPlaylistParser.parse(lf, base)
        val b = HlsMasterPlaylistParser.parse(crlf, base)

        assertEquals(a.variants, b.variants)
        assertNotNull(b.variants.firstOrNull())
    }
}
