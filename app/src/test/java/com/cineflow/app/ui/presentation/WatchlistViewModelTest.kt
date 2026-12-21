package com.cineflow.app.ui.presentation

import com.cineflow.app.data.watchlist.WatchlistError
import com.cineflow.app.data.watchlist.WatchlistRepository
import com.cineflow.app.data.watchlist.WatchlistResult
import com.cineflow.app.domain.model.SavedContentType
import com.cineflow.app.domain.model.SavedItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class WatchlistViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeWatchlistRepository : WatchlistRepository {
        override val items = MutableStateFlow<List<SavedItem>>(emptyList())

        var loadResult: WatchlistResult<Unit> = WatchlistResult.Success(Unit)
        var loadThrowable: Throwable? = null
        var loadCalls = 0
        var addHandler: (suspend (SavedItem) -> WatchlistResult<Unit>)? = null
        var removeHandler: (suspend (SavedContentType, Int) -> WatchlistResult<Unit>)? = null

        override suspend fun load(): WatchlistResult<Unit> {
            loadCalls++
            loadThrowable?.let { throw it }
            return loadResult
        }

        override suspend fun add(item: SavedItem): WatchlistResult<Unit> {
            addHandler?.let { return it(item) }
            val existing = items.value.firstOrNull { it.key == item.key }
            val resolved = if (existing != null) item.copy(addedAtMillis = existing.addedAtMillis) else item
            val next = items.value.filterNot { it.key == item.key } + resolved
            items.value = next.sortedWith(
                compareByDescending<SavedItem> { it.addedAtMillis }.thenBy { it.key },
            )
            return WatchlistResult.Success(Unit)
        }

        override suspend fun remove(contentType: SavedContentType, contentId: Int): WatchlistResult<Unit> {
            removeHandler?.let { return it(contentType, contentId) }
            items.value = items.value.filterNot { it.key == SavedItem.key(contentType, contentId) }
            return WatchlistResult.Success(Unit)
        }

        override suspend fun find(
            contentType: SavedContentType,
            contentId: Int,
        ): WatchlistResult<SavedItem?> = WatchlistResult.Success(
            items.value.firstOrNull { it.key == SavedItem.key(contentType, contentId) },
        )

        override suspend fun isSaved(
            contentType: SavedContentType,
            contentId: Int,
        ): WatchlistResult<Boolean> = WatchlistResult.Success(
            items.value.any { it.key == SavedItem.key(contentType, contentId) },
        )
    }

    private fun movie(id: Int, addedAt: Long = 100L, title: String = "Movie $id") =
        SavedItem(SavedContentType.MOVIE, id, title, addedAt)

    private fun tv(id: Int, addedAt: Long = 200L, title: String = "Show $id") =
        SavedItem(SavedContentType.TV, id, title, addedAt)

    private fun vm(repository: FakeWatchlistRepository) = WatchlistViewModel(repository)

    @Test
    fun `initial state is loading`() = runTest(mainDispatcherRule.dispatcher) {
        val state = vm(FakeWatchlistRepository()).uiState.value

        assertTrue(state.isLoading)
        assertTrue(state.items.isEmpty())
        assertFalse(state.isEmpty)
        assertNull(state.error)
        assertNull(state.operationError)
    }

    @Test
    fun `successful empty watchlist is a loaded state`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeWatchlistRepository()
        val viewModel = vm(repository)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.isEmpty)
        assertFalse(state.hasContent)
        assertNull(state.error)
        assertEquals(1, repository.loadCalls)
    }

    @Test
    fun `successful non-empty watchlist shows repository items`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeWatchlistRepository().apply { items.value = listOf(movie(1), tv(2)) }
        val viewModel = vm(repository)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertFalse(state.isEmpty)
        assertTrue(state.hasContent)
        assertEquals(listOf(movie(1), tv(2)), state.items)
    }

    @Test
    fun `repository updates are reflected without reloading`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeWatchlistRepository()
        val viewModel = vm(repository)
        advanceUntilIdle()
        val loadsBefore = repository.loadCalls

        repository.items.value = listOf(movie(5))
        advanceUntilIdle()

        assertEquals(listOf(movie(5)), viewModel.uiState.value.items)
        assertEquals(loadsBefore, repository.loadCalls)
    }

    @Test
    fun `adding a movie publishes the repository snapshot`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = vm(FakeWatchlistRepository())
        advanceUntilIdle()

        assertTrue(viewModel.add(movie(3)) is WatchlistResult.Success)
        advanceUntilIdle()

        assertEquals(listOf(movie(3)), viewModel.uiState.value.items)
        assertNull(viewModel.uiState.value.operationError)
    }

    @Test
    fun `adding a tv show publishes the repository snapshot`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = vm(FakeWatchlistRepository())
        advanceUntilIdle()

        assertTrue(viewModel.add(tv(4)) is WatchlistResult.Success)
        advanceUntilIdle()

        assertEquals(listOf(tv(4)), viewModel.uiState.value.items)
        assertEquals("tv:4", viewModel.uiState.value.items.single().key)
    }

    @Test
    fun `removing a saved item updates ui state`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeWatchlistRepository().apply { items.value = listOf(movie(1), tv(1)) }
        val viewModel = vm(repository)
        advanceUntilIdle()

        assertTrue(viewModel.remove(SavedContentType.MOVIE, 1) is WatchlistResult.Success)
        advanceUntilIdle()

        assertEquals(listOf(tv(1)), viewModel.uiState.value.items)
    }

    @Test
    fun `saved status lookup handles both content types`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeWatchlistRepository().apply { items.value = listOf(movie(1), tv(2)) }
        val viewModel = vm(repository)
        advanceUntilIdle()

        assertEquals(true, (viewModel.isSaved(SavedContentType.MOVIE, 1) as WatchlistResult.Success).value)
        assertEquals(false, (viewModel.isSaved(SavedContentType.MOVIE, 2) as WatchlistResult.Success).value)
        assertEquals(true, (viewModel.isSaved(SavedContentType.TV, 2) as WatchlistResult.Success).value)
        assertEquals(
            tv(2),
            (viewModel.find(SavedContentType.TV, 2) as WatchlistResult.Success).value,
        )
        assertNull((viewModel.find(SavedContentType.TV, 1) as WatchlistResult.Success).value)
    }

    @Test
    fun `same numeric movie and tv id are handled independently`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeWatchlistRepository().apply { items.value = listOf(movie(7), tv(7)) }
        val viewModel = vm(repository)
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.value.items.size)
        viewModel.remove(SavedContentType.TV, 7)
        advanceUntilIdle()

        assertEquals(listOf(movie(7)), viewModel.uiState.value.items)
        assertEquals(true, (viewModel.isSaved(SavedContentType.MOVIE, 7) as WatchlistResult.Success).value)
        assertEquals(false, (viewModel.isSaved(SavedContentType.TV, 7) as WatchlistResult.Success).value)
    }

    @Test
    fun `storage failure while loading is exposed as an error state`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeWatchlistRepository().apply {
            loadResult = WatchlistResult.Failure(WatchlistError.Storage(IOException("disk")))
        }
        val viewModel = vm(repository)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertFalse(state.isEmpty)
        assertTrue(state.error is WatchlistError.Storage)
        assertTrue(state.items.isEmpty())
    }

    @Test
    fun `add and remove failures are reported without pretending success`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeWatchlistRepository().apply {
            addHandler = { WatchlistResult.Failure(WatchlistError.InvalidInput("bad id")) }
            removeHandler = { _, _ -> WatchlistResult.Failure(WatchlistError.Storage(IOException("disk"))) }
        }
        val viewModel = vm(repository)
        advanceUntilIdle()

        val addResult = viewModel.add(movie(1))
        assertTrue(addResult is WatchlistResult.Failure)
        assertTrue(viewModel.uiState.value.operationError is WatchlistError.InvalidInput)
        assertTrue(viewModel.uiState.value.items.isEmpty())

        val removeResult = viewModel.remove(SavedContentType.MOVIE, 1)
        assertTrue(removeResult is WatchlistResult.Failure)
        assertTrue(viewModel.uiState.value.operationError is WatchlistError.Storage)

        viewModel.clearOperationError()
        assertNull(viewModel.uiState.value.operationError)
    }

    @Test
    fun `state recovers when repository data becomes available again`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeWatchlistRepository().apply {
            loadResult = WatchlistResult.Failure(WatchlistError.Storage(IOException("disk")))
        }
        val viewModel = vm(repository)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.error is WatchlistError.Storage)

        repository.items.value = listOf(movie(9))
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.error)
        assertEquals(listOf(movie(9)), viewModel.uiState.value.items)

        repository.items.value = emptyList()
        repository.loadResult = WatchlistResult.Success(Unit)
        viewModel.load()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isLoading)
        assertTrue(viewModel.uiState.value.isEmpty)
        assertNull(viewModel.uiState.value.error)
    }

    @Test
    fun `cancellation is preserved for operations and loading`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeWatchlistRepository().apply {
            addHandler = { throw CancellationException("cancelled add") }
        }
        val viewModel = vm(repository)
        advanceUntilIdle()
        var caught: Throwable? = null
        try {
            viewModel.add(movie(1))
        } catch (failure: Throwable) {
            caught = failure
        }
        assertTrue(caught is CancellationException)
        assertNull(viewModel.uiState.value.operationError)
        assertTrue(viewModel.uiState.value.items.isEmpty())

        // load() is fire-and-forget: a cancelled load leaves the loading state intact and emits no error.
        val cancelledLoadRepository = FakeWatchlistRepository().apply {
            loadThrowable = CancellationException("cancelled load")
        }
        val cancelledViewModel = vm(cancelledLoadRepository)
        advanceUntilIdle()

        assertTrue(cancelledViewModel.uiState.value.isLoading)
        assertNull(cancelledViewModel.uiState.value.error)
        assertNull(cancelledViewModel.uiState.value.operationError)
    }

    @Test
    fun `repeated interactions do not leave stale state`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = vm(FakeWatchlistRepository())
        advanceUntilIdle()

        repeat(5) {
            viewModel.add(movie(1))
            advanceUntilIdle()
            viewModel.remove(SavedContentType.MOVIE, 1)
            advanceUntilIdle()
            viewModel.add(tv(1))
            advanceUntilIdle()
            viewModel.remove(SavedContentType.TV, 1)
            advanceUntilIdle()
        }

        assertTrue(viewModel.uiState.value.items.isEmpty())
        assertTrue(viewModel.uiState.value.isEmpty)
        assertNull(viewModel.uiState.value.operationError)

        val older = CompletableDeferred<WatchlistResult<Unit>>()
        val newer = CompletableDeferred<WatchlistResult<Unit>>()
        val staleRepository = FakeWatchlistRepository().apply {
            addHandler = { item -> if (item.contentId == 1) older.await() else newer.await() }
        }
        val staleViewModel = vm(staleRepository)
        advanceUntilIdle()

        val first = launch { staleViewModel.add(movie(1)) }
        val second = launch { staleViewModel.add(movie(2)) }
        newer.complete(WatchlistResult.Success(Unit))
        second.join()
        older.complete(WatchlistResult.Failure(WatchlistError.Storage(IOException("stale"))))
        first.join()
        advanceUntilIdle()

        assertNull(staleViewModel.uiState.value.operationError)
    }

    @Test
    fun `saved item status flow observes individual changes`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeWatchlistRepository()
        val viewModel = vm(repository)
        advanceUntilIdle()

        val statusFlow = viewModel.savedItem(SavedContentType.MOVIE, 1)
        val observed = mutableListOf<SavedItem?>()
        val collector = launch { statusFlow.collect { observed.add(it) } }
        advanceUntilIdle()
        assertNull(observed.lastOrNull())

        repository.items.value = listOf(movie(1))
        advanceUntilIdle()
        assertEquals(movie(1), observed.last())

        repository.items.value = emptyList()
        advanceUntilIdle()
        assertNull(observed.last())

        collector.cancel()
    }
}
