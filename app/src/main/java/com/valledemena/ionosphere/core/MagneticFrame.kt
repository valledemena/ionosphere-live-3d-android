package com.valledemena.ionosphere.core

import kotlin.math.sqrt

/** Base ortonormal (x, y, z) en marco Tierra, con z = eje dipolar. */
data class Frame(val x: DoubleArray, val y: DoubleArray, val z: DoubleArray)

/**
 * Marco SM (Solar Magnetic) en marco Tierra (paridad F10-N con desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta lo declarado
 * de `src/Utils/SolarWindTransport.h` (`smFrameTierra`):
 * - `z` = eje dipolar normalizado;
 * - `x` = componente de la direccion solar perpendicular a `z`, normalizada;
 * - `y` = `z x x`.
 *
 * Caso degenerado (Sol paralelo al eje dipolar): se elige la referencia menos
 * paralela entre +Z, +X y +Y (multi-candidato del desktop), de modo que nunca
 * se normaliza un vector nulo.
 *
 * Garantias: sin NaN. Eje o Sol no finitos/nulos -> default declarado
 * (+Y para el eje, +X para el Sol).
 */
object MagneticFrame {

    /**
     * Construye el marco SM desde el eje dipolar y la direccion solar, ambos
     * en marco Tierra. [fromFrame] proyecta un punto del marco SM a Tierra.
     */
    fun smFrom(dipoleAxisEarth: FloatArray, sunDirEarth: FloatArray): Frame {
        val z = normalized(dipoleAxisEarth, 0.0, 1.0, 0.0)
        val sun = normalized(sunDirEarth, 1.0, 0.0, 0.0)

        val d = dot(sun, z)
        var xr = doubleArrayOf(sun[0] - d * z[0], sun[1] - d * z[1], sun[2] - d * z[2])
        val xl = sqrt(dot(xr, xr))
        if (xl > 1e-12 && xl.isFinite()) {
            xr = doubleArrayOf(xr[0] / xl, xr[1] / xl, xr[2] / xl)
        } else {
            // Multi-candidato: referencia menos paralela al eje (sin NaN).
            val refs = arrayOf(
                doubleArrayOf(0.0, 0.0, 1.0),
                doubleArrayOf(1.0, 0.0, 0.0),
                doubleArrayOf(0.0, 1.0, 0.0),
            )
            xr = doubleArrayOf(1.0, 0.0, 0.0)
            for (ref in refs) {
                val u = cross(z, ref)
                val u2 = dot(u, u)
                if (u2 > 1e-24 && u2.isFinite()) {
                    val l = sqrt(u2)
                    xr = doubleArrayOf(u[0] / l, u[1] / l, u[2] / l)
                    break
                }
            }
        }

        var y = cross(z, xr)
        val yl = sqrt(dot(y, y))
        y = if (yl > 1e-12 && yl.isFinite()) {
            doubleArrayOf(y[0] / yl, y[1] / yl, y[2] / yl)
        } else {
            doubleArrayOf(0.0, 1.0, 0.0)
        }
        return Frame(xr, y, z)
    }

    /**
     * Lleva [p] del marco SM a Tierra: `p.x*f.x + p.y*f.y + p.z*f.z`.
     * Componentes no finitas se tratan como 0 (sin NaN).
     */
    fun fromFrame(f: Frame, p: FloatArray): FloatArray {
        if (p.size < 3) return floatArrayOf(0f, 0f, 0f)
        val px = if (p[0].isFinite()) p[0].toDouble() else 0.0
        val py = if (p[1].isFinite()) p[1].toDouble() else 0.0
        val pz = if (p[2].isFinite()) p[2].toDouble() else 0.0
        return floatArrayOf(
            (px * f.x[0] + py * f.y[0] + pz * f.z[0]).toFloat(),
            (px * f.x[1] + py * f.y[1] + pz * f.z[1]).toFloat(),
            (px * f.x[2] + py * f.y[2] + pz * f.z[2]).toFloat(),
        )
    }

    // ---- Helpers privados ----

    private fun normalized(v: FloatArray, dx: Double, dy: Double, dz: Double): DoubleArray {
        if (v.size < 3 || !v[0].isFinite() || !v[1].isFinite() || !v[2].isFinite()) {
            return doubleArrayOf(dx, dy, dz)
        }
        val x = v[0].toDouble()
        val y = v[1].toDouble()
        val z = v[2].toDouble()
        val len = sqrt(x * x + y * y + z * z)
        if (!(len > 1e-12) || !len.isFinite()) return doubleArrayOf(dx, dy, dz)
        return doubleArrayOf(x / len, y / len, z / len)
    }

    private fun dot(a: DoubleArray, b: DoubleArray): Double =
        a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    private fun cross(a: DoubleArray, b: DoubleArray): DoubleArray = doubleArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )
}
