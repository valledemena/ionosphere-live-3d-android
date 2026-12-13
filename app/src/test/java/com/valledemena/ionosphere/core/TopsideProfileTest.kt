package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp

/**
 * F10-I: perfil topside NeQuick simplificado y TEC del tramo. Criterio:
 * formula declarada con las constantes del desktop, decaimiento monotono,
 * resto parcial del ultimo tramo y guardas a 0.
 */
class TopsideProfileTest {

    private val nmCoef = 1.24e10
    private val kG = 0.125
    private val kR = 100.0

    /** Formula del desktop escrita aqui (no llama a produccion). */
    private fun refScaleHeight(z: Double, h0: Double): Double =
        if (z <= 0.0) h0 else h0 * (1.0 + kR * kG * z / (kR * h0 + kG * z))

    private fun refNeFromNm(nm: Double, z: Double, h0: Double): Double {
        if (z <= 0.0) return nm
        val e = exp(-z / refScaleHeight(z, h0))
        return nm * 4.0 * e / ((1.0 + e) * (1.0 + e))
    }

    @Test
    fun belowPeakIsNmF2() {
        val nm = nmCoef * 7.0 * 7.0
        assertEquals(nm, TopsideProfile.topsideNe(200.0, 7.0, 300.0), nm * 1e-12)
        assertEquals("en el pico", nm, TopsideProfile.topsideNe(300.0, 7.0, 300.0), nm * 1e-12)
    }

    @Test
    fun matchesDeclaredDesktopFormula() {
        val nm = nmCoef * 7.0 * 7.0
        for (h in listOf(320.0, 350.0, 400.0, 500.0, 800.0)) {
            val z = h - 300.0
            assertEquals("h=$h", refNeFromNm(nm, z, 150.0),
                TopsideProfile.topsideNe(h, 7.0, 300.0), nm * 1e-12)
        }
    }

    @Test
    fun decreasesAbovePeak() {
        var prev = TopsideProfile.topsideNe(300.0, 6.0, 300.0)
        for (h in listOf(310.0, 350.0, 400.0, 500.0, 700.0, 1000.0)) {
            val ne = TopsideProfile.topsideNe(h, 6.0, 300.0)
            assertTrue("decae en h=$h: $prev -> $ne", ne < prev)
            prev = ne
        }
    }

    @Test
    fun invalidInputsAreZero() {
        assertEquals(0.0, TopsideProfile.topsideNe(Double.NaN, 7.0, 300.0), 0.0)
        assertEquals(0.0, TopsideProfile.topsideNe(400.0, 0.0, 300.0), 0.0)
        assertEquals(0.0, TopsideProfile.topsideNe(400.0, -1.0, 300.0), 0.0)
        assertEquals(0.0, TopsideProfile.topsideNe(400.0, 7.0, 0.0), 0.0)
        assertEquals(0.0, TopsideProfile.topsideNe(400.0, 7.0, 300.0, h0 = 0.0), 0.0)
        assertEquals(0.0, TopsideProfile.topsideNe(400.0, 7.0, 300.0, h0 = Double.NaN), 0.0)
    }

    @Test
    fun tecSegmentTrapezoidAndPartialRemainder() {
        val nm = nmCoef * 6.0 * 6.0
        val hm = 300.0
        val hStart = 320.0
        val hTop = 371.0 // span 51 = 2 pasos de 20 + resto 11
        val step = 20.0
        val h0 = 150.0

        // Referencia independiente: trapezoides completos + resto parcial.
        var expected = 0.0
        var hPrev = hStart
        var nPrev = refNeFromNm(nm, hPrev - hm, h0)
        for (i in 1..2) {
            val h = hStart + i * step
            val nv = refNeFromNm(nm, h - hm, h0)
            expected += 0.5 * (nPrev + nv) * (h - hPrev) * 1000.0
            hPrev = h
            nPrev = nv
        }
        expected += 0.5 * (nPrev + refNeFromNm(nm, hTop - hm, h0)) * (hTop - hPrev) * 1000.0
        expected /= 1.0e16

        assertEquals(expected, TopsideProfile.topsideTecSegment(nm, hm, hStart, hTop, step, h0), expected * 1e-12)
        assertTrue("TEC positivo", expected > 0.0)

        // Rango menor que un paso: un unico trapecio (P2-15), no 0.
        val tiny = TopsideProfile.topsideTecSegment(nm, hm, 320.0, 330.0, step, h0)
        assertTrue("resto unico > 0: $tiny", tiny > 0.0)
    }

    @Test
    fun tecSegmentGuardsAreZero() {
        assertEquals(0.0, TopsideProfile.topsideTecSegment(0.0, 300.0, 320.0, 400.0), 0.0)
        assertEquals(0.0, TopsideProfile.topsideTecSegment(1e12, 300.0, 400.0, 320.0), 0.0)
        assertEquals(0.0, TopsideProfile.topsideTecSegment(1e12, 300.0, 200.0, 400.0), 0.0)
        assertEquals(0.0, TopsideProfile.topsideTecSegment(1e12, 300.0, 320.0, 400.0, 0.0), 0.0)
        assertEquals(0.0, TopsideProfile.topsideTecSegment(Double.NaN, 300.0, 320.0, 400.0), 0.0)
    }
}
