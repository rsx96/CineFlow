package com.cineflow.app.ui.download

import com.cineflow.app.data.download.DownloadRepository
import com.cineflow.app.data.download.DownloadResult
import com.cineflow.app.data.download.RecoveryResult
import com.cineflow.app.domain.download.DownloadedItem
import com.cineflow.app.playback.model.MoviePlaybackRequest
import com.cineflow.app.playback.model.PlaybackRequest
import com.cineflow.app.playback.player.LocalPlaybackRegistration
import com.cineflow.app.playback.source.PlaybackResolutionError
import com.cineflow.app.playback.source.PlaybackSourceResolutionResult
import com.cineflow.app.playback.source.PlaybackSourceResolver
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ActiveGuardTest {

    private class ImmediateResolver : PlaybackSourceResolver {
        override suspend fun resolve(request: PlaybackRequest): PlaybackSourceResolutionResult =
            PlaybackSourceResolutionResult.Failed(PlaybackResolutionError.Timeout)
    }

    private class NoOpRepository : DownloadRepository {
        override val items = kotlinx.coroutines.flow.MutableStateFlow<List<DownloadedItem>>(emptyList())
        override suspend fun load(): DownloadResult<Unit> = DownloadResult.Success(Unit)
        override suspend fun add(item: DownloadedItem): DownloadResult<Unit> = DownloadResult.Success(Unit)
        override suspend fun remove(id: String): DownloadResult<Unit> = DownloadResult.Success(Unit)
        override suspend fun recoverLegacy(
            directory: File,
            validate: (File, String, String?) -> File?,
        ): RecoveryResult = RecoveryResult.AlreadyCompleted
    }

    private fun coordinator(scope: CoroutineScope): DownloadLaunchCoordinator = DownloadLaunchCoordinator(
        scope = scope,
        resolver = ImmediateResolver(),
        directory = File("downloads"),
        repository = NoOpRepository(),
        controllerFactory = { _, _, _ -> throw AssertionError("no controller expected for failed resolution") },
    )

    private fun movieRequest(id: Int = 1480665) = PlaybackRequest.Movie(
        MoviePlaybackRequest(id, "A Movie", null, null, null, null, null),
    )

    @Test
    fun `active download id is reported by the coordinator`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val owner = coordinator(scope)
        assertFalse(owner.isActive("movie-1480665"))
        owner.start(movieRequest())
        assertTrue(owner.isActive("movie-1480665"))
        advanceUntilIdle()
        assertFalse(owner.isActive("movie-1480665"))
        assertFalse(owner.isActive("movie-999"))
        scope.cancel()
    }

    @Test
    fun `playback registration tracks only the active record`() {
        val registration = LocalPlaybackRegistration()
        assertFalse(registration.isActive("movie-1"))
        registration.register("movie-1")
        assertTrue(registration.isActive("movie-1"))
        assertFalse(registration.isActive("movie-2"))
        registration.release("movie-2")
        assertTrue(registration.isActive("movie-1"))
        registration.release("movie-1")
        assertFalse(registration.isActive("movie-1"))
    }

    @Test
    fun `replaced playback registration releases the previous record`() {
        val registration = LocalPlaybackRegistration()
        registration.register("movie-1")
        registration.register("movie-2")
        assertFalse(registration.isActive("movie-1"))
        assertTrue(registration.isActive("movie-2"))
        registration.release("movie-2")
        assertFalse(registration.isActive("movie-2"))
    }
}
