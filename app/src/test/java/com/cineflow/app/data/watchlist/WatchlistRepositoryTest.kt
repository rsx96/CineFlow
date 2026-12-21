package com.cineflow.app.data.watchlist

import com.cineflow.app.domain.model.SavedContentType
import com.cineflow.app.domain.model.SavedItem
import com.cineflow.app.ui.presentation.MainDispatcherRule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class WatchlistRepositoryTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeStorage : WatchlistStorage {
        var raw: String? = null
        var writeFailure: Throwable? = null
        var readFailure: Throwable? = null
        var writeCount = 0

        override fun readRaw(): String? {
            readFailure?.let { throw it }
            return raw
        }

        override fun writeRaw(json: String) {
            writeCount++
            writeFailure?.let { throw it }
            raw = json
        }
    }

    private fun repository(storage: FakeStorage) = DefaultWatchlistRepository(
        storage = storage,
        ioDispatcher = mainDispatcherRule.dispatcher,
    )

    private fun movie(
        id: Int,
        addedAt: Long = 100L,
        title: String = "Movie $id",
        rating: Double? = null,
    ) = SavedItem(SavedContentType.MOVIE, id, title, addedAt, rating = rating)

    private fun tv(
        id: Int,
        addedAt: Long = 100L,
        title: String = "Show $id",
    ) = SavedItem(SavedContentType.TV, id, title, addedAt)

    private fun storageError(result: WatchlistResult<*>): WatchlistError.Storage {
        assertTrue(result is WatchlistResult.Failure)
        val error = (result as WatchlistResult.Failure).error
        assertTrue(error is WatchlistError.Storage)
        return error as WatchlistError.Storage
    }

    private fun invalidInput(result: WatchlistResult<*>) {
        assertTrue(result is WatchlistResult.Failure)
        assertTrue((result as WatchlistResult.Failure).error is WatchlistError.InvalidInput)
    }

    @Test
    fun `movie add persists and exposes the item`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage()
        val repository = repository(storage)
        val item = movie(1)

        assertTrue(repository.add(item) is WatchlistResult.Success)

        assertEquals(listOf(item), repository.items.value)
        assertEquals(item, (repository.find(SavedContentType.MOVIE, 1) as WatchlistResult.Success).value)
        assertTrue(storage.raw!!.contains("movie:1") || storage.raw!!.contains("MOVIE"))
        assertEquals(1, storage.writeCount)
    }

    @Test
    fun `tv show add uses the tv identity`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = repository(FakeStorage())
        val item = tv(2)

        assertTrue(repository.add(item) is WatchlistResult.Success)

        assertEquals(listOf(item), repository.items.value)
        assertEquals("tv:2", item.key)
        assertEquals(item, (repository.find(SavedContentType.TV, 2) as WatchlistResult.Success).value)
        assertNull((repository.find(SavedContentType.MOVIE, 2) as WatchlistResult.Success).value)
    }

    @Test
    fun `movie and tv with the same numeric id remain separate`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = repository(FakeStorage())
        val film = movie(123, addedAt = 100L)
        val show = tv(123, addedAt = 200L)

        assertTrue(repository.add(film) is WatchlistResult.Success)
        assertTrue(repository.add(show) is WatchlistResult.Success)

        assertEquals(listOf(show, film), repository.items.value)
        assertEquals(film, (repository.find(SavedContentType.MOVIE, 123) as WatchlistResult.Success).value)
        assertEquals(show, (repository.find(SavedContentType.TV, 123) as WatchlistResult.Success).value)
    }

    @Test
    fun `duplicate add does not create a second item or rewrite storage`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage()
        val repository = repository(storage)

        assertTrue(repository.add(movie(7, addedAt = 100L)) is WatchlistResult.Success)
        assertTrue(repository.add(movie(7, addedAt = 900L)) is WatchlistResult.Success)

        assertEquals(1, repository.items.value.size)
        assertEquals(100L, repository.items.value.single().addedAtMillis)
        assertEquals(1, storage.writeCount)
    }

    @Test
    fun `metadata update preserves the original addedAtMillis`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = repository(FakeStorage())

        assertTrue(repository.add(movie(1, addedAt = 100L, title = "Old")) is WatchlistResult.Success)
        assertTrue(repository.add(movie(2, addedAt = 200L)) is WatchlistResult.Success)
        assertTrue(repository.add(movie(1, addedAt = 999L, title = "New", rating = 8.5)) is WatchlistResult.Success)

        val items = repository.items.value
        assertEquals(listOf("movie:2", "movie:1"), items.map { it.key })
        assertEquals("New", items.first { it.key == "movie:1" }.title)
        assertEquals(100L, items.first { it.key == "movie:1" }.addedAtMillis)
        assertEquals(8.5, items.first { it.key == "movie:1" }.rating!!, 0.0)
    }

    @Test
    fun `remove deletes only the requested composite identity`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage()
        val repository = repository(storage)
        repository.add(movie(1))
        repository.add(tv(1))

        assertTrue(repository.remove(SavedContentType.MOVIE, 1) is WatchlistResult.Success)
        assertEquals(listOf("tv:1"), repository.items.value.map { it.key })

        val writesAfterRemoval = storage.writeCount
        assertTrue(repository.remove(SavedContentType.MOVIE, 1) is WatchlistResult.Success)
        assertEquals(writesAfterRemoval, storage.writeCount)
    }

    @Test
    fun `find and isSaved use composite identity`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = repository(FakeStorage())
        repository.add(movie(5))
        repository.add(tv(5))

        assertEquals(true, (repository.isSaved(SavedContentType.MOVIE, 5) as WatchlistResult.Success).value)
        assertEquals(true, (repository.isSaved(SavedContentType.TV, 5) as WatchlistResult.Success).value)
        assertEquals(false, (repository.isSaved(SavedContentType.MOVIE, 6) as WatchlistResult.Success).value)
        assertEquals(
            "tv:5",
            (repository.find(SavedContentType.TV, 5) as WatchlistResult.Success).value!!.key,
        )
    }

    @Test
    fun `empty storage yields an empty watchlist`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage()
        val repository = repository(storage)

        assertTrue(repository.load() is WatchlistResult.Success)
        assertTrue(repository.items.value.isEmpty())
        assertNull((repository.find(SavedContentType.MOVIE, 1) as WatchlistResult.Success).value)
        assertEquals(false, (repository.isSaved(SavedContentType.TV, 1) as WatchlistResult.Success).value)
        assertNull(storage.raw)
    }

    @Test
    fun `state survives repository recreation over the same storage`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage()
        val first = repository(storage)
        first.add(movie(1, addedAt = 100L))
        first.add(tv(9, addedAt = 300L))
        first.add(movie(2, addedAt = 200L))

        val recreated = repository(storage)
        assertTrue(recreated.load() is WatchlistResult.Success)

        assertEquals(first.items.value, recreated.items.value)
        assertEquals(listOf("tv:9", "movie:2", "movie:1"), recreated.items.value.map { it.key })
    }

    @Test
    fun `malformed json fails without publishing or overwriting storage`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage().apply { raw = "{not-json" }
        val repository = repository(storage)

        storageError(repository.load())

        assertTrue(repository.items.value.isEmpty())
        assertEquals("{not-json", storage.raw)
        assertEquals(0, storage.writeCount)
        storageError(repository.add(movie(1)))
        assertEquals("{not-json", storage.raw)
    }

    @Test
    fun `invalid individual entries are skipped but valid entries survive`() = runTest(mainDispatcherRule.dispatcher) {
        val json = """
            [
              {"contentType":"MOVIE","contentId":1,"title":"Good","addedAtMillis":100},
              {"contentType":"MOVIE","contentId":0,"title":"Bad id","addedAtMillis":200},
              {"contentType":"TV","contentId":3,"title":"Good show","addedAtMillis":300}
            ]
        """.trimIndent()
        val storage = FakeStorage().apply { raw = json }
        val repository = repository(storage)

        assertTrue(repository.load() is WatchlistResult.Success)

        assertEquals(listOf("tv:3", "movie:1"), repository.items.value.map { it.key })
        assertEquals(json, storage.raw)
        assertEquals(0, storage.writeCount)
    }

    @Test
    fun `read failure is a storage error without publishing or writing`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage().apply { readFailure = IOException("unreadable") }
        val repository = repository(storage)

        storageError(repository.load())

        assertTrue(repository.items.value.isEmpty())
        assertEquals(0, storage.writeCount)
        assertNull(storage.raw)
        // A failed load does not mark storage as loaded, so a later successful read can recover.
        storage.readFailure = null
        storage.raw = "[{\"contentType\":\"MOVIE\",\"contentId\":1,\"title\":\"Recovered\",\"addedAtMillis\":100}]"
        assertTrue(repository.load() is WatchlistResult.Success)
        assertEquals(listOf("movie:1"), repository.items.value.map { it.key })
    }

    @Test
    fun `write failure is reported and can be retried`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage()
        val repository = repository(storage)
        storage.writeFailure = IOException("disk full")

        storageError(repository.add(movie(1)))

        assertTrue(repository.items.value.isEmpty())
        assertNull(storage.raw)

        storage.writeFailure = null
        assertTrue(repository.add(movie(1)) is WatchlistResult.Success)
        assertEquals(listOf("movie:1"), repository.items.value.map { it.key })
    }

    @Test
    fun `cancellation is not converted into a storage error`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage().apply { writeFailure = CancellationException("cancelled") }
        val repository = repository(storage)
        var caught: Throwable? = null

        try {
            repository.add(movie(1))
        } catch (failure: Throwable) {
            caught = failure
        }

        assertTrue(caught is CancellationException)
        assertTrue(repository.items.value.isEmpty())
        assertNull(storage.raw)
    }

    @Test
    fun `concurrent adds and removes keep state consistent`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage()
        val repository = repository(storage)

        (1..30).map { id ->
            launch { repository.add(movie(id)) }
        }.forEach { it.join() }
        advanceUntilIdle()
        assertEquals(30, repository.items.value.size)

        (1..15).map { id ->
            launch { repository.remove(SavedContentType.MOVIE, id) }
        }.forEach { it.join() }
        advanceUntilIdle()

        assertEquals(15, repository.items.value.size)
        assertTrue(repository.items.value.none { it.contentId <= 15 })
        assertTrue((16..30).all { id -> repository.items.value.any { it.contentId == id } })
    }

    @Test
    fun `concurrent duplicate adds of one key leave a single item`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = repository(FakeStorage())

        (1..10).map {
            launch { repository.add(movie(42, addedAt = 500L)) }
        }.forEach { it.join() }
        advanceUntilIdle()

        assertEquals(1, repository.items.value.size)
        assertEquals(500L, repository.items.value.single().addedAtMillis)
    }

    @Test
    fun `ordering is most recently added first with a deterministic tie break`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = repository(FakeStorage())

        listOf(
            movie(1, addedAt = 100L),
            movie(3, addedAt = 200L),
            movie(5, addedAt = 300L),
            movie(2, addedAt = 300L),
        ).forEach { assertTrue(repository.add(it) is WatchlistResult.Success) }

        assertEquals(
            listOf("movie:2", "movie:5", "movie:3", "movie:1"),
            repository.items.value.map { it.key },
        )
    }

    @Test
    fun `invalid ids and invalid model values are rejected`() = runTest(mainDispatcherRule.dispatcher) {
        assertThrows(IllegalArgumentException::class.java) { movie(0) }
        assertThrows(IllegalArgumentException::class.java) { movie(-1) }
        assertThrows(IllegalArgumentException::class.java) {
            SavedItem(SavedContentType.MOVIE, 1, " ", 100L)
        }
        assertThrows(IllegalArgumentException::class.java) { movie(1, rating = Double.NaN) }

        val repository = repository(FakeStorage())
        invalidInput(repository.remove(SavedContentType.MOVIE, 0))
        invalidInput(repository.find(SavedContentType.TV, -3))
        invalidInput(repository.isSaved(SavedContentType.MOVIE, 0))
        assertTrue(repository.items.value.isEmpty())
        assertFalse(repository.items.value.isNotEmpty())
    }
}
