package com.cineflow.app.playback.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalMediaSourceProviderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `mp4 file prepares a file uri with mp4 format`() {
        val file = File(tempFolder.root, "movie-101.mp4").apply { createNewFile() }

        val result = LocalMediaSourceValidator.prepare(file)

        val ready = result as LocalSourceResult.Ready
        assertEquals(LocalPlaybackFormat.MP4, ready.format)
        assertEquals("file", ready.uri.scheme)
        assertTrue(ready.uri.toString().endsWith("movie-101.mp4"))
        assertFalse(ready.uri.toString().contains("vidcore"))
        assertFalse(ready.uri.toString().contains("?"))
    }

    @Test
    fun `ts file prepares a file uri with ts format`() {
        val file = File(tempFolder.root, "tv-202-s2-e3.ts").apply { createNewFile() }

        val ready = LocalMediaSourceValidator.prepare(file) as LocalSourceResult.Ready

        assertEquals(LocalPlaybackFormat.TS, ready.format)
        assertTrue(ready.uri.toString().endsWith("tv-202-s2-e3.ts"))
    }

    @Test
    fun `missing file is rejected without exposing a path`() {
        val result = LocalMediaSourceValidator.prepare(File(tempFolder.root, "movie-9.mp4"))

        val rejected = result as LocalSourceResult.Rejected
        assertEquals(LocalSourceError.MISSING_FILE, rejected.reason)
        val message = safeLocalSourceMessage(rejected.reason)
        assertFalse(message.contains(tempFolder.root.path))
        assertFalse(message.contains("movie-9"))
    }

    @Test
    fun `directory is rejected as not a regular file`() {
        val directory = File(tempFolder.root, "movie-9.mp4").apply { mkdirs() }

        val result = LocalMediaSourceValidator.prepare(directory)

        assertEquals(
            LocalSourceError.NOT_A_FILE,
            (result as LocalSourceResult.Rejected).reason,
        )
    }

    @Test
    fun `unsupported extension is rejected`() {
        val file = File(tempFolder.root, "movie-9.m3u8").apply { createNewFile() }

        val result = LocalMediaSourceValidator.prepare(file)

        assertEquals(
            LocalSourceError.UNSUPPORTED_FORMAT,
            (result as LocalSourceResult.Rejected).reason,
        )
    }

    @Test
    fun `local source messages are safe and stable`() {
        assertEquals(
            "This download is no longer available on this device.",
            safeLocalSourceMessage(LocalSourceError.MISSING_FILE),
        )
        assertEquals(
            "This download cannot be opened.",
            safeLocalSourceMessage(LocalSourceError.NOT_A_FILE),
        )
        assertEquals(
            "This download could not be read.",
            safeLocalSourceMessage(LocalSourceError.UNREADABLE),
        )
        assertEquals(
            "This file type cannot be played here.",
            safeLocalSourceMessage(LocalSourceError.UNSUPPORTED_FORMAT),
        )
        assertFalse(safeLocalSourceMessage(LocalSourceError.MISSING_FILE).contains("http", ignoreCase = true))
        assertFalse(safeLocalSourceMessage(LocalSourceError.MISSING_FILE).contains("Referer", ignoreCase = true))
    }
}
