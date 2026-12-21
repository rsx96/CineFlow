package com.cineflow.app.playback.subtitle

import androidx.media3.common.MimeTypes
import com.cineflow.app.playback.player.VidcoreHlsMediaSourceFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadedSubtitleMedia3Test {

    @Test
    fun `uploaded vtt track keeps webvtt mime and stable id`() {
        val track = UploadedSubtitleSupport.buildTrack("content://doc/7", "movie.vtt")!!
        val specs = VidcoreHlsMediaSourceFactory.buildSubtitleConfigSpecs(listOf(track))

        assertEquals(1, specs.size)
        assertEquals(MimeTypes.TEXT_VTT, UploadedSubtitleSupport.MIME_VTT)
        assertEquals(UploadedSubtitleSupport.MIME_VTT, specs[0].mimeType)
        assertEquals("content://doc/7", specs[0].url)
        assertEquals(track.dedupeKey, specs[0].id)
        assertEquals(track.displayLabel, specs[0].label)
    }

    @Test
    fun `existing wyzie srt config remains unchanged`() {
        val wyzie = ConfirmedSubtitleTrack("https://vidcore.io/wyzie/abc", "en", "English")
        val specs = VidcoreHlsMediaSourceFactory.buildSubtitleConfigSpecs(listOf(wyzie))

        assertEquals(MimeTypes.APPLICATION_SUBRIP, specs[0].mimeType)
        assertEquals("https://vidcore.io/wyzie/abc", specs[0].url)
        assertEquals(wyzie.dedupeKey, specs[0].id)
        assertTrue(VidcoreHlsMediaSourceFactory.buildSubtitleConfigSpecs(emptyList()).isEmpty())
    }

    @Test
    fun `mixed uploaded and wyzie tracks are both configured`() {
        val wyzie = ConfirmedSubtitleTrack("https://vidcore.io/wyzie/abc", "en", "English")
        val uploaded = UploadedSubtitleSupport.buildTrack("content://doc/8", "movie.srt")!!
        val specs = VidcoreHlsMediaSourceFactory.buildSubtitleConfigSpecs(listOf(wyzie, uploaded))

        assertEquals(2, specs.size)
        assertEquals(MimeTypes.APPLICATION_SUBRIP, specs[0].mimeType)
        assertEquals(UploadedSubtitleSupport.MIME_SRT, specs[1].mimeType)
        assertTrue(specs[0].id != specs[1].id)
    }
}
