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

    // ---- F10: deriva secular J2 (RAAN y argumento del perigeo) ----

    /** GMST (rad) de un instante UTC en segundos Unix (Vallado 3-45), independiente de produccion. */
    private fun gmstRad(utcSec: Double): Double {
        val jd = utcSec / 86400.0 + 2440587.5
        val t = (jd - 2451545.0) / 36525.0
        var temp = -6.2e-6 * t * t * t + 0.093104 * t * t +
            (876600.0 * 3600.0 + 8640184.812866) * t + 67310.54841
        temp = (temp * Math.PI / 180.0 / 240.0) % (2.0 * Math.PI)
        if (temp < 0.0) temp += 2.0 * Math.PI
        return temp
    }

    /** Normal orbital inercial a partir de dos posiciones ECEF del estado propagado. */
    private fun orbitNormalInertial(tle: SatelliteGeometry.Tle, tMs: Long): DoubleArray {
        fun inertial(t: Long): DoubleArray {
            val s = SatelliteGeometry.propagate(tle, t)
            val lat = Math.toRadians(s.latDeg)
            val lon = Math.toRadians(s.lonDeg)
            val ex = Math.cos(lat) * Math.cos(lon)
            val ey = Math.cos(lat) * Math.sin(lon)
            val ez = Math.sin(lat)
            val g = gmstRad(t / 1000.0)
            val c = Math.cos(g)
            val sn = Math.sin(g)
            return doubleArrayOf(c * ex - sn * ey, sn * ex + c * ey, ez)
        }
        val r1 = inertial(tMs)
        val r2 = inertial(tMs + 120_000L)
        return doubleArrayOf(
            r1[1] * r2[2] - r1[2] * r2[1],
            r1[2] * r2[0] - r1[0] * r2[2],
            r1[0] * r2[1] - r1[1] * r2[0],
        )
    }

    private fun wrapPi(a: Double): Double {
        var x = a % (2.0 * Math.PI)
        if (x > Math.PI) x -= 2.0 * Math.PI
        if (x < -Math.PI) x += 2.0 * Math.PI
        return x
    }

    @Test
    fun j2RegressesTheIssNodeLikeTheClassicFormula() {
        val tle = iss()!!
        val t0 = issEpochMs()
        // Formula clasica: p = a(1-e^2); k = 1.5*J2*(Re/p)^2*n; raanDot = -k*cos i.
        val n = 15.49065369 * 2.0 * Math.PI / 86400.0
        val a = Math.cbrt(398600.4418 / (n * n))
        val e = 0.0006932
        val p = a * (1.0 - e * e)
        val inc = Math.toRadians(51.6336)
        val k = 1.5 * 1.08262668e-3 * Math.pow(6378.137 / p, 2.0) * n
        val expected = -k * Math.cos(inc) * 86400.0 // rad/dia (~ -0.0864, ~ -5 grados/dia)
        val h0 = orbitNormalInertial(tle, t0)
        val h1 = orbitNormalInertial(tle, t0 + 86_400_000L)
        val measured = wrapPi(Math.atan2(h1[1], h1[0]) - Math.atan2(h0[1], h0[0]))
        assertEquals("regresion nodal J2 en 1 dia", expected, measured, Math.abs(expected) * 0.25)
    }

    @Test
    fun j2ArgpDriftMovesPerigeeLatitude() {
        val tle = iss()!!
        val t0 = issEpochMs()
        val lat0 = perigeeLatitude(tle, t0)
        val lat6 = perigeeLatitude(tle, t0 + 6L * 86_400_000L)
        assertTrue("argp deriva y mueve el perigeo ($lat0 -> $lat6)", Math.abs(lat6 - lat0) > 5.0)
    }

    /**
     * Latitud del perigeo: minimo del radio GEOCENTRICO (no de la altitud
     * geodetica, que la domina el elipsoide) muestreado sobre una orbita.
     */
    private fun perigeeLatitude(tle: SatelliteGeometry.Tle, tMs: Long): Double {
        val periodMs = (86_400_000.0 / 15.49065369).toLong()
        var bestR = 1.0e18
        var bestLat = 0.0
        var t = tMs
        while (t <= tMs + periodMs) {
            val s = SatelliteGeometry.propagate(tle, t)
            if (s.valid) {
                val r = geocentricRadiusKm(s.latDeg, s.altKm)
                if (r < bestR) {
                    bestR = r
                    bestLat = s.latDeg
                }
            }
            t += 10_000L
        }
        return bestLat
    }

    /** Radio geocentrico (km) a partir de latitud geodetica WGS84 y altitud. */
    private fun geocentricRadiusKm(latDeg: Double, altKm: Double): Double {
        val a = 6378.137
        val f = 1.0 / 298.257223563
        val e2 = 2.0 * f - f * f
        val phi = Math.toRadians(latDeg)
        val sp = Math.sin(phi)
        val cp = Math.cos(phi)
        val nn = a / Math.sqrt(1.0 - e2 * sp * sp)
        val x = (nn + altKm) * cp
        val z = (nn * (1.0 - e2) + altKm) * sp
        return Math.sqrt(x * x + z * z)
    }
}
