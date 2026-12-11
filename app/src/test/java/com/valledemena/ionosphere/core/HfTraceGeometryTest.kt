package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * F6a: geometria pura de la ruta HF (sin GL). Verifica distancias de gran
 * circulo conocidas, coherencia del layout de saltos, puntos del arco y que la
 * traza es finita y vacia cuando no hay datos.
 */
class HfTraceGeometryTest {

    @Test
    fun greatCircleDistanceKnownValues() {
        // Mismo punto = 0.
        assertEquals(0.0, HfTraceGeometry.greatCircleKm(40.0, -3.0, 40.0, -3.0), 1.0)
        // Madrid (40.4,-3.7) -> Paris (48.85,2.35): ~1050 km.
        val mp = HfTraceGeometry.greatCircleKm(40.4, -3.7, 48.85, 2.35)
        assertTrue("Madrid-Paris ~1050 km: $mp", abs(mp - 1050.0) < 80.0)
        // Antipodas: media circunferencia ~ 20015 km.
        val anti = HfTraceGeometry.greatCircleKm(0.0, 0.0, 0.0, 180.0)
        assertTrue("antipodas ~20015 km: $anti", abs(anti - 20015.0) < 50.0)
    }

    @Test
    fun hopLayoutIsCoherent() {
        for (dist in listOf(500.0, 3000.0, 10000.0, 18000.0)) {
            val l = HfTraceGeometry.hopLayout(dist, 300.0)
            assertTrue("nHops >= 1 (d=$dist): ${l.nHops}", l.nHops >= 1)
            assertTrue("hopKm > 0", l.hopKm > 0.0)
            assertTrue("hopKm cubre la distancia", l.hopKm * l.nHops >= dist - 1.0)
            assertTrue("elevacion en rango: ${l.elevDeg}", l.elevDeg in 0.0..90.0)
        }
    }

    @Test
    fun arcPointReturnsEndpoints() {
        val a = HfTraceGeometry.arcPoint(10.0, 20.0, -30.0, 40.0, 0.0)
        assertEquals(10.0, a[0], 1e-6)
        assertEquals(20.0, a[1], 1e-6)
        val b = HfTraceGeometry.arcPoint(10.0, 20.0, -30.0, 40.0, 1.0)
        assertEquals(-30.0, b[0], 1e-6)
        assertEquals(40.0, b[1], 1e-6)
    }

    @Test
    fun secantMufGrowsWithFoF2() {
        val lo = HfTraceGeometry.secantMuf(3.0, 500.0, 300.0)
        val hi = HfTraceGeometry.secantMuf(7.0, 500.0, 300.0)
        assertTrue("MUF crece con foF2 ($lo -> $hi)", hi > lo)
        assertTrue("MUF finita y > 0", lo.isFinite() && lo > 0.0)
    }

    @Test
    fun buildTraceIsEmptyWithoutStations() {
        val hopF = floatArrayOf(0f, 0f)
        val hopH = floatArrayOf(0f, 0f)
        val out = HfTraceGeometry.buildTrace(
            Double.NaN, 0.0, Double.NaN, 0.0, 300.0, 14f, hopF, hopH, 0.0, 1f,
        )
        assertEquals(0, out.size)
    }

    @Test
    fun buildTraceIsFiniteAndInterleaved() {
        val hopF = floatArrayOf(5f, 6f, 7f, 8f)
        val hopH = floatArrayOf(300f, 280f, 260f, 240f)
        val out = HfTraceGeometry.buildTrace(
            40.4, -3.7, -33.9, 151.2, 300.0, 14f, hopF, hopH, 5.0, 1.5f,
        )
        assertTrue("traza no vacia", out.isNotEmpty())
        assertEquals("pos(3)+col(3)", 0, out.size % 6)
        for (v in out) assertTrue("traza finita: $v", v.isFinite())
    }

    @Test
    fun buildTraceHandlesHugeAndTinyDistances() {
        val hopF = floatArrayOf(5f)
        val hopH = floatArrayOf(300f)
        for (dist in listOf(0.5, 20000.0)) {
            val out = HfTraceGeometry.buildTrace(
                10.0, 10.0, 10.0 + dist / 111.0, 10.0, 300.0, 7f, hopF, hopH, 0.0, 1f,
            )
            for (v in out) assertTrue("dist=$dist finito: $v", v.isFinite())
        }
    }
}
