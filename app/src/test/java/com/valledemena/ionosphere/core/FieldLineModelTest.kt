package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * F10-O: modelo de lineas de campo. Criterio: A1 (signo unitario
 * -7337.5 nT en (0,0,2)), A3 (invariancia acoplada con dipolo y B_eff
 * negados), B_eff escalada por r0 y traza RK2 finita/clasificada.
 */
class FieldLineModelTest {

    @Test
    fun a1UnitSignIsNegative() {
        // A1 del pre-registro: 2*|g10|/r^3 con r = 2 R_E.
        val b = FieldLineModel.dipoleFieldSm(doubleArrayOf(0.0, 0.0, 2.0))
        assertEquals("A1 Bx", 0.0, b[0], 1e-9)
        assertEquals("A1 By", 0.0, b[1], 1e-9)
        assertEquals("A1 Bz = -7337.5 nT", -7337.5, b[2], 7337.5 * 1e-3)
        // totalFieldSm con B_eff = 0 apunta -z.
        val t = FieldLineModel.totalFieldSm(doubleArrayOf(0.0, 0.0, 2.0), 0.0)
        assertTrue("apunta -z: ${t[2]}", t[2] < 0.0)
        assertEquals(0.0, t[0], 0.0)
        assertEquals(0.0, t[1], 0.0)
    }

    @Test
    fun dipoleFieldKnownValues() {
        // En el ecuador +x: Bz = (B0/r^5)*(-r^2) = -B0/r^3 = 29350/8 = 3668.75.
        val eq = FieldLineModel.dipoleFieldSm(doubleArrayOf(2.0, 0.0, 0.0))
        assertEquals(0.0, eq[0], 1e-9)
        assertEquals(0.0, eq[1], 1e-9)
        assertEquals(3668.75, eq[2], 0.01)
        // Guardas: origen y basura -> cero.
        for (p in listOf(
            doubleArrayOf(0.0, 0.0, 0.0),
            doubleArrayOf(Double.NaN, 0.0, 1.0),
            DoubleArray(0),
        )) {
            val z = FieldLineModel.dipoleFieldSm(p)
            assertEquals(3, z.size)
            for (v in z) assertEquals(0.0, v, 0.0)
        }
        // B_eff no finita -> se ignora.
        val t = FieldLineModel.totalFieldSm(doubleArrayOf(2.0, 0.0, 0.0), Double.NaN)
        assertEquals(3668.75, t[2], 0.01)
    }

    @Test
    fun bEffScalesWithR0AndSign() {
        val b = FieldLineModel.bEffNT(-5f, 2f, 1.0)
        assertTrue("finito y positivo: $b", b.isFinite() && b > 0.0)
        val neg = FieldLineModel.bEffNT(-5f, 2f, -1.0)
        assertEquals(-b, neg, 0.0)
        // r0 ~ 9.806 => |B0|/r0^3 ~ 31.1 nT.
        assertTrue("orden magnetopausico: $b", b in 20.0..45.0)
        assertEquals("sin r0 valido -> 0", 0.0, FieldLineModel.bEffNT(Float.NaN, 2f), 0.0)
        assertEquals("C no finito -> 1", b, FieldLineModel.bEffNT(-5f, 2f, Double.NaN), 0.0)
    }

    @Test
    fun traceOfDipoleLineIsClosedAtBothEnds() {
        val tr = FieldLineModel.trace(doubleArrayOf(3.0, 0.0, 0.0), 0.0)
        assertTrue("no vacia", tr.pointsSm.isNotEmpty())
        assertEquals("pos(3) intercalado", 0, tr.pointsSm.size % 3)
        for (v in tr.pointsSm) assertTrue("finito: $v", v.isFinite())
        assertTrue("cierra en la esfera interna", tr.closed)
        assertTrue(tr.hitInner)
        assertFalse(tr.hitTail)
    }

    @Test
    fun traceGuardsAreEmpty() {
        for (tr in listOf(
            FieldLineModel.trace(doubleArrayOf(Double.NaN, 0.0, 5.0), 0.0),
            FieldLineModel.trace(doubleArrayOf(0.0, 0.0, 0.0), 0.0),
            FieldLineModel.trace(doubleArrayOf(0.0, 0.0, 5.0), Double.NaN),
            FieldLineModel.trace(doubleArrayOf(0.0, 0.0, 5.0), 0.0, FieldLineModel.Opts(ds = 0.0)),
            FieldLineModel.trace(doubleArrayOf(0.0, 0.0, 5.0), 0.0, FieldLineModel.Opts(maxSteps = 0)),
        )) {
            assertEquals(0, tr.pointsSm.size)
            assertFalse(tr.closed || tr.openTail || tr.hitInner || tr.hitOuter || tr.hitTail || tr.hitNeutral)
        }
    }

    @Test
    fun a3CoupledInvariance() {
        // A3: con dipolo y B_eff negados a la vez la traza es la misma con el
        // orden invertido. La interfaz exacta fija el signo del dipolo
        // (B0_NT const), asi que el campo negado se evalua como
        // -totalFieldSm(p, bEff) en un gemelo de integracion del test
        // (mismo RK2); el campo sale de PRODUCCION.
        val seeds = listOf(
            doubleArrayOf(0.0, 0.0, 5.0),
            doubleArrayOf(0.0, 0.0, 15.0),
            doubleArrayOf(3.0, 0.0, 0.0),
            doubleArrayOf(0.0, 3.0, 0.0),
            doubleArrayOf(0.1, 0.0, 2.5),
            doubleArrayOf(0.0, 0.1, -2.5),
        )
        for (bEff in listOf(30.0, -45.0)) {
            for (seed in seeds) {
                val prod = FieldLineModel.trace(seed, bEff)
                val twin = traceNegated(seed, bEff)
                val n = prod.pointsSm.size / 3
                assertEquals("mismo numero de puntos (b=$bEff, s=${seed.toList()})",
                    n, twin.points.size)
                var maxDp = 0.0
                for (i in 0 until n) {
                    val j = n - 1 - i
                    for (c in 0..2) {
                        maxDp = maxOf(maxDp, abs(
                            prod.pointsSm[i * 3 + c].toDouble() - twin.points[j][c]))
                    }
                }
                assertTrue("max|dp| <= 1e-6: $maxDp", maxDp <= 1e-6)
                assertEquals("closed", prod.closed, twin.closed)
                assertEquals("openTail", prod.openTail, twin.openTail)
                assertEquals("hitInner", prod.hitInner, twin.inner)
                assertEquals("hitOuter", prod.hitOuter, twin.outer)
                assertEquals("hitTail", prod.hitTail, twin.tail)
                assertEquals("hitNeutral", prod.hitNeutral, twin.neutral)
            }
        }
    }

    // ---- Gemelo de integracion para A3 (campo negado de produccion) ----

    private class Twin(
        val points: List<DoubleArray>,
        val closed: Boolean,
        val openTail: Boolean,
        val inner: Boolean,
        val outer: Boolean,
        val tail: Boolean,
        val neutral: Boolean,
    )

    private fun traceNegated(seed: DoubleArray, bEff: Double): Twin {
        val ds = 0.05
        val maxSteps = 8000
        val rMin = 1.02
        val rMax = 30.0
        val xTail = -60.0

        fun dir(p: DoubleArray): DoubleArray {
            val b = FieldLineModel.totalFieldSm(p, bEff)
            val m = sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2])
            if (!(m > 1e-15) || !m.isFinite()) return doubleArrayOf(0.0, 0.0, 0.0)
            return doubleArrayOf(-b[0] / m, -b[1] / m, -b[2] / m)
        }

        fun one(sign: Double): Pair<MutableList<DoubleArray>, BooleanArray> {
            var p = seed.copyOf()
            val out = mutableListOf<DoubleArray>()
            val fl = BooleanArray(4) // inner, outer, tail, neutral
            var stopped = false
            for (i in 0 until maxSteps) {
                val d1 = dir(p)
                if (len(d1) < 1e-15) { fl[3] = true; stopped = true; break }
                val pm = doubleArrayOf(
                    p[0] + sign * ds * 0.5 * d1[0],
                    p[1] + sign * ds * 0.5 * d1[1],
                    p[2] + sign * ds * 0.5 * d1[2],
                )
                val d2 = dir(pm)
                if (len(d2) < 1e-15) { fl[3] = true; stopped = true; break }
                p = doubleArrayOf(
                    p[0] + sign * ds * d2[0],
                    p[1] + sign * ds * d2[1],
                    p[2] + sign * ds * d2[2],
                )
                out.add(p.copyOf())
                val r = len(p)
                if (!p[0].isFinite() || !p[1].isFinite() || !p[2].isFinite() || !r.isFinite()) {
                    fl[1] = true; stopped = true; break
                }
                if (r < rMin) { fl[0] = true; stopped = true; break }
                if (r > rMax) { fl[1] = true; stopped = true; break }
                if (p[0] < xTail) { fl[2] = true; stopped = true; break }
            }
            if (!stopped) fl[1] = true // max steps => limite declarado
            return out to fl
        }

        val (fwd, ff) = one(1.0)
        val (bwd, fb) = one(-1.0)
        val pts = bwd.reversed().toMutableList<DoubleArray>()
        pts.add(seed.copyOf())
        pts.addAll(fwd)
        val inner = ff[0] || fb[0]
        val tail = ff[2] || fb[2]
        return Twin(
            points = pts,
            closed = ff[0] && fb[0],
            openTail = tail && !(ff[0] && fb[0]),
            inner = inner,
            outer = ff[1] || fb[1],
            tail = tail,
            neutral = ff[3] || fb[3],
        )
    }

    private fun len(v: DoubleArray): Double = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
}
