package com.cineflow.app.ui.presentation

import com.cineflow.app.domain.download.DownloadMediaType
import com.cineflow.app.domain.download.DownloadedItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** D5.0.19-B: deletion target must be derived from repository identity, not UI text. */
class DownloadsDeletionTargetTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun movie(format: String?) = DownloadedItem(
        mediaType = DownloadMediaType.MOVIE,
        contentId = 101,
        fileName = "movie-101",
        format = format,
        sizeBytes = 4_096L,
        completedAtMillis = 1_000L,
        title = "Movie 101",
    )

    private fun episode(format: String) = DownloadedItem(
        mediaType = DownloadMediaType.TV_EPISODE,
        contentId = 202,
        seasonNumber = 2,
        episodeNumber = 3,
        fileName = "tv-202-s2-e3",
        format = format,
        sizeBytes = 8_192L,
        completedAtMillis = 2_000L,
        title = "Episode 3",
    )

    @Test
    fun `FMP4 record resolves to its mp4 target`() {
        val target = resolveDownloadDeletionTarget(tempFolder.root, movie("FMP4"))
        assertEquals(File(tempFolder.root, "movie-101.mp4"), target)
    }

    @Test
    fun `MPEG_TS record resolves to its ts target`() {
        val target = resolveDownloadDeletionTarget(tempFolder.root, episode("MPEG_TS"))
        assertEquals(File(tempFolder.root, "tv-202-s2-e3.ts"), target)
    }

    @Test
    fun `missing file still resolves a deletion target`() {
        val target = resolveDownloadDeletionTarget(tempFolder.root, movie("FMP4"))
        assertNotNullTarget(target)
        assertFalse("file must not exist for this case", target!!.exists())
    }

    @Test
    fun `unknown format is rejected without a target`() {
        assertNull(resolveDownloadDeletionTarget(tempFolder.root, movie(null)))
    }

    @Test
    fun `candidate name must match repository identity`() {
        val record = movie("FMP4")
        assertNull(resolveDownloadDeletionTarget(tempFolder.root, record, "movie-999"))
    }

    @Test
    fun `path traversal candidate is rejected`() {
        val record = movie("FMP4")
        assertNull(resolveDownloadDeletionTarget(tempFolder.root, record, "../movie-101"))
        assertNull(resolveDownloadDeletionTarget(tempFolder.root, record, "movie-101/../../x"))
    }

    @Test
    fun `target stays inside the supplied canonical directory only`() {
        val outside = File(tempFolder.root.parentFile, "cineflow-outside-${System.nanoTime()}")
        val record = movie("FMP4")
        val target = resolveDownloadDeletionTarget(outside, record)
        assertEquals(File(outside, "movie-101.mp4"), target)
        assertTrue(
            "target must remain under the supplied canonical root",
            target!!.canonicalPath.startsWith(outside.canonicalPath + File.separator),
        )
        assertFalse(
            "target must not be under the downloads root",
            target.canonicalPath.startsWith(tempFolder.root.canonicalPath + File.separator),
        )
    }

    @Test
    fun `record identity mismatch cannot be constructed`() {
        assertThrows(IllegalArgumentException::class.java) {
            DownloadedItem(
                mediaType = DownloadMediaType.MOVIE,
                contentId = 101,
                fileName = "movie-999",
                format = "FMP4",
                completedAtMillis = 1_000L,
            )
        }
    }

    private fun assertNotNullTarget(target: File?) {
        assertTrue("target must be resolvable", target != null)
    }
}
