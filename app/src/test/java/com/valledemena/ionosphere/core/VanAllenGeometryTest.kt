package com.valledemena.ionosphere.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * F10-A: geometria pura de los cinturones de Van Allen. Criterio: ley de L
 * con Kp (clamp 0..9 y no finito -> 0), L interno fijo, malla de tori finita
 * con el radio dentro de [L-tubo, L+tubo], eje invalido -> +Y y determinismo.
 */
class VanAllenGeometryTest {

    private val axisY = floatArrayOf(0f, 1f, 0f)

    @Test
    fun outerShellLawWithKp() {
        assertEquals("Kp 0", 4.2, VanAllenGeometry.lShellOuter(0.0), 1e-6)
        assertEquals("Kp 5", 3.8, VanAllenGeometry.lShellOuter(5.0), 1e-6)
        assertEquals("Kp 9", 3.48, VanAllenGeometry.lShellOuter(9.0), 1e-6)
        // Clamps: no finito -> 0; fuera de rango -> 0 / 9.
        assertEquals("Kp NaN -> 0", 4.2, VanAllenGeometry.lShellOuter(Double.NaN), 1e-6)
        assertEquals("Kp -5 -> 0", 4.2, VanAllenGeometry.lShellOuter(-5.0), 1e-6)
        assertEquals("Kp 50 -> 9", 3.48, VanAllenGeometry.lShellOuter(50.0), 1e-6)
        // Monotona no creciente con Kp.
        var prev = VanAllenGeometry.lShellOuter(0.0)
        for (k in 1..9) {
            val l = VanAllenGeometry.lShellOuter(k.toDouble())
            assertTrue("decrece con Kp ($k): $prev -> $l", l <= prev + 1e-9)
            prev = l
        }
    }

    @Test
    fun innerShellIsFixed() {
        for (kp in listOf(0.0, 5.0, 9.0, Double.NaN)) {
            assertEquals("L interno fijo con Kp=$kp", 1.5, VanAllenGeometry.lShellInner(kp), 1e-6)
        }
    }

    @Test
    fun beltsAreFiniteAndWithinTube() {
        val rings = 8
        val segs = 12
        val kp = 5.0
        val buf = VanAllenGeometry.buildBelts(kp, axisY, rings, segs)
        assertEquals("2 tori x rings x segs x 2 verts x 6 floats",
            2 * rings * segs * 2 * 6, buf.size)
        for (x in buf) assertTrue("finito: $x", x.isFinite())

        val outerL = VanAllenGeometry.lShellOuter(kp).toFloat()
        val vertsPerBelt = rings * segs * 2
        for (vi in 0 until vertsPerBelt * 2) {
            val i = vi * 6
            val r = sqrt(buf[i] * buf[i] + buf[i + 1] * buf[i + 1] + buf[i + 2] * buf[i + 2])
            val (l, tube) = if (vi < vertsPerBelt) 1.5f to 0.28f else outerL to 0.85f
            assertTrue("vertice $vi en radio del toro (L=$l): $r",
                r >= l - tube - 1e-3f && r <= l + tube + 1e-3f)
        }
    }

    @Test
    fun invalidAxisFallsBackToPlusY() {
        val fallback = VanAllenGeometry.buildBelts(3.0, floatArrayOf(0f, 1f, 0f), 6, 10)
        for (bad in listOf(
            floatArrayOf(Float.NaN, 0f, 0f),
            floatArrayOf(0f, 0f, 0f),
            floatArrayOf(Float.POSITIVE_INFINITY, 0f, 0f),
            FloatArray(0),
        )) {
            assertArrayEquals("eje invalido ($bad) -> +Y",
                fallback, VanAllenGeometry.buildBelts(3.0, bad, 6, 10), 0f)
        }
        // Eje X valido: la malla sigue siendo un toro (radios acotados).
        val axisX = VanAllenGeometry.buildBelts(0.0, floatArrayOf(1f, 0f, 0f), 6, 10)
        for (x in axisX) assertTrue("finito con eje X: $x", x.isFinite())
    }

    @Test
    fun countsAreClampedAndDeterministic() {
        assertEquals("rings/segs 0 -> minimo 3x3",
            2 * 3 * 3 * 2 * 6, VanAllenGeometry.buildBelts(0.0, axisY, 0, 0).size)
        assertEquals("rings enorme -> 512",
            2 * 512 * 4 * 2 * 6, VanAllenGeometry.buildBelts(0.0, axisY, 100_000, 4).size)
        assertEquals("segs enorme -> 1024",
            2 * 4 * 1024 * 2 * 6, VanAllenGeometry.buildBelts(0.0, axisY, 4, 100_000).size)
        assertArrayEquals("determinista",
            VanAllenGeometry.buildBelts(2.5, axisY, 6, 10),
            VanAllenGeometry.buildBelts(2.5, axisY, 6, 10), 0f)
    }
}
