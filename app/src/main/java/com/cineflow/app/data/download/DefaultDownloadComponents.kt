package com.cineflow.app.data.download

import com.cineflow.app.data.playlist.OkHttpHlsPlaylistRetriever
import com.cineflow.app.domain.download.DownloadEngine
import com.cineflow.app.domain.download.DownloadProgress
import com.cineflow.app.domain.download.EngineFactory
import com.cineflow.app.domain.download.SegmentDownloadResult
import com.cineflow.app.domain.download.SegmentRetriever
import com.cineflow.app.domain.hls.MediaPlaylist
import com.cineflow.app.domain.playlist.MediaPlaylistView
import com.cineflow.app.domain.playlist.PlaylistRetriever
import java.io.File
import okhttp3.OkHttpClient

/**
 * Production composition for the accepted download coordinator. Concrete implementations stay
 * outside `domain/download`; the coordinator receives only domain interfaces.
 *
 * No HTTP, HLS, preflight, or engine behavior is reimplemented here.
 */
object DefaultDownloadComponents {

    /**
     * One client for all playlist and segment requests, owned by this application-scoped
     * component. It is never shut down after a request or a single download; its dispatcher and
     * connection pool live for the process lifetime, matching the existing application lifetime
     * of the download composition object.
     */
    private val sharedHttpClient: OkHttpClient by lazy { DownloadHttpClients.create() }
    private val diagnostics: DownloadHttpDiagnostics by lazy { LogcatDownloadHttpDiagnostics() }

    val engineFactory: EngineFactory = EngineFactory { retriever, outputDirectory, baseName ->
        DefaultDownloadEngine(retriever, outputDirectory, baseName)
    }

    fun playlistRetriever(): PlaylistRetriever = OkHttpHlsPlaylistRetriever(sharedHttpClient, diagnostics)

    fun segmentRetriever(): SegmentRetriever = OkHttpSegmentRetriever(sharedHttpClient, diagnostics)

    /**
     * App-private destination; the caller supplies `filesDir`, never a public Downloads path.
     * Returns null when the directory cannot be created or is not a directory, so composition can
     * degrade to a disabled download action instead of throwing. No alternate location is chosen.
     */
    fun ensureDownloadDirectory(filesDir: File): File? {
        val directory = File(filesDir, "downloads")
        if (directory.exists()) return directory.takeIf { it.isDirectory }
        return if (directory.mkdirs()) directory else null
    }
}

/** Thin delegation adapter; the real engine keeps all of its existing protections. */
private class DefaultDownloadEngine(
    retriever: SegmentRetriever,
    outputDirectory: File,
    baseName: String,
) : DownloadEngine {
    private val delegate = HlsSegmentDownloadEngine(retriever, outputDirectory, baseName)

    override fun progress(): DownloadProgress = delegate.progress()

    override fun setProgressListener(listener: (DownloadProgress) -> Unit) =
        delegate.setProgressListener(listener)

    override fun cancel() = delegate.cancel()

    override fun download(
        playlist: MediaPlaylist,
        view: MediaPlaylistView,
        referer: String,
    ): SegmentDownloadResult = delegate.download(playlist, view, referer)
}
