package com.cineflow.app.data.download

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE

/** One video random-access entry: time in track timescale units and the absolute moof offset. */
internal data class RapIndexEntry(
    val time: Long,
    val moofOffset: Long,
    val trafNumber: Int,
    val trunNumber: Int,
    val sampleNumber: Int,
)

sealed interface IndexOutcome {
    data class Indexed(val entries: Int, val bytes: Int) : IndexOutcome
    data class Skipped(val reason: String) : IndexOutcome
    data class Failed(val restored: Boolean) : IndexOutcome
    data object Cancelled : IndexOutcome
}

private data class BoxHeader(
    val type: String,
    val start: Long,
    val end: Long,
    val payload: Long,
)

private data class TrackInfo(
    val id: Int,
    val handler: String?,
    val timescale: Long?,
    val trexDuration: Long?,
    val trexSize: Long?,
    val trexFlags: Long?,
)

private data class FragmentCandidate(
    val trackId: Int,
    val entry: RapIndexEntry,
)

private const val MAX_BOXES = 2_000_000
private const val MAX_FRAGMENTS = 1_000_000
private const val MAX_ENTRIES = 1_000_000
private const val MAX_LEAF_BYTES = 1024 * 1024
private const val MAX_INDEX_BYTES = 16 * 1024 * 1024
private const val UINT32_MAX = 0xFFFFFFFFL

/**
 * Bounded, append-only mfra/tfra indexer for completed fMP4 downloads.
 *
 * Pass A reads only top-level box headers; Pass B reads bounded metadata boxes with positional
 * FileChannel reads. Media payload (mdat) is never loaded. Retained state is proportional to the
 * number of index entries, not to media size.
 */
interface Fmp4IndexWriter {
    fun index(file: File, isCancelled: () -> Boolean = { false }): IndexOutcome
}

internal class Fmp4RandomAccessIndexer : Fmp4IndexWriter {

    override fun index(file: File, isCancelled: () -> Boolean): IndexOutcome {
        if (isCancelled()) return IndexOutcome.Cancelled
        var channel: FileChannel? = null
        try {
            channel = FileChannel.open(file.toPath(), READ, WRITE)
            val originalSize = channel.size()
            val scan = scanTopLevel(channel, originalSize, isCancelled)
                ?: return if (isCancelled()) IndexOutcome.Cancelled
                    else IndexOutcome.Skipped("top-level scan rejected")
            val parse = parseFragments(channel, scan.first, scan.second, isCancelled)
                ?: return if (isCancelled()) IndexOutcome.Cancelled
                    else IndexOutcome.Skipped("metadata parse rejected")
            if (parse.isEmpty()) return IndexOutcome.Skipped("no verified video RAP")
            if (isCancelled()) return IndexOutcome.Cancelled
            if (channel.size() != originalSize) return IndexOutcome.Skipped("file changed during parse")

            val bytes = runCatching { serializeMfra(parse, chosenTrackId ?: return IndexOutcome.Skipped("no track")) }
                .getOrElse { return IndexOutcome.Skipped("serialization rejected") }
            if (bytes.isEmpty() || bytes.size > MAX_INDEX_BYTES) {
                return IndexOutcome.Skipped("index size rejected")
            }
            return when (append(channel, originalSize, bytes, isCancelled)) {
                AppendResult.OK -> IndexOutcome.Indexed(parse.size, bytes.size)
                AppendResult.CANCELLED -> IndexOutcome.Cancelled
                AppendResult.RESTORED -> IndexOutcome.Skipped("append failed; media restored")
                AppendResult.NOT_RESTORED -> IndexOutcome.Failed(restored = false)
            }
        } catch (_: Throwable) {
            return IndexOutcome.Failed(restored = false)
        } finally {
            try { channel?.close() } catch (_: Throwable) {}
        }
    }

    // Set by parseFragments for the chosen video track; kept as a field to avoid changing the parse
    // return type on every entry addition.
    private var chosenTrackId: Int? = null

    private fun scanTopLevel(
        channel: FileChannel,
        size: Long,
        isCancelled: () -> Boolean,
    ): Pair<Long?, List<Long>>? {
        var position = 0L
        var moov: Long? = null
        val moofs = ArrayList<Long>()
        var count = 0
        while (position < size) {
            if (isCancelled()) return null
            val header = readHeader(channel, position, size) ?: return null
            when (header.type) {
                "moov" -> if (moov == null) moov = header.start
                "moof" -> {
                    moofs += header.start
                    if (moofs.size > MAX_FRAGMENTS) return null
                }
            }
            position = header.end
            if (++count > MAX_BOXES) return null
        }
        if (position != size) return null
        return moov to moofs
    }

    private fun parseFragments(
        channel: FileChannel,
        moovStart: Long?,
        moofOffsets: List<Long>,
        isCancelled: () -> Boolean,
    ): List<RapIndexEntry>? {
        if (moovStart == null) return null
        val moovHeader = readHeader(channel, moovStart, channel.size()) ?: return null
        val tracks = parseMoov(channel, moovHeader.payload, moovHeader.end, isCancelled) ?: return null
        val candidates = ArrayList<FragmentCandidate>()
        for (offset in moofOffsets) {
            if (isCancelled()) return null
            val fragmentEnd = readHeader(channel, offset, channel.size())?.end ?: return null
            val entry = parseFragment(channel, offset, offset + 8, fragmentEnd, tracks, isCancelled) ?: return null
            if (entry != null) {
                candidates += entry
                if (candidates.size > MAX_ENTRIES) return null
            }
        }
        // Choose the first video track (in moov order) that produced at least one entry.
        for (track in tracks) {
            if (track.handler != "vide") continue
            val entries = candidates.filter { it.trackId == track.id }.map { it.entry }
            if (entries.isNotEmpty()) {
                chosenTrackId = track.id
                return entries
            }
        }
        return emptyList()
    }

    private fun parseMoov(
        channel: FileChannel,
        start: Long,
        end: Long,
        isCancelled: () -> Boolean,
    ): List<TrackInfo>? {
        val children = children(channel, start, end, isCancelled) ?: return null
        val tracks = ArrayList<TrackInfo>()
        for (header in children) {
            if (isCancelled()) return null
            when (header.type) {
                "trak" -> {
                    val trakChildren = children(channel, header.payload, header.end, isCancelled) ?: return null
                    var id = -1
                    var handler: String? = null
                    var timescale: Long? = null
                    for (child in trakChildren) {
                        when (child.type) {
                            "tkhd" -> {
                                val b = readLeaf(channel, child, isCancelled) ?: return null
                                if (b.size < 16) return null
                                val version = b[0].toInt()
                                id = u32(b, if (version == 1) 20 else 12).toInt()
                            }
                            "mdia" -> {
                                val mdiaChildren = children(channel, child.payload, child.end, isCancelled) ?: return null
                                for (mdia in mdiaChildren) {
                                    when (mdia.type) {
                                        "hdlr" -> {
                                            val b = readLeaf(channel, mdia, isCancelled) ?: return null
                                            if (b.size >= 12) handler = String(b, 8, 4, StandardCharsets.US_ASCII)
                                        }
                                        "mdhd" -> {
                                            val b = readLeaf(channel, mdia, isCancelled) ?: return null
                                            if (b.size < 16) return null
                                            val version = b[0].toInt()
                                            timescale = u32(b, if (version == 1) 20 else 12)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (id > 0) tracks += TrackInfo(id, handler, timescale, null, null, null)
                }
                "mvex" -> {
                    val mvexChildren = children(channel, header.payload, header.end, isCancelled) ?: return null
                    for (child in mvexChildren) {
                        if (child.type != "trex") continue
                        val b = readLeaf(channel, child, isCancelled) ?: return null
                        if (b.size < 24) return null
                        val id = u32(b, 4).toInt()
                        val d = u32(b, 12)
                        val s = u32(b, 16)
                        val f = u32(b, 20)
                        val index = tracks.indexOfFirst { it.id == id }
                        if (index >= 0) {
                            tracks[index] = tracks[index].copy(trexDuration = d, trexSize = s, trexFlags = f)
                        }
                    }
                }
            }
        }
        return tracks
    }

    private fun parseFragment(
        channel: FileChannel,
        moofOffset: Long,
        start: Long,
        end: Long,
        tracks: List<TrackInfo>,
        isCancelled: () -> Boolean,
    ): FragmentCandidate? {
        val children = children(channel, start, end, isCancelled) ?: return null
        for (traf in children) {
            if (traf.type != "traf") continue
            val trafChildren = children(channel, traf.payload, traf.end, isCancelled) ?: return null
            var tfhdFlags = 0
            var trackId = -1
            var baseOffset: Long? = null
            var defaultDuration: Long? = null
            var defaultFlags: Long? = null
            var decodeTime = 0L
            var haveDecodeTime = false
            val truns = ArrayList<BoxHeader>()
            for (child in trafChildren) {
                if (isCancelled()) return null
                when (child.type) {
                    "tfhd" -> {
                        val b = readLeaf(channel, child, isCancelled) ?: return null
                        if (b.size < 8) return null
                        tfhdFlags = (b[1].toInt() and 0xFF shl 16) or (b[2].toInt() and 0xFF shl 8) or (b[3].toInt() and 0xFF)
                        trackId = u32(b, 4).toInt()
                        var o = 8
                        if (tfhdFlags and 0x000001 != 0) { baseOffset = u64(b, o); o += 8 }
                        if (tfhdFlags and 0x000002 != 0) o += 4
                        if (tfhdFlags and 0x000008 != 0) { defaultDuration = u32(b, o); o += 4 }
                        if (tfhdFlags and 0x000010 != 0) o += 4
                        if (tfhdFlags and 0x000020 != 0) { defaultFlags = u32(b, o); o += 4 }
                    }
                    "tfdt" -> {
                        val b = readLeaf(channel, child, isCancelled) ?: return null
                        if (b.size < 8) return null
                        decodeTime = if (b[0].toInt() == 1) {
                            if (b.size < 12) return null else u64(b, 4)
                        } else u32(b, 4)
                        haveDecodeTime = true
                    }
                    "trun" -> truns += child
                }
            }
            if (trackId <= 0 || !haveDecodeTime) return null
            if (baseOffset == null && tfhdFlags and 0x020000 == 0) return null
            val track = tracks.firstOrNull { it.id == trackId } ?: return null
            if (track.handler != "vide") continue
            var trunIndex = 0
            var time = decodeTime
            for (trun in truns) {
                trunIndex++
                val candidate = parseTrun(
                    channel, trun, moofOffset, track, time, defaultDuration, defaultFlags, trunIndex, isCancelled,
                ) ?: return null
                val found = candidate.first
                if (found != null) return FragmentCandidate(trackId, found)
                time = candidate.second
            }
        }
        return null
    }

    /** Returns first eligible entry (if any) and the decode time after this run. */
    private fun parseTrun(
        channel: FileChannel,
        header: BoxHeader,
        moofOffset: Long,
        track: TrackInfo,
        startDecode: Long,
        tfhdDuration: Long?,
        tfhdFlags: Long?,
        trunIndex: Int,
        isCancelled: () -> Boolean,
    ): Pair<RapIndexEntry?, Long>? {
        val b = readLeaf(channel, header, isCancelled) ?: return null
        if (b.size < 8) return null
        val version = b[0].toInt()
        val flags = (b[1].toInt() and 0xFF shl 16) or (b[2].toInt() and 0xFF shl 8) or (b[3].toInt() and 0xFF)
        val count = u32(b, 4)
        if (count > Int.MAX_VALUE) return null
        var o = 8
        if (flags and 0x000001 != 0) o += 4 // signed data_offset; consumed, not needed for tfra.
        var firstSampleFlags: Long? = null
        if (flags and 0x000004 != 0) { firstSampleFlags = u32(b, o); o += 4 }
        val hasDuration = flags and 0x000100 != 0
        val hasSize = flags and 0x000200 != 0
        val hasFlags = flags and 0x000400 != 0
        val hasCto = flags and 0x000800 != 0
        var time = startDecode
        var first: RapIndexEntry? = null
        for (i in 0 until count.toInt()) {
            if (isCancelled()) return null
            var duration: Long? = null
            var sampleFlags: Long? = null
            if (hasDuration) { duration = u32(b, o); o += 4 }
            if (hasSize) o += 4
            if (hasFlags) { sampleFlags = u32(b, o); o += 4 }
            if (hasCto) o += 4 // composition offset; version-specific signedness consumed.
            if (i == 0 && firstSampleFlags != null) sampleFlags = firstSampleFlags
            val resolvedFlags = sampleFlags ?: tfhdFlags ?: track.trexFlags
            val resolvedDuration = duration ?: tfhdDuration ?: track.trexDuration
            if (resolvedFlags != null && resolvedDuration != null && resolvedDuration >= 0 &&
                resolvedFlags and 0x00010000L == 0L && (resolvedFlags shr 24) and 3L == 2L &&
                first == null
            ) {
                first = RapIndexEntry(
                    time = time,
                    moofOffset = moofOffset,
                    trafNumber = 1,
                    trunNumber = trunIndex,
                    sampleNumber = i + 1,
                )
            }
            if (resolvedDuration == null || o > b.size) return null
            time = Math.addExact(time, resolvedDuration)
        }
        if (o > b.size) return null
        return first to time
    }

    private fun children(
        channel: FileChannel,
        start: Long,
        end: Long,
        isCancelled: () -> Boolean,
    ): List<BoxHeader>? {
        val result = ArrayList<BoxHeader>()
        var position = start
        while (position < end) {
            if (isCancelled()) return null
            val header = readHeader(channel, position, end) ?: return null
            result += header
            position = header.end
            if (result.size > MAX_BOXES) return null
        }
        if (position != end) return null
        return result
    }

    private fun readLeaf(channel: FileChannel, header: BoxHeader, isCancelled: () -> Boolean): ByteArray? {
        if (isCancelled()) return null
        val length = header.end - header.payload
        if (length < 0 || length > MAX_LEAF_BYTES) return null
        return readBytes(channel, header.payload, length.toInt())
    }

    private fun readHeader(channel: FileChannel, position: Long, limit: Long): BoxHeader? {
        if (position < 0 || position + 8 > limit) return null
        val first = readBytes(channel, position, 8) ?: return null
        var size = u32(first, 0)
        var headerSize = 8L
        if (size == 1L) {
            val extended = readBytes(channel, position + 8, 8) ?: return null
            size = u64(extended, 0)
            headerSize = 16L
        } else if (size == 0L) {
            size = limit - position
        }
        if (size < headerSize || size > limit - position) return null
        return BoxHeader(
            type = String(first, 4, 4, StandardCharsets.US_ASCII),
            start = position,
            end = Math.addExact(position, size),
            payload = Math.addExact(position, headerSize),
        )
    }

    private fun readBytes(channel: FileChannel, position: Long, count: Int): ByteArray? {
        val buffer = ByteBuffer.allocate(count)
        var p = position
        while (buffer.hasRemaining()) {
            val read = channel.read(buffer, p)
            if (read <= 0) return null
            p += read
        }
        return buffer.array()
    }

    private fun u32(b: ByteArray, offset: Int): Long =
        ((b[offset].toLong() and 0xFF) shl 24) or
            ((b[offset + 1].toLong() and 0xFF) shl 16) or
            ((b[offset + 2].toLong() and 0xFF) shl 8) or
            (b[offset + 3].toLong() and 0xFF)

    private fun u64(b: ByteArray, offset: Int): Long =
        (u32(b, offset) shl 32) or u32(b, offset + 4)

    private enum class AppendResult { OK, CANCELLED, RESTORED, NOT_RESTORED }

    private fun append(
        channel: FileChannel,
        originalSize: Long,
        bytes: ByteArray,
        isCancelled: () -> Boolean,
    ): AppendResult {
        if (isCancelled()) return AppendResult.CANCELLED
        if (channel.size() != originalSize) return restore(channel, originalSize, AppendResult.RESTORED)
        try {
            val buffer = ByteBuffer.wrap(bytes)
            var written = 0
            while (buffer.hasRemaining()) {
                if (isCancelled()) return restore(channel, originalSize, AppendResult.CANCELLED)
                written += channel.write(buffer, originalSize + written)
            }
            if (channel.size() != originalSize + bytes.size) {
                return restore(channel, originalSize, AppendResult.RESTORED)
            }
            channel.force(true)
            return AppendResult.OK
        } catch (_: Throwable) {
            return restore(channel, originalSize, AppendResult.RESTORED)
        }
    }

    private fun restore(channel: FileChannel, originalSize: Long, result: AppendResult): AppendResult {
        return try {
            channel.truncate(originalSize)
            channel.force(true)
            if (channel.size() == originalSize) result else AppendResult.NOT_RESTORED
        } catch (_: Throwable) {
            AppendResult.NOT_RESTORED
        }
    }
}

/** Serializes one video tfra plus mfra/mfro; throws IllegalArgumentException on unsafe input. */
internal fun serializeMfra(entries: List<RapIndexEntry>, trackId: Int): ByteArray {
    if (entries.isEmpty()) throw IllegalArgumentException("empty entries")
    var previous = -1L
    for (entry in entries) {
        if (entry.time <= previous) throw IllegalArgumentException("non-monotonic entries")
        if (entry.time < 0 || entry.moofOffset < 0) throw IllegalArgumentException("negative value")
        if (entry.trafNumber < 1 || entry.trunNumber < 1 || entry.sampleNumber < 1) {
            throw IllegalArgumentException("invalid 1-based numbers")
        }
        previous = entry.time
    }
    val version = if (entries.any { it.time > UINT32_MAX || it.moofOffset > UINT32_MAX }) 1 else 0
    val maxTraf = entries.maxOf { it.trafNumber }
    val maxTrun = entries.maxOf { it.trunNumber }
    val maxSample = entries.maxOf { it.sampleNumber }
    fun width(max: Int): Int = when {
        max <= 0xFF -> 0
        max <= 0xFFFF -> 1
        max <= 0xFFFFFF -> 2
        else -> 3
    }
    val wTraf = width(maxTraf)
    val wTrun = width(maxTrun)
    val wSample = width(maxSample)
    val lengthFields = (wTraf shl 4) or (wTrun shl 2) or wSample
    val numberBytes = (wTraf + 1) + (wTrun + 1) + (wSample + 1)
    val timeBytes = if (version == 1) 8 else 4
    val entrySize = timeBytes * 2 + numberBytes
    val tfraPayloadSize = Math.addExact(16, Math.multiplyExact(entries.size, entrySize))
    val tfraSize = Math.addExact(8, tfraPayloadSize)
    val mfraSize = Math.addExact(8, tfraSize)
    val total = Math.addExact(mfraSize, 16)
    if (total > MAX_INDEX_BYTES) throw IllegalArgumentException("index too large")

    fun writeNumber(out: ByteArrayOutputStream, value: Int, widthCode: Int) {
        val bytes = widthCode + 1
        for (i in bytes - 1 downTo 0) out.write((value shr (8 * i)) and 0xFF)
    }
    fun writeLong(out: ByteArrayOutputStream, value: Long, bytes: Int) {
        for (i in bytes - 1 downTo 0) out.write(((value shr (8 * i)) and 0xFF).toInt())
    }

    val out = ByteArrayOutputStream(total)
    writeLong(out, mfraSize.toLong(), 4); out.write("mfra".toByteArray(StandardCharsets.US_ASCII))
    writeLong(out, tfraSize.toLong(), 4); out.write("tfra".toByteArray(StandardCharsets.US_ASCII))
    out.write(version and 0xFF); out.write(0); out.write(0); out.write(0)
    writeLong(out, trackId.toLong(), 4)
    writeLong(out, lengthFields.toLong(), 4)
    writeLong(out, entries.size.toLong(), 4)
    for (entry in entries) {
        writeLong(out, entry.time, timeBytes)
        writeLong(out, entry.moofOffset, timeBytes)
        writeNumber(out, entry.trafNumber, wTraf)
        writeNumber(out, entry.trunNumber, wTrun)
        writeNumber(out, entry.sampleNumber, wSample)
    }
    writeLong(out, 16L, 4)
    out.write("mfro".toByteArray(StandardCharsets.US_ASCII))
    out.write(0); out.write(0); out.write(0); out.write(0)
    writeLong(out, total.toLong(), 4)
    val result = out.toByteArray()
    if (result.size != total) throw IllegalArgumentException("serialization size mismatch")
    return result
}
