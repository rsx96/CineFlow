package com.cineflow.app.domain.playlist

import com.cineflow.app.domain.hls.ByteRange
import com.cineflow.app.domain.hls.IssueCode
import com.cineflow.app.domain.hls.KeyMethod
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsPlaylistSessionTest {

    private val masterUri = URI("https://hls.example.test/catalog/master.m3u8?sig=SYNTHETIC_TOKEN")
    private val lowUri = URI("https://cdn.example.test/low/index.m3u8?sig=SYNTHETIC_LOW")
    private val midUri = URI("https://cdn.example.test/mid/index.m3u8?sig=SYNTHETIC_MID")
    private val mediaUri = URI("https://cdn.example.test/media/index.m3u8?sig=SYNTHETIC_MEDIA")

    private class FakeCall(private val result: PlaylistTextResult) : PlaylistCall {
        var cancelled = false
        var executed = false
        override fun execute(): PlaylistTextResult {
            executed = true
            return result
        }
        override fun cancel() {
            cancelled = true
        }
    }

    private class BlockingCall : PlaylistCall {
        private val latch = CountDownLatch(1)
        var cancelled = false
        override fun execute(): PlaylistTextResult {
            latch.await()
            return PlaylistTextResult.Failure(
                PlaylistRetrievalFailure(PlaylistRetrievalError.CANCELLED),
            )
        }
        override fun cancel() {
            cancelled = true
            latch.countDown()
        }
    }

    private class FakeRetriever : PlaylistRetriever {
        val responses = linkedMapOf<String, String>()
        val requested = mutableListOf<String>()
        val calls = mutableListOf<PlaylistCall>()
        var blockingUri: String? = null
        var onNewCall: (() -> Unit)? = null
        private val blockingCall = BlockingCall()

        override fun newCall(request: PlaylistTextRequest): PlaylistCall {
            onNewCall?.invoke()
            val key = request.uri.toString()
            requested += key
            if (key == blockingUri) {
                calls += blockingCall
                return blockingCall
            }
            val text = responses[key]
            val call = if (text == null) {
                FakeCall(PlaylistTextResult.Failure(PlaylistRetrievalFailure(PlaylistRetrievalError.INVALID_REQUEST)))
            } else {
                FakeCall(PlaylistTextResult.Success(text, "application/vnd.apple.mpegurl"))
            }
            calls += call
            return call
        }
    }

    private fun sessionWith(vararg pairs: Pair<URI, String>): Pair<HlsPlaylistSession, FakeRetriever> {
        val retriever = FakeRetriever()
        pairs.forEach { retriever.responses[it.first.toString()] = it.second }
        return HlsPlaylistSession(retriever, "https://vidcore.example.test/movie/1263337") to retriever
    }

    @Test
    fun `master retrieval exposes every quality in source order without auto selection`() {
        val (session, retriever) = sessionWith(masterUri to MULTI_MASTER)

        val result = session.load(masterUri)

        val master = result as PlaylistLoadResult.Master
        assertEquals(3, master.view.options.size)
        assertEquals(lowUri, master.view.options[0].uri)
        assertEquals(midUri, master.view.options[1].uri)
        assertEquals(640, master.view.options[0].resolution?.width)
        assertEquals(800_000L, master.view.options[0].bandwidth)
        assertEquals(2_100_000L, master.view.options[1].averageBandwidth)
        assertEquals("avc1.4d401f,mp4a.40.2", master.view.options[1].codecs)
        assertEquals(30.0, master.view.options[1].frameRate ?: 0.0, 0.0001)
        assertEquals("audio-en", master.view.options[1].audioGroup)
        assertTrue(master.view.options[1].displayLines().any { it.contains("1280x720") })
        assertEquals(listOf(masterUri.toString()), retriever.requested)
    }

    @Test
    fun `explicit quality selection retrieves only the chosen variant`() {
        val (session, retriever) = sessionWith(masterUri to MULTI_MASTER, midUri to MEDIA)
        session.load(masterUri)

        val result = session.selectVariant(1)

        assertTrue(result is VariantLoadResult.Loaded)
        assertEquals(2, (result as VariantLoadResult.Loaded).playlist.segments.size)
        assertEquals(listOf(masterUri.toString(), midUri.toString()), retriever.requested)
    }

    @Test
    fun `selected variant summary reports playlist and format metadata`() {
        val (session, _) = sessionWith(masterUri to MULTI_MASTER, midUri to MEDIA)
        session.load(masterUri)

        val loaded = session.selectVariant(1) as VariantLoadResult.Loaded
        val view = loaded.view

        assertEquals("VOD", view.playlistType)
        assertFalse(view.isLive)
        assertEquals(2, view.segmentCount)
        assertEquals(8.0, view.totalDurationSeconds ?: 0.0, 0.0001)
        assertTrue(view.hasInitializationMap)
        assertFalse(view.hasByteRanges)
        assertTrue(view.containerHints.contains("fragmented MP4"))
        assertEquals(setOf(KeyMethod.AES_128), view.encryptionMethods)
        assertTrue(view.encryptionSupported)

        val parsed = loaded.playlist
        assertEquals(2, parsed.segments.size)
        assertEquals(
            listOf(
                URI("https://cdn.example.test/mid/seg0.m4s"),
                URI("https://cdn.example.test/mid/seg1.m4s"),
            ),
            parsed.segments.map { it.uri },
        )
        assertEquals(URI("https://cdn.example.test/mid/init.mp4"), parsed.initializationMap?.uri)
        assertEquals(KeyMethod.AES_128, parsed.initializationMap?.key?.method)
        assertEquals(URI("https://cdn.example.test/mid/key.bin"), parsed.segments[0].key?.uri)
        assertTrue(parsed.segments.all { it.key?.method == KeyMethod.AES_128 })
        assertEquals(0L, parsed.mediaSequence)
    }

    @Test
    fun `direct media playlist input is reported separately from a master`() {
        val (session, _) = sessionWith(mediaUri to MEDIA)

        val result = session.load(mediaUri)

        val direct = result as PlaylistLoadResult.DirectMedia
        assertEquals(2, direct.view.segmentCount)
        assertTrue(direct.view.hasInitializationMap)
        assertEquals(2, direct.playlist.segments.size)
        assertEquals(URI("https://cdn.example.test/media/seg0.m4s"), direct.playlist.segments[0].uri)
        assertEquals(URI("https://cdn.example.test/media/seg1.m4s"), direct.playlist.segments[1].uri)
        assertEquals(URI("https://cdn.example.test/media/init.mp4"), direct.playlist.initializationMap?.uri)
        assertEquals(KeyMethod.AES_128, direct.playlist.segments[0].key?.method)
        assertTrue(session.selectVariant(0) is VariantLoadResult.Failure)
    }

    @Test
    fun `live playlist is reported with its issue code`() {
        val (session, _) = sessionWith(mediaUri to LIVE_MEDIA)

        val view = (session.load(mediaUri) as PlaylistLoadResult.DirectMedia).view

        assertTrue(view.isLive)
        assertTrue(view.unsupportedFeatureCodes.contains(IssueCode.LIVE_PLAYLIST))
    }

    @Test
    fun `unsupported features are reported without being treated as ordinary content`() {
        val (session, _) = sessionWith(mediaUri to UNSUPPORTED_MEDIA)

        val direct = session.load(mediaUri) as PlaylistLoadResult.DirectMedia
        val view = direct.view

        assertFalse(view.encryptionSupported)
        assertTrue(view.encryptionMethods.contains(KeyMethod.SAMPLE_AES))
        assertTrue(view.hasByteRanges)
        assertTrue(view.unsupportedFeatureCodes.contains(IssueCode.UNSUPPORTED_KEY_METHOD))
        assertTrue(view.unsupportedFeatureCodes.contains(IssueCode.UNSUPPORTED_TAG))
        assertTrue(view.unsupportedFeatureCodes.contains(IssueCode.BYTE_RANGE_UNRESOLVED_OFFSET))

        val parsed = direct.playlist
        assertEquals(1, parsed.segments.size)
        assertEquals(KeyMethod.SAMPLE_AES, parsed.segments[0].key?.method)
        assertEquals(5000L, parsed.segments[0].byteRange?.length)
        assertEquals(null, parsed.segments[0].byteRange?.offset)
    }

    @Test
    fun `master with no usable variants reports parse issues`() {
        val (session, _) = sessionWith(masterUri to "#EXTM3U")

        val result = session.load(masterUri)

        val failure = (result as PlaylistLoadResult.Failure).failure as PlaylistLoadFailure.Parse
        assertTrue(failure.issueCodes.contains(IssueCode.EMPTY_PLAYLIST))
    }

    @Test
    fun `invalid selection indices are rejected`() {
        val (session, _) = sessionWith(masterUri to MULTI_MASTER, midUri to MEDIA)

        assertTrue(session.selectVariant(0) is VariantLoadResult.Failure)
        session.load(masterUri)
        assertTrue(session.selectVariant(99) is VariantLoadResult.Failure)
    }

    @Test
    fun `cancellation surfaces typed retrieval error`() {
        val (session, retriever) = sessionWith()
        retriever.blockingUri = masterUri.toString()
        val latch = CountDownLatch(1)
        var result: PlaylistLoadResult? = null
        val thread = Thread {
            result = session.load(masterUri)
            latch.countDown()
        }
        thread.start()
        Thread.sleep(100)
        session.cancel()

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        val failure = (result as PlaylistLoadResult.Failure).failure as PlaylistLoadFailure.Retrieval
        assertEquals(PlaylistRetrievalError.CANCELLED, failure.failure.error)
    }

    @Test
    fun `cancellation before load prevents a newly created call from executing`() {
        val (session, retriever) = sessionWith(masterUri to MULTI_MASTER)

        session.cancel()
        val result = session.load(masterUri)

        val failure = (result as PlaylistLoadResult.Failure).failure as PlaylistLoadFailure.Retrieval
        assertEquals(PlaylistRetrievalError.CANCELLED, failure.failure.error)
        val call = retriever.calls.single() as FakeCall
        assertTrue(call.cancelled)
        assertFalse(call.executed)
    }

    @Test
    fun `cancellation during call creation cancels the call before execute`() {
        val (session, retriever) = sessionWith(masterUri to MULTI_MASTER)
        retriever.onNewCall = { session.cancel() }

        val result = session.load(masterUri)

        assertEquals(
            PlaylistRetrievalError.CANCELLED,
            ((result as PlaylistLoadResult.Failure).failure as PlaylistLoadFailure.Retrieval).failure.error,
        )
        val call = retriever.calls.single() as FakeCall
        assertTrue(call.cancelled)
        assertFalse(call.executed)
    }

    @Test
    fun `byte range metadata is preserved in the returned parsed playlist`() {
        val (session, _) = sessionWith(mediaUri to RANGED_MEDIA)

        val direct = session.load(mediaUri) as PlaylistLoadResult.DirectMedia
        val parsed = direct.playlist

        assertEquals(2, parsed.segments.size)
        assertEquals(
            listOf(
                URI("https://cdn.example.test/media/r0.ts"),
                URI("https://cdn.example.test/media/r1.ts"),
            ),
            parsed.segments.map { it.uri },
        )
        assertEquals(ByteRange(4, 0, false), parsed.segments[0].byteRange)
        assertEquals(ByteRange(4, 4, false), parsed.segments[1].byteRange)
        assertTrue(direct.view.hasByteRanges)
    }

    @Test
    fun `single option master requires explicit selection and fetches only that variant`() {
        val only = URI("https://cdn.example.test/only/index.m3u8")
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x360
            https://cdn.example.test/only/index.m3u8
        """.trimIndent()
        val (session, retriever) = sessionWith(masterUri to master, only to MEDIA)

        val loadedMaster = session.load(masterUri) as PlaylistLoadResult.Master
        assertEquals(1, loadedMaster.view.options.size)
        assertEquals(listOf(masterUri.toString()), retriever.requested)

        val selected = session.selectVariant(0) as VariantLoadResult.Loaded
        assertEquals(2, selected.playlist.segments.size)
        assertEquals(listOf(masterUri.toString(), only.toString()), retriever.requested)
    }

    @Test
    fun `duplicate resolutions with different bandwidths stay distinct options`() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720
            https://cdn.example.test/a/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=3074000,RESOLUTION=1280x720
            https://cdn.example.test/b/index.m3u8
        """.trimIndent()
        val (session, _) = sessionWith(masterUri to master)

        val view = (session.load(masterUri) as PlaylistLoadResult.Master).view

        assertEquals(2, view.options.size)
        assertEquals(view.options[0].resolution, view.options[1].resolution)
        assertTrue(view.options[0].bandwidth != view.options[1].bandwidth)
        assertTrue(view.options[0].displayLines() != view.options[1].displayLines())
    }

    @Test
    fun `partially malformed master keeps the usable variant selectable`() {
        val good = URI("https://cdn.example.test/good/index.m3u8")
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH="unterminated
            broken.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1500000,RESOLUTION=1280x720
            https://cdn.example.test/good/index.m3u8
        """.trimIndent()
        val (session, retriever) = sessionWith(masterUri to master, good to MEDIA)

        val view = (session.load(masterUri) as PlaylistLoadResult.Master).view

        assertEquals(1, view.options.size)
        assertTrue(view.issueCodes.contains(IssueCode.MALFORMED_ATTRIBUTE_LIST))
        val selected = session.selectVariant(0) as VariantLoadResult.Loaded
        assertEquals(2, selected.playlist.segments.size)
        assertEquals(listOf(masterUri.toString(), good.toString()), retriever.requested)
    }

    @Test
    fun `missing optional metadata keeps the variant and omits those fields`() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=1200000
            https://cdn.example.test/nometa/index.m3u8
        """.trimIndent()
        val (session, _) = sessionWith(masterUri to master)

        val option = (session.load(masterUri) as PlaylistLoadResult.Master).view.options.single()

        assertNull(option.resolution)
        assertNull(option.frameRate)
        assertNull(option.codecs)
        assertEquals(listOf("1200 kbps"), option.displayLines())
    }

    @Test
    fun `missing required bandwidth rejects the variant`() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:RESOLUTION=1280x720
            https://cdn.example.test/nobw/index.m3u8
        """.trimIndent()
        val (session, _) = sessionWith(masterUri to master)

        val result = session.load(masterUri)

        // A variant without BANDWIDTH is never exposed as a selectable quality option.
        assertFalse(result is PlaylistLoadResult.Master)
        if (result is PlaylistLoadResult.Failure) {
            val failure = result.failure
            assertTrue(failure is PlaylistLoadFailure.Parse)
            assertTrue((failure as PlaylistLoadFailure.Parse).issueCodes.contains(IssueCode.MISSING_REQUIRED_ATTRIBUTE))
        }
        assertTrue(session.selectVariant(0) is VariantLoadResult.Failure)
    }

    private companion object {
        const val MULTI_MASTER = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio-en",NAME="English",URI="audio/en.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,AUDIO="audio-en"
            https://cdn.example.test/low/index.m3u8?sig=SYNTHETIC_LOW
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,AVERAGE-BANDWIDTH=2100000,RESOLUTION=1280x720,FRAME-RATE=30.0,CODECS="avc1.4d401f,mp4a.40.2",AUDIO="audio-en"
            https://cdn.example.test/mid/index.m3u8?sig=SYNTHETIC_MID
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
            https://cdn.example.test/high/index.m3u8?sig=SYNTHETIC_HIGH
        """

        const val MEDIA = """
            #EXTM3U
            #EXT-X-MEDIA-SEQUENCE:0
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:4.0,
            seg0.m4s
            #EXTINF:4.0,
            seg1.m4s
            #EXT-X-ENDLIST
        """

        const val RANGED_MEDIA = """
            #EXTM3U
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:4@0
            https://cdn.example.test/media/r0.ts
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:4@4
            https://cdn.example.test/media/r1.ts
            #EXT-X-ENDLIST
        """

        const val LIVE_MEDIA = """
            #EXTM3U
            #EXTINF:4.0,
            seg0.ts
        """

        const val UNSUPPORTED_MEDIA = """
            #EXTM3U
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="key.bin"
            #EXT-X-DISCONTINUITY
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:5000
            seg0.ts
            #EXT-X-ENDLIST
        """
    }
}
