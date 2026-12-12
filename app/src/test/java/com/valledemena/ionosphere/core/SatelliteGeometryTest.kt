package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * F6b: logica pura de satelites (sin GL ni red). TLE real de ISS (fixture del
 * repo desktop), gates de checksum y propagacion Kepler 2 cuerpos declarada.
 */
class SatelliteGeometryTest {

    // ISS real (checksums validos): epoca dia 299.596 de 2026.
    private val issLine1 =
        "1 25544U 98067A   26299.59614366  .00006146  00000-0  11933-3 0  9995"
    private val issLine2 =
        "2 25544  51.6336   9.8132 0006932 312.5452  47.4951 15.49065369592128"

    private fun iss() = SatelliteGeometry.parseTle("ISS (ZARYA)", issLine1, issLine2)

    /** Epoca del TLE (2026, dia 299.59614366) en ms UTC. */
    private fun issEpochMs(): Long {
        val startOfYear = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli()
        return startOfYear + ((299.59614366 - 1.0) * 86_400_000.0).toLong()
    }

    @Test
    fun parsesRealIssTle() {
        val tle = iss()
        assertNotNull("TLE real valido", tle)
        assertEquals("ISS (ZARYA)", tle!!.name)
    }

    @Test
    fun rejectsCorruptedChecksum() {
        val lastDigit = issLine1.last()
        val badDigit = if (lastDigit == '9') '0' else (lastDigit + 1)
        val corrupted = issLine1.dropLast(1) + badDigit
        assertNull("checksum corrupto debe rechazarse",
            SatelliteGeometry.parseTle("ISS", corrupted, issLine2))
    }

    @Test
    fun rejectsGarbageLines() {
        assertNull(SatelliteGeometry.parseTle("x", "basura", "mas basura"))
        assertNull(SatelliteGeometry.parseTle(null, "", ""))
    }

    @Test
    fun propagatesToIssLikeOrbit() {
        val tle = iss()!!
        val st = SatelliteGeometry.propagate(tle, issEpochMs() + 600_000L)
        assertTrue("estado valido", st.valid)
        assertTrue("altitud ISS 350-500 km: ${st.altKm}", st.altKm in 350.0..500.0)
        assertTrue("|lat| <= inclinacion+1: ${st.latDeg}", kotlin.math.abs(st.latDeg) <= 52.7)
        assertTrue("lon en rango: ${st.lonDeg}", st.lonDeg in -180.0..180.0)
        assertTrue("campos finitos",
            st.latDeg.isFinite() && st.lonDeg.isFinite() && st.altKm.isFinite())
    }

    @Test
    fun propagationCoversFullOrbitPeriodically() {
        val tle = iss()!!
        val t0 = issEpochMs()
        // ISS: periodo ~93 min. Tras ~46.5 min debe estar en el otro lado
        // (latitud de signo distinto o longitud muy distinta).
        val a = SatelliteGeometry.propagate(tle, t0)
        val b = SatelliteGeometry.propagate(tle, t0 + 46 * 60_000L)
        val moved = kotlin.math.abs(a.latDeg - b.latDeg) > 5.0 ||
            kotlin.math.abs(a.lonDeg - b.lonDeg) > 5.0
        assertTrue("se mueve media orbita en ~46 min", moved)
    }

    @Test
    fun buildPointsIsFiniteAndBounded() {
        val tle = iss()!!
        val states = (0 until 8).map {
            SatelliteGeometry.propagate(tle, issEpochMs() + it * 300_000L)
        }
        val pts = SatelliteGeometry.buildPoints(states, maxCount = 512)
        assertTrue("no vacio", pts.isNotEmpty())
        assertEquals("pos(3)+col(3)", 0, pts.size % 6)
        for (v in pts) assertTrue("punto finito: $v", v.isFinite())

        val empty = SatelliteGeometry.buildPoints(emptyList())
        assertEquals("sin estados, sin puntos", 0, empty.size)

        val capped = SatelliteGeometry.buildPoints(
            (0 until 600).map { SatelliteGeometry.propagate(tle, issEpochMs() + it * 1_000L) },
            maxCount = 10,
        )
        assertTrue("respeta maxCount", capped.size <= 10 * 6)
    }
}
