package com.valledemena.ionosphere.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Geometria pura de los overlays de geoesfera (paridad F10-B con desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta lo declarado
 * de `src/Ionosphere/GeospaceOverlays.cpp/.h` del desktop:
 * - anillo Dst: radio real `clamp(5.5 + Dst/100, 3.5, 6.0)` R_E y color por
 *   bandas de tormenta (quiet/unsettled/storm/intense);
 * - grey line: cinta de +-7.5 grados alrededor del terminador, calculada en 3D
 *   desde la direccion solar (gran circulo perpendicular a ella).
 *
 * Marco: el del motor del desktop (theta = pi - lon), 1 unidad = 1 R_E.
 *
 * Garantias: sin NaN/Infinito. Dst no finito -> radio minimo (3.5) y color
 * neutro declarado; sunDir no finito o nulo -> geometria vacia.
 */
object GeospaceOverlayGeometry {

    private const val DST_R_BASE = 5.5
    private const val DST_R_PER_NT = 1.0 / 100.0
    private const val DST_R_MIN = 3.5
    private const val DST_R_MAX = 6.0

    private const val GREY_HALF_WIDTH_DEG = 7.5
    private const val GREY_BANDS = 4
    private const val GREY_RADIUS = 1.004f
    private const val GREY_R = 0.55f
    private const val GREY_G = 0.78f
    private const val GREY_B = 1.00f
    private const val FLOATS_PER_VERTEX = 6
    private const val PI_F = PI.toFloat()

    /**
     * Radio real del anillo Dst en R_E: `clamp(5.5 + Dst/100, 3.5, 6.0)`.
     * Dst no finito -> radio minimo 3.5 declarado. Mas negativo = mas cerrado.
     */
    fun dstRingRadiusRe(dstNT: Double): Double {
        if (!dstNT.isFinite()) return DST_R_MIN
        val r = DST_R_BASE + dstNT * DST_R_PER_NT
        return if (r.isFinite()) r.coerceIn(DST_R_MIN, DST_R_MAX) else DST_R_MIN
    }

    /**
     * Color `[r,g,b]` por banda de tormenta (bandas del desktop):
     * Dst < -100 intensa (rojo), < -50 tormenta (naranja), < -30 inquieta
     * (amarillo), resto quieta (azul). Dst no finito -> gris neutro declarado.
     */
    fun dstRingColor(dstNT: Double): FloatArray {
        if (!dstNT.isFinite()) return floatArrayOf(0.60f, 0.60f, 0.60f)
        return when {
            dstNT < -100.0 -> floatArrayOf(1.00f, 0.25f, 0.20f)
            dstNT < -50.0 -> floatArrayOf(1.00f, 0.55f, 0.15f)
            dstNT < -30.0 -> floatArrayOf(0.90f, 0.75f, 0.30f)
            else -> floatArrayOf(0.35f, 0.55f, 1.00f)
        }
    }

    /**
     * Banda crepuscular como GL_LINES pos(3)+col(3), R_E.
     *
     * - Gran circulo perpendicular a [sunDir] (normalizado), radio 1.004
     *   (misma eleccion de pantalla que el desktop para no pelear con el globo).
     * - Se dibujan las 5 fronteras de las 4 sub-bandas de +-7.5 grados; el alfa
     *   del desktop (`0.10 + 0.22*sin(pi*b/4)`, perfil suave con maximo en el
     *   terminador) va premultiplicado en el RGB (el contrato no lleva alfa).
     * - [segments] acotado a 1..4096 (default 256).
     * - [sunDir] con menos de 3 componentes, no finito o nulo -> FloatArray(0).
     */
    fun greylinePoints(sunDir: FloatArray, segments: Int = 256): FloatArray {
        if (sunDir.size < 3) return FloatArray(0)
        val sx = sunDir[0]
        val sy = sunDir[1]
        val sz = sunDir[2]
        if (!sx.isFinite() || !sy.isFinite() || !sz.isFinite()) return FloatArray(0)
        val len = sqrt(sx * sx + sy * sy + sz * sz)
        if (!(len > 1e-6f) || !len.isFinite()) return FloatArray(0)
        val s = floatArrayOf(sx / len, sy / len, sz / len)

        val helper = if (abs(s[1]) < 0.9f) floatArrayOf(0f, 1f, 0f) else floatArrayOf(1f, 0f, 0f)
        var u = cross(helper, s)
        val uLen = sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2])
        if (!(uLen > 1e-6f) || !uLen.isFinite()) return FloatArray(0)
        u = floatArrayOf(u[0] / uLen, u[1] / uLen, u[2] / uLen)
        val v = cross(s, u)

        val segs = segments.coerceIn(1, 4096)
        val boundaries = GREY_BANDS + 1
        val out = FloatArray(segs * boundaries * 2 * FLOATS_PER_VERTEX)
        val halfWidth = (GREY_HALF_WIDTH_DEG * PI / 180.0).toFloat()
        var o = 0
        for (i in 0 until segs) {
            val t0 = 2f * PI_F * i / segs
            val t1 = 2f * PI_F * (i + 1) / segs
            for (b in 0..GREY_BANDS) {
                val off = -halfWidth + 2f * halfWidth * b / GREY_BANDS
                val alpha = 0.10f + 0.22f * sin(PI_F * b / GREY_BANDS)
                val cr = GREY_R * alpha
                val cg = GREY_G * alpha
                val cb = GREY_B * alpha
                o = pushPoint(out, o, t0, off, u, v, s, cr, cg, cb)
                o = pushPoint(out, o, t1, off, u, v, s, cr, cg, cb)
            }
        }
        return if (o == out.size) out else out.copyOf(o)
    }

    // ---- Helpers privados ----

    private fun cross(a: FloatArray, b: FloatArray): FloatArray = floatArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )

    /** Punto de la cinta: normaliza(cos(off)*c + sin(off)*s) * radio. */
    private fun pushPoint(
        out: FloatArray,
        offset: Int,
        theta: Float,
        off: Float,
        u: FloatArray,
        v: FloatArray,
        s: FloatArray,
        r: Float,
        g: Float,
        b: Float,
    ): Int {
        val ct = cos(theta)
        val st = sin(theta)
        val cx = ct * u[0] + st * v[0]
        val cy = ct * u[1] + st * v[1]
        val cz = ct * u[2] + st * v[2]
        val co = cos(off)
        val so = sin(off)
        var dx = co * cx + so * s[0]
        var dy = co * cy + so * s[1]
        var dz = co * cz + so * s[2]
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        if (len > 1e-9f && len.isFinite()) {
            dx /= len; dy /= len; dz /= len
        } else {
            dx = s[0]; dy = s[1]; dz = s[2]
        }
        out[offset] = dx * GREY_RADIUS
        out[offset + 1] = dy * GREY_RADIUS
        out[offset + 2] = dz * GREY_RADIUS
        out[offset + 3] = r
        out[offset + 4] = g
        out[offset + 5] = b
        return offset + FLOATS_PER_VERTEX
    }
}
