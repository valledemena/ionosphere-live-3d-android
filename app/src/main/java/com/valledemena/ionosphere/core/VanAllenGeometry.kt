package com.valledemena.ionosphere.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Geometria pura de los cinturones de Van Allen (paridad F10-A con desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta lo declarado
 * de `src/Ionosphere/VanAllenBelts.cpp/.h` del desktop (tori alambrados
 * alrededor del eje dipolar):
 * - interno (protones): L = 1.5 R_E fijo, tubo 0.28 R_E, plata-acero;
 * - externo (electrones): L = 4.2 - 0.08*Kp (Kp acotado 0..9), tubo 0.85 R_E,
 *   ambar.
 *
 * Marco: el del motor del desktop (theta = pi - lon), 1 unidad = 1 R_E.
 * El eje dipolar entra como parametro; si no es finito o es nulo se usa +Y
 * (declarado), como el default del desktop.
 *
 * Garantias: sin NaN/Infinito. Kp no finito -> 0.
 */
object VanAllenGeometry {

    private const val PI_F = PI.toFloat()
    private const val FLOATS_PER_VERTEX = 6

    // Constantes del port (belts.ts via VanAllenBelts.cpp).
    private const val INNER_L = 1.5f
    private const val OUTER_L_BASE = 4.2f
    private const val OUTER_L_KP_SLOPE = 0.08f
    private const val KP_MAX = 9.0f
    private const val INNER_TUBE = 0.28f
    private const val OUTER_TUBE = 0.85f

    // Colores de la demo web: protones plata-acero, electrones ambar.
    private const val INNER_R = 0.72f
    private const val INNER_G = 0.78f
    private const val INNER_B = 0.92f
    private const val OUTER_R = 1.00f
    private const val OUTER_G = 0.70f
    private const val OUTER_B = 0.28f

    /**
     * L de la banda interior en R_E. En el port declarado es FIJA (1.5) y Kp
     * no la modifica; el parametro existe por simetria de la interfaz.
     */
    fun lShellInner(kp: Double): Double {
        clampKp(kp)
        return INNER_L.toDouble()
    }

    /**
     * L de la banda exterior en R_E: `4.2 - 0.08*Kp`, con Kp acotado a 0..9
     * (rango resultante 3.48..4.2). Kp no finito -> 0 -> 4.2.
     */
    fun lShellOuter(kp: Double): Double {
        val k = clampKp(kp)
        val l = OUTER_L_BASE - OUTER_L_KP_SLOPE * k
        return if (l.isFinite()) l.toDouble().coerceIn(3.4, 4.3) else OUTER_L_BASE.toDouble()
    }

    /**
     * Malla alambrada de ambos cinturones como GL_LINES pos(3)+col(3), R_E.
     *
     * - [rings] = secciones transversales del tubo (acotado 3..512;
     *   default 48) y [segs] = segmentos a lo largo del anillo mayor
     *   (acotado 3..1024; default 64). El desktop usa 6 x 96.
     * - [axis] se normaliza; no finito o nulo -> +Y declarado.
     * - Colores de banda sin alfa: el alfa dinamico del desktop (deriva +
     *   brillo RBE) lo aplica el renderer.
     */
    fun buildBelts(kp: Double, axis: FloatArray, rings: Int = 48, segs: Int = 64): FloatArray {
        val k = clampKp(kp)
        val nRings = rings.coerceIn(3, 512)
        val nSegs = segs.coerceIn(3, 1024)
        val ey = normalizedAxis(axis)
        val w = if (abs(ey[2]) < 0.9f) floatArrayOf(0f, 0f, -1f) else floatArrayOf(1f, 0f, 0f)
        var ex = cross(w, ey)
        val exLen = sqrt(ex[0] * ex[0] + ex[1] * ex[1] + ex[2] * ex[2])
        if (!(exLen > 1e-6f) || !exLen.isFinite()) {
            ex = floatArrayOf(1f, 0f, 0f)
        } else {
            ex = floatArrayOf(ex[0] / exLen, ex[1] / exLen, ex[2] / exLen)
        }
        val ez = cross(ex, ey)

        val outerL = lShellOuter(k.toDouble()).toFloat()
        val out = FloatArray(2 * nRings * nSegs * 2 * FLOATS_PER_VERTEX)
        var o = appendTorus(out, 0, INNER_L, INNER_TUBE, INNER_R, INNER_G, INNER_B, nRings, nSegs, ex, ey, ez)
        o = appendTorus(out, o, outerL, OUTER_TUBE, OUTER_R, OUTER_G, OUTER_B, nRings, nSegs, ex, ey, ez)
        return if (o == out.size) out else out.copyOf(o)
    }

    // ---- Helpers privados ----

    private fun clampKp(kp: Double): Float =
        if (!kp.isFinite()) 0f else kp.coerceIn(0.0, KP_MAX.toDouble()).toFloat()

    /** Eje normalizado; no finito o nulo -> +Y declarado. */
    private fun normalizedAxis(axis: FloatArray): FloatArray {
        if (axis.size < 3) return floatArrayOf(0f, 1f, 0f)
        val x = axis[0]
        val y = axis[1]
        val z = axis[2]
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return floatArrayOf(0f, 1f, 0f)
        val len = sqrt(x * x + y * y + z * z)
        if (!(len > 1e-6f) || !len.isFinite()) return floatArrayOf(0f, 1f, 0f)
        return floatArrayOf(x / len, y / len, z / len)
    }

    private fun cross(a: FloatArray, b: FloatArray): FloatArray = floatArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )

    /**
     * Emite un toro completo: [nRings] x [nSegs] x 2 vertices. El eje mayor es
     * [ey]; el tubo se abre en (radial, ey).
     */
    private fun appendTorus(
        out: FloatArray,
        offset: Int,
        l: Float,
        tube: Float,
        r: Float,
        g: Float,
        b: Float,
        nRings: Int,
        nSegs: Int,
        ex: FloatArray,
        ey: FloatArray,
        ez: FloatArray,
    ): Int {
        var o = offset
        for (ring in 0 until nRings) {
            val v = 2f * PI_F * ring / nRings
            val rho = tube * cos(v)
            val y = tube * sin(v)
            for (i in 0 until nSegs) {
                val u0 = 2f * PI_F * i / nSegs
                val u1 = 2f * PI_F * (i + 1) / nSegs
                o = pushPoint(out, o, l, rho, y, u0, r, g, b, ex, ey, ez)
                o = pushPoint(out, o, l, rho, y, u1, r, g, b, ex, ey, ez)
            }
        }
        return o
    }

    private fun pushPoint(
        out: FloatArray,
        offset: Int,
        l: Float,
        rho: Float,
        y: Float,
        u: Float,
        r: Float,
        g: Float,
        b: Float,
        ex: FloatArray,
        ey: FloatArray,
        ez: FloatArray,
    ): Int {
        // u = longitud (crece al este); theta = pi - u segun el motor.
        val theta = PI_F - u
        val rr = l + rho
        val ct = cos(theta)
        val st = sin(theta)
        out[offset] = ex[0] * (rr * ct) + ey[0] * y + ez[0] * (rr * st)
        out[offset + 1] = ex[1] * (rr * ct) + ey[1] * y + ez[1] * (rr * st)
        out[offset + 2] = ex[2] * (rr * ct) + ey[2] * y + ez[2] * (rr * st)
        out[offset + 3] = r
        out[offset + 4] = g
        out[offset + 5] = b
        return offset + FLOATS_PER_VERTEX
    }
}
