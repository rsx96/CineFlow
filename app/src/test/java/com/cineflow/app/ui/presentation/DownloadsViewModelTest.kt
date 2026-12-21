package com.cineflow.app.ui.presentation

import com.cineflow.app.data.download.DownloadError
import com.cineflow.app.data.download.DownloadRepository
import com.cineflow.app.data.download.DownloadResult
import com.cineflow.app.data.download.RecoveryResult
import com.cineflow.app.data.download.RecoverySummary
import com.cineflow.app.domain.download.DownloadMediaType
import com.cineflow.app.domain.download.DownloadedItem
import com.cineflow.app.playback.player.LocalPlaybackRegistration
import com.cineflow.app.ui.download.ActiveDownloadQuery
import com.cineflow.app.ui.presentation.RecoveryPresentation
import com.cineflow.app.ui.presentation.DownloadsSort
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `recovery result is presented as safe counts`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeRepository().apply {
            recoveryResult = RecoveryResult.Completed(RecoverySummary(3, 2, 1, 1))
        }
        val vm = viewModel(repository)

        vm.recover()
        advanceUntilIdle()

        assertEquals(
            RecoveryPresentation.Completed(3, 2, 1, 1),
            vm.uiState.value.recovery,
        )
        assertEquals(1, repository.recoveryCalls)
    }

    @Test
    fun `duplicate recovery activation cannot start a second scan`() = runTest(mainDispatcherRule.dispatcher) {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val repository = FakeRepository().apply { recoveryGate = gate }
        val vm = viewModel(repository)

        vm.recover()
        vm.recover()
        advanceUntilIdle()
        assertEquals(1, repository.recoveryCalls)
        assertEquals(RecoveryPresentation.Running, vm.uiState.value.recovery)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, repository.recoveryCalls)
    }

    @Test
    fun `failed and already completed recovery use safe presentation`() = runTest(mainDispatcherRule.dispatcher) {
        val failedRepository = FakeRepository().apply {
            recoveryResult = RecoveryResult.Failed(
                com.cineflow.app.data.download.DownloadError.Storage(IllegalStateException("bad")),
            )
        }
        val failedVm = viewModel(failedRepository)
        failedVm.recover()
        advanceUntilIdle()
        val failed = failedVm.uiState.value.recovery as RecoveryPresentation.Failed
        assertFalse(failed.message.contains("bad"))
        assertFalse(failed.message.contains(tempFolder.root.path))

        val doneRepository = FakeRepository().apply { recoveryResult = RecoveryResult.AlreadyCompleted }
        val doneVm = viewModel(doneRepository)
        doneVm.recover()
        advanceUntilIdle()
        assertEquals(RecoveryPresentation.AlreadyCompleted, doneVm.uiState.value.recovery)
    }

    private class FakeRepository : DownloadRepository {
        override val items = MutableStateFlow<List<DownloadedItem>>(emptyList())
        var loadResult: DownloadResult<Unit> = DownloadResult.Success(Unit)
        var loadCalls = 0

        override suspend fun load(): DownloadResult<Unit> {
            loadCalls++
            return loadResult
        }

        override suspend fun add(item: DownloadedItem): DownloadResult<Unit> = DownloadResult.Success(Unit)
        override suspend fun remove(id: String): DownloadResult<Unit> = DownloadResult.Success(Unit)
        var recoveryResult: RecoveryResult = RecoveryResult.Completed(RecoverySummary(1, 1, 0, 0))
        var recoveryCalls = 0
        var recoveryGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
        override suspend fun recoverLegacy(
            directory: File,
            validate: (File, String, String?) -> File?,
        ): RecoveryResult {
            recoveryCalls++
            recoveryGate?.await()
            return recoveryResult
        }
    }

    private fun movie(
        id: Int = 101,
        title: String? = "Movie $id",
        poster: String? = "/poster.jpg",
        size: Long? = 1_500_000L,
    ) = DownloadedItem(
        mediaType = DownloadMediaType.MOVIE,
        contentId = id,
        fileName = "movie-$id",
        format = "FMP4",
        sizeBytes = size,
        completedAtMillis = 1_000L,
        title = title,
        posterPath = poster,
    )

    private fun episode(id: Int = 202, season: Int = 2, number: Int = 3) = DownloadedItem(
        mediaType = DownloadMediaType.TV_EPISODE,
        contentId = id,
        seasonNumber = season,
        episodeNumber = number,
        fileName = "tv-$id-s$season-e$number",
        format = "MPEG_TS",
        sizeBytes = 2_000_000L,
        completedAtMillis = 2_000L,
        title = null,
        posterPath = null,
    )

    private fun createOutput(record: DownloadedItem) {
        val ext = if (record.format == "FMP4") ".mp4" else ".ts"
        File(tempFolder.root, "${record.fileName}$ext").createNewFile()
    }

    private fun viewModel(
        repository: FakeRepository,
        initialRecoveryBannerDismissed: Boolean = false,
        persistRecoveryBannerDismissed: (Boolean) -> Unit = {},
    ) = DownloadsViewModel(
        repository = repository,
        directory = tempFolder.root,
        activeDownloads = object : ActiveDownloadQuery {
            override fun isActive(id: String): Boolean = false
        },
        playbackRegistration = LocalPlaybackRegistration(),
        initialRecoveryBannerDismissed = initialRecoveryBannerDismissed,
        persistRecoveryBannerDismissed = persistRecoveryBannerDismissed,
        mainDispatcher = mainDispatcherRule.dispatcher,
        ioDispatcher = mainDispatcherRule.dispatcher,
    )

    @Test
    fun `empty library shows empty state after load`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = viewModel(FakeRepository())

        vm.load()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isEmpty)
        assertFalse(vm.uiState.value.isLoading)
    }

    @Test
    fun `movie entry maps identity metadata and available file`() = runTest(mainDispatcherRule.dispatcher) {
        val record = movie()
        createOutput(record)
        val repository = FakeRepository().apply { items.value = listOf(record) }
        val vm = viewModel(repository)

        vm.load()
        advanceUntilIdle()

        val entry = vm.uiState.value.entries.single()
        assertEquals("Movie 101", entry.title)
        assertEquals("Movie", entry.designation)
        assertEquals("/poster.jpg", entry.posterPath)
        assertTrue(entry.available)
        assertEquals("movie-101.mp4", entry.fileName)
        assertTrue(entry.sizeLabel!!.isNotBlank())
    }

    @Test
    fun `tv episode entry exposes season and episode`() = runTest(mainDispatcherRule.dispatcher) {
        val record = episode()
        createOutput(record)
        val repository = FakeRepository().apply { items.value = listOf(record) }
        val vm = viewModel(repository)

        vm.load()
        advanceUntilIdle()

        val entry = vm.uiState.value.entries.single()
        assertEquals("tv-202-s2-e3", entry.title)
        assertEquals("S2 E3", entry.designation)
        assertEquals("tv-202-s2-e3.ts", entry.fileName)
        assertTrue(entry.available)
        assertNull(entry.posterPath)
    }

    @Test
    fun `nullable optional metadata does not produce fabricated values`() = runTest(mainDispatcherRule.dispatcher) {
        val record = movie(title = null, poster = null, size = null)
        createOutput(record)
        val repository = FakeRepository().apply { items.value = listOf(record) }
        val vm = viewModel(repository)

        vm.load()
        advanceUntilIdle()

        val entry = vm.uiState.value.entries.single()
        assertEquals("movie-101", entry.title)
        assertNull(entry.posterPath)
        assertNull(entry.sizeLabel)
        assertTrue(entry.available)
    }

    @Test
    fun `missing output file is shown as unavailable and record is kept`() = runTest(mainDispatcherRule.dispatcher) {
        val record = movie()
        val repository = FakeRepository().apply { items.value = listOf(record) }
        val vm = viewModel(repository)

        vm.load()
        advanceUntilIdle()

        val entry = vm.uiState.value.entries.single()
        assertFalse(entry.available)
        assertEquals("Movie 101", entry.title)
    }

    @Test
    fun `existing valid output file is available`() = runTest(mainDispatcherRule.dispatcher) {
        val record = movie()
        createOutput(record)
        val vm = viewModel(FakeRepository().apply { items.value = listOf(record) })

        vm.load()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.entries.single().available)
    }

    @Test
    fun `repository updates appear in the list without a second load`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeRepository()
        val vm = viewModel(repository)
        vm.load()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isEmpty)

        val record = movie()
        createOutput(record)
        repository.items.value = listOf(record)
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.entries.size)
        assertEquals(1, repository.loadCalls)
    }

    @Test
    fun `unsafe relative path is never resolved outside the download directory`() = runTest(mainDispatcherRule.dispatcher) {
        val unsafe = DownloadedItem(
            mediaType = DownloadMediaType.MOVIE,
            contentId = 303,
            fileName = "movie-303",
            format = "FMP4",
            completedAtMillis = 1L,
        )
        assertNull(resolveDownloadFile(tempFolder.root, unsafe.fileName, "FMP4", "../outside.mp4"))
    }

    @Test
    fun `load failure is presented without inventing entries`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeRepository().apply {
            loadResult = DownloadResult.Failure(DownloadError.Storage(IllegalStateException("bad")))
        }
        val vm = viewModel(repository)

        vm.load()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.entries.isEmpty())
        assertTrue(vm.uiState.value.error is DownloadError.Storage)
        assertFalse(vm.uiState.value.isEmpty)
    }

    @Test
    fun `sort recent size and name order entries as requested`() = runTest(mainDispatcherRule.dispatcher) {
        val a = DownloadedItem(
            mediaType = DownloadMediaType.MOVIE, contentId = 1, fileName = "movie-1",
            format = "FMP4", sizeBytes = 300L, completedAtMillis = 1_000L, title = "Bravo",
        )
        val b = DownloadedItem(
            mediaType = DownloadMediaType.MOVIE, contentId = 2, fileName = "movie-2",
            format = "FMP4", sizeBytes = 100L, completedAtMillis = 3_000L, title = "alpha",
        )
        val c = DownloadedItem(
            mediaType = DownloadMediaType.MOVIE, contentId = 3, fileName = "movie-3",
            format = "FMP4", sizeBytes = 200L, completedAtMillis = 2_000L, title = "Charlie",
        )
        val repository = FakeRepository().apply { items.value = listOf(a, b, c) }
        val vm = viewModel(repository)
        vm.load()
        advanceUntilIdle()

        vm.setSort(DownloadsSort.RECENT)
        assertEquals(listOf("movie-2", "movie-3", "movie-1"), vm.uiState.value.entries.map { it.id })

        vm.setSort(DownloadsSort.SIZE)
        assertEquals(listOf("movie-1", "movie-3", "movie-2"), vm.uiState.value.entries.map { it.id })

        vm.setSort(DownloadsSort.NAME)
        assertEquals(listOf("movie-2", "movie-1", "movie-3"), vm.uiState.value.entries.map { it.id })
    }

    @Test
    fun `dismiss recovery banner persists dismissal`() = runTest(mainDispatcherRule.dispatcher) {
        val persisted = mutableListOf<Boolean>()
        val vm = viewModel(FakeRepository(), persistRecoveryBannerDismissed = { persisted += it })

        vm.dismissRecoveryBanner()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.recoveryBannerDismissed)
        assertEquals(listOf(true), persisted)
    }

    @Test
    fun `successful recovery with imports auto dismisses summary transiently`() = runTest(mainDispatcherRule.dispatcher) {
        val persisted = mutableListOf<Boolean>()
        val repository = FakeRepository().apply {
            recoveryResult = RecoveryResult.Completed(RecoverySummary(3, 2, 1, 0))
        }
        val vm = viewModel(repository, persistRecoveryBannerDismissed = { persisted += it })

        vm.recover()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.recoverySummaryDismissed)
        assertFalse(vm.uiState.value.recoveryBannerDismissed)
        assertTrue(persisted.isEmpty())
        assertTrue(vm.uiState.value.recovery is RecoveryPresentation.Completed)
    }

    @Test
    fun `successful recovery with zero imports does not auto dismiss summary or banner`() = runTest(mainDispatcherRule.dispatcher) {
        val persisted = mutableListOf<Boolean>()
        val repository = FakeRepository().apply {
            recoveryResult = RecoveryResult.Completed(RecoverySummary(2, 0, 1, 1))
        }
        val vm = viewModel(repository, persistRecoveryBannerDismissed = { persisted += it })

        vm.recover()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.recoverySummaryDismissed)
        assertFalse(vm.uiState.value.recoveryBannerDismissed)
        assertTrue(persisted.isEmpty())
    }

    @Test
    fun `completed summary dismissal does not persist idle banner preference`() = runTest(mainDispatcherRule.dispatcher) {
        val persisted = mutableListOf<Boolean>()
        val repository = FakeRepository().apply {
            recoveryResult = RecoveryResult.Completed(RecoverySummary(2, 0, 1, 1))
        }
        val vm = viewModel(repository, persistRecoveryBannerDismissed = { persisted += it })

        vm.recover()
        advanceUntilIdle()
        vm.dismissRecoverySummary()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.recoverySummaryDismissed)
        assertFalse(vm.uiState.value.recoveryBannerDismissed)
        assertTrue(persisted.isEmpty())
        assertTrue(vm.uiState.value.recovery is RecoveryPresentation.Completed)
    }

    @Test
    fun `already completed summary dismissal does not persist idle banner preference`() = runTest(mainDispatcherRule.dispatcher) {
        val persisted = mutableListOf<Boolean>()
        val repository = FakeRepository().apply { recoveryResult = RecoveryResult.AlreadyCompleted }
        val vm = viewModel(repository, persistRecoveryBannerDismissed = { persisted += it })

        vm.recover()
        advanceUntilIdle()
        vm.dismissRecoverySummary()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.recoverySummaryDismissed)
        assertFalse(vm.uiState.value.recoveryBannerDismissed)
        assertTrue(persisted.isEmpty())
        assertEquals(RecoveryPresentation.AlreadyCompleted, vm.uiState.value.recovery)
    }

    @Test
    fun `starting new recovery resets summary dismissal`() = runTest(mainDispatcherRule.dispatcher) {
        val firstGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val repository = FakeRepository().apply {
            recoveryResult = RecoveryResult.Completed(RecoverySummary(1, 0, 1, 0))
            recoveryGate = firstGate
        }
        val vm = viewModel(repository)

        vm.recover()
        firstGate.complete(Unit)
        advanceUntilIdle()
        vm.dismissRecoverySummary()
        assertTrue(vm.uiState.value.recoverySummaryDismissed)

        repository.recoveryResult = RecoveryResult.Completed(RecoverySummary(2, 0, 1, 1))
        val secondGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        repository.recoveryGate = secondGate
        vm.recover()
        advanceUntilIdle()
        assertEquals(RecoveryPresentation.Running, vm.uiState.value.recovery)
        assertFalse(vm.uiState.value.recoverySummaryDismissed)

        secondGate.complete(Unit)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.recoverySummaryDismissed)
        assertTrue(vm.uiState.value.recovery is RecoveryPresentation.Completed)
    }
}
