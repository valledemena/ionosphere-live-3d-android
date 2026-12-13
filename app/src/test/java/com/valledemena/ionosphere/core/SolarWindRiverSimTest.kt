package com.valledemena.ionosphere.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F10-P: simulacion pura del rio. Criterio: determinismo por semilla, 400
 * posiciones finitas, push neutro lejos / > 1 dentro de la cavidad, clamps de
 * dt, reciclado y estabilidad con Bz/Dp extremos.
 */
class SolarWindRiverSimTest {

    @Test
    fun stepLengthFormulaAndGuards() {
        assertEquals(0.376707, SolarWindRiver.stepLength(0.1f, 400f).toDouble(), 1e-5)
        assertEquals(0f, SolarWindRiver.stepLength(0f, 400f), 0f)
        assertEquals(0f, SolarWindRiver.stepLength(-0.1f, 400f), 0f)
        assertEquals(0f, SolarWindRiver.stepLength(0.1f, 0f), 0f)
        assertEquals(0f, SolarWindRiver.stepLength(Float.NaN, 400f), 0f)
        assertEquals(0f, SolarWindRiver.stepLength(0.1f, Float.POSITIVE_INFINITY), 0f)
    }

    @Test
    fun pushIsOneFarAway() {
        assertEquals(1f, SolarWindRiver.obstaclePush(50f, 0f, 0f, -5f, 2f), 0f)
        assertEquals(1f, SolarWindRiver.obstaclePush(0f, 50f, 0f, -5f, 2f), 0f)
    }

    @Test
    fun pushGrowsInsideTheCavity() {
        // Subolar: r0(-5,2) ~ 9.81, 98% ~ 9.61.
        val p = SolarWindRiver.obstaclePush(1f, 0f, 0f, -5f, 2f)
        assertTrue("dentro empuja: $p", p > 1f && p.isFinite())
        assertTrue("orden rmp/r", p > 5f)
        // Acotado y finito incluso muy cerca del centro.
        val near = SolarWindRiver.obstaclePush(2e-6f, 0f, 0f, -5f, 2f)
        assertTrue("acotado: $near", near.isFinite() && near in 1f..1.0e6f)
    }

    @Test
    fun pushGuardsAreNeutral() {
        assertEquals(1f, SolarWindRiver.obstaclePush(Float.NaN, 0f, 0f, -5f, 2f), 0f)
        assertEquals(1f, SolarWindRiver.obstaclePush(0f, 0f, 0f, -5f, 2f), 0f)
        assertEquals(1f, SolarWindRiver.obstaclePush(1f, 0f, 0f, Float.NaN, 2f), 0f)
    }

    @Test
    fun sameSeedIsDeterministic() {
        val a = SolarWindRiver.Sim(1234)
        val b = SolarWindRiver.Sim(1234)
        repeat(50) {
            a.step(0.05f, 400f, 5f, -5f)
            b.step(0.05f, 400f, 5f, -5f)
        }
        assertArrayEquals("misma semilla, mismas posiciones", a.positions(), b.positions(), 0f)
        // Semilla distinta => distinto.
        val c = SolarWindRiver.Sim(4321)
        repeat(50) { c.step(0.05f, 400f, 5f, -5f) }
        assertFalse("semilla distinta", a.positions().contentEquals(c.positions()))
    }

    @Test
    fun defaultSeedIs1963() {
        val a = SolarWindRiver.Sim()
        val b = SolarWindRiver.Sim(1963)
        repeat(20) {
            a.step(0.05f, 400f, 5f, 0f)
            b.step(0.05f, 400f, 5f, 0f)
        }
        assertArrayEquals(a.positions(), b.positions(), 0f)
    }

    @Test
    fun resetRestoresInitialState() {
        val s = SolarWindRiver.Sim(7)
        repeat(10) { s.step(0.05f, 500f, 6f, -3f) }
        val once = s.positions()
        s.reset()
        repeat(10) { s.step(0.05f, 500f, 6f, -3f) }
        assertArrayEquals(once, s.positions(), 0f)
    }

    @Test
    fun dtIsClampedTo100ms() {
        val a = SolarWindRiver.Sim(99)
        val b = SolarWindRiver.Sim(99)
        a.step(1.0f, 400f, 5f, -5f)
        b.step(0.1f, 400f, 5f, -5f)
        assertArrayEquals(a.positions(), b.positions(), 0f)
    }

    @Test
    fun positionsStayFiniteAndRecycledUnderExtremeWind() {
        for ((bz, density, speed) in listOf(
            Triple(-50f, 100f, 800f),
            Triple(50f, 8f, 400f),
            Triple(-500f, 1e6f, 5000f),
            Triple(Float.NaN, Float.NaN, 400f),
        )) {
            val s = SolarWindRiver.Sim(1963)
            repeat(1000) { s.step(0.1f, speed, density, bz) }
            val p = s.positions()
            assertEquals("COUNT*3", SolarWindRiver.COUNT * 3, p.size)
            var nonZero = false
            for (i in p.indices) {
                assertTrue("finito (bz=$bz): ${p[i]}", p[i].isFinite())
                if (p[i] != 0f) nonZero = true
                if (i % 3 == 0) assertTrue("reciclado x >= -28: ${p[i]}", p[i] >= -28f)
            }
            assertTrue("no vacio", nonZero)
        }
    }
}
