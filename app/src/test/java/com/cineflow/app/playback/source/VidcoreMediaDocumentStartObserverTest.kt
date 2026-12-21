package com.cineflow.app.playback.source

import com.cineflow.app.playback.subtitle.SubtitleDiscoveryScripts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VidcoreMediaDocumentStartObserverTest {

    @Test
    fun `configuration targets only vidcore origin and existing bridge`() {
        val config = VidcoreMediaDocumentStartObserver.configuration()

        assertEquals(setOf("https://vidcore.io"), config.allowedOrigins)
        assertEquals("CineFlowSourceObserver", config.bridgeName)
    }

    @Test
    fun `script installs fetch and xhr hooks before page scripts`() {
        val script = VidcoreMediaDocumentStartObserver.script()

        assertTrue(script.contains("window.fetch"))
        assertTrue(script.contains("XMLHttpRequest"))
        assertTrue(script.contains("window.__cfMediaObserverInstalled"))
        assertTrue(script.contains("performance.getEntriesByType('resource')"))
        assertTrue(script.contains("document.querySelectorAll('video, audio, source')"))
        assertTrue(script.contains("onMediaResource"))
        // The observer must not depend on onPageFinished injection.
        assertFalse(script.contains("onPageFinished"))
    }

    @Test
    fun `script is main frame only and reports bounded non sensitive metadata`() {
        val script = VidcoreMediaDocumentStartObserver.script()

        assertTrue(script.contains("if (window.top !== window) return;"))
        assertTrue(script.contains("content-type"))
        assertTrue(script.contains("content-length"))
        assertTrue(script.contains("slice(0, 2048)"))
        // No secret capture or response-body inspection is introduced.
        assertFalse(script.contains("cookie", ignoreCase = true))
        assertFalse(script.contains("authorization", ignoreCase = true))
        assertFalse(script.contains("responseText"))
        // Bounded polling only, with duplicate suppression.
        assertTrue(script.contains("setInterval(scan, 2000)"))
        assertTrue(script.contains("reported[u]"))
    }

    @Test
    fun `existing subtitle bridge behavior is unchanged`() {
        val script = SubtitleDiscoveryScripts.DOCUMENT_START_OBSERVER

        assertTrue(script.contains("CfSubBridge"))
        assertTrue(script.contains("/wyzie/"))
        assertTrue(script.contains("window.__cfSubInstalled"))
    }
}
