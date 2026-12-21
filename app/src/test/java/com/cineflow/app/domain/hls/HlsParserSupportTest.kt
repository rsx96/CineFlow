package com.cineflow.app.domain.hls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HlsParserSupportTest {

    @Test
    fun `quoted values keep commas and escaped quotes`() {
        val parsed = HlsParserSupport.parseAttributes(
            "CODECS=\"avc1,mp4a.40.2\",NAME=\"a \\\"quoted\\\" name\",BANDWIDTH=1000",
        )

        assertEquals("avc1,mp4a.40.2", parsed?.get("CODECS"))
        assertEquals("a \"quoted\" name", parsed?.get("NAME"))
        assertEquals("1000", parsed?.get("BANDWIDTH"))
    }

    @Test
    fun `malformed attribute lists are rejected rather than guessed`() {
        assertNull(HlsParserSupport.parseAttributes("BANDWIDTH=\"unterminated"))
        assertNull(HlsParserSupport.parseAttributes("BANDWIDTH"))
        assertNull(HlsParserSupport.parseAttributes("=1000"))
        assertNull(HlsParserSupport.parseAttributes("BANDWIDTH=1000 EXTRA=1"))
    }

    @Test
    fun `byte range specs parse explicit and implicit offsets`() {
        assertEquals(ByteRange(500, 100, false), HlsParserSupport.parseByteRangeSpec("500@100"))
        assertEquals(ByteRange(500, null, true), HlsParserSupport.parseByteRangeSpec("500"))
        assertNull(HlsParserSupport.parseByteRangeSpec("500@"))
        assertNull(HlsParserSupport.parseByteRangeSpec("bad"))
    }
}
