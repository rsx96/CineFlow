package com.cineflow.app.playback.source

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsCandidateEvaluatorTest {

    @Test
    fun `hls candidate url validation`() {
        assertTrue(HlsCandidateEvaluator.isHlsCandidateUrl("https://cdn.example.test/path/master.m3u8"))
        assertTrue(HlsCandidateEvaluator.isHlsCandidateUrl("http://cdn.example.test/path/index.m3u8?token=abc"))
        assertTrue(HlsCandidateEvaluator.isHlsCandidateUrl("  https://cdn.example.test/path/index.m3u8  "))
        assertFalse(HlsCandidateEvaluator.isHlsCandidateUrl(""))
        assertFalse(HlsCandidateEvaluator.isHlsCandidateUrl("https://cdn.example.test/path/video.mp4"))
        assertFalse(HlsCandidateEvaluator.isHlsCandidateUrl("ftp://cdn.example.test/path/index.m3u8"))
        assertFalse(HlsCandidateEvaluator.isHlsCandidateUrl("not a url"))
    }

    @Test
    fun `duplicate candidate handling and master selection`() {
        val candidates = listOf(
            "https://cdn.example.test/media/720p.m3u8",
            "https://cdn.example.test/media/master.m3u8",
            "https://cdn.example.test/media/master.m3u8",
            "https://cdn.example.test/media/other-master.m3u8",
        )
        val selected = HlsCandidateEvaluator.selectMasterCandidate(candidates)
        assertEquals(URI.create("https://cdn.example.test/media/master.m3u8"), selected)
    }

    @Test
    fun `master versus media playlist classification by reliable filename evidence`() {
        assertEquals(
            HlsCandidateEvaluator.Classification.MASTER,
            HlsCandidateEvaluator.classify("https://cdn.example.test/hls/master.m3u8"),
        )
        assertEquals(
            HlsCandidateEvaluator.Classification.MASTER,
            HlsCandidateEvaluator.classify("https://cdn.example.test/hls/video_master.m3u8?sig=x"),
        )
        assertEquals(
            HlsCandidateEvaluator.Classification.MEDIA,
            HlsCandidateEvaluator.classify("https://cdn.example.test/hls/media_720.m3u8"),
        )
        assertEquals(
            HlsCandidateEvaluator.Classification.MEDIA,
            HlsCandidateEvaluator.classify("https://cdn.example.test/hls/chunklist.m3u8"),
        )
        assertEquals(
            HlsCandidateEvaluator.Classification.UNKNOWN,
            HlsCandidateEvaluator.classify("https://cdn.example.test/hls/index.m3u8"),
        )
        assertEquals(
            HlsCandidateEvaluator.Classification.INVALID,
            HlsCandidateEvaluator.classify("https://cdn.example.test/video.mp4"),
        )
    }

    @Test
    fun `no master claimed when evidence is insufficient`() {
        val candidates = listOf(
            "https://cdn.example.test/hls/index.m3u8",
            "https://cdn.example.test/hls/variant.m3u8",
        )
        assertTrue(HlsCandidateEvaluator.hasAnyHlsCandidate(candidates))
        assertNull(HlsCandidateEvaluator.selectMasterCandidate(candidates))
    }

    @Test
    fun `non hls candidates are ignored for selection`() {
        val candidates = listOf(
            "https://cdn.example.test/video.mp4",
            "https://cdn.example.test/segment.ts",
        )
        assertFalse(HlsCandidateEvaluator.hasAnyHlsCandidate(candidates))
        assertNull(HlsCandidateEvaluator.selectMasterCandidate(candidates))
    }
}
