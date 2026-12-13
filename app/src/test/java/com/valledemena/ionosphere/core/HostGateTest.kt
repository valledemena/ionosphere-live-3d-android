package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F10-E: puerta de backoff por host. Criterio: arranque abierto, exito
 * resetea, 429/5xx exponencial acotado, 403/404 base persistente, otros
 * codigos sin cambio y saturacion sin overflow.
 */
class HostGateTest {

    private val minMs = 30 * 60_000L
    private val maxMs = 6 * 3_600_000L

    @Test
    fun startsOpen() {
        val g = HostGate()
        assertTrue(g.canFetch(0L))
        assertEquals(0L, g.blockedUntilMs())
    }

    @Test
    fun successResetsBlockAndBackoff() {
        val g = HostGate(minBackoffMs = 1000L, maxBackoffMs = 8000L)
        assertEquals(1000L, g.onResult(500, 0L))
        assertFalse(g.canFetch(0L))
        assertEquals(0L, g.onResult(200, 10L))
        assertTrue(g.canFetch(10L))
        // Tras el exito la escalada vuelve al minimo.
        assertEquals(1010L, g.onResult(429, 10L))
    }

    @Test
    fun retryableCodesBackOffExponentiallyUpToCap() {
        val g = HostGate(minBackoffMs = 1000L, maxBackoffMs = 8000L)
        assertEquals(1000L, g.onResult(429, 0L))
        assertEquals(2000L, g.onResult(500, 0L))
        assertEquals(4000L, g.onResult(503, 0L))
        assertEquals(8000L, g.onResult(502, 0L))
        assertEquals("tope maximo", 8000L, g.onResult(500, 0L))
        assertEquals(8000L, g.blockedUntilMs())
        assertFalse(g.canFetch(7999L))
        assertTrue(g.canFetch(8000L))
    }

    @Test
    fun forbiddenAndNotFoundUsePersistentBaseBackoff() {
        val g = HostGate(minBackoffMs = 1000L, maxBackoffMs = 8000L)
        g.onResult(500, 0L) // 1000
        g.onResult(500, 0L) // 2000
        assertEquals("403 vuelve a la base", 1000L, g.onResult(403, 0L))
        assertEquals("404 sigue en la base (no crece)", 1000L, g.onResult(404, 0L))
        assertEquals("repite base", 1000L, g.onResult(404, 0L))
        // Y reinicia la escalada exponencial (vuelve al minimo).
        assertEquals(1000L, g.onResult(500, 0L))
    }

    @Test
    fun otherCodesDoNotChangeState() {
        val g = HostGate(minBackoffMs = 1000L)
        val blocked = g.onResult(500, 0L)
        assertEquals(blocked, g.onResult(400, 0L))
        assertEquals(blocked, g.onResult(401, 0L))
        assertEquals(blocked, g.onResult(0, 0L))
        assertEquals(blocked, g.blockedUntilMs())
    }

    @Test
    fun defaultBackoffMatchesTaskContract() {
        val g = HostGate()
        assertEquals("base 30 min", minMs, g.onResult(500, 0L))
        var last = 0L
        repeat(10) { last = g.onResult(500, 0L) }
        assertEquals("tope 6 h", maxMs, last)
    }

    @Test
    fun maxBelowMinIsClamped() {
        val g = HostGate(minBackoffMs = 1000L, maxBackoffMs = 500L)
        assertEquals(1000L, g.onResult(500, 0L))
        assertEquals(1000L, g.onResult(500, 0L))
    }

    @Test
    fun sumSaturatesInsteadOfOverflowing() {
        val g = HostGate(minBackoffMs = 1000L)
        assertEquals(Long.MAX_VALUE, g.onResult(500, Long.MAX_VALUE - 10L))
    }

    @Test
    fun zeroBackoffIsOpenImmediately() {
        val g = HostGate(minBackoffMs = 0L, maxBackoffMs = 0L)
        assertEquals(5L, g.onResult(500, 5L))
        assertTrue(g.canFetch(5L))
    }
}
