package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * F10-N: marco SM en Tierra. Criterio: ortonormalidad, z = eje dipolar,
 * x alineado con la proyeccion solar, caso degenerado sin NaN y proyeccion
 * inversa coherente.
 */
class MagneticFrameTest {

    private fun dot(a: DoubleArray, b: DoubleArray) =
        a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    private fun len(a: DoubleArray) = sqrt(dot(a, a))

    private fun checkOrthonormal(f: Frame) {
        assertEquals(1.0, len(f.x), 1e-6)
        assertEquals(1.0, len(f.y), 1e-6)
        assertEquals(1.0, len(f.z), 1e-6)
        assertEquals(0.0, dot(f.x, f.y), 1e-6)
        assertEquals(0.0, dot(f.x, f.z), 1e-6)
        assertEquals(0.0, dot(f.y, f.z), 1e-6)
    }

    @Test
    fun frameIsOrthonormalWithDipoleZ() {
        val f = MagneticFrame.smFrom(floatArrayOf(0.2f, 0.9f, 0.3f), floatArrayOf(1f, 0f, 0f))
        checkOrthonormal(f)
        val zl = sqrt(0.2 * 0.2 + 0.9 * 0.9 + 0.3 * 0.3)
        assertEquals(0.2 / zl, f.z[0], 1e-6)
        assertEquals(0.9 / zl, f.z[1], 1e-6)
        assertEquals(0.3 / zl, f.z[2], 1e-6)
        // x sigue la proyeccion del Sol sobre el plano perpendicular al eje.
        assertTrue("x apunta al lado solar", dot(f.x, doubleArrayOf(1.0, 0.0, 0.0)) > 0.0)
        // y = z x x (regla de la mano derecha).
        val yx = f.z[1] * f.x[2] - f.z[2] * f.x[1]
        assertEquals(yx, f.y[0], 1e-6)
    }

    @Test
    fun degenerateAxisParallelToSunHasNoNaN() {
        // Sol paralelo al eje (caso que exigia la referencia multi-candidato).
        for (axis in listOf(
            floatArrayOf(1f, 0f, 0f),
            floatArrayOf(-1f, 0f, 0f),
            floatArrayOf(0f, 1f, 0f),
            floatArrayOf(0f, 0f, 1f),
            floatArrayOf(0f, 0f, -1f),
        )) {
            val f = MagneticFrame.smFrom(axis, axis)
            checkOrthonormal(f)
            for (v in f.x + f.y + f.z) assertTrue("sin NaN ($axis): $v", v.isFinite())
        }
        // Eje y Sol nulos/invalidos: defaults declarados +Y / +X.
        val d = MagneticFrame.smFrom(floatArrayOf(0f, 0f, 0f), floatArrayOf(Float.NaN, 0f, 0f))
        checkOrthonormal(d)
        assertEquals(1.0, d.z[1], 1e-6)
        assertEquals(1.0, d.x[0], 1e-6)
    }

    @Test
    fun fromFrameProjectsSmPointToEarth() {
        val f = MagneticFrame.smFrom(floatArrayOf(0f, 1f, 0f), floatArrayOf(1f, 0f, 0f))
        // En SM: x hacia el Sol (aqui +X Tierra), z hacia el dipolo (+Y Tierra).
        val e = MagneticFrame.fromFrame(f, floatArrayOf(1f, 0f, 0f))
        assertEquals(1f, e[0], 1e-6f)
        assertEquals(0f, e[1], 1e-6f)
        assertEquals(0f, e[2], 1e-6f)
        val up = MagneticFrame.fromFrame(f, floatArrayOf(0f, 0f, 1f))
        assertEquals(0f, up[0], 1e-6f)
        assertEquals(1f, up[1], 1e-6f)
        assertEquals(0f, up[2], 1e-6f)
        // Round-trip: componentes de un vector Tierra en la base -> mismo vector.
        val p = floatArrayOf(0.3f, -0.5f, 0.8f)
        val comps = floatArrayOf(
            dot(f.x, doubleArrayOf(p[0].toDouble(), p[1].toDouble(), p[2].toDouble())).toFloat(),
            dot(f.y, doubleArrayOf(p[0].toDouble(), p[1].toDouble(), p[2].toDouble())).toFloat(),
            dot(f.z, doubleArrayOf(p[0].toDouble(), p[1].toDouble(), p[2].toDouble())).toFloat(),
        )
        val back = MagneticFrame.fromFrame(f, comps)
        for (i in 0..2) assertEquals(p[i], back[i], 1e-5f)
        // Basura: sin NaN. Tamanio corto -> ceros declarados.
        val junk = MagneticFrame.fromFrame(f, floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY, 1f))
        for (v in junk) assertTrue(v.isFinite())
        val short = MagneticFrame.fromFrame(f, FloatArray(0))
        assertEquals(3, short.size)
        for (v in short) assertEquals(0f, v, 0f)
    }

    @Test
    fun frameIsDeterministic() {
        val a = MagneticFrame.smFrom(floatArrayOf(0.1f, 0.2f, 0.3f), floatArrayOf(-1f, 0.5f, 0f))
        val b = MagneticFrame.smFrom(floatArrayOf(0.1f, 0.2f, 0.3f), floatArrayOf(-1f, 0.5f, 0f))
        for (k in 0..2) {
            assertEquals(a.x[k], b.x[k], 0.0)
            assertEquals(a.y[k], b.y[k], 0.0)
            assertEquals(a.z[k], b.z[k], 0.0)
        }
        assertTrue(abs(a.z[0]) <= 1.0)
    }
}
