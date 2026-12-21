package com.cineflow.app.playback.subtitle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadedSubtitleSupportTest {

    private val uri = "content://com.android.providers.downloads.documents/document/42"

    @Test
    fun `srt mime detection`() {
        assertEquals(UploadedSubtitleSupport.MIME_SRT, UploadedSubtitleSupport.mimeTypeFor("movie.srt"))
        assertEquals(UploadedSubtitleSupport.MIME_SRT, UploadedSubtitleSupport.mimeTypeFor("Movie.SRT"))
    }

    @Test
    fun `vtt mime detection`() {
        assertEquals(UploadedSubtitleSupport.MIME_VTT, UploadedSubtitleSupport.mimeTypeFor("movie.vtt"))
        assertEquals(UploadedSubtitleSupport.MIME_VTT, UploadedSubtitleSupport.mimeTypeFor("Movie.VTT"))
    }

    @Test
    fun `unsupported extensions are rejected`() {
        assertNull(UploadedSubtitleSupport.mimeTypeFor("movie.mp4"))
        assertNull(UploadedSubtitleSupport.mimeTypeFor("movie"))
        assertNull(UploadedSubtitleSupport.mimeTypeFor(null))
        assertNull(UploadedSubtitleSupport.mimeTypeFor("movie.srt.txt"))
        assertFalse(UploadedSubtitleSupport.isSupported("movie.ass"))
    }

    @Test
    fun `safe display label strips path and unsafe characters`() {
        assertEquals("My Movie", UploadedSubtitleSupport.safeDisplayLabel("My Movie.srt"))
        assertEquals(
            "subtitle-one",
            UploadedSubtitleSupport.safeDisplayLabel("/some/private/path/subtitle-one.vtt"),
        )
        assertEquals("Uploaded subtitle", UploadedSubtitleSupport.safeDisplayLabel("...srt"))
    }

    @Test
    fun `safe display label is bounded`() {
        val long = "a".repeat(120) + ".srt"
        val label = UploadedSubtitleSupport.safeDisplayLabel(long)
        assertEquals(48, label.length)
    }

    @Test
    fun `stable uploaded identity does not expose the uri`() {
        val track = UploadedSubtitleSupport.buildTrack(uri, "movie.srt")!!
        val identity = UploadedSubtitleSupport.identityFor(uri)
        assertEquals(identity, track.dedupeKey)
        assertFalse(track.dedupeKey.contains(uri))
        assertEquals(identity, UploadedSubtitleSupport.buildTrack(uri, "movie.srt")!!.dedupeKey)
        assertNotEquals(identity, UploadedSubtitleSupport.identityFor(uri + "2"))
    }

    @Test
    fun `uploaded versus wyzie source kind distinction`() {
        val uploaded = UploadedSubtitleSupport.buildTrack(uri, "movie.vtt")!!
        val wyzie = ConfirmedSubtitleTrack(uri, "en", "English")

        assertEquals(SubtitleSourceKind.UPLOADED, uploaded.sourceKind)
        assertEquals(SubtitleSourceKind.WYZIE, wyzie.sourceKind)
        assertEquals(UploadedSubtitleSupport.MIME_VTT, uploaded.mimeType)
        assertEquals(UploadedSubtitleSupport.MIME_SRT, wyzie.mimeType)
        assertEquals("und", uploaded.languageTag)
        assertNotEquals("en", uploaded.languageTag)
        assertNotEquals(wyzie.dedupeKey, uploaded.dedupeKey)
    }

    @Test
    fun `build track rejects invalid uri and unsupported name`() {
        assertNull(UploadedSubtitleSupport.buildTrack(null, "movie.srt"))
        assertNull(UploadedSubtitleSupport.buildTrack("", "movie.srt"))
        assertNull(UploadedSubtitleSupport.buildTrack(uri, "movie.mp4"))
    }
}
