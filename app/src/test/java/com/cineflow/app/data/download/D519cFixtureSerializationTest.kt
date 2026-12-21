package com.cineflow.app.data.download

import com.cineflow.app.domain.download.DownloadMediaType
import com.cineflow.app.domain.download.DownloadedItem
import java.io.ByteArrayInputStream
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.xml.sax.InputSource

/**
 * D5.0.19-C2: host-side proof that fixture catalog artifacts are produced by CineFlow's real
 * serializer and survive a SharedPreferences XML round trip. No device is involved.
 */
class D519cFixtureSerializationTest {

    private val json = DownloadJson.instance

    private fun movieFixture() = DownloadedItem(
        mediaType = DownloadMediaType.MOVIE,
        contentId = 990_000_001,
        fileName = "movie-990000001",
        format = "FMP4",
        sizeBytes = 64L,
        completedAtMillis = 9_900_000_000_000L,
        title = "D519C Fixture Movie",
    )

    private fun episodeFixture() = DownloadedItem(
        mediaType = DownloadMediaType.TV_EPISODE,
        contentId = 990_000_002,
        seasonNumber = 99,
        episodeNumber = 99,
        fileName = "tv-990000002-s99-e99",
        format = "FMP4",
        sizeBytes = 64L,
        completedAtMillis = 9_900_000_000_001L,
        title = "D519C Fixture Episode",
    )

    private fun baselineRecord() = DownloadedItem(
        mediaType = DownloadMediaType.MOVIE,
        contentId = 1,
        fileName = "movie-1",
        format = "FMP4",
        sizeBytes = 128L,
        completedAtMillis = 9_800_000_000_000L,
        title = "Baseline Movie",
    )

    private fun serialize(record: DownloadedItem): String = json.encodeToString(DownloadedItem.serializer(), record)

    private fun xmlEscape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun xmlUnescape(value: String): String = value
        .replace("&apos;", "'")
        .replace("&quot;", "\"")
        .replace("&gt;", ">")
        .replace("&lt;", "<")
        .replace("&amp;", "&")

    private fun prefsXml(values: Map<String, String>): String =
        "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n" +
            values.entries.sortedBy { it.key }.joinToString("\n") { (name, value) ->
                "    <string name=\"${xmlEscape(name)}\">${xmlEscape(value)}</string>"
            } + "\n</map>\n"

    private fun parsePrefsXml(xml: String): Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        return factory.newDocumentBuilder().parse(InputSource(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8))))
    }

    private fun readPrefsValues(xml: String): Map<String, String> {
        val doc = parsePrefsXml(xml)
        val nodes = doc.getElementsByTagName("string")
        val result = mutableMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            result[node.attributes.getNamedItem("name").nodeValue] = node.textContent
        }
        return result
    }

    /** Textual insertion of production-serialized records into a production-serialized array. */
    private fun insertRecords(baselineArray: String, vararg records: DownloadedItem): String {
        val inner = baselineArray.removePrefix("[").removeSuffix("]")
        val additions = records.joinToString(",") { serialize(it) }
        return if (inner.isBlank()) "[$additions]" else "[$inner,$additions]"
    }

    private fun artifactsDir(): File = File(System.getProperty("user.dir"), "build/d519c-fixtures").also {
        if (!it.exists()) assertTrue("artifact dir must be creatable", it.mkdirs())
    }

    private fun writeArtifact(name: String, content: String) {
        File(artifactsDir(), name).writeText(content, Charsets.UTF_8)
    }

    @Test
    fun movieFixtureSerializationRoundTrip() {
        val record = movieFixture()
        val serialized = serialize(record)
        assertEquals(record, json.decodeFromString<DownloadedItem>(serialized))
        assertTrue(serialized.contains("\"movie-990000001\""))
        assertFalse("null optional fields must be omitted", serialized.contains("seasonNumber"))
        assertFalse("null optional fields must be omitted", serialized.contains("posterPath"))
        writeArtifact("fixture-movie.json", serialized)
        writeArtifact("fixture-movie.xml.txt", xmlEscape(serialized))
    }

    @Test
    fun tvFixtureSerializationRoundTrip() {
        val record = episodeFixture()
        val serialized = serialize(record)
        assertEquals(record, json.decodeFromString<DownloadedItem>(serialized))
        assertTrue(serialized.contains("\"seasonNumber\":99"))
        assertTrue(serialized.contains("\"episodeNumber\":99"))
        assertFalse("null optional fields must be omitted", serialized.contains("posterPath"))
        writeArtifact("fixture-tv.json", serialized)
        writeArtifact("fixture-tv.xml.txt", xmlEscape(serialized))
    }

    @Test
    fun xmlEscapingPreservesSerializedJsonExactly() {
        for (serialized in listOf(serialize(movieFixture()), serialize(episodeFixture()))) {
            val escaped = xmlEscape(serialized)
            assertTrue(escaped.contains("&quot;"))
            assertFalse(escaped.contains("\""))
            assertEquals(serialized, xmlUnescape(escaped))
        }
    }

    @Test
    fun sharedPreferencesXmlRoundTripPreservesRecordsUnrelatedKeysAndMarker() {
        val items = "[${serialize(movieFixture())},${serialize(episodeFixture())}]"
        val expected = mapOf(
            "unrelated.keep" to "keep-me",
            DownloadStorageContract.MIGRATION_KEY to DownloadStorageContract.MIGRATION_MARKER_VALUE,
            DownloadStorageContract.ITEMS_KEY to items,
        )
        val xml = prefsXml(expected)
        assertEquals(expected, readPrefsValues(xml))
        assertEquals(
            listOf(movieFixture(), episodeFixture()),
            json.decodeFromString<List<DownloadedItem>>(readPrefsValues(xml)[DownloadStorageContract.ITEMS_KEY]!!),
        )
        writeArtifact("sample-downloads-with-fixtures.xml", xml)
    }

    @Test
    fun fixtureInsertionPreservesBaselineRecords() {
        val baseline = "[${serialize(baselineRecord())}]"
        val updated = insertRecords(baseline, movieFixture(), episodeFixture())
        assertEquals(
            listOf(baselineRecord(), movieFixture(), episodeFixture()),
            json.decodeFromString<List<DownloadedItem>>(updated),
        )
        val xml = prefsXml(
            mapOf(
                "unrelated.keep" to "keep-me",
                DownloadStorageContract.MIGRATION_KEY to DownloadStorageContract.MIGRATION_MARKER_VALUE,
                DownloadStorageContract.ITEMS_KEY to updated,
            ),
        )
        assertEquals(updated, readPrefsValues(xml)[DownloadStorageContract.ITEMS_KEY])
        writeArtifact("sample-baseline.json", baseline)
    }

    /** Mirrors the PowerShell harness: insert already-escaped fixture values into an escaped array. */
    @Test
    fun escapedInsertionMatchesProductionSerialization() {
        val baselineEscaped = xmlEscape("[${serialize(baselineRecord())}]")
        val movieEscaped = xmlEscape(serialize(movieFixture()))
        val tvEscaped = xmlEscape(serialize(episodeFixture()))
        val inner = baselineEscaped.substring(1, baselineEscaped.length - 1)
        val newEscaped = "[$inner,$movieEscaped,$tvEscaped]"
        val newJson = xmlUnescape(newEscaped)
        assertEquals(
            listOf(baselineRecord(), movieFixture(), episodeFixture()),
            json.decodeFromString<List<DownloadedItem>>(newJson),
        )
        val xml = prefsXml(
            mapOf(
                "unrelated.keep" to "keep-me",
                DownloadStorageContract.MIGRATION_KEY to DownloadStorageContract.MIGRATION_MARKER_VALUE,
                DownloadStorageContract.ITEMS_KEY to newJson,
            ),
        )
        // The XML parser returns the unescaped JSON, which must equal production serialization.
        assertEquals(newJson, readPrefsValues(xml)[DownloadStorageContract.ITEMS_KEY])
        assertEquals(newEscaped, xmlEscape(readPrefsValues(xml)[DownloadStorageContract.ITEMS_KEY]!!))
    }

    // --- Fixture selection contract mirrored from d519c-fixture-harness.ps1 ---

    private enum class FixtureKind(
        val id: String,
        val file: String,
        val jsonArtifact: String,
        val xmlArtifact: String,
    ) {
        MOVIE("movie-990000001", "movie-990000001.mp4", "fixture-movie.json", "fixture-movie.xml.txt"),
        TV("tv-990000002-s99-e99", "tv-990000002-s99-e99.mp4", "fixture-tv.json", "fixture-tv.xml.txt"),
    }

    private sealed interface SelectionResult {
        data class Selected(val kind: FixtureKind) : SelectionResult
        data object Missing : SelectionResult
        data object Invalid : SelectionResult
    }

    private fun selectFixture(raw: String?): SelectionResult = when {
        raw.isNullOrBlank() -> SelectionResult.Missing
        raw.equals("Movie", ignoreCase = false) -> SelectionResult.Selected(FixtureKind.MOVIE)
        raw.equals("TV", ignoreCase = false) -> SelectionResult.Selected(FixtureKind.TV)
        else -> SelectionResult.Invalid
    }

    private fun recordFor(kind: FixtureKind): DownloadedItem =
        if (kind == FixtureKind.MOVIE) movieFixture() else episodeFixture()

    private fun ensureArtifacts() {
        for (kind in FixtureKind.entries) {
            val serialized = serialize(recordFor(kind))
            writeArtifact(kind.jsonArtifact, serialized)
            writeArtifact(kind.xmlArtifact, xmlEscape(serialized))
        }
    }

    private fun cleanupTargets(kind: FixtureKind): Set<String> = setOf(kind.file)

    @Test
    fun movieSelectionYieldsOnlyMovieFixture() {
        ensureArtifacts()
        val selected = selectFixture("Movie") as SelectionResult.Selected
        assertEquals(FixtureKind.MOVIE, selected.kind)
        assertEquals("movie-990000001", selected.kind.id)
        assertEquals("movie-990000001.mp4", selected.kind.file)
        assertEquals(
            serialize(movieFixture()),
            File(artifactsDir(), selected.kind.jsonArtifact).readText(Charsets.UTF_8),
        )
        assertFalse(selected.kind.id.contains("tv-"))
    }

    @Test
    fun tvSelectionYieldsOnlyTvFixture() {
        ensureArtifacts()
        val selected = selectFixture("TV") as SelectionResult.Selected
        assertEquals(FixtureKind.TV, selected.kind)
        assertEquals("tv-990000002-s99-e99", selected.kind.id)
        assertEquals("tv-990000002-s99-e99.mp4", selected.kind.file)
        assertEquals(
            serialize(episodeFixture()),
            File(artifactsDir(), selected.kind.jsonArtifact).readText(Charsets.UTF_8),
        )
        assertFalse(selected.kind.id.startsWith("movie-"))
    }

    @Test
    fun missingAndEmptySelectionRejected() {
        assertEquals(SelectionResult.Missing, selectFixture(null))
        assertEquals(SelectionResult.Missing, selectFixture(""))
        assertEquals(SelectionResult.Missing, selectFixture("   "))
    }

    @Test
    fun invalidSelectionRejected() {
        assertEquals(SelectionResult.Invalid, selectFixture("Both"))
        assertEquals(SelectionResult.Invalid, selectFixture("Movie,TV"))
        assertEquals(SelectionResult.Invalid, selectFixture("movie"))
    }

    @Test
    fun movieCleanupTargetsOnlyMovieFile() {
        val targets = cleanupTargets(FixtureKind.MOVIE)
        assertEquals(setOf("movie-990000001.mp4"), targets)
        assertFalse(FixtureKind.TV.file in targets)
    }

    @Test
    fun tvCleanupTargetsOnlyTvFile() {
        val targets = cleanupTargets(FixtureKind.TV)
        assertEquals(setOf("tv-990000002-s99-e99.mp4"), targets)
        assertFalse(FixtureKind.MOVIE.file in targets)
    }

    @Test
    fun selectedInsertionContainsOnlySelectedRecord() {
        val baseline = "[${serialize(baselineRecord())}]"
        for (kind in FixtureKind.entries) {
            val updated = insertRecords(baseline, recordFor(kind))
            val ids = json.decodeFromString<List<DownloadedItem>>(updated).map { it.id }
            assertEquals(listOf("movie-1", kind.id), ids)
            val other = if (kind == FixtureKind.MOVIE) FixtureKind.TV.id else FixtureKind.MOVIE.id
            assertFalse("unselected fixture must be absent", other in ids)
        }
    }
}
