package com.cineflow.app.ui.presentation

import com.cineflow.app.data.download.DownloadError
import com.cineflow.app.data.download.DownloadRepository
import com.cineflow.app.data.download.DownloadResult
import com.cineflow.app.data.download.RecoveryResult
import com.cineflow.app.domain.download.DownloadMediaType
import com.cineflow.app.domain.download.DownloadedItem
import com.cineflow.app.playback.player.LocalPlaybackRegistration
import com.cineflow.app.ui.download.ActiveDownloadQuery
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModelDeletionTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeRepository : DownloadRepository {
        override val items = MutableStateFlow<List<DownloadedItem>>(emptyList())
        var removeResult: DownloadResult<Unit> = DownloadResult.Success(Unit)
        val removeResultsById = mutableMapOf<String, DownloadResult<Unit>>()
        var removeCalls = 0
        val removedIds = mutableListOf<String>()
        var throwOnRemove: Throwable? = null

        override suspend fun load(): DownloadResult<Unit> = DownloadResult.Success(Unit)

        override suspend fun add(item: DownloadedItem): DownloadResult<Unit> {
            items.value = items.value + item
            return DownloadResult.Success(Unit)
        }

        override suspend fun remove(id: String): DownloadResult<Unit> {
            removeCalls++
            removedIds += id
            throwOnRemove?.let { throw it }
            val result = removeResultsById[id] ?: removeResult
            return if (result is DownloadResult.Success) {
                items.value = items.value.filterNot { it.id == id }
                result
            } else {
                result
            }
        }

        override suspend fun recoverLegacy(
            directory: File,
            validate: (File, String, String?) -> File?,
        ): RecoveryResult = RecoveryResult.AlreadyCompleted
    }

    private class FakeActiveDownloads : ActiveDownloadQuery {
        val active = mutableSetOf<String>()
        override fun isActive(id: String): Boolean = id in active
    }

    private fun movie(id: Int = 101, format: String? = "FMP4", withFile: Boolean = true) = DownloadedItem(
        mediaType = DownloadMediaType.MOVIE,
        contentId = id,
        fileName = "movie-$id",
        format = format,
        sizeBytes = 4_096L,
        completedAtMillis = 1_000L,
        title = "Movie $id",
    ).also { record ->
        if (withFile && format != null) {
            val ext = if (format == "FMP4") ".mp4" else ".ts"
            File(tempFolder.root, "${record.fileName}$ext").createNewFile()
        }
    }

    private fun harness(
        records: List<DownloadedItem>,
        activeIds: Set<String> = emptySet(),
        playingId: String? = null,
        removeResult: DownloadResult<Unit> = DownloadResult.Success(Unit),
    ): Triple<FakeRepository, DownloadsViewModel, FakeActiveDownloads> {
        val repository = FakeRepository().apply { items.value = records }
        val active = FakeActiveDownloads().apply { active.addAll(activeIds) }
        val playback = LocalPlaybackRegistration().apply { playingId?.let(::register) }
        val vm = DownloadsViewModel(
            repository = repository,
            directory = tempFolder.root,
            activeDownloads = active,
            playbackRegistration = playback,
            mainDispatcher = mainDispatcherRule.dispatcher,
            ioDispatcher = mainDispatcherRule.dispatcher,
        )
        repository.removeResult = removeResult
        return Triple(repository, vm, active)
    }

    private fun deletion(vm: DownloadsViewModel) = vm.uiState.value.deletion

    @Test
    fun `successful deletion removes file and record`() = runTest(mainDispatcherRule.dispatcher) {
        val record = movie()
        val (repository, vm, _) = harness(listOf(record))
        vm.delete("movie-101")
        advanceUntilIdle()
        assertEquals(DeletionPresentation.Success("movie-101"), deletion(vm))
        assertFalse(File(tempFolder.root, "movie-101.mp4").exists())
        assertEquals(emptyList<DownloadedItem>(), repository.items.value)
    }

    @Test
    fun `missing file continues to repository removal`() = runTest(mainDispatcherRule.dispatcher) {
        val record = movie(withFile = false)
        val (repository, vm, _) = harness(listOf(record))
        vm.delete("movie-101")
        advanceUntilIdle()
        assertEquals(DeletionPresentation.Success("movie-101"), deletion(vm))
        assertEquals(1, repository.removeCalls)
    }

    @Test
    fun `file deletion failure retains the record`() = runTest(mainDispatcherRule.dispatcher) {
        val record = movie()
        val file = File(tempFolder.root, "movie-101.mp4")
        file.setWritable(false)
        val (repository, vm, _) = harness(listOf(record))
        vm.delete("movie-101")
        advanceUntilIdle()
        assertEquals(DeletionPresentation.Failed("movie-101", DeletionFailure.FILE_DELETION), deletion(vm))
        assertEquals(0, repository.removeCalls)
        assertEquals(listOf(record), repository.items.value)
        file.setWritable(true)
    }

    @Test
    fun `repository failure after file deletion retains unavailable record`() = runTest(mainDispatcherRule.dispatcher) {
        val record = movie()
        val failure: DownloadResult<Unit> = DownloadResult.Failure(
            DownloadError.Storage(IllegalStateException("secret path")),
        )
        val (repository, vm, _) = harness(listOf(record), removeResult = failure)
        vm.delete("movie-101")
        advanceUntilIdle()
        assertEquals(DeletionPresentation.Failed("movie-101", DeletionFailure.REPOSITORY), deletion(vm))
        assertEquals(listOf(record), repository.items.value)
        assertFalse(File(tempFolder.root, "movie-101.mp4").exists())
    }

    @Test
    fun `unknown format rejects without mutation`() = runTest(mainDispatcherRule.dispatcher) {
        val record = movie(format = null, withFile = false)
        val (repository, vm, _) = harness(listOf(record))
        vm.delete("movie-101")
        advanceUntilIdle()
        assertEquals(DeletionPresentation.Failed("movie-101", DeletionFailure.UNSAFE_TARGET), deletion(vm))
        assertEquals(0, repository.removeCalls)
    }

    @Test
    fun `unknown record id rejects safely`() = runTest(mainDispatcherRule.dispatcher) {
        val (repository, vm, _) = harness(emptyList())
        vm.delete("movie-404")
        advanceUntilIdle()
        assertEquals(DeletionPresentation.Failed("movie-404", DeletionFailure.UNKNOWN_ID), deletion(vm))
        assertEquals(0, repository.removeCalls)
    }

    @Test
    fun `active download blocks before any mutation`() = runTest(mainDispatcherRule.dispatcher) {
        val record = movie()
        val (repository, vm, _) = harness(listOf(record), activeIds = setOf("movie-101"))
        vm.delete("movie-101")
        advanceUntilIdle()
        assertEquals(DeletionPresentation.Failed("movie-101", DeletionFailure.ACTIVE_DOWNLOAD), deletion(vm))
        assertEquals(0, repository.removeCalls)
        assertTrue(File(tempFolder.root, "movie-101.mp4").exists())
    }

    @Test
    fun `active playback blocks before any mutation`() = runTest(mainDispatcherRule.dispatcher) {
        val record = movie()
        val (repository, vm, _) = harness(listOf(record), playingId = "movie-101")
        vm.delete("movie-101")
        advanceUntilIdle()
        assertEquals(DeletionPresentation.Failed("movie-101", DeletionFailure.ACTIVE_PLAYBACK), deletion(vm))
        assertEquals(0, repository.removeCalls)
    }

    @Test
    fun `other identities do not block deletion`() = runTest(mainDispatcherRule.dispatcher) {
        val record = movie()
        val (repository, vm, _) = harness(listOf(record), activeIds = setOf("movie-999"), playingId = "movie-999")
        vm.delete("movie-101")
        advanceUntilIdle()
        assertEquals(DeletionPresentation.Success("movie-101"), deletion(vm))
        assertEquals(listOf("movie-101"), repository.removedIds)
    }

    @Test
    fun `deleting one item leaves other records untouched`() = runTest(mainDispatcherRule.dispatcher) {
        val first = movie(101)
        val second = movie(202)
        val (repository, vm, _) = harness(listOf(first, second))
        vm.delete("movie-101")
        advanceUntilIdle()
        assertEquals(listOf(second), repository.items.value)
        assertEquals(listOf("movie-101"), repository.removedIds)
    }

    @Test
    fun `repeated requests do not overlap`() = runTest(mainDispatcherRule.dispatcher) {
        val record = movie()
        val (repository, vm, _) = harness(listOf(record))
        vm.delete("movie-101")
        vm.delete("movie-101")
        advanceUntilIdle()
        assertEquals(1, repository.removeCalls)
    }

    @Test
    fun `clear resets deletion presentation`() = runTest(mainDispatcherRule.dispatcher) {
        val (_, vm, _) = harness(listOf(movie()))
        vm.delete("movie-101")
        advanceUntilIdle()
        vm.clearDeletion()
        assertEquals(DeletionPresentation.Idle, deletion(vm))
    }

    @Test
    fun `bulk delete success removes all selected records`() = runTest(mainDispatcherRule.dispatcher) {
        val first = movie(101)
        val second = movie(202)
        val (repository, vm, _) = harness(listOf(first, second))
        vm.deleteSelected(setOf("movie-101", "movie-202"))
        advanceUntilIdle()
        assertEquals(DeletionPresentation.Summary(deleted = 2, failed = 0), deletion(vm))
        assertTrue(repository.items.value.isEmpty())
        assertEquals(listOf("movie-101", "movie-202"), repository.removedIds)
    }

    @Test
    fun `bulk delete partial failure reports summary and continues`() = runTest(mainDispatcherRule.dispatcher) {
        val first = movie(101)
        val second = movie(202)
        val repository = FakeRepository().apply {
            items.value = listOf(first, second)
            removeResultsById["movie-202"] = DownloadResult.Failure(DownloadError.Storage(IllegalStateException("boom")))
        }
        val vm = DownloadsViewModel(
            repository = repository,
            directory = tempFolder.root,
            activeDownloads = FakeActiveDownloads(),
            playbackRegistration = LocalPlaybackRegistration(),
            mainDispatcher = mainDispatcherRule.dispatcher,
            ioDispatcher = mainDispatcherRule.dispatcher,
        )
        vm.deleteSelected(linkedSetOf("movie-101", "movie-202"))
        advanceUntilIdle()
        assertEquals(DeletionPresentation.Summary(deleted = 1, failed = 1), deletion(vm))
        assertEquals(listOf("movie-202"), repository.items.value.map { it.id })
        assertEquals(listOf("movie-101", "movie-202"), repository.removedIds)
    }

    @Test
    fun `bulk delete all failed reports first real failure`() = runTest(mainDispatcherRule.dispatcher) {
        val first = movie(101)
        val second = movie(202)
        val repository = FakeRepository().apply {
            items.value = listOf(first, second)
            removeResultsById["movie-101"] = DownloadResult.Failure(DownloadError.Storage(IllegalStateException("a")))
            removeResultsById["movie-202"] = DownloadResult.Failure(DownloadError.Storage(IllegalStateException("b")))
        }
        val vm = DownloadsViewModel(
            repository = repository,
            directory = tempFolder.root,
            activeDownloads = FakeActiveDownloads(),
            playbackRegistration = LocalPlaybackRegistration(),
            mainDispatcher = mainDispatcherRule.dispatcher,
            ioDispatcher = mainDispatcherRule.dispatcher,
        )
        vm.deleteSelected(linkedSetOf("movie-101", "movie-202"))
        advanceUntilIdle()
        assertEquals(
            DeletionPresentation.Failed("movie-101", DeletionFailure.REPOSITORY),
            deletion(vm),
        )
        assertEquals(2, repository.removeCalls)
    }
}
