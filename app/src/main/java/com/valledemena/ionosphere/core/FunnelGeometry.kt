package com.valledemena.ionosphere.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Overlay DECLARADO del embudo del cusp (paridad F10 con desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta lo declarado
 * de `MagnetosphereLayer.cpp` (bloque "DW.74-DE P1: funnel overlay declarado,
 * no MHD/no fisico"): polilineas `src -> mid -> boca` desde puntos de la
 * magnetopausa a la boca del cusp, con la boca en
 * `footPoint(lambda) * r0`.
 *
 * MODELO DECLARADO: NO es MHD ni una medida. La boca usa [MagneticFrame]
 * (z = eje dipolar) y la direccion solar; el pie se calcula con
 * `normalize(sin(mlat)*m + cos(mlat)*east)`.
 *
 * Diferencia declarada: la interfaz recibe [r0Re] (radio subsolar) y no
 * Bz/Dp, por lo que los puntos de origen se anclan a la esfera de radio
 * [r0Re] en lugar de la superficie de Shue completa (el desktop usa
 * `shuemath::radius(theta,...)`).
 *
 * Garantias: sin NaN. r0 no finito o <= 0 -> FloatArray(0). Colores del
 * desktop premultiplicados por su alfa 0.22 (el contrato no lleva canal alfa).
 */
object FunnelGeometry {

    private const val FLOATS_PER_VERTEX = 6
    private const val DEG = PI / 180.0
    private const val PI_F = PI.toFloat()
    private const val MOUTH_FRACTION = 0.55f
    private const val ALPHA = 0.22f

    // Colores declarados: cian norte, magenta sur (MagnetosphereLayer.cpp).
    private const val NORTH_R = 0.30f * ALPHA
    private const val NORTH_G = 0.95f * ALPHA
    private const val NORTH_B = 1.00f * ALPHA
    private const val SOUTH_R = 1.00f * ALPHA
    private const val SOUTH_G = 0.45f * ALPHA
    private const val SOUTH_B = 0.95f * ALPHA

    private val THETAS_DEG = floatArrayOf(20f, 35f, 50f)
    private val PHIS_DEG = floatArrayOf(-25f, 0f, 25f)

    /**
     * Embudo de UN hemisferio como GL_LINES pos(3)+col(3), R_E.
     *
     * [hemi] 0 = norte (cian, boca +lambda), cualquier otro = sur (magenta,
     * boca -lambda). [lambdaDeg] se acota a [-89.9, 89.9]; [sunDir] invalido
     * -> +X declarado; [r0Re] se acota a [1, 100] (no finito o <= 0 -> vacio).
     */
    fun build(
        r0Re: Double,
        lambdaDeg: Double,
        frame: Frame,
        sunDir: FloatArray,
        hemi: Int,
    ): FloatArray {
        if (!r0Re.isFinite() || r0Re <= 0.0) return FloatArray(0)
        val r0 = r0Re.coerceIn(1.0, 100.0)
        val lam = if (lambdaDeg.isFinite()) lambdaDeg.coerceIn(-89.9, 89.9) else 0.0
        val sun = normalizedSun(sunDir)
        val north = hemi == 0
        val cr = if (north) NORTH_R else SOUTH_R
        val cg = if (north) NORTH_G else SOUTH_G
        val cb = if (north) NORTH_B else SOUTH_B

        val mouth = footPoint(if (north) lam else -lam, frame, sun)
        val mouthPos = doubleArrayOf(mouth[0] * r0, mouth[1] * r0, mouth[2] * r0)

        val out = FloatArray(THETAS_DEG.size * PHIS_DEG.size * 2 * 2 * FLOATS_PER_VERTEX)
        var o = 0
        for (thD in THETAS_DEG) {
            val th = thD * DEG
            for (phD in PHIS_DEG) {
                val ph = phD * DEG
                // Direccion de origen alrededor de +x (marco solar declarado).
                var dx = cos(th)
                var dy = sin(th) * sin(ph)
                var dz = sin(th) * cos(ph)
                val dl = sqrt(dx * dx + dy * dy + dz * dz)
                if (!(dl > 1e-9) || !dl.isFinite()) continue
                dx /= dl; dy /= dl; dz /= dl
                val src = doubleArrayOf(dx * r0, dy * r0, dz * r0)
                val mid = doubleArrayOf(
                    src[0] + (mouthPos[0] - src[0]) * MOUTH_FRACTION,
                    src[1] + (mouthPos[1] - src[1]) * MOUTH_FRACTION,
                    src[2] + (mouthPos[2] - src[2]) * MOUTH_FRACTION,
                )
                o = pushSegment(out, o, src, mid, cr, cg, cb)
                o = pushSegment(out, o, mid, mouthPos, cr, cg, cb)
            }
        }
        return if (o == out.size) out else out.copyOf(o)
    }

    // ---- Helpers privados ----

    /**
     * Pie declarado del cusp (`cusp::footPoint`): MLAT sobre el eje dipolar y
     * mediodia (MLT 12) por construccion, usando la proyeccion del Sol sobre
     * el plano perpendicular al eje.
     */
    private fun footPoint(mlatDeg: Double, f: Frame, sun: DoubleArray): DoubleArray {
        val a = mlatDeg * DEG
        val d = sun[0] * f.z[0] + sun[1] * f.z[1] + sun[2] * f.z[2]
        var px = sun[0] - d * f.z[0]
        var py = sun[1] - d * f.z[1]
        var pz = sun[2] - d * f.z[2]
        val p2 = px * px + py * py + pz * pz
        if (p2 > 1e-12 && p2.isFinite()) {
            val pl = sqrt(p2)
            px /= pl; py /= pl; pz /= pl
        } else {
            px = f.x[0]; py = f.x[1]; pz = f.x[2]
        }
        val sa = sin(a)
        val ca = cos(a)
        val vx = sa * f.z[0] + ca * px
        val vy = sa * f.z[1] + ca * py
        val vz = sa * f.z[2] + ca * pz
        val vl = sqrt(vx * vx + vy * vy + vz * vz)
        if (!(vl > 1e-9) || !vl.isFinite()) return doubleArrayOf(1.0, 0.0, 0.0)
        return doubleArrayOf(vx / vl, vy / vl, vz / vl)
    }

    private fun normalizedSun(sunDir: FloatArray): DoubleArray {
        if (sunDir.size < 3 || !sunDir[0].isFinite() || !sunDir[1].isFinite() || !sunDir[2].isFinite()) {
            return doubleArrayOf(1.0, 0.0, 0.0)
        }
        val x = sunDir[0].toDouble()
        val y = sunDir[1].toDouble()
        val z = sunDir[2].toDouble()
        val len = sqrt(x * x + y * y + z * z)
        if (!(len > 1e-12) || !len.isFinite()) return doubleArrayOf(1.0, 0.0, 0.0)
        return doubleArrayOf(x / len, y / len, z / len)
    }

    private fun pushSegment(
        out: FloatArray,
        offset: Int,
        a: DoubleArray,
        b: DoubleArray,
        r: Float,
        g: Float,
        bl: Float,
    ): Int {
        if (!a[0].isFinite() || !a[1].isFinite() || !a[2].isFinite() ||
            !b[0].isFinite() || !b[1].isFinite() || !b[2].isFinite()
        ) {
            return offset
        }
        var o = pushVertex(out, offset, a[0], a[1], a[2], r, g, bl)
        o = pushVertex(out, o, b[0], b[1], b[2], r, g, bl)
        return o
    }

    private fun pushVertex(
        out: FloatArray,
        offset: Int,
        x: Double,
        y: Double,
        z: Double,
        r: Float,
        g: Float,
        b: Float,
    ): Int {
        out[offset] = x.toFloat()
        out[offset + 1] = y.toFloat()
        out[offset + 2] = z.toFloat()
        out[offset + 3] = r
        out[offset + 4] = g
        out[offset + 5] = b
        return offset + FLOATS_PER_VERTEX
    }
}
