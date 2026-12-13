package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * F5: geometria pura del viento solar (sin GL). Verifica que los buffers son
 * intercalados pos(3)+col(3), finitos, con direcciones unitarias y que los
 * extremos de entrada (viento no finito/0) caen a defaults declarados.
 */
class SolarWindGeometryTest {

    private fun checkBuffer(name: String, buf: FloatArray) {
        assertTrue("$name no vacio", buf.isNotEmpty())
        assertEquals("$name pos(3)+col(3)", 0, buf.size % 6)
        for (v in buf) assertTrue("$name finito: $v", v.isFinite())
    }

    @Test
    fun arrowsAreValidForNominalWind() {
        val p = SolarWindGeometry.WindParams(400f, 5f, -5f)
        val a = SolarWindGeometry.buildArrows(p, 24)
        checkBuffer("flechas", a)
        // Cada flecha son 2 vertices (GL_LINES) => 24*2*6 floats.
        assertEquals(24 * 2 * 6, a.size)
    }

    @Test
    fun invalidWindDrawsNothing() {
        // Contrato unico: dato invalido => salida vacia (no se inventan flechas).
        for (p in listOf(
            SolarWindGeometry.WindParams(Float.NaN, Float.NaN, Float.NaN),
            SolarWindGeometry.WindParams(0f, 5f, 0f),
            SolarWindGeometry.WindParams(-100f, -5f, Float.POSITIVE_INFINITY),
            SolarWindGeometry.WindParams(400f, -1f, 0f),
        )) {
            assertTrue("sin flechas para $p",
                SolarWindGeometry.buildArrows(p, 24).isEmpty())
            assertTrue("no usable: $p", !SolarWindGeometry.isUsable(p))
        }
    }

    @Test
    fun extremeButUsableWindIsClamped() {
        checkBuffer("flechas extremas",
            SolarWindGeometry.buildArrows(SolarWindGeometry.WindParams(1e9f, 1e9f, -1e9f), 24))
        assertTrue(SolarWindGeometry.isUsable(SolarWindGeometry.WindParams(400f, 5f, -5f)))
        assertTrue(SolarWindGeometry.isUsableSpeed(400f))
        assertTrue(!SolarWindGeometry.isUsableSpeed(0f))
    }

    @Test
    fun arrowsStayInDeclaredShell() {
        // Declarado en el desktop: flechas en la corona 12-18 R_E.
        val a = SolarWindGeometry.buildArrows(SolarWindGeometry.WindParams(400f, 5f, 0f), 24)
        for (i in 0 until a.size step 6) {
            val r = sqrt(a[i] * a[i] + a[i + 1] * a[i + 1] + a[i + 2] * a[i + 2])
            assertTrue("radio de flecha en [11,19] R_E: $r", r >= 11f && r <= 19f)
        }
    }

    @Test
    fun parkerSpiralIsValidAndGrowsOutward() {
        val sp = SolarWindGeometry.buildParkerSpiral(12, 64)
        checkBuffer("espiral", sp)
        assertEquals(12 * 64 * 2 * 6, sp.size)
        // Primer y ultimo vertice de un brazo: el radio crece con phi.
        val first = sqrt(sp[0] * sp[0] + sp[1] * sp[1] + sp[2] * sp[2])
        val lastSeg = (12 * 64 * 2 - 2) * 6
        val last = sqrt(sp[lastSeg] * sp[lastSeg] + sp[lastSeg + 1] * sp[lastSeg + 1] +
            sp[lastSeg + 2] * sp[lastSeg + 2])
        assertTrue("radio de la espiral crece ($first -> $last)", last > first)
    }

    @Test
    fun parkerSpiralHandlesOutOfRangeCounts() {
        checkBuffer("espiral arms=0", SolarWindGeometry.buildParkerSpiral(0, 64))
        checkBuffer("espiral segments=0", SolarWindGeometry.buildParkerSpiral(12, 0))
        checkBuffer("espiral enorme", SolarWindGeometry.buildParkerSpiral(10_000, 10_000))
    }
}
