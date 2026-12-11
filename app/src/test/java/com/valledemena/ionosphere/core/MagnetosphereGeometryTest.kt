package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F4: geometria pura de la magnetosfera (sin GL). Verifica invariantes
 * fisico-geometricos y la sanidad de los buffers intercalados pos(3)+col(3).
 */
class MagnetosphereGeometryTest {

    @Test
    fun subsolarRadiusMatchesR0() {
        for (bz in listOf(-15f, -5f, 0f, 10f)) {
            for (dp in listOf(0.5f, 2f, 8f)) {
                val r0 = MagnetosphereGeometry.r0(bz, dp)
                val rTheta0 = MagnetosphereGeometry.radius(0f, bz, dp)
                assertEquals("theta=0 debe ser r0 (bz=$bz dp=$dp)", r0, rTheta0, 1e-3f)
            }
        }
    }

    @Test
    fun radiusIsFiniteAndPositiveAcrossExtremes() {
        for (bz in listOf(-100f, -18f, 0f, 15f, 100f)) {
            for (dp in listOf(0f, 0.01f, 0.05f, 1f, 8.5f, 1e6f)) {
                for (theta in listOf(0.05f, 0.5f, 1.5f, 3.0f)) {
                    val r = MagnetosphereGeometry.radius(theta, bz, dp)
                    assertTrue("r finito y >=0 (bz=$bz dp=$dp th=$theta): $r",
                        r.isFinite() && r >= 0f)
                }
            }
        }
    }

    @Test
    fun dynamicPressureIsClampedAtTheFloor() {
        // Por debajo del suelo declarado (kDpMin) la forma no cambia.
        assertEquals(
            MagnetosphereGeometry.radius(1.0f, -5f, 0.001f),
            MagnetosphereGeometry.radius(1.0f, -5f, 0.049f),
            1e-4f,
        )
    }

    @Test
    fun bzChangesTheShape() {
        assertNotEquals(
            MagnetosphereGeometry.r0(-10f, 2f),
            MagnetosphereGeometry.r0(10f, 2f),
        )
    }

    @Test
    fun buffersAreInterleavedAndFinite() {
        val mp = MagnetosphereGeometry.buildMagnetopause(-5f, 2f)
        assertTrue("magnetopausa no vacia", mp.isNotEmpty())
        assertEquals("pos(3)+col(3)", 0, mp.size % 6)
        for (v in mp) assertTrue("magnetopausa finita: $v", v.isFinite())

        val dip = MagnetosphereGeometry.buildDipoleFieldLines()
        assertTrue("dipolo no vacio", dip.isNotEmpty())
        assertEquals("pos(3)+col(3)", 0, dip.size % 6)
        for (v in dip) assertTrue("dipolo finito: $v", v.isFinite())
    }

    @Test
    fun nonFiniteInputDoesNotProduceNaNGarbage() {
        val mp = MagnetosphereGeometry.buildMagnetopause(Float.NaN, Float.NaN)
        for (v in mp) assertTrue("sin NaN con entrada no finita: $v", v.isFinite())
    }
}
