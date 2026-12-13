package com.valledemena.ionosphere.gl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * F7a: espejo CPU del pase de grade (GradePass.grade) contra PostGrade. Sin GL.
 * Criterio: neutro = identidad, paridad numerica con PostGrade (incluido
 * aspecto y resolucion del grano), y sin NaN.
 */
class GradePassTest {

    @Test
    fun neutralGradeIsIdentity() {
        for ((u, v) in listOf(0f to 0f, 0.25f to 0.75f, 0.5f to 0.5f, 1f to 1f)) {
            val out = GradePass.grade(0.3f, 0.5f, 0.7f, u, v, 0f, 0f, 0f, 12f)
            assertEquals(0.3f, out[0], 1e-6f)
            assertEquals(0.5f, out[1], 1e-6f)
            assertEquals(0.7f, out[2], 1e-6f)
        }
    }

    @Test
    fun vignetteMatchesPostGradeWithAspect() {
        val u = 0.2f
        val v = 0.7f
        val amount = 0.6f
        val aspect = 0.46f   // movil vertical
        val out = GradePass.grade(1f, 1f, 1f, u, v, amount, 0f, 0f, 0f, aspect)
        val want = PostGradeShim.vignette(u, v, amount, aspect)
        assertEquals("paridad de vigneta con aspecto", want, out[0], 1e-5f)
        // Con aspecto 1 el resultado difiere del de aspecto real en vertical.
        val out1 = GradePass.grade(1f, 1f, 1f, u, v, amount, 0f, 0f, 0f, 1f)
        assertTrue("el aspecto cambia la vigneta", abs(out1[0] - out[0]) > 1e-4f)
    }

    @Test
    fun grainMatchesPostGradeWithResolution() {
        val out = GradePass.grade(0.5f, 0.5f, 0.5f, 0.31f, 0.62f, 0f, 0.08f, 0f, 7f,
            resX = 1080f, resY = 2340f)
        val wantGrain = PostGradeShim.grain(0.31f, 0.62f, 7f, 1080f, 2340f) * 0.08f
        assertEquals("grano a escala de pixel", wantGrain, out[0] - 0.5f, 1e-5f)
    }

    @Test
    fun extremeFiniteInputsStayInRange() {
        // Contrato real: los uniforms se clampean 0..1 y los valores de textura
        // son finitos. Entradas no finitas quedan FUERA de contrato (el shader
        // no las documenta), asi que aqui solo se prueban extremos finitos.
        val out = GradePass.grade(2f, -1f, 0.5f, -3f, 7f, 1f, 1f, 1f, 1e9f, 0.46f, 1080f, 2340f)
        for (c in out) {
            assertTrue("canal finito: $c", c.isFinite())
            assertTrue("canal clampeado a [0,1]: $c", c in 0f..1f)
        }
    }

    /** Acceso a las formulas puras del core (misma convencion que el shader). */
    private object PostGradeShim {
        fun vignette(u: Float, v: Float, amount: Float, aspect: Float): Float =
            com.valledemena.ionosphere.core.PostGrade.vignetteFactor(u, v, amount, aspect)

        fun grain(u: Float, v: Float, t: Float, resX: Float, resY: Float): Float =
            com.valledemena.ionosphere.core.PostGrade.grainOffset(u, v, t, resX, resY)
    }
}
