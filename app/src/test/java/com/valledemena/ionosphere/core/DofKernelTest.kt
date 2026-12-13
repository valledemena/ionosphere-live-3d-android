package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * F10-L: nucleo de DOF radial. Criterio: anillo de taps con suma nula,
 * clamps de radio/contadores, factor de foco 0 en centro -> 1 al borde y sin
 * NaN.
 */
class DofKernelTest {

    @Test
    fun invalidRadiusIsEmpty() {
        assertEquals(0, DofKernel.taps(0f).size)
        assertEquals(0, DofKernel.taps(-1f).size)
        assertEquals(0, DofKernel.taps(Float.NaN).size)
        assertEquals(0, DofKernel.taps(Float.POSITIVE_INFINITY).size)
    }

    @Test
    fun ringTapsHaveRadiusAndZeroSum() {
        val taps = DofKernel.taps(1f, 8)
        assertEquals("8 taps x [dx,dy]", 16, taps.size)
        var sx = 0f
        var sy = 0f
        for (i in 0 until 8) {
            val dx = taps[i * 2]
            val dy = taps[i * 2 + 1]
            assertEquals("tap $i en el anillo", 1f, sqrt(dx * dx + dy * dy), 1e-5f)
            sx += dx
            sy += dy
        }
        assertEquals("suma x normalizada", 0f, sx, 1e-5f)
        assertEquals("suma y normalizada", 0f, sy, 1e-5f)
        // Escala con el radio.
        val r2 = DofKernel.taps(2f, 8)
        for (i in 0 until 8) {
            assertEquals(2f, sqrt(r2[i * 2] * r2[i * 2] + r2[i * 2 + 1] * r2[i * 2 + 1]), 1e-5f)
        }
    }

    @Test
    fun countsAreClamped() {
        assertEquals("count 0 -> 1 tap", 2, DofKernel.taps(1f, 0).size)
        assertEquals("count enorme -> 64 taps", 128, DofKernel.taps(1f, 1000).size)
        val one = DofKernel.taps(3f, 1)
        assertEquals(3f, one[0], 0f)
        assertEquals(0f, one[1], 0f)
    }

    @Test
    fun focusFactorGoesFromCentreToEdge() {
        assertEquals("centro", 0f, DofKernel.focusFactor(0f, 1f), 0f)
        assertEquals("borde", 1f, DofKernel.focusFactor(1f, 1f), 1e-6f)
        assertEquals("fuerza 0", 0f, DofKernel.focusFactor(1f, 0f), 1e-6f)
        assertEquals("fuerza 0.5 en borde", 0.5f, DofKernel.focusFactor(1f, 0.5f), 1e-6f)
        // Monotono no decreciente con la distancia.
        var prev = DofKernel.focusFactor(0f, 1f)
        for (i in 1..20) {
            val f = DofKernel.focusFactor(i / 20f, 1f)
            assertTrue("crece ($i): $prev -> $f", f >= prev - 1e-7f)
            prev = f
        }
        // Clamps y no finitos.
        assertEquals(1f, DofKernel.focusFactor(5f, 1f), 1e-6f)
        assertEquals(0f, DofKernel.focusFactor(Float.NaN, 1f), 0f)
        assertEquals(0f, DofKernel.focusFactor(0.5f, Float.NaN), 0f)
    }
}
