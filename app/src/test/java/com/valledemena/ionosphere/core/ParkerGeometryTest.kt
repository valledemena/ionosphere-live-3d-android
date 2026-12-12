package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/**
 * F7b: geometria pura de la espiral de Parker (panel 2D). Sin Android.
 * Criterio: clamp declarado de velocidad, monotonía radial con phi, puntos
 * normalizados al canvas, brazos simétricos y sin NaN ante basura.
 */
class ParkerGeometryTest {

    @Test
    fun speedIsClampedAndNonFiniteFallsToDefault() {
        val k400 = ParkerGeometry.kRadiusPerRad(400.0)
        assertTrue("k positivo", k400 > 0.0)
        assertEquals("v por debajo del minimo => 200", ParkerGeometry.kRadiusPerRad(200.0), ParkerGeometry.kRadiusPerRad(50.0), 0.0)
        assertEquals("v por encima del maximo => 1200", ParkerGeometry.kRadiusPerRad(1200.0), ParkerGeometry.kRadiusPerRad(5000.0), 0.0)
        assertEquals("v no finita => 400", k400, ParkerGeometry.kRadiusPerRad(Double.NaN), 0.0)
        assertTrue("k crece con v", ParkerGeometry.kRadiusPerRad(800.0) > ParkerGeometry.kRadiusPerRad(400.0))
    }

    @Test
    fun radiusGrowsWithPhi() {
        var prev = ParkerGeometry.spiralRadius(0.0, 400.0)
        for (i in 1..40) {
            val r = ParkerGeometry.spiralRadius(i * 0.25, 400.0)
            assertTrue("monotona en phi ($i): $prev -> $r", r > prev)
            prev = r
        }
        assertTrue("phi no finito no rompe", ParkerGeometry.spiralRadius(Double.NaN, 400.0).isFinite())
    }

    @Test
    fun pointsAreNormalisedAndComplete() {
        val arms = 4
        val turns = 2.5
        val segPerTurn = 64
        val pts = ParkerGeometry.spiralPoints(400.0, arms, turns, segPerTurn, maxRadius = 1.0)
        val nSeg = (turns * segPerTurn).toInt()
        assertEquals("2 floats por punto y nSeg+1 por brazo",
            arms * (nSeg + 1) * 2, pts.size)
        for (i in pts.indices step 2) {
            assertTrue("punto finito", pts[i].isFinite() && pts[i + 1].isFinite())
            assertTrue("normalizado al canvas: (${pts[i]}, ${pts[i + 1]})",
                kotlin.math.abs(pts[i]) <= 1.05f && kotlin.math.abs(pts[i + 1]) <= 1.05f)
        }
        // Brazos simetricos: el primer punto de cada brazo tiene el mismo radio.
        val r0 = hypot(pts[0], pts[1])
        for (a in 1 until arms) {
            val o = a * (nSeg + 1) * 2
            val r = hypot(pts[o], pts[o + 1])
            assertEquals("brazo $a mismo radio inicial", r0, r, 1e-4f)
        }
    }

    @Test
    fun degenerateParametersDoNotProduceNaN() {
        // arms se acota a 1..64 (defensivo declarado): arms=0 equivale a 1 brazo.
        assertEquals(ParkerGeometry.spiralPoints(400.0, arms = 1).size,
            ParkerGeometry.spiralPoints(400.0, arms = 0).size)
        for (p in listOf(
            ParkerGeometry.spiralPoints(Double.NaN),
            ParkerGeometry.spiralPoints(-100.0, turns = 0.0),
            ParkerGeometry.spiralPoints(1e9, maxRadius = Double.NaN),
        )) {
            for (v in p) assertTrue("sin NaN: $v", v.isFinite())
        }
    }
}
