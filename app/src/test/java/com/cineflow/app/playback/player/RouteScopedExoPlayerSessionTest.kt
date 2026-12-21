package com.cineflow.app.playback.player

import androidx.media3.exoplayer.ExoPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Focused JVM tests for route-scoped player ownership/lifecycle behavior using factory seams.
 *
 * Note: [ExoPlayer] is an Android framework-backed interface and cannot be practically instantiated
 * or stubbed in plain local unit tests without an Android runtime/broad mocking framework. Cases that
 * require a real created instance (single-instance identity/caching on success, delegated release
 * call, and default construction configuration) are enforced by [RouteScopedExoPlayerSession]'s
 * implementation and must be validated in later instrumentation/device verification when playback
 * is wired. This suite verifies enforceable owner contract behavior: release/idempotency,
 * post-release rejection, construction failure safety, and factory/session isolation.
 */
class RouteScopedExoPlayerSessionTest {

    private class ThrowingFactory(
        private val failure: RuntimeException = RuntimeException("boom"),
    ) : CineFlowExoPlayerFactory {
        var createCalls: Int = 0
            private set

        override fun create(): ExoPlayer {
            createCalls++
            throw failure
        }
    }

    @Test
    fun `release before create is safe and idempotent`() {
        val factory = ThrowingFactory()
        val session = RouteScopedExoPlayerSession(factory)

        assertFalse(session.isReleased())
        assertFalse(session.hasActivePlayer())

        session.release()
        session.release()
        session.release()

        assertTrue(session.isReleased())
        assertFalse(session.hasActivePlayer())
        assertEquals(0, factory.createCalls)
    }

    @Test
    fun `released session cannot acquire player`() {
        val factory = ThrowingFactory()
        val session = RouteScopedExoPlayerSession(factory)
        session.release()

        val ex = assertThrows(IllegalStateException::class.java) {
            session.acquirePlayer()
        }
        assertTrue(ex.message!!.contains("released"))
        assertEquals(0, factory.createCalls)
        assertTrue(session.isReleased())
        assertFalse(session.hasActivePlayer())
    }

    @Test
    fun `construction failure propagates and leaves session releasable without active player`() {
        val failure = IllegalStateException("create failed")
        val factory = ThrowingFactory(failure)
        val session = RouteScopedExoPlayerSession(factory)

        val ex = assertThrows(IllegalStateException::class.java) {
            session.acquirePlayer()
        }
        assertEquals("create failed", ex.message)
        assertEquals(1, factory.createCalls)
        assertFalse(session.isReleased())
        assertFalse(session.hasActivePlayer())

        // Safe to release after failed construction; no player to leak/release.
        session.release()
        assertTrue(session.isReleased())
        assertFalse(session.hasActivePlayer())
        session.release() // idempotent

        assertThrows(IllegalStateException::class.java) {
            session.acquirePlayer()
        }
        // No additional successful/hidden creation after terminal release.
        assertEquals(1, factory.createCalls)
    }

    @Test
    fun `independent sessions use independent factories`() {
        val factoryA = ThrowingFactory(RuntimeException("a"))
        val factoryB = ThrowingFactory(RuntimeException("b"))
        val sessionA = RouteScopedExoPlayerSession(factoryA)
        val sessionB = RouteScopedExoPlayerSession(factoryB)

        assertThrows(RuntimeException::class.java) { sessionA.acquirePlayer() }
        assertEquals(1, factoryA.createCalls)
        assertEquals(0, factoryB.createCalls)

        assertThrows(RuntimeException::class.java) { sessionB.acquirePlayer() }
        assertEquals(1, factoryA.createCalls)
        assertEquals(1, factoryB.createCalls)

        sessionA.release()
        assertTrue(sessionA.isReleased())
        assertFalse(sessionB.isReleased())
    }

    @Test
    fun `failed construction does not mark session released so retry boundary remains explicit`() {
        val factory = ThrowingFactory(RuntimeException("first"))
        val session = RouteScopedExoPlayerSession(factory)

        assertThrows(RuntimeException::class.java) { session.acquirePlayer() }
        assertThrows(RuntimeException::class.java) { session.acquirePlayer() }
        // Each acquire attempt invokes factory because no player was successfully cached.
        assertEquals(2, factory.createCalls)
        assertFalse(session.isReleased())
        assertFalse(session.hasActivePlayer())
    }
}

