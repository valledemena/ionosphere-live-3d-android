package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * F10-B: geometria pura de los overlays de geoesfera. Criterio: radio Dst
 * acotado y monotono, colores distintos por banda, greyline finita, en la
 * esfera declarada, simetrica alrededor del terminador y vacia sin Sol valido.
 */
class GeospaceOverlayGeometryTest {

    @Test
    fun dstRingRadiusFormulaAndClamp() {
        assertEquals("Dst 0", 5.5, GeospaceOverlayGeometry.dstRingRadiusRe(0.0), 1e-9)
        assertEquals("Dst -100", 4.5, GeospaceOverlayGeometry.dstRingRadiusRe(-100.0), 1e-9)
        assertEquals("Dst -250 (clamp min)", 3.5, GeospaceOverlayGeometry.dstRingRadiusRe(-250.0), 1e-9)
        assertEquals("Dst 50", 6.0, GeospaceOverlayGeometry.dstRingRadiusRe(50.0), 1e-9)
        assertEquals("Dst 500 (clamp max)", 6.0, GeospaceOverlayGeometry.dstRingRadiusRe(500.0), 1e-9)
        assertEquals("Dst no finito -> minimo", 3.5, GeospaceOverlayGeometry.dstRingRadiusRe(Double.NaN), 1e-9)
        // Monotono no creciente con Dst.
        var prev = GeospaceOverlayGeometry.dstRingRadiusRe(100.0)
        for (dst in listOf(50.0, 0.0, -50.0, -100.0, -200.0, -400.0)) {
            val r = GeospaceOverlayGeometry.dstRingRadiusRe(dst)
            assertTrue("decrece con Dst ($dst): $prev -> $r", r <= prev + 1e-9)
            prev = r
        }
    }

    @Test
    fun dstColorsDifferPerBand() {
        val quiet = GeospaceOverlayGeometry.dstRingColor(0.0)
        val unsettled = GeospaceOverlayGeometry.dstRingColor(-40.0)
        val storm = GeospaceOverlayGeometry.dstRingColor(-70.0)
        val intense = GeospaceOverlayGeometry.dstRingColor(-150.0)
        val all = listOf(quiet, unsettled, storm, intense)
        for (i in all.indices) {
            for (j in i + 1 until all.size) {
                val a = all[i]
                val b = all[j]
                assertTrue("bandas $i/$j distintas",
                    a[0] != b[0] || a[1] != b[1] || a[2] != b[2])
            }
        }
        val neutral = GeospaceOverlayGeometry.dstRingColor(Double.NaN)
        assertEquals(3, neutral.size)
        for (c in neutral) assertTrue("neutro finito: $c", c.isFinite())
    }

    @Test
    fun greylineIsFiniteOnDeclaredSphere() {
        val sun = floatArrayOf(1f, 0f, 0f)
        val segs = 32
        val buf = GeospaceOverlayGeometry.greylinePoints(sun, segs)
        assertEquals("segs x 5 fronteras x 2 verts x 6 floats", segs * 5 * 2 * 6, buf.size)
        for (i in buf.indices step 6) {
            val x = buf[i]
            val y = buf[i + 1]
            val z = buf[i + 2]
            assertTrue("finito", x.isFinite() && y.isFinite() && z.isFinite())
            val r = sqrt(x * x + y * y + z * z)
            assertEquals("radio declarado 1.004", 1.004f, r, 1e-5f)
        }
    }

    @Test
    fun greylineIsSymmetricAroundTerminator() {
        // Cada frontera b tiene offset -hw + 2hw*b/4: dot(p, sol) = sin(offset).
        val sun = floatArrayOf(1f, 0f, 0f)
        val segs = 16
        val buf = GeospaceOverlayGeometry.greylinePoints(sun, segs)
        val hw = (7.5 * Math.PI / 180.0).toFloat()
        val nVerts = buf.size / 6
        for (vi in 0 until nVerts) {
            val b = (vi / 2) % 5
            val off = -hw + 2f * hw * b / 4
            val dot = buf[vi * 6] * sun[0] + buf[vi * 6 + 1] * sun[1] + buf[vi * 6 + 2] * sun[2]
            assertEquals("dot con el Sol en frontera $b",
                1.004f * kotlin.math.sin(off), dot, 1e-5f)
        }
    }

    @Test
    fun greylineEmptyWithoutValidSun() {
        assertEquals(0, GeospaceOverlayGeometry.greylinePoints(FloatArray(0)).size)
        assertEquals(0, GeospaceOverlayGeometry.greylinePoints(floatArrayOf(1f, 2f)).size)
        assertEquals(0, GeospaceOverlayGeometry.greylinePoints(floatArrayOf(Float.NaN, 0f, 0f)).size)
        assertEquals(0, GeospaceOverlayGeometry.greylinePoints(floatArrayOf(0f, 0f, 0f)).size)
    }

    @Test
    fun greylineSegmentsClamp() {
        val sun = floatArrayOf(0f, 0f, 1f)
        assertEquals(1 * 5 * 2 * 6, GeospaceOverlayGeometry.greylinePoints(sun, 0).size)
        assertEquals(4096 * 5 * 2 * 6, GeospaceOverlayGeometry.greylinePoints(sun, 100_000).size)
        // Sol en +Y (caso helper distinto) tambien finito.
        val buf = GeospaceOverlayGeometry.greylinePoints(floatArrayOf(0f, 1f, 0f), 8)
        for (x in buf) assertTrue("finito con sol en +Y: $x", x.isFinite())
        assertTrue(abs(GeospaceOverlayGeometry.dstRingRadiusRe(-100.0) - 4.5) < 1e-9)
    }
}
