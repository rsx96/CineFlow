package com.cineflow.app.data.download

import com.cineflow.app.domain.download.DownloadedItem
import java.io.File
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

/** Local, observable catalog of completed downloads. No media file is read, moved, or deleted here. */
interface DownloadRepository {
    val items: StateFlow<List<DownloadedItem>>

    suspend fun load(): DownloadResult<Unit>

    /** Inserts the record, or updates an existing record while keeping its original completion time. */
    suspend fun add(item: DownloadedItem): DownloadResult<Unit>

    suspend fun remove(id: String): DownloadResult<Unit>

    /** Explicit, one-time recovery of pre-catalogue files. Never called automatically. */
    suspend fun recoverLegacy(
        directory: File,
        validate: (File, String, String?) -> File?,
    ): RecoveryResult
}

class DefaultDownloadRepository(
    private val storage: DownloadStorage,
    private val json: Json = DownloadJson.instance,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : DownloadRepository {

    private val mutex = Mutex()
    private val _items = MutableStateFlow<List<DownloadedItem>>(emptyList())
    override val items: StateFlow<List<DownloadedItem>> = _items.asStateFlow()

    private var loaded = false

    override suspend fun load(): DownloadResult<Unit> = mutex.withLock { loadLocked() }

    private suspend fun loadLocked(): DownloadResult<Unit> {
        if (loaded) return DownloadResult.Success(Unit)

        val raw = try {
            withContext(ioDispatcher) { storage.readRaw() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            return DownloadResult.Failure(DownloadError.Storage(failure))
        }

        return when (val decoded = decodeRecords(raw)) {
            is DownloadResult.Failure -> decoded
            is DownloadResult.Success -> {
                _items.value = decoded.value
                loaded = true
                DownloadResult.Success(Unit)
            }
        }
    }

    /** Shared decode used by normal loading and recovery; corrupt storage is never empty. */
    private fun decodeRecords(raw: String?): DownloadResult<List<DownloadedItem>> {
        if (raw == null) return DownloadResult.Success(emptyList())
        val array = try {
            json.parseToJsonElement(raw) as? JsonArray
                ?: return DownloadResult.Failure(
                    DownloadError.Storage(IllegalArgumentException("Stored download catalog is not a JSON array")),
                )
        } catch (failure: Throwable) {
            return DownloadResult.Failure(DownloadError.Storage(failure))
        }

        val decoded = mutableListOf<DownloadedItem>()
        val seen = HashSet<String>()
        for (element in array) {
            val item = runCatching { json.decodeFromJsonElement(DownloadedItem.serializer(), element) }.getOrNull()
                ?: continue
            if (seen.add(item.id)) decoded += item
        }
        return DownloadResult.Success(decoded.sortedWith(ORDER))
    }

    override suspend fun add(item: DownloadedItem): DownloadResult<Unit> = mutate(
        validate = { if (item.fileName != item.id) "File name must match content identity" else null },
    ) { current ->
        val existing = current.firstOrNull { it.id == item.id }
        val resolved = if (existing != null) item.copy(completedAtMillis = existing.completedAtMillis) else item
        val replaced = current.map { if (it.id == item.id) resolved else it }
        if (existing == null) replaced + resolved else replaced
    }

    override suspend fun remove(id: String): DownloadResult<Unit> = mutate(
        validate = { if (id.isBlank()) "Record id must not be blank" else null },
    ) { current -> current.filterNot { it.id == id } }

    override suspend fun recoverLegacy(
        directory: File,
        validate: (File, String, String?) -> File?,
    ): RecoveryResult = mutex.withLock {
        val marker = try {
            withContext(ioDispatcher) { storage.readMarker() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            return RecoveryResult.Failed(DownloadError.Storage(failure))
        }
        if (marker != null) return RecoveryResult.AlreadyCompleted

        val raw = try {
            withContext(ioDispatcher) { storage.readRaw() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            return RecoveryResult.Failed(DownloadError.Storage(failure))
        }

        val existing = when (val decoded = decodeRecords(raw)) {
            is DownloadResult.Failure -> return RecoveryResult.Failed(decoded.error)
            is DownloadResult.Success -> decoded.value
        }

        val discovery = try {
            withContext(ioDispatcher) { discoverLegacyFiles(directory, validate) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            return RecoveryResult.Failed(DownloadError.Storage(failure))
        }

        val existingIds = existing.map { it.id }.toSet()
        var alreadyPresent = 0
        val additions = mutableListOf<DownloadedItem>()
        for (record in discovery.candidates) {
            if (record.id in existingIds) alreadyPresent++ else additions += record
        }
        val combined = (existing + additions).sortedWith(ORDER)

        val encoded = try {
            json.encodeToString(combined)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            return RecoveryResult.Failed(DownloadError.Storage(failure))
        }

        try {
            withContext(ioDispatcher) {
                storage.commitWithMarker(encoded, DownloadStorageContract.MIGRATION_MARKER_VALUE)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            // No marker and no published change: the next explicit run may retry.
            return RecoveryResult.Failed(DownloadError.Storage(failure))
        }

        _items.value = combined
        loaded = true
        RecoveryResult.Completed(
            RecoverySummary(
                discovered = discovery.candidates.size,
                imported = additions.size,
                skipped = discovery.rejected,
                alreadyPresent = alreadyPresent,
            ),
        )
    }

    private suspend fun mutate(
        validate: () -> String? = { null },
        transform: (List<DownloadedItem>) -> List<DownloadedItem>,
    ): DownloadResult<Unit> = mutex.withLock {
        validate()?.let { return DownloadResult.Failure(DownloadError.InvalidInput(it)) }

        val loadResult = loadLocked()
        if (loadResult is DownloadResult.Failure) return loadResult

        val current = _items.value
        val updated = transform(current).sortedWith(ORDER)
        if (updated == current) return DownloadResult.Success(Unit)

        val encoded = try {
            json.encodeToString(updated)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            return DownloadResult.Failure(DownloadError.Storage(failure))
        }

        try {
            withContext(ioDispatcher) { storage.writeRaw(encoded) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            // In-memory state and published snapshot stay untouched on a failed write.
            return DownloadResult.Failure(DownloadError.Storage(failure))
        }

        _items.value = updated
        DownloadResult.Success(Unit)
    }

    private companion object {
        val ORDER: Comparator<DownloadedItem> =
            compareByDescending<DownloadedItem> { it.completedAtMillis }.thenBy { it.id }
    }
}
