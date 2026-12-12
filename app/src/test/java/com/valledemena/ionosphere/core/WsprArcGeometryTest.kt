package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * F6c: geometria pura de los arcos WSPR (sin GL). Verifica tabla de bandas,
 * extremos del arco, fade por TTL, cap y finitud ante entradas basura.
 */
class WsprArcGeometryTest {

    private fun radius(v: FloatArray, i: Int): Float =
        sqrt(v[i] * v[i] + v[i + 1] * v[i + 1] + v[i + 2] * v[i + 2])

    private fun spot(freq: Double, age: Double) = WsprArcGeometry.Spot(
        txLat = 40.0, txLon = -3.0, rxLat = -30.0, rxLon = 150.0,
        freqMHz = freq, ageSec = age,
    )

    @Test
    fun bandColorsAreDistinctAndInRange() {
        val low = WsprArcGeometry.bandColor(1.8)    // 160 m
        val high = WsprArcGeometry.bandColor(50.0)  // 6 m
        assertEquals(3, low.size)
        assertTrue("bandas distintas", low[0] != high[0] || low[1] != high[1] || low[2] != high[2])
        for (c in low + high) assertTrue("componente en [0,1]: $c", c in 0f..1f)
    }

    @Test
    fun arcIsLinePairsFiniteAndSymmetric() {
        val segs = 16
        val arc = WsprArcGeometry.arcPoints(40.0, -3.0, -30.0, 150.0, 190.0, 0.06, segs)
        // GL_LINES: 2 vertices por segmento, pos(3) intercalado.
        assertEquals("GL_LINES: 2 vertices por segmento", segs * 2 * 3, arc.size)
        for (i in 0 until arc.size step 3) {
            assertTrue("punto finito", arc[i].isFinite() && arc[i + 1].isFinite() && arc[i + 2].isFinite())
            assertTrue("sobre la superficie o encima: ${radius(arc, i)}", radius(arc, i) >= 1.0f)
        }
        // Simetria TX<->RX: el mismo arco recorrido al reves.
        val rev = WsprArcGeometry.arcPoints(-30.0, 150.0, 40.0, -3.0, 190.0, 0.06, segs)
        assertEquals(arc.size, rev.size)
        var maxDiff = 0f
        for (i in 0 until arc.size step 3) {
            val j = rev.size - 3 - i
            maxDiff = maxOf(
                maxDiff,
                kotlin.math.abs(arc[i] - rev[j]),
                kotlin.math.abs(arc[i + 1] - rev[j + 1]),
                kotlin.math.abs(arc[i + 2] - rev[j + 2]),
            )
        }
        assertTrue("simetria TX<->RX (max diff $maxDiff)", maxDiff < 1e-4f)
    }

    @Test
    fun buildArcsHandlesEmptyAndStale() {
        assertEquals(0, WsprArcGeometry.buildArcs(emptyList()).size)
        // Spot mas viejo que el TTL: fuera.
        assertEquals(0, WsprArcGeometry.buildArcs(listOf(spot(14.0, 1200.0))).size)
        // Spot reciente: dentro.
        assertTrue(WsprArcGeometry.buildArcs(listOf(spot(14.0, 100.0))).isNotEmpty())
    }

    @Test
    fun buildArcsCapsAndStaysFinite() {
        val many = (0 until 200).map { spot(3.5 + (it % 10) * 2.0, (it % 500).toDouble()) }
        val arcs = WsprArcGeometry.buildArcs(many, maxAgeSec = 600.0, maxArcs = 40)
        assertTrue("no vacio", arcs.isNotEmpty())
        assertEquals("pos(3)+col(3)", 0, arcs.size % 6)
        for (v in arcs) assertTrue("finito: $v", v.isFinite())
        // Cap: como mucho 40 arcos; cada arco son segmentos*2 vertices.
        val one = WsprArcGeometry.buildArcs(listOf(spot(14.0, 10.0)))
        assertTrue("cap de 40 arcos", arcs.size <= one.size * 40)
    }

    @Test
    fun buildArcsSurvivesGarbage() {
        val garbage = listOf(
            WsprArcGeometry.Spot(Double.NaN, 0.0, 0.0, 0.0, 14.0, 10.0),
            WsprArcGeometry.Spot(0.0, 0.0, 0.0, 0.0, Double.NaN, 10.0),
            WsprArcGeometry.Spot(91.0, 200.0, -91.0, -200.0, 14.0, -5.0),
            WsprArcGeometry.Spot(0.0, 0.0, 0.0, 180.0, 7.0, 10.0),  // antipodal
        )
        val arcs = WsprArcGeometry.buildArcs(garbage)
        for (v in arcs) assertTrue("sin NaN con basura: $v", v.isFinite())
    }
}
