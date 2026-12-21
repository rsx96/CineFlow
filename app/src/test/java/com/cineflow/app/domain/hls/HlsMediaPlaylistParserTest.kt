package com.cineflow.app.domain.hls

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsMediaPlaylistParserTest {

    private val base = URI("https://hls.example.test/catalog/media/index.m3u8?sig=SYNTHETIC_TOKEN")

    @Test
    fun `fmp4 playlist exposes initialization map and ordered segments`() {
        val text = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:0
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:5.0,first
            seg0.m4s
            #EXTINF:5.0,second
            seg1.m4s
            #EXT-X-ENDLIST
        """.trimIndent()

        val result = HlsMediaPlaylistParser.parse(text, base)

        assertNull(result.fatalIssue)
        assertEquals(URI("https://hls.example.test/catalog/media/init.mp4"), result.initializationMap?.uri)
        assertNull(result.initializationMap?.key)
        assertTrue(result.hasMediaSequence)
        assertEquals(0L, result.mediaSequence)
        assertEquals("VOD", result.playlistType)
        assertTrue(result.hasEndList)
        assertEquals(2, result.segments.size)
        assertEquals(URI("https://hls.example.test/catalog/media/seg0.m4s"), result.segments[0].uri)
        assertEquals(5.0, result.segments[0].durationSeconds!!, 0.0001)
        assertEquals("first", result.segments[0].title)
        assertEquals(1L, result.segments[1].sequenceNumber)
    }

    @Test
    fun `mpeg ts playlist has no initialization map`() {
        val text = """
            #EXTM3U
            #EXTINF:4.0,
            seg0.ts
            #EXTINF:4.0,
            seg1.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val result = HlsMediaPlaylistParser.parse(text, base)

        assertNull(result.initializationMap)
        assertEquals(2, result.segments.size)
        assertTrue(result.segments.all { it.uri.path.endsWith(".ts") })
        assertFalse(result.hasMediaSequence)
    }

    @Test
    fun `segment order is preserved regardless of lexical uri order`() {
        val text = """
            #EXTM3U
            #EXT-X-MEDIA-SEQUENCE:7
            #EXTINF:4.0,
            z.ts
            #EXTINF:4.0,
            a.ts
            #EXTINF:4.0,
            m.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val result = HlsMediaPlaylistParser.parse(text, base)

        assertEquals(listOf("z.ts", "a.ts", "m.ts"), result.segments.map { it.uri.path.substringAfterLast('/') })
        assertEquals(listOf(7L, 8L, 9L), result.segments.map { it.sequenceNumber })
    }

    @Test
    fun `explicit and implicit byte range offsets are resolved in order`() {
        val text = """
            #EXTM3U
            #EXT-X-MEDIA-SEQUENCE:10
            #EXT-X-MAP:URI="init.mp4",BYTERANGE="1200@0"
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:5000@1200
            seg0.m4s
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:4000
            seg1.m4s
            #EXT-X-ENDLIST
        """.trimIndent()

        val result = HlsMediaPlaylistParser.parse(text, base)

        assertEquals(ByteRange(1200, 0, false), result.initializationMap?.byteRange)
        assertEquals(ByteRange(5000, 1200, false), result.segments[0].byteRange)
        assertEquals(ByteRange(4000, 6200, true), result.segments[1].byteRange)
        assertFalse(result.issues.any { it.code == IssueCode.BYTE_RANGE_UNRESOLVED_OFFSET })
    }

    @Test
    fun `byte range without derivable offset is an explicit unsupported issue`() {
        val text = """
            #EXTM3U
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:5000
            seg0.m4s
            #EXT-X-ENDLIST
        """.trimIndent()

        val result = HlsMediaPlaylistParser.parse(text, base)

        assertTrue(result.issues.any { it.code == IssueCode.BYTE_RANGE_UNRESOLVED_OFFSET })
        assertEquals(5000L, result.segments[0].byteRange?.length)
        assertNull(result.segments[0].byteRange?.offset)
        assertTrue(result.segments[0].byteRange?.offsetIsImplicit == true)
    }

    @Test
    fun `aes 128 metadata is represented without key bytes`() {
        val text = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="keys/key.bin",IV=0x000102030405060708090a0b0c0d0e0f
            #EXTINF:4.0,
            seg0.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val result = HlsMediaPlaylistParser.parse(text, base)

        val key = result.segments[0].key
        assertNotNull(key)
        assertEquals(KeyMethod.AES_128, key?.method)
        assertEquals(URI("https://hls.example.test/catalog/media/keys/key.bin"), key?.uri)
        assertEquals("000102030405060708090a0b0c0d0e0f", key?.iv)
        assertNull(key?.format)
    }

    @Test
    fun `key rotation including method none is represented per segment`() {
        val text = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="k1.bin"
            #EXTINF:4.0,
            seg0.ts
            #EXT-X-KEY:METHOD=NONE
            #EXTINF:4.0,
            seg1.ts
            #EXT-X-KEY:METHOD=AES-128,URI="k2.bin"
            #EXTINF:4.0,
            seg2.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val result = HlsMediaPlaylistParser.parse(text, base)

        assertEquals(URI("https://hls.example.test/catalog/media/k1.bin"), result.segments[0].key?.uri)
        assertNull(result.segments[1].key)
        assertEquals(URI("https://hls.example.test/catalog/media/k2.bin"), result.segments[2].key?.uri)
        assertFalse(result.issues.any { it.code == IssueCode.UNSUPPORTED_KEY_METHOD })
    }

    @Test
    fun `relative key map and segment urIs resolve against media playlist`() {
        val relativeBase = URI("https://hls.example.test/a/b/playlist.m3u8")
        val text = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="../keys/key.bin"
            #EXT-X-MAP:URI="../init/init.mp4"
            #EXTINF:4.0,
            ../media/seg0.m4s
            #EXT-X-ENDLIST
        """.trimIndent()

        val result = HlsMediaPlaylistParser.parse(text, relativeBase)

        assertEquals(URI("https://hls.example.test/a/keys/key.bin"), result.segments[0].key?.uri)
        assertEquals(URI("https://hls.example.test/a/init/init.mp4"), result.initializationMap?.uri)
        assertEquals(URI("https://hls.example.test/a/media/seg0.m4s"), result.segments[0].uri)
    }

    @Test
    fun `missing extinf is reported without dropping the segment`() {
        val text = """
            #EXTM3U
            seg0.ts
            #EXTINF:4.0,
            seg1.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val result = HlsMediaPlaylistParser.parse(text, base)

        assertTrue(result.issues.any { it.code == IssueCode.MISSING_EXTINF })
        assertEquals(2, result.segments.size)
        assertNull(result.segments[0].durationSeconds)
        assertEquals(4.0, result.segments[1].durationSeconds!!, 0.0001)
    }

    @Test
    fun `malformed attribute lists and incomplete map metadata are reported`() {
        val text = """
            #EXTM3U
            #EXT-X-KEY:METHOD="unterminated
            #EXT-X-MAP:BANDWIDTH=1
            #EXTINF:4.0,
            seg0.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val result = HlsMediaPlaylistParser.parse(text, base)

        assertTrue(result.issues.any { it.code == IssueCode.MALFORMED_ATTRIBUTE_LIST })
        assertTrue(result.issues.any { it.code == IssueCode.INVALID_INITIALIZATION_MAP })
        assertNull(result.initializationMap)
        assertNull(result.segments[0].key)
    }

    @Test
    fun `unsupported encryption methods and key formats are marked explicitly`() {
        val sampleAes = HlsMediaPlaylistParser.parse(
            """
            #EXTM3U
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="k.bin"
            #EXTINF:4.0,
            seg0.ts
            #EXT-X-ENDLIST
            """.trimIndent(),
            base,
        )
        assertTrue(sampleAes.issues.any { it.code == IssueCode.UNSUPPORTED_KEY_METHOD })
        assertEquals(KeyMethod.SAMPLE_AES, sampleAes.segments[0].key?.method)

        val customFormat = HlsMediaPlaylistParser.parse(
            """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="k.bin",KEYFORMAT="com.example.drm",KEYFORMATVERSIONS="1/2"
            #EXTINF:4.0,
            seg0.ts
            #EXT-X-ENDLIST
            """.trimIndent(),
            base,
        )
        assertTrue(customFormat.issues.any { it.code == IssueCode.UNSUPPORTED_KEY_FORMAT })
        assertEquals("com.example.drm", customFormat.segments[0].key?.format)
        assertEquals(listOf(1, 2), customFormat.segments[0].key?.formatVersions)
    }

    @Test
    fun `live playlist without endlist is marked but still parsed`() {
        val text = """
            #EXTM3U
            #EXT-X-PLAYLIST-TYPE:EVENT
            #EXTINF:4.0,
            seg0.ts
            #EXTINF:4.0,
            seg1.ts
        """.trimIndent()

        val result = HlsMediaPlaylistParser.parse(text, base)

        assertFalse(result.hasEndList)
        assertEquals("EVENT", result.playlistType)
        assertEquals(2, result.segments.size)
        assertTrue(result.issues.any { it.code == IssueCode.LIVE_PLAYLIST })
    }

    @Test
    fun `empty and malformed media playlists produce structured errors without throwing`() {
        val empty = HlsMediaPlaylistParser.parse("#EXTM3U", base)
        assertEquals(IssueCode.EMPTY_PLAYLIST, empty.fatalIssue?.code)
        assertTrue(empty.segments.isEmpty())

        val garbage = HlsMediaPlaylistParser.parse("not a playlist", base)
        assertEquals(IssueCode.MISSING_EXTM3U, garbage.fatalIssue?.code)

        val invalidBase = HlsMediaPlaylistParser.parse("#EXTM3U\n#EXTINF:4.0,\nseg.ts", URI("relative.m3u8"))
        assertEquals(IssueCode.INVALID_BASE_URI, invalidBase.fatalIssue?.code)
    }

    @Test
    fun `bom and crlf media input parse equivalently to lf input`() {
        val lf = "#EXTM3U\n#EXTINF:4.0,\nseg0.ts\n#EXT-X-ENDLIST"
        val crlf = "\uFEFF#EXTM3U\r\n#EXTINF:4.0,\r\nseg0.ts\r\n#EXT-X-ENDLIST"

        val a = HlsMediaPlaylistParser.parse(lf, base)
        val b = HlsMediaPlaylistParser.parse(crlf, base)

        assertEquals(a.segments, b.segments)
        assertEquals(a.hasEndList, b.hasEndList)
    }

    @Test
    fun `segment semantics tags are reported as unsupported markers`() {
        val text = """
            #EXTM3U
            #EXTINF:4.0,
            seg0.ts
            #EXT-X-DISCONTINUITY
            #EXTINF:4.0,
            seg1.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val result = HlsMediaPlaylistParser.parse(text, base)

        assertTrue(result.issues.any { it.code == IssueCode.UNSUPPORTED_TAG })
        assertEquals(2, result.segments.size)
    }

    @Test
    fun `dangling extinf reports missing segment uri`() {
        val text = "#EXTM3U\n#EXTINF:4.0,\n#EXT-X-ENDLIST"

        val result = HlsMediaPlaylistParser.parse(text, base)

        assertTrue(result.issues.any { it.code == IssueCode.MISSING_SEGMENT_URI })
        assertTrue(result.segments.isEmpty())
    }

    @Test
    fun `malformed byte range and duplicate map are reported without reordering`() {
        val text = """
            #EXTM3U
            #EXT-X-MAP:URI="init.mp4"
            #EXT-X-MAP:URI="other.mp4"
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:bad
            seg0.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val result = HlsMediaPlaylistParser.parse(text, base)

        assertTrue(result.issues.any { it.code == IssueCode.DUPLICATE_INITIALIZATION_MAP })
        assertTrue(result.issues.any { it.code == IssueCode.INVALID_VALUE })
        assertEquals(URI("https://hls.example.test/catalog/media/init.mp4"), result.initializationMap?.uri)
        assertNull(result.segments[0].byteRange)
        assertEquals(1, result.segments.size)
    }
}
