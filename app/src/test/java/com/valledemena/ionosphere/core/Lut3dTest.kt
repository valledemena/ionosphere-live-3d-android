package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F10-K: LUT 3D y muestreo trilineal. Criterio: mapeo a centro de texel
 * (identidad exacta con texel i/(N-1)), bordes clampados, textura corta y
 * entradas no finitas sin NaN.
 */
class Lut3dTest {

    private val n = Lut3d.N

    /** LUT identidad RGBA: texel (i,j,k) = (i,j,k)/(N-1), alfa 1. */
    private fun identityLut(): FloatArray {
        val tex = FloatArray(n * n * n * 4)
        var o = 0
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            tex[o++] = r.toFloat() / (n - 1)
            tex[o++] = g.toFloat() / (n - 1)
            tex[o++] = b.toFloat() / (n - 1)
            tex[o++] = 1f
        }
        return tex
    }

    @Test
    fun identityTexelMapsToTexelCentre() {
        assertEquals(0.5f / n, Lut3d.identityTexel(0f), 1e-7f)
        assertEquals((n - 1 + 0.5f) / n, Lut3d.identityTexel(1f), 1e-7f)
        assertEquals(0.5f, Lut3d.identityTexel(0.5f), 1e-7f)
        // Clamp declarado y no finitos al texel 0.
        assertEquals(0.5f / n, Lut3d.identityTexel(-1f), 1e-7f)
        assertEquals((n - 1 + 0.5f) / n, Lut3d.identityTexel(2f), 1e-7f)
        assertEquals(0.5f / n, Lut3d.identityTexel(Float.NaN), 1e-7f)
    }

    @Test
    fun identityLutRoundTripsExactly() {
        val tex = identityLut()
        for ((r, g, b) in listOf(
            Triple(0f, 0f, 0f),
            Triple(1f, 1f, 1f),
            Triple(0.25f, 0.5f, 0.75f),
            Triple(0.3f, 0.55f, 0.9f),
            Triple(0.5f, 0.5f, 0.5f),
            Triple(0.999f, 0.001f, 0.618f),
        )) {
            val out = Lut3d.sampleTrilinear(tex, r, g, b)
            assertEquals("r ($r,$g,$b)", r, out[0], 1e-6f)
            assertEquals("g ($r,$g,$b)", g, out[1], 1e-6f)
            assertEquals("b ($r,$g,$b)", b, out[2], 1e-6f)
        }
    }

    @Test
    fun nonFiniteColoursAreClampedToZero() {
        val tex = identityLut()
        val zero = Lut3d.sampleTrilinear(tex, 0f, 0f, 0f)
        val nan = Lut3d.sampleTrilinear(tex, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)
        for (i in 0..2) {
            assertTrue("finito $i", nan[i].isFinite())
            assertEquals(zero[i], nan[i], 0f)
        }
    }

    @Test
    fun shortTextureReturnsZero() {
        val out = Lut3d.sampleTrilinear(FloatArray(10), 0.5f, 0.5f, 0.5f)
        assertEquals(3, out.size)
        for (v in out) assertEquals(0f, v, 0f)
    }
}
