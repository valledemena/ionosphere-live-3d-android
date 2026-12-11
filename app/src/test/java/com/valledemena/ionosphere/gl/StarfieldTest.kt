package com.valledemena.ionosphere.gl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * Fondo estelar: la generacion es pura (Random con semilla fija), asi que se
 * valida en JVM sin GL. La proyeccion al far plane se valida visualmente.
 */
class StarfieldTest {

    @Test
    fun deterministicForSameSeed() {
        assertArrayEquals(
            StarfieldRenderer.buildStarData(42, 256),
            StarfieldRenderer.buildStarData(42, 256),
            0.0f,
        )
    }

    @Test
    fun differentSeedChangesData() {
        val a = StarfieldRenderer.buildStarData(42, 64)
        val b = StarfieldRenderer.buildStarData(7, 64)
        assertTrue("semillas distintas deben diferir", !a.contentEquals(b))
    }

    @Test
    fun directionsAreUnitAndColourSizeInRange() {
        val n = 512
        val d = StarfieldRenderer.buildStarData(42, n)
        assertEquals(n * 7, d.size)
        for (i in 0 until n) {
            val o = i * 7
            val x = d[o]; val y = d[o + 1]; val z = d[o + 2]
            val len = sqrt(x * x + y * y + z * z)
            assertTrue("estrella $i no unitaria: $len", kotlin.math.abs(len - 1.0f) < 1e-4f)
            for (c in 3..5) {
                assertTrue("color fuera de rango: ${d[o + c]}", d[o + c] in 0.0f..1.0f)
            }
            assertTrue("tamano fuera de rango: ${d[o + 6]}", d[o + 6] in 1.0f..4.0f)
        }
    }
}
