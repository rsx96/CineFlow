package com.cineflow.app.data.download

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cineflow.app.CineFlowApplication
import com.cineflow.app.domain.download.DownloadMediaType
import com.cineflow.app.domain.download.DownloadedItem
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * D5.0.19-C test-only fixture seeding. Uses the app's real repository and downloads directory but
 * only uniquely identified disposable records; it never touches real user downloads.
 */
@RunWith(AndroidJUnit4::class)
class D519cFixtureSeederTest {

    private val app: CineFlowApplication
        get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as CineFlowApplication

    private val directory: File
        get() = File(app.filesDir, "downloads")

    private fun movieFixture() = DownloadedItem(
        mediaType = DownloadMediaType.MOVIE,
        contentId = 990_000_001,
        fileName = "movie-990000001",
        format = "FMP4",
        sizeBytes = 64L,
        completedAtMillis = System.currentTimeMillis(),
        title = "D519C Fixture Movie",
    )

    private fun episodeFixture() = DownloadedItem(
        mediaType = DownloadMediaType.TV_EPISODE,
        contentId = 990_000_002,
        seasonNumber = 99,
        episodeNumber = 99,
        fileName = "tv-990000002-s99-e99",
        format = "FMP4",
        sizeBytes = 64L,
        completedAtMillis = System.currentTimeMillis(),
        title = "D519C Fixture Episode",
    )

    private fun seed(record: DownloadedItem) = runBlocking {
        val file = File(directory, "${record.fileName}.mp4")
        file.writeBytes(ByteArray(64) { (it % 26 + 65).toByte() })
        assertTrue(app.downloadRepository.add(record) is DownloadResult.Success)
        assertTrue(file.exists())
        assertEquals(64L, file.length())
        assertTrue(app.downloadRepository.items.value.any { it.id == record.id })
    }

    @Test
    fun seedMovieFixture() = seed(movieFixture())

    @Test
    fun seedTvFixture() = seed(episodeFixture())

    @Test
    fun cleanupFixtures() = runBlocking {
        for (record in listOf(movieFixture(), episodeFixture())) {
            val file = File(directory, "${record.fileName}.mp4")
            if (file.exists()) assertTrue(file.delete())
            app.downloadRepository.remove(record.id)
        }
        val remaining = app.downloadRepository.items.value.map { it.id }
        assertTrue("movie fixture must be gone", "movie-990000001" !in remaining)
        assertTrue("episode fixture must be gone", "tv-990000002-s99-e99" !in remaining)
        assertTrue("real TV download must remain", "tv-42009-s1-e1" in remaining)
    }
}
