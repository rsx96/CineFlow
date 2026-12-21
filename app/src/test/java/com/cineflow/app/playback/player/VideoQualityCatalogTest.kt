package com.cineflow.app.playback.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoQualityCatalogTest {

    private fun candidate(
        group: String,
        index: Int,
        width: Int,
        height: Int,
        bitrate: Int = 1_000_000,
        frameRate: Float = 30f,
        codecs: String? = "h264",
        supported: Boolean = true,
    ) = VideoTrackCandidate(group, index, width, height, bitrate, frameRate, codecs, supported)

    private fun format(width: Int, height: Int, bitrate: Int = 0): Format =
        Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H264)
            .setWidth(width)
            .setHeight(height)
            .setAverageBitrate(bitrate)
            .build()

    private fun textParameters(): TrackSelectionParameters {
        val group = TrackGroup(
            Format.Builder()
                .setId("subtitle-1")
                .setSampleMimeType(MimeTypes.TEXT_VTT)
                .setLanguage("en")
                .build(),
        )
        return TrackSelectionParameters.Builder()
            .setOverrideForType(TrackSelectionOverride(group, 0))
            .build()
    }

    @Test
    fun `auto is the default state with no fabricated choices`() {
        val state = VideoQualityState()
        assertNull(state.selectedKey)
        assertFalse(state.isAvailable)
        assertTrue(state.options.isEmpty())
        assertTrue(buildVideoQualityChoices(emptyList()).isEmpty())
    }

    @Test
    fun `resolutions are derived from actual track metadata and sorted`() {
        val options = buildVideoQualityChoices(
            listOf(
                candidate("g", 0, 1280, 720),
                candidate("g", 1, 1920, 1080),
                candidate("g", 2, 640, 480),
            ),
        )

        assertEquals(listOf("1080p", "720p", "480p"), options.map { it.label })
        assertEquals(listOf("1920x1080", "1280x720", "640x480"), options.map { it.key })
    }

    @Test
    fun `duplicate same-resolution variants in one group produce one choice`() {
        val options = buildVideoQualityChoices(
            listOf(
                candidate("g", 0, 1280, 720, bitrate = 2_000_000),
                candidate("g", 1, 1280, 720, bitrate = 4_000_000, codecs = "h264"),
                candidate("g", 2, 1280, 720, bitrate = 1_000_000, frameRate = 60f),
            ),
        )

        assertEquals(1, options.size)
        assertEquals(listOf(0, 1, 2), options.single().indices)
        assertEquals("g", options.single().groupKey)
    }

    @Test
    fun `same resolution in different groups is omitted`() {
        val options = buildVideoQualityChoices(
            listOf(
                candidate("g1", 0, 1280, 720),
                candidate("g2", 0, 1280, 720, codecs = "h265"),
                candidate("g1", 1, 1920, 1080),
            ),
        )

        assertEquals(listOf("1080p"), options.map { it.label })
        assertFalse(options.any { it.key == "1280x720" })
    }

    @Test
    fun `unsupported and unknown-dimension tracks are excluded`() {
        val options = buildVideoQualityChoices(
            listOf(
                candidate("g", 0, 1280, 720, supported = false),
                candidate("g", 1, 0, 0),
                candidate("g", 2, -1, 720),
                candidate("g", 3, 854, 480),
            ),
        )

        assertEquals(listOf("480p"), options.map { it.label })
        assertEquals(listOf(3), options.single().indices)
    }

    @Test
    fun `fixed selection sets the correct video indices and keeps subtitle override`() {
        val current = textParameters()
        val group = TrackGroup(format(1280, 720, 4_000_000), format(1280, 720, 2_000_000))
        val desired = TrackSelectionOverride(group, listOf(0, 1))

        val updated = buildVideoQualityParameters(current, desired)

        assertNotNull(updated)
        assertEquals(2, updated!!.overrides.size)
        assertTrue(updated.overrides.values.any { it.type == C.TRACK_TYPE_VIDEO })
        assertTrue(updated.overrides.values.any { it.type == C.TRACK_TYPE_TEXT })
        val video = updated.overrides.values.first { it.type == C.TRACK_TYPE_VIDEO }
        assertEquals(listOf(0, 1), video.trackIndices)
    }

    @Test
    fun `auto clears only the video override and preserves subtitle override`() {
        val current = textParameters()
        val group = TrackGroup(format(1280, 720))
        val withVideo = buildVideoQualityParameters(current, TrackSelectionOverride(group, 0))!!

        val auto = buildVideoQualityParameters(withVideo, null)

        assertNotNull(auto)
        assertTrue(auto!!.overrides.values.none { it.type == C.TRACK_TYPE_VIDEO })
        assertTrue(auto.overrides.values.any { it.type == C.TRACK_TYPE_TEXT })
        assertNull(buildVideoQualityParameters(auto, null))
    }

    @Test
    fun `identical override is not reapplied`() {
        val current = textParameters()
        val group = TrackGroup(format(1920, 1080))
        val desired = TrackSelectionOverride(group, 0)
        val applied = buildVideoQualityParameters(current, desired)!!

        assertNull(buildVideoQualityParameters(applied, desired))
        assertNull(buildVideoQualityParameters(current, null))
    }

    @Test
    fun `override signature is content based and distinguishes indices`() {
        val group = TrackGroup(format(1280, 720), format(1280, 720, 2_000_000))
        val first = TrackSelectionOverride(group, listOf(0, 1))
        val same = TrackSelectionOverride(TrackGroup(format(1280, 720), format(1280, 720, 2_000_000)), listOf(0, 1))
        val different = TrackSelectionOverride(group, 0)

        assertEquals(qualityOverrideSignature(first), qualityOverrideSignature(same))
        assertFalse(qualityOverrideSignature(first) == qualityOverrideSignature(different))
        assertNull(qualityOverrideSignature(null))
    }
}
