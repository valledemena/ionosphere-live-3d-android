package com.valledemena.ionosphere.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * F10: embudo declarado del cusp. Criterio: buffer GL_LINES finito, boca a
 * radio r0 y en el hemisferio pedido, hemisferios distintos, r0 invalido
 * vacio y fallback de Sol sin NaN.
 */
class FunnelGeometryTest {

    private val frame = MagneticFrame.smFrom(floatArrayOf(0f, 1f, 0f), floatArrayOf(1f, 0f, 0f))
    private val sun = floatArrayOf(1f, 0f, 0f)
    private val r0 = 10.0

    private fun radius(buf: FloatArray, i: Int): Double {
        val x = buf[i].toDouble()
        val y = buf[i + 1].toDouble()
        val z = buf[i + 2].toDouble()
        return sqrt(x * x + y * y + z * z)
    }

    @Test
    fun buildsFiniteLineBufferWithMouthAtR0() {
        val buf = FunnelGeometry.build(r0, 78.0, frame, sun, 0)
        assertEquals("9 polilineas x 2 segmentos x 2 verts x 6 floats",
            9 * 2 * 2 * 6, buf.size)
        assertEquals("pos(3)+col(3)", 0, buf.size % 6)
        for (v in buf) assertTrue("finito: $v", v.isFinite())
        // Cada polilinea son 4 vertices {src, mid, mid, boca}: la boca es la 4a.
        for (poly in 0 until 9) {
            val mouth = (poly * 4 + 3) * 6
            assertEquals("boca en r0 (poly $poly)", r0, radius(buf, mouth), 1e-3)
            // La boca norte esta en el hemisferio +Y (eje del fixture).
            assertTrue("boca norte en +Y", buf[mouth + 1] > 0f)
        }
    }

    @Test
    fun hemispheresDifferAndAreInOppositeSides() {
        val north = FunnelGeometry.build(r0, 78.0, frame, sun, 0)
        val south = FunnelGeometry.build(r0, 78.0, frame, sun, 1)
        assertEquals(north.size, south.size)
        assertFalse("norte != sur", north.contentEquals(south))
        for (poly in 0 until 9) {
            val mouth = (poly * 4 + 3) * 6
            assertTrue("boca sur en -Y", south[mouth + 1] < 0f)
        }
    }

    @Test
    fun invalidR0IsEmpty() {
        assertEquals(0, FunnelGeometry.build(0.0, 78.0, frame, sun, 0).size)
        assertEquals(0, FunnelGeometry.build(-5.0, 78.0, frame, sun, 0).size)
        assertEquals(0, FunnelGeometry.build(Double.NaN, 78.0, frame, sun, 0).size)
    }

    @Test
    fun invalidSunFallsBackWithoutNaN() {
        for (bad in listOf(
            floatArrayOf(0f, 0f, 0f),
            floatArrayOf(Float.NaN, 0f, 0f),
            FloatArray(0),
        )) {
            val buf = FunnelGeometry.build(r0, 78.0, frame, bad, 0)
            assertTrue("no vacio con fallback: ${buf.size}", buf.isNotEmpty())
            for (v in buf) assertTrue("finito: $v", v.isFinite())
        }
    }

    @Test
    fun lambdaAndR0AreClamped() {
        val buf = FunnelGeometry.build(1.0e9, 200.0, frame, sun, 0)
        for (v in buf) assertTrue("finito con clamps: $v", v.isFinite())
        // r0 se acota a 100: la boca queda como maximo a 100 R_E.
        for (poly in 0 until 9) {
            val mouth = (poly * 4 + 3) * 6
            assertTrue("boca acotada: ${radius(buf, mouth)}", radius(buf, mouth) <= 100.0 + 1e-3)
        }
    }

    @Test
    fun deterministic() {
        assertArrayEquals(
            FunnelGeometry.build(r0, 78.0, frame, sun, 0),
            FunnelGeometry.build(r0, 78.0, frame, sun, 0),
            0f,
        )
    }
}
