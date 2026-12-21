package com.cineflow.app.data.download

import com.cineflow.app.domain.download.DownloadEngine
import com.cineflow.app.domain.download.DownloadFailure
import com.cineflow.app.domain.download.DownloadProgress
import com.cineflow.app.domain.download.DownloadStage
import com.cineflow.app.domain.download.DownloadStatus
import com.cineflow.app.domain.download.SegmentCall
import com.cineflow.app.domain.download.SegmentDownloadResult
import com.cineflow.app.domain.download.SegmentFetchResult
import com.cineflow.app.domain.download.SegmentRequest
import com.cineflow.app.domain.download.SegmentRetriever
import com.cineflow.app.domain.playlist.HlsPlaylistSession
import com.cineflow.app.domain.playlist.PlaylistCall
import com.cineflow.app.domain.playlist.PlaylistLoadResult
import com.cineflow.app.domain.playlist.PlaylistRetriever
import com.cineflow.app.domain.playlist.PlaylistTextRequest
import com.cineflow.app.domain.playlist.PlaylistTextResult
import java.io.File
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DefaultDownloadComponentsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `engine adapter delegates to the real engine with injected retriever and destination`() {
        val playlistUri = URI("https://hls.example.test/direct/index.m3u8")
        val session = HlsPlaylistSession(FakePlaylistRetriever(playlistUri), REFERER)
        val loaded = session.load(playlistUri) as PlaylistLoadResult.DirectMedia
        val segments = FakeSegmentRetriever()
        val engine: DownloadEngine = DefaultDownloadComponents.engineFactory.create(
            segments, tempFolder.root, "synthetic-title",
        )

        val result = engine.download(loaded.playlist, loaded.view, REFERER)

        assertTrue(result is com.cineflow.app.domain.download.SegmentDownloadResult.Success)
        val output = File(tempFolder.root, "synthetic-title.mp4")
        assertTrue(output.exists())
        assertEquals("initsegment", output.readText())
        assertEquals(
            setOf(
                "https://hls.example.test/direct/init.mp4",
                "https://hls.example.test/direct/seg0.m4s",
            ),
            segments.requested.toSet(),
        )
    }

    @Test
    fun `download directory is created under the supplied app-private files directory`() {
        val filesDir = File(tempFolder.root, "files")

        val directory = DefaultDownloadComponents.ensureDownloadDirectory(filesDir)

        assertEquals(File(filesDir, "downloads"), directory)
        assertTrue(directory?.isDirectory == true)
    }

    @Test
    fun `engine adapter delegates cancel to the real engine`() {
        val playlistUri = URI("https://hls.example.test/direct/index.m3u8")
        val session = HlsPlaylistSession(FakePlaylistRetriever(playlistUri), REFERER)
        val loaded = session.load(playlistUri) as PlaylistLoadResult.DirectMedia
        val segments = FakeSegmentRetriever()
        val engine = DefaultDownloadComponents.engineFactory.create(segments, tempFolder.root, "cancel-title")

        engine.cancel()
        val result = engine.download(loaded.playlist, loaded.view, REFERER)

        val failure = result as SegmentDownloadResult.Failure
        assertEquals(DownloadFailure.CANCELLED, failure.failure)
        assertTrue(segments.requested.isEmpty())
        assertFalse(File(tempFolder.root, "cancel-title.mp4").exists())
    }

    @Test
    fun `engine adapter registers the progress listener with the real engine`() {
        val playlistUri = URI("https://hls.example.test/direct/index.m3u8")
        val session = HlsPlaylistSession(FakePlaylistRetriever(playlistUri), REFERER)
        val loaded = session.load(playlistUri) as PlaylistLoadResult.DirectMedia
        val engine = DefaultDownloadComponents.engineFactory.create(
            FakeSegmentRetriever(), tempFolder.root, "listener-title",
        )
        val snapshots = mutableListOf<DownloadProgress>()
        engine.setProgressListener { snapshots += it }

        engine.download(loaded.playlist, loaded.view, REFERER)

        assertTrue(snapshots.isNotEmpty())
        assertEquals(1, snapshots.first().totalSegments)
        assertEquals(DownloadStage.INITIALIZATION_MAP, snapshots.first().stage)
        assertEquals(DownloadStatus.COMPLETED, snapshots.last().status)
    }

    @Test
    fun `engine adapter exposes the underlying engine progress snapshot`() {
        val engine = DefaultDownloadComponents.engineFactory.create(
            FakeSegmentRetriever(), tempFolder.root, "progress-title",
        )

        assertEquals(
            DownloadProgress(0, 0, 0L, null, DownloadStage.PREFLIGHT, DownloadStatus.RUNNING),
            engine.progress(),
        )
    }

    @Test
    fun `non directory destination returns null without selecting an alternate path`() {
        val filesDir = File(tempFolder.root, "files")
        assertTrue(filesDir.mkdirs())
        assertTrue(File(filesDir, "downloads").createNewFile())

        assertNull(DefaultDownloadComponents.ensureDownloadDirectory(filesDir))
        assertFalse(File(filesDir, "download").exists())
    }

    @Test
    fun `failed directory creation returns null without selecting an alternate path`() {
        val filesDir = File(tempFolder.root, "files-as-file")
        assertTrue(filesDir.createNewFile())

        assertNull(DefaultDownloadComponents.ensureDownloadDirectory(filesDir))
        assertFalse(File(tempFolder.root, "downloads").exists())
    }

    private class FakePlaylistRetriever(private val uri: URI) : PlaylistRetriever {
        override fun newCall(request: PlaylistTextRequest): PlaylistCall = object : PlaylistCall {
            override fun execute(): PlaylistTextResult = PlaylistTextResult.Success(
                """
                    #EXTM3U
                    #EXT-X-PLAYLIST-TYPE:VOD
                    #EXT-X-MAP:URI="init.mp4"
                    #EXTINF:4.0,
                    seg0.m4s
                    #EXT-X-ENDLIST
                """.trimIndent(),
                "application/vnd.apple.mpegurl",
            )

            override fun cancel() = Unit
        }
    }

    private class FakeSegmentRetriever : SegmentRetriever {
        val requested = java.util.Collections.synchronizedList(mutableListOf<String>())

        override fun newCall(request: SegmentRequest): SegmentCall {
            requested += request.uri.toString()
            val bytes = if (request.uri.path.endsWith("init.mp4")) {
                "init".toByteArray()
            } else {
                "segment".toByteArray()
            }
            return object : SegmentCall {
                override fun execute(): SegmentFetchResult = SegmentFetchResult.Success(bytes, bytes.size.toLong())
                override fun cancel() = Unit
            }
        }
    }

    private companion object {
        const val REFERER = "https://vidcore.example.test/movie/1"
    }
}
