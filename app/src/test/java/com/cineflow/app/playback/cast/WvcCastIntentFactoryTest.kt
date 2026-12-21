package com.cineflow.app.playback.cast

import android.content.Intent
import com.cineflow.app.playback.player.VidcorePlaybackHeaders
import java.io.File
import java.net.URI
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WvcCastIntentFactoryTest {

    private val resolvedUri = URI.create("https://example.invalid/stream/master.m3u8?token=abc")

    @Test
    fun `buildSpec uses explicit WVC package action view and video mime`() {
        val spec = WvcCastIntentFactory.buildSpec(resolvedUri, "My Movie")

        assertEquals(Intent.ACTION_VIEW, spec.action)
        assertEquals(WvcCastIntentFactory.WVC_PACKAGE, spec.packageName)
        assertEquals("com.instantbits.cast.webvideo", spec.packageName)
        assertEquals("video/*", spec.mimeType)
    }

    @Test
    fun `buildSpec places resolved uri as intent data and includes title`() {
        val spec = WvcCastIntentFactory.buildSpec(resolvedUri, "My Movie (2026)")

        assertEquals(resolvedUri.toString(), spec.uriString)
        assertEquals("My Movie (2026)", spec.title)
        assertTrue(spec.extraKeys.contains(WvcCastIntentFactory.EXTRA_TITLE))
    }

    @Test
    fun `buildSpec includes only existing referer and user agent headers`() {
        val spec = WvcCastIntentFactory.buildSpec(resolvedUri, "My Movie")

        assertEquals(VidcorePlaybackHeaders.requestProperties, spec.headers)
        assertEquals(2, spec.headers.size)
        assertEquals("https://vidcore.io/", spec.headers["Referer"])
        assertEquals(VidcorePlaybackHeaders.USER_AGENT, spec.headers["User-Agent"])
        assertFalse(spec.headers.containsKey("Cookie"))
        assertFalse(spec.headers.containsKey("Authorization"))
    }

    @Test
    fun `buildSpec does not include secure uri skip page load or cookie extras`() {
        val spec = WvcCastIntentFactory.buildSpec(resolvedUri, "My Movie")

        assertEquals(setOf("title", "android.media.intent.extra.HTTP_HEADERS"), spec.extraKeys)
        assertFalse(spec.extraKeys.contains("secure_uri"))
        assertFalse(spec.extraKeys.contains("skip_page_load"))
        assertFalse(spec.extraKeys.contains("cookie"))
        assertFalse(spec.extraKeys.contains("cookies"))
    }

    @Test
    fun `buildSpec supports tv episode title format`() {
        val spec = WvcCastIntentFactory.buildSpec(
            resolvedUri,
            "Show Name - S1E2 Episode Title",
        )

        assertEquals("Show Name - S1E2 Episode Title", spec.title)
        assertEquals(resolvedUri.toString(), spec.uriString)
    }

    @Test
    fun `buildIntent puts a string array header extra and never a bundle`() {
        val source = locateRepoRoot()
            .resolve("app/src/main/java/com/cineflow/app/playback/cast/WvcCastIntentFactory.kt")
            .readText()

        assertTrue(
            "HTTP_HEADERS must be put as the String[] header array",
            source.contains("putExtra(EXTRA_HTTP_HEADERS, spec.headerArray)"),
        )
        assertFalse("Bundle import must be removed", source.contains("import android.os.Bundle"))
        assertFalse("Bundle construction must be removed", source.contains("Bundle()"))
        assertFalse("putBundle must not be used", source.contains("putBundle"))
    }

    @Test
    fun `header array contains exactly the two existing name value pairs`() {
        val spec = WvcCastIntentFactory.buildSpec(resolvedUri, "My Movie")
        val array = headerArrayOf(spec)

        assertArrayEquals(
            arrayOf(
                "Referer",
                "https://vidcore.io/",
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36",
            ),
            array,
        )
        assertEquals(4, array.size)
    }

    @Test
    fun `header array introduces no cookies tokens or additional headers`() {
        val spec = WvcCastIntentFactory.buildSpec(resolvedUri, "My Movie")
        val array = headerArrayOf(spec)
        val names = array.filterIndexed { index, _ -> index % 2 == 0 }

        assertEquals(listOf("Referer", "User-Agent"), names)
        assertFalse(names.any { it.equals("Cookie", ignoreCase = true) })
        assertFalse(names.any { it.equals("Authorization", ignoreCase = true) })
        assertFalse(array.any { it.contains("Bearer", ignoreCase = true) })
    }

    @Test
    fun `header contract preserves action package mime uri title and extra keys`() {
        val spec = WvcCastIntentFactory.buildSpec(resolvedUri, "My Movie (2026)")

        assertEquals(Intent.ACTION_VIEW, spec.action)
        assertEquals("com.instantbits.cast.webvideo", spec.packageName)
        assertEquals("video/*", spec.mimeType)
        assertEquals(resolvedUri.toString(), spec.uriString)
        assertEquals("My Movie (2026)", spec.title)
        assertEquals(setOf("title", "android.media.intent.extra.HTTP_HEADERS"), spec.extraKeys)
        assertEquals(VidcorePlaybackHeaders.requestProperties, spec.headers)
    }

    @Test
    fun `buildIntent does not throw for local jvm uri parsing`() {
        // Local JVM may not provide android.net.Uri runtime; builder must still be safe.
        WvcCastIntentFactory.buildIntent(resolvedUri, "My Movie")
    }

    /**
     * Reflection keeps this test compilable against the old Bundle-based implementation, so the
     * RED run fails on the missing String[] contract rather than on a missing symbol.
     */
    @Suppress("UNCHECKED_CAST")
    private fun headerArrayOf(spec: Any): Array<String> {
        val field = try {
            spec.javaClass.getDeclaredField("headerArray")
        } catch (_: NoSuchFieldException) {
            throw AssertionError("IntentSpec must expose a String[] header extra")
        }
        field.isAccessible = true
        return field.get(spec) as? Array<String>
            ?: throw AssertionError("HTTP_HEADERS extra must be a String[]")
    }

    private fun locateRepoRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            if (dir.resolve("app/src/main/java/com/cineflow/app/playback/cast/WvcCastIntentFactory.kt").exists()) {
                return dir
            }
            dir = dir.parentFile ?: return dir
        }
        return File(System.getProperty("user.dir") ?: ".")
    }
}
