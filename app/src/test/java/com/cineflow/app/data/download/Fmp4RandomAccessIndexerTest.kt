package com.cineflow.app.data.download

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Fmp4RandomAccessIndexerTest {

    private fun u32(v: Long): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v.toInt()).array()

    private fun box(type: String, payload: ByteArray): ByteArray =
        u32((payload.size + 8).toLong()) + type.toByteArray() + payload

    private fun fullBox(type: String, version: Int, flags: Int, payload: ByteArray): ByteArray =
        box(type, byteArrayOf(version.toByte()) + u32(flags.toLong()).copyOfRange(1, 4) + payload)

    private fun tkhd(trackId: Int): ByteArray =
        fullBox("tkhd", 0, 3, u32(0) + u32(0) + u32(trackId.toLong()) + u32(0) + u32(0))

    private fun mdhd(timescale: Long): ByteArray =
        fullBox("mdhd", 0, 0, u32(0) + u32(0) + u32(timescale) + u32(1_000_000))

    private fun hdlr(handler: String): ByteArray =
        fullBox("hdlr", 0, 0, u32(0) + handler.toByteArray() + ByteArray(20))

    private fun mvhd(timescale: Long): ByteArray =
        fullBox("mvhd", 0, 0, u32(0) + u32(0) + u32(timescale) + u32(1_000_000) + ByteArray(80))

    private fun trex(trackId: Int, duration: Long = 0, size: Long = 0, flags: Long = 0): ByteArray =
        fullBox("trex", 0, 0,
            u32(trackId.toLong()) + u32(1) + u32(duration) + u32(size) + u32(flags))

    /** Minimal but structurally valid fMP4: ftyp, moov(video), N moof+mdat fragments. */
    private fun fixture(
        fragments: Int = 2,
        startDecode: Long = 0,
        sampleFlags: Long = 0x02000000,
        trexFlags: Long = 0,
        tfdtVersion: Int = 0,
        tfhdFlags: Int = 0x020000,
        trunFlags: Int = 0x0F01,
        perFragment: (index: Int) -> Int = { 2 },
    ): ByteArray {
        val trak = box("trak",
            tkhd(1) + box("mdia", mdhd(90_000) + hdlr("vide") + box("minf", box("stbl", ByteArray(8)))))
        val moov = box("moov", mvhd(90_000) + trak + box("mvex", trex(1, flags = trexFlags)))
        val out = java.io.ByteArrayOutputStream()
        out.write(box("ftyp", "isom".toByteArray() + u32(0) + "isomiso2".toByteArray()))
        out.write(moov)
        for (i in 0 until fragments) {
            val count = perFragment(i)
            val tfdtPayload = if (tfdtVersion == 1) {
                ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(startDecode + i * 3000L * count).array()
            } else {
                u32(startDecode + i * 3000L * count)
            }
            val tfhd = fullBox("tfhd", 0, tfhdFlags, u32(1))
            val tfdt = fullBox("tfdt", tfdtVersion, 0, tfdtPayload)
            // fullbox(0,0x0F01, sampleCount + dataOffset + samples)
            val samples = (0 until count).fold(ByteArray(0)) { acc, _ ->
                var s = acc
                if (trunFlags and 0x100 != 0) s += u32(3000)
                if (trunFlags and 0x200 != 0) s += u32(100)
                if (trunFlags and 0x400 != 0) s += u32(sampleFlags)
                if (trunFlags and 0x800 != 0) s += u32(0)
                s
            }
            val preciseTrun = fullBox("trun", 0, trunFlags,
                u32(count.toLong()) + u32(8) + samples)
            val traf = box("traf", tfhd + tfdt + preciseTrun)
            out.write(box("moof", fullBox("mfhd", 0, 0, u32(i.toLong() + 1)) + traf))
            out.write(box("mdat", ByteArray(16)))
        }
        return out.toByteArray()
    }

    private fun writeFixture(bytes: ByteArray): File {
        val f = Files.createTempFile("fmp4-index-test-", ".mp4").toFile()
        f.writeBytes(bytes)
        return f
    }

    @Test
    fun `seekable video fixture produces one entry per fragment and appends mfra`() {
        val file = writeFixture(fixture(fragments = 2))
        val outcome = Fmp4RandomAccessIndexer().index(file)
        assertTrue(outcome is IndexOutcome.Indexed)
        val indexed = outcome as IndexOutcome.Indexed
        assertEquals(2, indexed.entries)
        assertEquals(indexed.bytes.toLong(), file.length() - fixture(fragments = 2).size.toLong())
        val bytes = file.readBytes()
        val tail = bytes.copyOfRange(bytes.size - 16, bytes.size)
        assertEquals("mfro", String(tail, 4, 4))
        file.delete()
    }

    @Test
    fun `unknown sample flags produce no entries and leave file unchanged`() {
        val original = fixture(fragments = 2, sampleFlags = 0)
        val file = writeFixture(original)
        val outcome = Fmp4RandomAccessIndexer().index(file)
        assertTrue(outcome is IndexOutcome.Skipped)
        assertEquals(original.size.toLong(), file.length())
        file.delete()
    }

    @Test
    fun `version 1 tfdt fixture is parsed`() {
        val file = writeFixture(fixture(fragments = 1, tfdtVersion = 1, startDecode = 5_000_000L))
        val outcome = Fmp4RandomAccessIndexer().index(file)
        assertTrue(outcome is IndexOutcome.Indexed)
        file.delete()
    }

    @Test
    fun `cancellation before parsing produces cancelled outcome`() {
        val file = writeFixture(fixture())
        val outcome = Fmp4RandomAccessIndexer().index(file) { true }
        assertEquals(IndexOutcome.Cancelled, outcome)
        file.delete()
    }

    @Test
    fun `version 0 serialization has exact mfro total size`() {
        val entries = listOf(
            RapIndexEntry(0L, 1208L, 1, 1, 1),
            RapIndexEntry(576000L, 1093430L, 1, 1, 1),
        )
        val bytes = serializeMfra(entries, 1)
        val mfroOffset = bytes.size - 16
        assertEquals("mfro", String(bytes, mfroOffset + 4, 4))
        val reported = ByteBuffer.wrap(bytes, mfroOffset + 12, 4).order(ByteOrder.BIG_ENDIAN).int
        assertEquals(bytes.size, reported)
        assertEquals("mfra", String(bytes, 4, 4))
        assertEquals("tfra", String(bytes, 12, 4))
        fileDeleteNoop()
    }

    @Test
    fun `version 1 selected for values above 32 bit`() {
        val entries = listOf(RapIndexEntry(0x1_0000_0000L, 1208L, 1, 1, 1))
        val bytes = serializeMfra(entries, 1)
        assertEquals(1, bytes[16].toInt() and 0xFF)
        val mfroOffset = bytes.size - 16
        assertEquals(bytes.size, ByteBuffer.wrap(bytes, mfroOffset + 12, 4).order(ByteOrder.BIG_ENDIAN).int)
    }

    @Test
    fun `duplicate or non monotonic entries are rejected`() {
        val duplicate = listOf(
            RapIndexEntry(100L, 1L, 1, 1, 1),
            RapIndexEntry(100L, 2L, 1, 1, 1),
        )
        val decreasing = listOf(
            RapIndexEntry(200L, 1L, 1, 1, 1),
            RapIndexEntry(100L, 2L, 1, 1, 1),
        )
        assertFalse(runCatching { serializeMfra(duplicate, 1) }.isSuccess)
        assertFalse(runCatching { serializeMfra(decreasing, 1) }.isSuccess)
    }

    private fun u64(v: Long): ByteArray =
        ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(v).array()

    private data class ParsedV1Entry(
        val time: Long,
        val offset: Long,
        val traf: Int,
        val trun: Int,
        val sample: Int,
    )

    private fun readU32(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFF) shl 24) or
            ((b[o + 1].toLong() and 0xFF) shl 16) or
            ((b[o + 2].toLong() and 0xFF) shl 8) or
            (b[o + 3].toLong() and 0xFF)

    private fun readU64(b: ByteArray, o: Int): Long =
        (readU32(b, o) shl 32) or readU32(b, o + 4)

    private fun readNumber(b: ByteArray, o: Int, width: Int): Int {
        var value = 0
        for (i in 0 until width) value = (value shl 8) or (b[o + i].toInt() and 0xFF)
        return value
    }

    /**
     * Independent v1 tfra reader. Expectations in the tests below are hand-derived literals; this
     * reader shares no code or constants with the production serializer.
     */
    private fun readV1Tfra(bytes: ByteArray): List<ParsedV1Entry> {
        assertEquals(1, bytes[16].toInt() and 0xFF)
        val lengthFields = readU32(bytes, 24).toInt()
        val trafWidth = ((lengthFields ushr 4) and 0xF) + 1
        val trunWidth = ((lengthFields ushr 2) and 0x3) + 1
        val sampleWidth = (lengthFields and 0x3) + 1
        val count = readU32(bytes, 28).toInt()
        val entrySize = 16 + trafWidth + trunWidth + sampleWidth
        val result = ArrayList<ParsedV1Entry>(count)
        for (i in 0 until count) {
            val o = 32 + i * entrySize
            result += ParsedV1Entry(
                time = readU64(bytes, o),
                offset = readU64(bytes, o + 8),
                traf = readNumber(bytes, o + 16, trafWidth),
                trun = readNumber(bytes, o + 16 + trafWidth, trunWidth),
                sample = readNumber(bytes, o + 16 + trafWidth + trunWidth, sampleWidth),
            )
        }
        assertEquals(32 + count * entrySize, bytes.size - 16)
        return result
    }

    @Test
    fun `version 1 tfra round trips 64 bit time and moof offset exactly`() {
        val bytes = serializeMfra(
            listOf(RapIndexEntry(0x1_0000_0000L + 12_345L, 0x1_0000_0000L + 98_765L, 1, 1, 1)),
            7,
        )
        assertEquals(67, bytes.size)
        assertEquals(7L, readU32(bytes, 20))
        val parsed = readV1Tfra(bytes)
        assertEquals(1, parsed.size)
        assertEquals(4_294_979_641L, parsed[0].time)
        assertEquals(4_295_066_061L, parsed[0].offset)
    }

    @Test
    fun `version 1 tfra is selected when only the moof offset exceeds 32 bits`() {
        val bytes = serializeMfra(listOf(RapIndexEntry(1_000L, 0x1_0000_0001L, 1, 1, 1)), 1)
        val parsed = readV1Tfra(bytes)
        assertEquals(1, parsed.size)
        assertEquals(1_000L, parsed[0].time)
        assertEquals(4_294_967_297L, parsed[0].offset)
    }

    @Test
    fun `version 1 tfra preserves variable width traf trun and sample numbers`() {
        val bytes = serializeMfra(
            listOf(
                RapIndexEntry(0x1_0000_0010L, 0x1_0000_0020L, 300, 2, 65_536),
                RapIndexEntry(0x1_0000_1010L, 0x1_0000_1020L, 300, 2, 131_072),
            ),
            3,
        )
        assertEquals(0x12, readU32(bytes, 24).toInt())
        assertEquals(92, bytes.size)
        val parsed = readV1Tfra(bytes)
        assertEquals(2, parsed.size)
        assertEquals(4_294_967_312L, parsed[0].time)
        assertEquals(4_294_967_328L, parsed[0].offset)
        assertEquals(300, parsed[0].traf)
        assertEquals(2, parsed[0].trun)
        assertEquals(65_536, parsed[0].sample)
        assertEquals(4_294_971_408L, parsed[1].time)
        assertEquals(4_294_971_424L, parsed[1].offset)
        assertEquals(131_072, parsed[1].sample)
    }

    @Test
    fun `version 1 tfra reports exact mfro total and mfra boundaries`() {
        val bytes = serializeMfra(
            listOf(
                RapIndexEntry(0x1_0000_0000L, 0x1_0000_0000L, 1, 1, 1),
                RapIndexEntry(0x1_0000_1000L, 0x1_0000_2000L, 1, 1, 1),
            ),
            1,
        )
        val mfro = bytes.size - 16
        assertEquals(86, bytes.size)
        assertEquals("mfro", String(bytes, mfro + 4, 4))
        assertEquals(16L, readU32(bytes, mfro))
        assertEquals(bytes.size.toLong(), readU32(bytes, mfro + 12))
        assertEquals((bytes.size - 16).toLong(), readU32(bytes, 0))
        assertEquals("mfra", String(bytes, 4, 4))
        assertEquals((bytes.size - 24).toLong(), readU32(bytes, 8))
        assertEquals("tfra", String(bytes, 12, 4))
    }

    @Test
    fun `version 1 tfra rejects decreasing times across the 32 bit boundary`() {
        val entries = listOf(
            RapIndexEntry(0x1_0000_0000L, 1L, 1, 1, 1),
            RapIndexEntry(0x0_FFFF_FFFFL, 2L, 1, 1, 1),
        )
        assertFalse(runCatching { serializeMfra(entries, 1) }.isSuccess)
    }

    @Test
    fun `version 1 tfra rejects negative time with a large offset`() {
        val entry = RapIndexEntry(-1L, 0x1_0000_0000L, 1, 1, 1)
        assertFalse(runCatching { serializeMfra(listOf(entry), 1) }.isSuccess)
    }

    @Test
    fun `extended size box header is supported`() {
        val body = fixture(fragments = 1)
        val ftypSize = ((body[0].toInt() and 0xFF) shl 24) or
            ((body[1].toInt() and 0xFF) shl 16) or
            ((body[2].toInt() and 0xFF) shl 8) or (body[3].toInt() and 0xFF)
        val extended = u32(1) + "ftyp".toByteArray() + u64(ftypSize.toLong() + 8) +
            body.copyOfRange(8, ftypSize)
        val file = writeFixture(extended + body.copyOfRange(ftypSize, body.size))
        assertTrue(Fmp4RandomAccessIndexer().index(file) is IndexOutcome.Indexed)
        file.delete()
    }

    @Test
    fun `size zero final box is supported`() {
        val bytes = fixture(fragments = 1).toMutableList()
        var mdat = -1
        for (i in 0 until bytes.size - 4) {
            if (String(bytes.subList(i, i + 4).map { it }.toByteArray(), Charsets.US_ASCII) == "mdat") mdat = i
        }
        assertTrue(mdat >= 4)
        bytes[mdat - 4] = 0; bytes[mdat - 3] = 0; bytes[mdat - 2] = 0; bytes[mdat - 1] = 0
        val file = writeFixture(bytes.map { it }.toByteArray())
        assertTrue(Fmp4RandomAccessIndexer().index(file) is IndexOutcome.Indexed)
        file.delete()
    }

    @Test
    fun `truncated file is rejected without appending`() {
        val original = fixture(fragments = 1)
        val file = writeFixture(original.copyOf(24))
        val outcome = Fmp4RandomAccessIndexer().index(file)
        assertFalse(outcome is IndexOutcome.Indexed)
        assertEquals(24L, file.length())
        file.delete()
    }

    @Test
    fun `trex default flags are used when trun omits per sample flags`() {
        val file = writeFixture(
            fixture(fragments = 1, sampleFlags = 0, trexFlags = 0x02000000, trunFlags = 0x0301),
        )
        assertTrue(Fmp4RandomAccessIndexer().index(file) is IndexOutcome.Indexed)
        file.delete()
    }

    @Test
    fun `cancellation during parsing is not converted to unindexed success`() {
        val file = writeFixture(fixture(fragments = 4))
        var checks = 0
        val outcome = Fmp4RandomAccessIndexer().index(file) { ++checks > 3 }
        assertEquals(IndexOutcome.Cancelled, outcome)
        file.delete()
    }

    @Test
    fun `generated index can be independently reparsed with variable width numbers`() {
        val entries = listOf(
            RapIndexEntry(0L, 1208L, 300, 2, 1),
            RapIndexEntry(576000L, 1093430L, 300, 2, 65536),
        )
        val bytes = serializeMfra(entries, 7)
        assertEquals("mfra", String(bytes, 4, 4))
        assertEquals("tfra", String(bytes, 12, 4))
        assertEquals(0, bytes[16].toInt() and 0xFF)
        val lengthFields = ByteBuffer.wrap(bytes, 24, 4).order(ByteOrder.BIG_ENDIAN).int
        assertEquals((1 shl 4) or 0 or 2, lengthFields)
        val count = ByteBuffer.wrap(bytes, 28, 4).order(ByteOrder.BIG_ENDIAN).int
        assertEquals(2, count)
        val mfro = bytes.size - 16
        assertEquals(bytes.size, ByteBuffer.wrap(bytes, mfro + 12, 4).order(ByteOrder.BIG_ENDIAN).int)
    }

    private fun fileDeleteNoop() = Unit
}
