package com.cineflow.app.data.watchlist

import com.cineflow.app.domain.model.SavedContentType
import com.cineflow.app.domain.model.SavedItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

/**
 * Local, observable Watchlist store.
 *
 * [items] is the authoritative snapshot for observers; mutating calls publish a new value only
 * after the write has been persisted. All lookups use the composite `movie:<id>` / `tv:<id>` key so
 * equal numeric IDs across content types never collide.
 */
interface WatchlistRepository {
    val items: StateFlow<List<SavedItem>>

    /** Loads from storage once; subsequent calls are no-ops until a later milestone adds refresh. */
    suspend fun load(): WatchlistResult<Unit>

    /** Adds the item, or updates metadata of an existing item while keeping its original timestamp. */
    suspend fun add(item: SavedItem): WatchlistResult<Unit>

    suspend fun remove(contentType: SavedContentType, contentId: Int): WatchlistResult<Unit>

    suspend fun find(contentType: SavedContentType, contentId: Int): WatchlistResult<SavedItem?>

    suspend fun isSaved(contentType: SavedContentType, contentId: Int): WatchlistResult<Boolean>
}

class DefaultWatchlistRepository(
    private val storage: WatchlistStorage,
    private val json: Json = WatchlistJson.instance,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : WatchlistRepository {

    private val mutex = Mutex()
    private val _items = MutableStateFlow<List<SavedItem>>(emptyList())
    override val items: StateFlow<List<SavedItem>> = _items.asStateFlow()

    /** False until a successful decode (including "no stored data") has completed. */
    private var loaded = false

    override suspend fun load(): WatchlistResult<Unit> = mutex.withLock { loadLocked() }

    private suspend fun loadLocked(): WatchlistResult<Unit> {
        if (loaded) return WatchlistResult.Success(Unit)

        val raw = try {
            withContext(ioDispatcher) { storage.readRaw() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            return WatchlistResult.Failure(WatchlistError.Storage(failure))
        }

        if (raw == null) {
            _items.value = emptyList()
            loaded = true
            return WatchlistResult.Success(Unit)
        }

        val array = try {
            json.parseToJsonElement(raw) as? JsonArray
                ?: return WatchlistResult.Failure(
                    WatchlistError.Storage(IllegalArgumentException("Stored Watchlist is not a JSON array")),
                )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            // Never publish an empty list or overwrite storage after a decode failure.
            return WatchlistResult.Failure(WatchlistError.Storage(failure))
        }

        val decoded = mutableListOf<SavedItem>()
        val seen = HashSet<String>()
        for (element in array) {
            // Skip only the invalid entry; keep every other valid entry.
            val item = runCatching { json.decodeFromJsonElement(SavedItem.serializer(), element) }.getOrNull()
                ?: continue
            if (seen.add(item.key)) decoded += item
        }

        _items.value = decoded.sortedWith(ORDER)
        loaded = true
        return WatchlistResult.Success(Unit)
    }

    override suspend fun add(item: SavedItem): WatchlistResult<Unit> = mutate(
        validate = { if (item.contentId <= 0) "TMDB id must be positive" else null },
    ) { current ->
        val existing = current.firstOrNull { it.key == item.key }
        val resolved = if (existing != null) item.copy(addedAtMillis = existing.addedAtMillis) else item
        val replaced = current.map { if (it.key == item.key) resolved else it }
        if (existing == null) replaced + resolved else replaced
    }

    override suspend fun remove(contentType: SavedContentType, contentId: Int): WatchlistResult<Unit> =
        mutate(validate = { invalidIdMessage(contentId) }) { current ->
            current.filterNot { it.key == SavedItem.key(contentType, contentId) }
        }

    override suspend fun find(
        contentType: SavedContentType,
        contentId: Int,
    ): WatchlistResult<SavedItem?> = mutex.withLock {
        invalidIdMessage(contentId)?.let {
            return WatchlistResult.Failure(WatchlistError.InvalidInput(it))
        }
        val loadedResult = loadLocked()
        if (loadedResult is WatchlistResult.Failure) return loadedResult
        WatchlistResult.Success(
            _items.value.firstOrNull { it.key == SavedItem.key(contentType, contentId) },
        )
    }

    override suspend fun isSaved(
        contentType: SavedContentType,
        contentId: Int,
    ): WatchlistResult<Boolean> = mutex.withLock {
        invalidIdMessage(contentId)?.let {
            return WatchlistResult.Failure(WatchlistError.InvalidInput(it))
        }
        val loadedResult = loadLocked()
        if (loadedResult is WatchlistResult.Failure) return loadedResult
        WatchlistResult.Success(
            _items.value.any { it.key == SavedItem.key(contentType, contentId) },
        )
    }

    private suspend fun mutate(
        validate: () -> String? = { null },
        transform: (List<SavedItem>) -> List<SavedItem>,
    ): WatchlistResult<Unit> = mutex.withLock {
        validate()?.let { return WatchlistResult.Failure(WatchlistError.InvalidInput(it)) }

        val loadResult = loadLocked()
        if (loadResult is WatchlistResult.Failure) return loadResult

        val current = _items.value
        val updated = transform(current).sortedWith(ORDER)
        if (updated == current) return WatchlistResult.Success(Unit)

        val encoded = try {
            json.encodeToString(updated)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            return WatchlistResult.Failure(WatchlistError.Storage(failure))
        }

        try {
            withContext(ioDispatcher) { storage.writeRaw(encoded) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            // In-memory state and published snapshot both stay untouched on a failed write.
            return WatchlistResult.Failure(WatchlistError.Storage(failure))
        }

        _items.value = updated
        WatchlistResult.Success(Unit)
    }

    private fun invalidIdMessage(contentId: Int): String? =
        if (contentId > 0) null else "TMDB id must be positive: $contentId"

    private companion object {
        val ORDER: Comparator<SavedItem> =
            compareByDescending<SavedItem> { it.addedAtMillis }.thenBy { it.key }
    }
}
