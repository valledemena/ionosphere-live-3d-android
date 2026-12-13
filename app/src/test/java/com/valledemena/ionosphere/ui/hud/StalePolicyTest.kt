package com.valledemena.ionosphere.ui.hud

import com.valledemena.ionosphere.data.net.Outcome
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1-3 (comparacion con desktop 2026-12-13): cache caducada con margen de
 * gracia. Sin GL: solo la regla.
 */
class StalePolicyTest {

    private val ttl = 10 * 60_000L   // 10 min

    @Test
    fun liveDataIsNeverTooOld() {
        val live = Outcome.Live("x", "fake", 1_000L)
        assertFalse(StalePolicy.tooOld(live, 1_000_000L, ttl))
    }

    @Test
    fun noOutcomeIsNotTooOld() {
        assertFalse(StalePolicy.tooOld(null, 1_000_000L, ttl))
    }

    @Test
    fun freshCacheIsNotTooOld() {
        val cached = Outcome.Cached("x", "fake", 1_000L, stale = false)
        assertFalse(StalePolicy.tooOld(cached, 1_000L + 50 * ttl, ttl))
    }

    @Test
    fun staleCacheKeepsGraceThenExpires() {
        val fetchedAt = 1_000_000L
        val cached = Outcome.Cached("x", "fake", fetchedAt, stale = true)
        // Recien caducado: sigue en gracia.
        assertFalse(StalePolicy.tooOld(cached, fetchedAt + ttl + 1, ttl))
        // Justo en el limite: aun en gracia (comparacion estricta).
        assertFalse(StalePolicy.tooOld(cached, fetchedAt + (StalePolicy.MAX_STALE_FACTOR * ttl).toLong(), ttl))
        // Pasado el margen: fuera.
        assertTrue(StalePolicy.tooOld(cached, fetchedAt + (StalePolicy.MAX_STALE_FACTOR * ttl).toLong() + 1, ttl))
    }

    @Test
    fun negativeTtlIsClamped() {
        val cached = Outcome.Cached("x", "fake", 1_000L, stale = true)
        assertTrue("con ttl negativo cualquier stale cuenta como viejo",
            StalePolicy.tooOld(cached, 2_000L, -5L))
    }
}
