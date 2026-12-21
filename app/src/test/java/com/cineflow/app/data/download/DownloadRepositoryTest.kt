package com.cineflow.app.data.download

import android.content.SharedPreferences
import com.cineflow.app.domain.download.DownloadMediaType
import com.cineflow.app.domain.download.DownloadedItem
import com.cineflow.app.ui.presentation.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadRepositoryTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeStorage : DownloadStorage {
        var raw: String? = null
        var marker: String? = null
        var writeFailure: Throwable? = null
        var writeCount = 0

        override fun readRaw(): String? = raw

        override fun writeRaw(json: String) {
            writeFailure?.let { throw it }
            writeCount++
            raw = json
        }

        override fun readMarker(): String? = marker

        override suspend fun commitWithMarker(json: String, markerValue: String) {
            writeFailure?.let { throw it }
            writeCount++
            raw = json
            marker = markerValue
        }
    }

    private fun repository(storage: DownloadStorage) = DefaultDownloadRepository(
        storage = storage,
        ioDispatcher = mainDispatcherRule.dispatcher,
    )

    private fun movie(
        id: Int = 101,
        completedAt: Long = 1_000L,
        title: String? = "Movie $id",
    ) = DownloadedItem(
        mediaType = DownloadMediaType.MOVIE,
        contentId = id,
        fileName = "movie-$id",
        format = "FMP4",
        sizeBytes = 4_096L,
        completedAtMillis = completedAt,
        title = title,
    )

    private fun episode(
        showId: Int = 202,
        season: Int = 2,
        episode: Int = 3,
        completedAt: Long = 2_000L,
    ) = DownloadedItem(
        mediaType = DownloadMediaType.TV_EPISODE,
        contentId = showId,
        seasonNumber = season,
        episodeNumber = episode,
        fileName = "tv-$showId-s$season-e$episode",
        format = "MPEG_TS",
        sizeBytes = 8_192L,
        completedAtMillis = completedAt,
        title = "Episode $episode",
    )

    @Test
    fun `empty repository loads no records`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = repository(FakeStorage())

        assertTrue(repository.load() is DownloadResult.Success)
        assertTrue(repository.items.value.isEmpty())
    }

    @Test
    fun `save and reload after a new repository instance keeps the record`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage()
        val first = repository(storage)
        val record = movie()

        assertTrue(first.add(record) is DownloadResult.Success)
        val second = repository(storage)
        assertTrue(second.load() is DownloadResult.Success)

        assertEquals(listOf(record), second.items.value)
    }

    @Test
    fun `multiple records are listed newest first with stable identities`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = repository(FakeStorage())
        repository.add(movie(id = 101, completedAt = 1_000L))
        repository.add(episode(showId = 202, season = 2, episode = 3, completedAt = 2_000L))

        assertEquals(
            listOf("tv-202-s2-e3", "movie-101"),
            repository.items.value.map { it.id },
        )
    }

    @Test
    fun `upsert is idempotent and keeps the original completion time`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage()
        val repository = repository(storage)

        assertTrue(repository.add(movie(id = 7, completedAt = 100L, title = "Old")) is DownloadResult.Success)
        assertTrue(repository.add(movie(id = 7, completedAt = 100L, title = "Old")) is DownloadResult.Success)
        assertEquals(1, storage.writeCount)

        assertTrue(repository.add(movie(id = 7, completedAt = 999L, title = "New")) is DownloadResult.Success)
        val records = repository.items.value
        assertEquals(1, records.size)
        assertEquals(100L, records.single().completedAtMillis)
        assertEquals("New", records.single().title)
    }

    @Test
    fun `remove deletes only the requested identity`() = runTest(mainDispatcherRule.dispatcher) {
        val repository = repository(FakeStorage())
        repository.add(movie(id = 1))
        repository.add(movie(id = 2))

        assertTrue(repository.remove("movie-1") is DownloadResult.Success)
        assertEquals(listOf("movie-2"), repository.items.value.map { it.id })
    }

    @Test
    fun `movie record validation rejects invalid identity fields`() {
        assertThrows(IllegalArgumentException::class.java) {
            DownloadedItem(
                mediaType = DownloadMediaType.MOVIE,
                contentId = 0,
                fileName = "movie-0",
                completedAtMillis = 1L,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            DownloadedItem(
                mediaType = DownloadMediaType.MOVIE,
                contentId = 1,
                seasonNumber = 2,
                fileName = "movie-1",
                completedAtMillis = 1L,
            )
        }
    }

    @Test
    fun `tv episode record validation rejects invalid season and episode`() {
        assertThrows(IllegalArgumentException::class.java) {
            DownloadedItem(
                mediaType = DownloadMediaType.TV_EPISODE,
                contentId = 1,
                seasonNumber = -1,
                episodeNumber = 2,
                fileName = "tv-1-s-1-e2",
                completedAtMillis = 1L,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            DownloadedItem(
                mediaType = DownloadMediaType.TV_EPISODE,
                contentId = 1,
                seasonNumber = 1,
                episodeNumber = 0,
                fileName = "tv-1-s1-e0",
                completedAtMillis = 1L,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            DownloadedItem(
                mediaType = DownloadMediaType.TV_EPISODE,
                contentId = 1,
                fileName = "tv-1",
                completedAtMillis = 1L,
            )
        }
    }

    @Test
    fun `malformed stored JSON fails safely without clearing state`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage().apply { raw = "{not json" }
        val repository = repository(storage)

        val result = repository.load()
        assertTrue(result is DownloadResult.Failure)
        assertTrue((result as DownloadResult.Failure).error is DownloadError.Storage)
        assertTrue(repository.items.value.isEmpty())
        assertEquals("{not json", storage.raw)
    }

    @Test
    fun `unknown and missing optional fields decode with null defaults`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage().apply {
            raw = """[{"mediaType":"MOVIE","contentId":5,"fileName":"movie-5","completedAtMillis":9,"futureField":true}]"""
        }
        val repository = repository(storage)

        assertTrue(repository.load() is DownloadResult.Success)
        val record = repository.items.value.single()
        assertNull(record.title)
        assertNull(record.posterPath)
        assertNull(record.qualityIndex)
        assertNull(record.format)
        assertNull(record.sizeBytes)
    }

    @Test
    fun `invalid entries are skipped while valid entries survive`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage().apply {
            raw = """[{"mediaType":"MOVIE","contentId":0,"fileName":"movie-0","completedAtMillis":1}, {"mediaType":"MOVIE","contentId":6,"fileName":"movie-6","completedAtMillis":2}]"""
        }
        val repository = repository(storage)

        assertTrue(repository.load() is DownloadResult.Success)
        assertEquals(listOf("movie-6"), repository.items.value.map { it.id })
    }

    @Test
    fun `storage writes only the download items key and preserves unrelated keys`() {
        val prefs = FakeSharedPreferences().apply {
            edit().putString("unrelated.key", "keep-me").commit()
        }
        val storage = SharedPreferencesDownloadStorage(prefs)
        storage.writeRaw("[]")

        assertEquals("keep-me", prefs.getString("unrelated.key", null))
        assertEquals("[]", prefs.getString(DownloadStorageContract.ITEMS_KEY, null))
    }

    @Test
    fun `stored json contains no absolute or machine specific paths`() = runTest(mainDispatcherRule.dispatcher) {
        val storage = FakeStorage()
        val repository = repository(storage)
        repository.add(movie(id = 9))

        val raw = storage.raw!!
        assertFalse(raw.contains("/data/"))
        assertFalse(raw.contains("C:\\"))
        assertTrue(raw.contains("movie-9"))
    }

    @Test
    fun `record rejects filenames that are not deterministic safe base names`() {
        assertThrows(IllegalArgumentException::class.java) {
            DownloadedItem(
                mediaType = DownloadMediaType.MOVIE,
                contentId = 1,
                fileName = "/data/user/0/movie-1",
                completedAtMillis = 1L,
            )
        }
    }

    private class FakeSharedPreferences : SharedPreferences {
        private val values = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(values)
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun getString(key: String?, defValue: String?): String? =
            values[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
            @Suppress("UNCHECKED_CAST")
            return values[key] as? MutableSet<String> ?: defValues
        }
        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private inner class EditorImpl : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                pending[key!!] = value
                return this
            }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor {
                pending[key!!] = values
                return this
            }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
                pending[key!!] = value
                return this
            }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
                pending[key!!] = value
                return this
            }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
                pending[key!!] = value
                return this
            }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
                pending[key!!] = value
                return this
            }
            override fun remove(key: String?): SharedPreferences.Editor {
                pending[key!!] = REMOVED
                return this
            }
            override fun clear(): SharedPreferences.Editor {
                pending[ALL] = Unit
                return this
            }
            override fun commit(): Boolean {
                if (pending.containsKey(ALL)) this@FakeSharedPreferences.values.clear()
                pending.forEach { (k, v) ->
                    if (v === REMOVED) this@FakeSharedPreferences.values.remove(k)
                    else if (k != ALL) this@FakeSharedPreferences.values[k] = v
                }
                pending.clear()
                return true
            }
            override fun apply() {
                commit()
            }
        }

        private companion object {
            val REMOVED = Any()
            const val ALL = "__all__"
        }
    }
}
