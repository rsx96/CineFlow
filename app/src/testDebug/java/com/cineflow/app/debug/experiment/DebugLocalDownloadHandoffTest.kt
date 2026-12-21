package com.cineflow.app.debug.experiment

import android.content.Intent
import android.net.Uri
import com.cineflow.app.data.download.DownloadError
import com.cineflow.app.data.download.DownloadRepository
import com.cineflow.app.data.download.DownloadResult
import com.cineflow.app.data.download.RecoveryResult
import com.cineflow.app.domain.download.DownloadMediaType
import com.cineflow.app.domain.download.DownloadedItem
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DebugLocalDownloadHandoffTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun validatorAcceptsSafeCompletedMp4Download() {
        val downloadsDir = temp.newFolder("downloads")
        val file = File(downloadsDir, "tv-42009-s1-e2.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val record = targetRecord()

        val result = DebugLocalDownloadValidator.validate(record, downloadsDir)

        assertTrue(result is DebugLocalDownloadValidation.Ready)
        val ready = result as DebugLocalDownloadValidation.Ready
        assertEquals(file, ready.file)
        assertEquals(DebugLocalDownloadIntentFactory.MIME_MP4, ready.mimeType)
        assertEquals("tv-42009-s1-e2", ready.selection.id)
    }

    @Test
    fun validatorRejectsMissingFile() {
        val downloadsDir = temp.newFolder("downloads")
        val result = DebugLocalDownloadValidator.validate(targetRecord(), downloadsDir)
        assertRejected(result, "missing or unavailable")
    }

    @Test
    fun validatorRejectsUnknownOrNonMp4Format() {
        val downloadsDir = temp.newFolder("downloads")
        File(downloadsDir, "tv-42009-s1-e2.ts").writeBytes(byteArrayOf(1))

        val ts = targetRecord().copy(format = "MPEG_TS")
        val missingFormat = targetRecord().copy(format = null)

        assertRejected(DebugLocalDownloadValidator.validate(ts, downloadsDir), "Only completed MP4")
        assertRejected(DebugLocalDownloadValidator.validate(missingFormat, downloadsDir), "missing")
    }

    @Test
    fun validatorRejectsMissingFileAndDoesNotResolveOutsideDownloadsDir() {
        val downloadsDir = temp.newFolder("downloads")
        File(temp.root, "tv-42009-s1-e2.mp4").writeBytes(byteArrayOf(1)) // outside downloads dir

        val missing = targetRecord() // no file inside downloadsDir

        // resolveDownloadFile looks only inside the provided downloads dir; outside file must not be selected.
        assertRejected(DebugLocalDownloadValidator.validate(missing, downloadsDir), "missing or unavailable")
    }

    @Test
    fun validatorRejectsNonReadableFile() {
        val downloadsDir = temp.newFolder("downloads")
        val file = File(downloadsDir, "tv-42009-s1-e2.mp4").apply { writeBytes(byteArrayOf(1)) }
        // Best-effort: on Windows this may not enforce readability; skip assertion if it cannot be made unreadable.
        val madeUnreadable = file.setReadable(false, false) && !file.canRead()
        if (!madeUnreadable) return

        val result = DebugLocalDownloadValidator.validate(targetRecord(), downloadsDir)
        assertRejected(result, "missing or unavailable")
    }

    @Test
    fun intentFactoryBuildsExplicitLocalHandoffContract() {
        val authority = debugLocalDownloadProviderAuthority("com.cineflow.app")
        val uriString = "content://$authority/downloads/tv-42009-s1-e2.mp4"
        val spec = DebugLocalDownloadIntentFactory.buildSpecFromUriString(uriString)

        assertEquals(Intent.ACTION_VIEW, spec.action)
        assertEquals(DebugLocalDownloadIntentFactory.WVC_PACKAGE, spec.packageName)
        assertEquals(DebugLocalDownloadIntentFactory.MIME_MP4, spec.mimeType)
        assertEquals(uriString, spec.uriString)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, spec.flags)
        assertTrue(spec.hasClipData)
        assertTrue(spec.extraKeys.isEmpty())
        assertFalse(spec.uriString.startsWith("file://"))
        assertFalse(spec.uriString.contains("/files/downloads/"))

        // Smoke: real Intent builder must not throw when Android Uri parsing is available.
        val parsed = Uri.parse(uriString)
        if (parsed != null) {
            DebugLocalDownloadIntentFactory.buildIntent(parsed)
        }
    }

    @Test
    fun providerAuthorityAndPathMappingAreNarrow() {
        val authority = debugLocalDownloadProviderAuthority("com.cineflow.app")
        assertEquals("com.cineflow.app.debug.localdownload.fileprovider", authority)
        assertTrue(authority.contains(".debug.localdownload.fileprovider"))
    }

    @Test
    fun viewModelRequiresExplicitConfirmationAndDoesNotAutoLaunch() = runTest(dispatcher) {
        val downloadsDir = temp.newFolder("downloads")
        File(downloadsDir, "tv-42009-s1-e2.mp4").writeBytes(byteArrayOf(1, 2, 3))
        val repo = FakeDownloadRepository(listOf(targetRecord()))
        val vm = DebugLocalDownloadHandoffViewModel(
            repository = repo,
            downloadsDir = downloadsDir,
            handoffIntentBuilder = { Intent(Intent.ACTION_VIEW).apply { `package` = "com.instantbits.cast.webvideo" } },
        )

        vm.loadCompletedRecords()
        advanceUntilIdle()
        assertTrue(vm.uiState.value is DebugLocalDownloadHandoffState.RecordsLoaded)

        vm.selectRecord("tv-42009-s1-e2")
        assertTrue(vm.uiState.value is DebugLocalDownloadHandoffState.Selected)

        vm.requestShareConfirmation()
        assertTrue(vm.uiState.value is DebugLocalDownloadHandoffState.AwaitingShareConfirmation)
        assertNull(vm.consumeLaunchIntent())

        vm.confirmPrepareHandoff()
        advanceUntilIdle()
        assertTrue(vm.uiState.value is DebugLocalDownloadHandoffState.ReadyToLaunch)
        assertNull((vm.uiState.value as DebugLocalDownloadHandoffState.ReadyToLaunch).selection.title.takeIf { it.contains("content://") })
        // No auto-launch: intent is only consumed by explicit second action.
        assertTrue(vm.handoffArmed.value)

        val first = vm.consumeLaunchIntent()
        val second = vm.consumeLaunchIntent()
        assertNotNull(first)
        assertNull(second)
    }

    @Test
    fun viewModelFailsSafelyForMissingFileAndCanReset() = runTest(dispatcher) {
        val downloadsDir = temp.newFolder("downloads")
        val repo = FakeDownloadRepository(listOf(targetRecord()))
        val vm = DebugLocalDownloadHandoffViewModel(
            repository = repo,
            downloadsDir = downloadsDir,
            handoffIntentBuilder = { Intent(Intent.ACTION_VIEW) },
        )

        vm.loadCompletedRecords()
        advanceUntilIdle()
        vm.selectRecord("tv-42009-s1-e2")
        vm.requestShareConfirmation()
        vm.confirmPrepareHandoff()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is DebugLocalDownloadHandoffState.Failed)
        assertTrue((state as DebugLocalDownloadHandoffState.Failed).reason.contains("missing or unavailable"))
        assertNull(vm.consumeLaunchIntent())
        assertFalse(vm.handoffArmed.value)

        vm.reset()
        assertTrue(vm.uiState.value is DebugLocalDownloadHandoffState.Idle)
        assertNull(vm.consumeLaunchIntent())
    }

    @Test
    fun viewModelMissingAppAndLaunchFailureAreRedacted() = runTest(dispatcher) {
        val downloadsDir = temp.newFolder("downloads")
        File(downloadsDir, "tv-42009-s1-e2.mp4").writeBytes(byteArrayOf(1, 2, 3))
        val vm = DebugLocalDownloadHandoffViewModel(
            repository = FakeDownloadRepository(listOf(targetRecord())),
            downloadsDir = downloadsDir,
            handoffIntentBuilder = { Intent(Intent.ACTION_VIEW) },
        )

        vm.loadCompletedRecords()
        advanceUntilIdle()
        vm.selectRecord("tv-42009-s1-e2")
        vm.requestShareConfirmation()
        vm.confirmPrepareHandoff()
        advanceUntilIdle()
        assertNotNull(vm.consumeLaunchIntent())
        vm.onLaunchMissingApp()
        val missing = vm.uiState.value
        assertTrue(missing is DebugLocalDownloadHandoffState.WvcNotInstalled)
        assertFalse(stateToText(missing).contains("content://"))
        assertFalse(stateToText(missing).contains("downloads/"))

        vm.reset()
        vm.loadCompletedRecords()
        advanceUntilIdle()
        vm.selectRecord("tv-42009-s1-e2")
        vm.requestShareConfirmation()
        vm.confirmPrepareHandoff()
        advanceUntilIdle()
        assertNotNull(vm.consumeLaunchIntent())
        vm.onLaunchFailure()
        val failed = vm.uiState.value
        assertTrue(failed is DebugLocalDownloadHandoffState.LaunchFailed)
        assertFalse(stateToText(failed).contains("content://"))
    }

    private fun targetRecord(): DownloadedItem = DownloadedItem(
        mediaType = DownloadMediaType.TV_EPISODE,
        contentId = 42009,
        seasonNumber = 1,
        episodeNumber = 2,
        fileName = "tv-42009-s1-e2",
        format = "FMP4",
        sizeBytes = 1234L,
        completedAtMillis = 100L,
        title = "Black Mirror",
    )

    private fun assertRejected(result: DebugLocalDownloadValidation, expectedFragment: String) {
        assertTrue(result is DebugLocalDownloadValidation.Rejected)
        val reason = (result as DebugLocalDownloadValidation.Rejected).reason
        assertTrue("reason was '$reason'", reason.contains(expectedFragment, ignoreCase = true))
    }

    private fun stateToText(state: DebugLocalDownloadHandoffState): String = when (state) {
        DebugLocalDownloadHandoffState.Idle -> "Idle"
        is DebugLocalDownloadHandoffState.Loading -> "Loading"
        is DebugLocalDownloadHandoffState.RecordsLoaded -> state.records.joinToString { it.id }
        is DebugLocalDownloadHandoffState.Selected -> "Selected:${state.selection.id}:${state.selection.title}"
        is DebugLocalDownloadHandoffState.AwaitingShareConfirmation -> "Await:${state.selection.id}"
        is DebugLocalDownloadHandoffState.Preparing -> "Preparing:${state.selection.id}"
        is DebugLocalDownloadHandoffState.ReadyToLaunch -> "Ready:${state.selection.id}:${state.selection.title}"
        is DebugLocalDownloadHandoffState.Launched -> "Launched:${state.selection.id}"
        is DebugLocalDownloadHandoffState.WvcNotInstalled -> "Missing:${state.selection.id}"
        is DebugLocalDownloadHandoffState.LaunchFailed -> "LaunchFailed:${state.selection.id}"
        is DebugLocalDownloadHandoffState.Failed -> "Failed:${state.selection?.id}:${state.reason}"
    }

    private class FakeDownloadRepository(
        items: List<DownloadedItem>,
    ) : DownloadRepository {
        private val _items = MutableStateFlow(items)
        override val items: StateFlow<List<DownloadedItem>> = _items

        override suspend fun load(): DownloadResult<Unit> = DownloadResult.Success(Unit)
        override suspend fun add(item: DownloadedItem): DownloadResult<Unit> = DownloadResult.Success(Unit)
        override suspend fun remove(id: String): DownloadResult<Unit> = DownloadResult.Success(Unit)
        override suspend fun recoverLegacy(directory: File, validate: (File, String, String?) -> File?): RecoveryResult =
            RecoveryResult.Failed(DownloadError.Storage(UnsupportedOperationException("unused")))
    }
}
