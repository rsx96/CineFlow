package com.cineflow.app.playback.source

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VidcoreWebViewCaptureSessionTest {

    private class FakeScheduler {
        data class Delayed(val runnable: Runnable, val delayMs: Long)

        val immediate = mutableListOf<Runnable>()
        val delayed = mutableListOf<Delayed>()
        val removed = mutableListOf<Runnable>()
        val postFn: (() -> Unit) -> Unit = { immediate.add(Runnable { it() }) }
        val postDelayedFn: (Runnable, Long) -> Unit = { r, d -> delayed.add(Delayed(r, d)) }
        val removeCallbacksFn: (Runnable) -> Unit = { removed.add(it) }

        fun drainImmediate() {
            while (immediate.isNotEmpty()) {
                val batch = immediate.toList()
                immediate.clear()
                batch.forEach { it.run() }
            }
        }

        fun runDelayedAtMost(delayMs: Long) {
            val due = delayed.filter { it.delayMs <= delayMs }.toList()
            delayed.removeAll(due)
            due.forEach { it.runnable.run() }
            drainImmediate()
        }
    }

    private fun newSession(
        scheduler: FakeScheduler,
        timeoutMs: Long = 30_000L,
        completions: MutableList<PlaybackSourceResolutionResult> = mutableListOf(),
    ): VidcoreWebViewCaptureSession = VidcoreWebViewCaptureSession(
        pageUri = URI("https://vidcore.io/movie/1263337"),
        timeoutMs = timeoutMs,
        postToMain = scheduler.postFn,
        postDelayedToMain = scheduler.postDelayedFn,
        removeCallbacksFromMain = scheduler.removeCallbacksFn,
        isMainThread = { true },
        onResult = { completions.add(it) },
    )

    @Test
    fun `master hls candidate resolves to captured source uri`() {
        val sched = FakeScheduler()
        val completions = mutableListOf<PlaybackSourceResolutionResult>()
        val session = newSession(sched, completions = completions)

        val masterUrl = "https://cdn.example/master.m3u8"
        session.offer(masterUrl)
        sched.drainImmediate()

        assertEquals(1, completions.size)
        val resolved = completions[0] as PlaybackSourceResolutionResult.Resolved
        assertEquals(URI(masterUrl), resolved.sourceUri)
        // Master resolution may keep discovery/session active; result delivery remains one-shot.
    }

    @Test
    fun `duplicate master candidates do not deliver duplicate results`() {
        val sched = FakeScheduler()
        val completions = mutableListOf<PlaybackSourceResolutionResult>()
        val session = newSession(sched, completions = completions)

        val masterUrl = "https://cdn.example/master.m3u8"
        session.offer(masterUrl)
        session.offer(masterUrl)
        sched.drainImmediate()

        assertEquals(1, completions.size)
        assertTrue(completions[0] is PlaybackSourceResolutionResult.Resolved)
    }

    @Test
    fun `cancel before resolution delivers cancelled once`() {
        val sched = FakeScheduler()
        val completions = mutableListOf<PlaybackSourceResolutionResult>()
        val session = newSession(sched, completions = completions)

        session.cancel()
        sched.drainImmediate()
        session.cancel()
        sched.drainImmediate()

        assertEquals(1, completions.size)
        assertTrue(completions[0] is PlaybackSourceResolutionResult.Cancelled)
    }

    @Test
    fun `cancel after resolution does not deliver disruptive terminal result`() {
        val sched = FakeScheduler()
        val completions = mutableListOf<PlaybackSourceResolutionResult>()
        val session = newSession(sched, completions = completions)

        session.offer("https://cdn.example/master.m3u8")
        sched.drainImmediate()
        assertEquals(1, completions.size)
        assertTrue(completions[0] is PlaybackSourceResolutionResult.Resolved)

        session.cancel() // cleanup/discovery stop; must not emit extra terminal result
        sched.drainImmediate()

        assertEquals(1, completions.size)
    }
}