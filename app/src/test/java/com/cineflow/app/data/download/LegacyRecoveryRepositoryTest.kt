package com.cineflow.app.data.download

import com.cineflow.app.domain.download.DownloadMediaType
import com.cineflow.app.domain.download.DownloadedItem
import com.cineflow.app.ui.presentation.resolveDownloadFile
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class LegacyRecoveryRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeStorage : DownloadStorage {
        var raw: String? = null
        var marker: String? = null
        var failWrites = false
        var beforeCommit: (suspend () -> Unit)? = null
        val commits = mutableListOf<Pair<String, String>>()
        var writeCount = 0

        override fun readRaw(): String? = raw
        override fun readMarker(): String? = marker
        override fun writeRaw(json: String) {
            if (failWrites) throw IllegalStateException("write failed")
            writeCount++
            raw = json
        }
        override suspend fun commitWithMarker(json: String, markerValue: String) {
            beforeCommit?.invoke()
            if (failWrites) throw IllegalStateException("write failed")
            writeCount++
            raw = json
            marker = markerValue
            commits += json to markerValue
        }
    }

    private fun repository(storage: FakeStorage) = DefaultDownloadRepository(
        storage = storage,
        ioDispatcher = Dispatchers.IO,
    )

    private val validator: (File, String, String?) -> File? = { dir, name, format ->
        resolveDownloadFile(dir, name, format)
    }

    private fun file(name: String): File = File(tempFolder.root, name).apply { createNewFile() }

    private fun existingMovie(id: Int = 101, title: String = "Known title") = DownloadedItem(
        mediaType = DownloadMediaType.MOVIE,
        contentId = id,
        fileName = "movie-$id",
        format = "FMP4",
        sizeBytes = 16L,
        completedAtMillis = 500L,
        title = title,
    )

    @Test
    fun `recovery imports valid files and commits marker with records atomically`() = runTest {
        file("movie-101.mp4")
        file("tv-202-s2-e3.ts")
        val storage = FakeStorage()
        val repository = repository(storage)

        val result = repository.recoverLegacy(tempFolder.root, validator)

        val completed = result as RecoveryResult.Completed
        assertEquals(2, completed.summary.discovered)
        assertEquals(2, completed.summary.imported)
        assertEquals(0, completed.summary.skipped)
        assertEquals(0, completed.summary.alreadyPresent)
        assertEquals(1, storage.commits.size)
        assertEquals(
            DownloadStorageContract.MIGRATION_MARKER_VALUE,
            storage.commits.single().second,
        )
        assertEquals(2, repository.items.value.size)
        assertTrue(storage.marker != null)
        assertFalse(storage.raw!!.contains(tempFolder.root.path))
    }

    @Test
    fun `already completed marker skips filesystem scan`() = runTest {
        val storage = FakeStorage().apply { marker = DownloadStorageContract.MIGRATION_MARKER_VALUE }
        var scans = 0
        val repository = repository(storage)

        val result = repository.recoverLegacy(tempFolder.root) { dir, name, format ->
            scans++
            resolveDownloadFile(dir, name, format)
        }

        assertTrue(result is RecoveryResult.AlreadyCompleted)
        assertEquals(0, scans)
        assertEquals(0, storage.commits.size)
    }

    @Test
    fun `failed commit leaves published state and marker unchanged`() = runTest {
        file("movie-101.mp4")
        val storage = FakeStorage().apply { failWrites = true }
        val repository = repository(storage)

        val result = repository.recoverLegacy(tempFolder.root, validator)

        assertTrue(result is RecoveryResult.Failed)
        assertTrue((result as RecoveryResult.Failed).error is DownloadError.Storage)
        assertTrue(repository.items.value.isEmpty())
        assertNullSafe(storage.marker)
        assertEquals(0, storage.commits.size)
    }

    @Test
    fun `corrupt catalogue prevents migration`() = runTest {
        val storage = FakeStorage().apply { raw = "{broken" }
        file("movie-101.mp4")
        val repository = repository(storage)

        val result = repository.recoverLegacy(tempFolder.root, validator)

        assertTrue(result is RecoveryResult.Failed)
        assertEquals(0, storage.commits.size)
        assertNullSafe(storage.marker)
    }

    @Test
    fun `existing records take precedence over discovered files`() = runTest {
        val storage = FakeStorage()
        val repository = repository(storage)
        val known = existingMovie(title = "Richer metadata")
        repository.add(known)
        file("movie-101.mp4")
        file("movie-202.mp4")

        val result = repository.recoverLegacy(tempFolder.root, validator)

        val completed = result as RecoveryResult.Completed
        assertEquals(1, completed.summary.alreadyPresent)
        assertEquals(1, completed.summary.imported)
        assertEquals("Richer metadata", repository.items.value.first { it.id == "movie-101" }.title)
    }

    @Test
    fun `repeated recovery is idempotent`() = runTest {
        file("movie-101.mp4")
        val storage = FakeStorage()
        val repository = repository(storage)

        repository.recoverLegacy(tempFolder.root, validator)
        val second = repository.recoverLegacy(tempFolder.root, validator)

        assertTrue(second is RecoveryResult.AlreadyCompleted)
        assertEquals(1, storage.commits.size)
        assertEquals(1, repository.items.value.size)
    }

    @Test
    fun `recovery and add are serialized by the repository mutex`() = runTest {
        val storage = FakeStorage()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        storage.beforeCommit = { started.complete(Unit); release.await() }
        val repository = repository(storage)
        file("movie-101.mp4")

        val recovery = launch(Dispatchers.IO) { repository.recoverLegacy(tempFolder.root, validator) }
        started.await()
        val add = launch(Dispatchers.IO) { repository.add(existingMovie(202)) }
        assertEquals(true, add.isActive)
        release.complete(Unit)
        recovery.join()
        add.join()

        assertEquals(2, repository.items.value.size)
    }

    @Test
    fun `empty directory still commits marker without inventing records`() = runTest {
        val storage = FakeStorage()
        val repository = repository(storage)

        val result = repository.recoverLegacy(tempFolder.root, validator)

        val completed = result as RecoveryResult.Completed
        assertEquals(0, completed.summary.discovered)
        assertEquals(0, completed.summary.imported)
        assertTrue(repository.items.value.isEmpty())
        assertTrue(storage.marker != null)
    }

    @Test
    fun `never initialized catalogue is initialized only by the atomic commit`() = runTest {
        file("movie-303.mp4")
        val storage = FakeStorage()
        val repository = repository(storage)

        repository.recoverLegacy(tempFolder.root, validator)

        assertEquals(1, storage.commits.size)
        assertTrue(storage.raw!!.contains("movie-303"))
        assertEquals(DownloadStorageContract.MIGRATION_MARKER_VALUE, storage.marker)
    }

    @Test
    fun `rejected files are counted and never imported`() = runTest {
        file("movie-0.mp4")
        file("movie-4.part")
        file("unknown.mp4")
        val storage = FakeStorage()
        val repository = repository(storage)

        val result = repository.recoverLegacy(tempFolder.root, validator)

        val completed = result as RecoveryResult.Completed
        assertEquals(0, completed.summary.discovered)
        assertEquals(3, completed.summary.skipped)
        assertTrue(repository.items.value.isEmpty())
    }

    private fun assertNullSafe(value: String?) {
        assertTrue(value == null)
    }
}
