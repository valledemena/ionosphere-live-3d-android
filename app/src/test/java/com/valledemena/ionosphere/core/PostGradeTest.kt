package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/**
 * F7: matematicas puras del grade de salida (vigneta, grano, CA). Sin GL.
 * Criterio: neutro con parametros 0, determinismo del grano, acotacion y
 * monotonias declaradas, y ausencia total de NaN.
 */
class PostGradeTest {

    private val neutral = PostGrade.Params(0f, 0f, 0f, 0f)

    @Test
    fun sanitizeClampsAndNeutralisesNonFinite() {
        val p = PostGrade.sanitize(PostGrade.Params(-1f, 2f, Float.NaN, -5f))
        assertTrue("vignette clampada a 0", p.vignette in 0f..1f)
        assertTrue("grain clampado a 1", p.grain in 0f..1f)
        assertTrue("ca no finita => neutra", p.ca.isFinite() && p.ca in 0f..1f)
        assertTrue("tiempo no negativo", p.timeSec >= 0f)
        val n = PostGrade.sanitize(neutral)
        assertEquals(neutral.vignette, n.vignette, 0f)
        assertEquals(neutral.grain, n.grain, 0f)
    }

    @Test
    fun vignetteIsNeutralAtZeroAmountAndMaxAtCentre() {
        for ((u, v) in listOf(0f to 0f, 0.5f to 0.5f, 1f to 1f)) {
            assertEquals("amount 0 => 1", 1f, PostGrade.vignetteFactor(u, v, 0f), 1e-6f)
        }
        val c = PostGrade.vignetteFactor(0.5f, 0.5f, 1f)
        val corner = PostGrade.vignetteFactor(0f, 0f, 1f)
        assertEquals("centro = 1", 1f, c, 1e-6f)
        assertTrue("esquina < centro: $corner", corner < c)
    }

    @Test
    fun vignetteIsMonotonicWithRadius() {
        var prev = PostGrade.vignetteFactor(0.5f, 0.5f, 0.8f)
        for (r in 1..10) {
            val d = r / 10f
            val f = PostGrade.vignetteFactor(0.5f + d * 0.5f, 0.5f, 0.8f)
            assertTrue("decrece con radio (r=$d): $prev -> $f", f <= prev + 1e-6f)
            prev = f
        }
    }

    @Test
    fun grainIsDeterministicBoundedAndAnimated() {
        val a = PostGrade.grainOffset(0.3f, 0.7f, 10f)
        val b = PostGrade.grainOffset(0.3f, 0.7f, 10f)
        assertEquals("mismo input, mismo grano", a, b, 0f)
        assertTrue("grano en [-0.5,0.5]: $a", a >= -0.5f && a <= 0.5f)
        val c = PostGrade.grainOffset(0.3f, 0.7f, 10.5f)
        assertTrue("el tiempo anima el grano", abs(a - c) > 1e-4f)
        var min = 1f
        var max = -1f
        for (i in 0 until 200) {
            val g = PostGrade.grainOffset(i / 200f, (i * 7 % 200) / 200f, i.toFloat())
            assertTrue("grano finito: $g", g.isFinite())
            min = minOf(min, g); max = maxOf(max, g)
        }
        assertTrue("rango dentro de [-0.5,0.5]: [$min,$max]", min >= -0.5f && max <= 0.5f)
        assertTrue("no degenera a constante", max - min > 0.1f)
    }

    @Test
    fun chromaticAberrationIsZeroAtCentreAndRadial() {
        val c = PostGrade.caOffset(0.5f, 0.5f, 1f)
        assertEquals("centro dx", 0f, c[0], 1e-6f)
        assertEquals("centro dy", 0f, c[1], 1e-6f)
        val p = PostGrade.caOffset(0.8f, 0.6f, 1f)
        val mag = hypot(p[0], p[1])
        assertTrue("offset no nulo lejos del centro", mag > 0f)
        // Direccion radial: proporcional a (u-0.5, v-0.5).
        val cross = p[0] * (0.6f - 0.5f) - p[1] * (0.8f - 0.5f)
        assertTrue("direccion radial (cross=$cross)", abs(cross) < 1e-5f)
        val far = PostGrade.caOffset(1f, 1f, 1f)
        val near = PostGrade.caOffset(0.6f, 0.6f, 1f)
        assertTrue("crece con la distancia", hypot(far[0], far[1]) > hypot(near[0], near[1]))
    }

    @Test
    fun noNaNForGarbage() {
        val p = PostGrade.Params(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NaN)
        val s = PostGrade.sanitize(p)
        assertTrue(s.vignette.isFinite() && s.grain.isFinite() && s.ca.isFinite())
        assertTrue(PostGrade.vignetteFactor(Float.NaN, Float.NaN, s.vignette).isFinite())
        assertTrue(PostGrade.grainOffset(Float.NaN, Float.NaN, s.timeSec).isFinite())
        val c = PostGrade.caOffset(Float.NaN, Float.NaN, s.ca)
        assertTrue(c[0].isFinite() && c[1].isFinite())
    }
}
