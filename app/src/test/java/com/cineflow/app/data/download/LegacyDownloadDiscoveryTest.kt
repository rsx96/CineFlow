package com.cineflow.app.data.download

import com.cineflow.app.domain.download.DownloadMediaType
import com.cineflow.app.domain.download.DownloadedItem
import com.cineflow.app.ui.presentation.resolveDownloadFile
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LegacyDownloadDiscoveryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun validate(directory: File): (File, String, String?) -> File? = { dir, name, format ->
        resolveDownloadFile(dir, name, format)
    }

    private fun file(name: String): File = File(tempFolder.root, name).apply { createNewFile() }

    @Test
    fun `movie filename parses canonical identity`() {
        val record = parseLegacyBaseName("movie-101")

        assertEquals(DownloadMediaType.MOVIE, record?.mediaType)
        assertEquals(101, record?.contentId)
        assertNull(record?.season)
        assertNull(record?.episode)
    }

    @Test
    fun `tv filename parses season and episode including season zero`() {
        val parsed = parseLegacyBaseName("tv-202-s0-e3")

        assertEquals(DownloadMediaType.TV_EPISODE, parsed?.mediaType)
        assertEquals(202, parsed?.contentId)
        assertEquals(0, parsed?.season)
        assertEquals(3, parsed?.episode)
    }

    @Test
    fun `noncanonical and invalid names are rejected`() {
        listOf(
            "movie-0", "movie-0101", "movie--1", "movie-9223372036854775808",
            "tv-0-s1-e2", "tv-202-s-1-e2", "tv-202-s1-e0", "tv-202-s01-e2",
            "Movie-101", "show-1", "movie-1-extra", "",
        ).forEach { assertNull("must reject $it", parseLegacyBaseName(it)) }
    }

    @Test
    fun `discovery validates files through the existing resolver`() {
        file("movie-101.mp4")
        file("tv-202-s2-e3.ts")

        val result = discoverLegacyFiles(tempFolder.root, validate(tempFolder.root))

        assertEquals(2, result.candidates.size)
        assertEquals(0, result.rejected)
        val movie = result.candidates.first { it.mediaType == DownloadMediaType.MOVIE }
        assertEquals("FMP4", movie.format)
        assertEquals(0L, movie.completedAtMillis)
        assertNull(movie.title)
        assertNull(movie.posterPath)
        assertNull(movie.qualityIndex)
        assertTrue(result.candidates.all { (it.sizeBytes ?: -1L) >= 0L })
    }

    @Test
    fun `unsupported extensions part files and directories are rejected`() {
        file("movie-1.m3u8")
        file("movie-2.part")
        file("movie-3.txt")
        File(tempFolder.root, "movie-4.mp4").mkdirs()
        file("movie-5.flv")

        val result = discoverLegacyFiles(tempFolder.root, validate(tempFolder.root))

        assertTrue(result.candidates.isEmpty())
        assertEquals(4, result.rejected)
    }

    @Test
    fun `missing file between scan and validation is skipped`() {
        val target = File(tempFolder.root, "movie-7.mp4")
        assertNull(resolveDownloadFile(tempFolder.root, "movie-7", "FMP4"))

        val result = discoverLegacyFiles(tempFolder.root) { _, _, _ -> null }

        assertTrue(result.candidates.isEmpty())
    }

    @Test
    fun `empty directory yields no candidates`() {
        val result = discoverLegacyFiles(tempFolder.root, validate(tempFolder.root))

        assertTrue(result.candidates.isEmpty())
        assertEquals(0, result.rejected)
    }

    @Test
    fun `discovered records are constructible with strict model validation`() {
        file("tv-9-s0-e1.mp4")

        val record = discoverLegacyFiles(tempFolder.root, validate(tempFolder.root)).candidates.single()

        assertEquals("tv-9-s0-e1", record.fileName)
        assertEquals("tv-9-s0-e1", record.id)
        assertEquals(9, record.contentId)
        assertEquals(0, record.seasonNumber)
        assertEquals(1, record.episodeNumber)
    }
}
