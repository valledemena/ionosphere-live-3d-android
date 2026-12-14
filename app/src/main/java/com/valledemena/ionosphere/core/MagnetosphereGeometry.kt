package com.valledemena.ionosphere.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Geometria pura de la magnetosfera (paridad F4 con el desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta:
 * - `src/Data/ShueMath.h` (magnetopausa Shue-1998, coeficientes pineados).
 * - `src/Ionosphere/MagnetosphereLayer.cpp` (malla de anillos/meridianos y
 *   lineas dipolares IGRF-14 grado 1, epoca 2025.0 congelada).
 *
 * Marcos:
 * - [buildMagnetopause] devuelve el marco SOLAR: +x hacia el Sol, 1 unidad =
 *   1 R_E. La superficie de Shue es axialmente simetrica respecto a +x, asi
 *   que el llamante solo necesita rotar +x a la direccion solar.
 * - [buildDipoleFieldLines] devuelve el marco TIERRA del motor del desktop
 *   (`(-x, y, -z)` sobre la terna geografica), 1 unidad = 1 R_E.
 *
 * Formato de vertices: pos(3) + col(3) intercalados para `GL_LINES`. El color
 * va PREMULTIPLICADO por el alfa del desktop (que usa blend aditivo
 * SRC_ALPHA, ONE): el contrato no lleva canal alfa y asi se conserva el brillo
 * relativo anillo/meridiano/dipolo. El llamante debe usar blend aditivo
 * equivalente (ONE, ONE con la opacidad global aparte).
 *
 * Unidades Shue: Bz en nT, Dp en nPa, r en R_E, theta = angulo cenital solar
 * (rad) medido desde +x.
 *
 * Fuera de alcance: termino cuadrupolar, corriente de anillo, Tsyganenko y
 * cualquier forma de cola real (el desktop solo declara una cavidad diaside
 * con un estiramiento nocturno v1).
 */
object MagnetosphereGeometry {

    // ---- Coeficientes Shue-1998 (nT, nPa, R_E) ----
    private const val R0_C0 = 10.22f
    private const val R0_C1 = 1.29f
    private const val R0_K = 0.184f
    private const val R0_OFFSET = 8.14f
    private const val R0_EXP = 6.6f
    private const val ALPHA_0 = 0.58f
    private const val ALPHA_1 = -0.007f
    private const val ALPHA_2 = 0.024f
    /** Suelo de Dp en nPa del desktop contra Dp = 0. */
    private const val DP_MIN = 0.05f

    private const val DEG_TO_RAD = (PI / 180.0).toFloat()
    private const val PI_F = PI.toFloat()

    /** pos(3) + col(3). */
    private const val FLOATS_PER_VERTEX = 6

    // ---- IGRF-14 grado 1, epoca 2025.0 congelada (nT) ----
    private const val G10 = -29350.0f
    private const val G11 = -1410.30f
    private const val H11 = 4545.50f

    // ---- Colores del desktop (rgba) premultiplicados por alfa ----
    // Anillo violeta: (0.55, 0.45, 1.00) * 0.58
    private const val RING_R = 0.55f * 0.58f
    private const val RING_G = 0.45f * 0.58f
    private const val RING_B = 1.00f * 0.58f
    // Meridiano tenue: (0.45, 0.38, 0.85) * 0.38
    private const val MER_R = 0.45f * 0.38f
    private const val MER_G = 0.38f * 0.38f
    private const val MER_B = 0.85f * 0.38f
    // Dipolo cian: (0.35, 0.80, 0.95) * 0.45
    private const val DIP_R = 0.35f * 0.45f
    private const val DIP_G = 0.80f * 0.45f
    private const val DIP_B = 0.95f * 0.45f

    // ---- Recorte declarado del desktop ----
    private const val RING_THETA_START_DEG = 15f
    private const val RING_THETA_STEP_DEG = 15f
    private const val RING_COUNT = 7
    private const val RING_SEGMENTS = 48
    private const val MERIDIAN_COUNT = 8
    private const val MERIDIAN_THETA_START_DEG = 5f
    private const val MERIDIAN_THETA_SPAN_DEG = 115f
    private const val MERIDIAN_SEGMENTS = 30
    private const val DIPOLE_NSAMP = 64
    private val DIPOLE_SHELLS = floatArrayOf(1.5f, 2.5f, 4.0f, 6.0f)

    /**
     * Radio subsolar de la magnetopausa en R_E:
     * `r0 = (10.22 + 1.29*tanh(0.184*(Bz+8.14))) / Dp^(1/6.6)`.
     *
     * Guardas: entrada no finita -> NaN; Dp se acota al suelo 0.05 nPa;
     * resultado no finito o <= 0 -> NaN.
     */
    fun r0(bzNT: Float, dpNPa: Float): Float {
        if (!bzNT.isFinite() || !dpNPa.isFinite()) return Float.NaN
        val dp = max(dpNPa, DP_MIN)
        val v = (R0_C0 + R0_C1 * tanh(R0_K * (bzNT + R0_OFFSET))) / dp.pow(1f / R0_EXP)
        return if (v.isFinite() && v > 0f) v else Float.NaN
    }

    /**
     * Radio de la magnetopausa a un angulo cenital solar [thetaRad]
     * (0 = subsolar): `r = r0 * [2/(1+cos theta)]^alpha`.
     *
     * Guardas: entrada no finita -> NaN. theta en (0, pi) es el dominio con
     * sentido; theta = 0 devuelve r0 (limite subsolar) y theta >= pi devuelve
     * +Infinito (singularidad de cola del desktop: no hay obstaculo).
     */
    fun radius(thetaRad: Float, bzNT: Float, dpNPa: Float): Float {
        if (!thetaRad.isFinite() || !bzNT.isFinite() || !dpNPa.isFinite()) return Float.NaN
        val denom = 1f + cos(thetaRad)
        if (!(denom > 1e-6f)) return Float.POSITIVE_INFINITY
        val r0v = r0(bzNT, dpNPa)
        val av = alpha(bzNT, dpNPa)
        if (!r0v.isFinite() || !av.isFinite()) return Float.NaN
        val rv = r0v * (2f / denom).pow(av)
        return if (rv.isFinite()) rv else Float.POSITIVE_INFINITY
    }

    /**
     * Malla de la magnetopausa como GL_LINES pos(3)+col(3), marco solar
     * (+x al Sol), R_E.
     *
     * - 7 anillos de theta constante (15..105 grados, 48 segmentos), violeta.
     * - 8 meridianos (phi = 0, 45, ... 315; theta 5..120, 30 segmentos), tenues.
     * - Estiramiento nocturno v1 del desktop: para x < 0, `x *= tail`, con
     *   `tail = 1 + 0.15*max(0, -Bz)/5` (declarado, NO Tsyganenko).
     *
     * Sin r0/alpha finitos -> FloatArray(0): no se inventa magnetosfera.
     */
    fun buildMagnetopause(bzNT: Float, dpNPa: Float): FloatArray {
        val r0v = r0(bzNT, dpNPa)
        val av = alpha(bzNT, dpNPa)
        if (!r0v.isFinite() || !av.isFinite()) return FloatArray(0)
        val tail = tailStretchFactor(bzNT)

        // Peor caso: anillos 7*48*2 + meridianos 8*30*2 vertices.
        val maxVerts = RING_COUNT * RING_SEGMENTS * 2 +
            MERIDIAN_COUNT * MERIDIAN_SEGMENTS * 2
        val out = FloatArray(maxVerts * FLOATS_PER_VERTEX)
        var o = 0
        val prev = FloatArray(3)
        val cur = FloatArray(3)

        // ---- 1. Anillos theta constante ----
        for (t in 0 until RING_COUNT) {
            val thetaDeg = RING_THETA_START_DEG + RING_THETA_STEP_DEG * t
            solarPoint(thetaDeg, 0f, r0v, av, tail, prev)
            for (i in 1..RING_SEGMENTS) {
                solarPoint(thetaDeg, 360f * i / RING_SEGMENTS, r0v, av, tail, cur)
                o = pushSegment(out, o, prev, cur, RING_R, RING_G, RING_B)
                prev[0] = cur[0]; prev[1] = cur[1]; prev[2] = cur[2]
            }
        }

        // ---- 1b. Meridianos ----
        for (m in 0 until MERIDIAN_COUNT) {
            val phiDeg = 45f * m
            solarPoint(MERIDIAN_THETA_START_DEG, phiDeg, r0v, av, tail, prev)
            for (i in 1..MERIDIAN_SEGMENTS) {
                val thetaDeg = MERIDIAN_THETA_START_DEG +
                    MERIDIAN_THETA_SPAN_DEG * i / MERIDIAN_SEGMENTS
                solarPoint(thetaDeg, phiDeg, r0v, av, tail, cur)
                o = pushSegment(out, o, prev, cur, MER_R, MER_G, MER_B)
                prev[0] = cur[0]; prev[1] = cur[1]; prev[2] = cur[2]
            }
        }

        return if (o == out.size) out else out.copyOf(o)
    }

    /**
     * Lineas de campo dipolares IGRF-14 grado 1 (epoca 2025.0 congelada) como
     * GL_LINES pos(3)+col(3), marco Tierra del desktop, R_E.
     *
     * - Cascaras L = 1.5, 2.5, 4, 6 y 8 meridianos (phi = 0, 45, ... 315).
     * - Muestreo NSAMP = 64 por meridiano (decimacion del desktop), ecuacion
     *   dipolar `r = L*cos^2(lambda)`, lambda en [-lambdaMax, +lambdaMax] con
     *   `lambdaMax = acos(sqrt(1/L))`.
     * - Eje dipolar `m = normalize(g11, -g10, -h11)` (misma unica fuente que
     *   `IgrfDipole.h` del desktop), base ortonormal (u, v, m) con referencia
     *   z si `|m.z| < 0.9`, si no x.
     *
     * Los segmentos con componentes no finitas se descartan.
     */
    fun buildDipoleFieldLines(): FloatArray {
        // m = normalize(g11, -g10, -h11): unica fuente del eje grado 1.
        val mx0 = G11
        val my0 = -G10
        val mz0 = -H11
        val mLen = sqrt(mx0 * mx0 + my0 * my0 + mz0 * mz0)
        if (!(mLen > 0f) || !mLen.isFinite()) return FloatArray(0)
        val mx = mx0 / mLen
        val my = my0 / mLen
        val mz = mz0 / mLen

        // Base ortonormal magnetica (u, v, m), mismo criterio que el desktop.
        val rx = if (abs(mz) < 0.9f) 0f else 1f
        val ry = 0f
        val rz = if (abs(mz) < 0.9f) 1f else 0f
        var ux = my * rz - mz * ry
        var uy = mz * rx - mx * rz
        var uz = mx * ry - my * rx
        val uLen = sqrt(ux * ux + uy * uy + uz * uz)
        if (!(uLen > 1e-12f) || !uLen.isFinite()) return FloatArray(0)
        ux /= uLen; uy /= uLen; uz /= uLen
        val vx = my * uz - mz * uy
        val vy = mz * ux - mx * uz
        val vz = mx * uy - my * ux

        val maxVerts = DIPOLE_SHELLS.size * MERIDIAN_COUNT * DIPOLE_NSAMP * 2
        val out = FloatArray(maxVerts * FLOATS_PER_VERTEX)
        var o = 0
        for (shell in DIPOLE_SHELLS) {
            val l = max(shell, 1f)
            val lamMax = acos(sqrt(1f / l))
            for (mi in 0 until MERIDIAN_COUNT) {
                val ph = 45f * mi * DEG_TO_RAD
                val cph = cos(ph)
                val sph = sin(ph)
                var havePrev = false
                var px = 0f
                var py = 0f
                var pz = 0f
                for (i in 0..DIPOLE_NSAMP) {
                    val lam = -lamMax + 2f * lamMax * i / DIPOLE_NSAMP
                    val cl = cos(lam)
                    val r = l * cl * cl
                    // q en marco magnetico (z = eje dipolar); |q| = r en R_E.
                    val qx = r * cl * cph
                    val qy = r * cl * sph
                    val qz = r * sin(lam)
                    val gx = qx * ux + qy * vx + qz * mx
                    val gy = qx * uy + qy * vy + qz * my
                    val gz = qx * uz + qy * vz + qz * mz
                    // Marco web -> motor del desktop (-x, y, -z), escala real.
                    val x = -gx
                    val y = gy
                    val z = -gz
                    if (!x.isFinite() || !y.isFinite() || !z.isFinite()) {
                        havePrev = false
                        continue
                    }
                    if (havePrev) {
                        o = pushVertex(out, o, px, py, pz, DIP_R, DIP_G, DIP_B)
                        o = pushVertex(out, o, x, y, z, DIP_R, DIP_G, DIP_B)
                    }
                    px = x; py = y; pz = z
                    havePrev = true
                }
            }
        }
        return if (o == out.size) out else out.copyOf(o)
    }

    // ---- Helpers privados ----

    /** Hash de apertura (flaring) adimensional de Shue-1998. */
    fun alpha(bzNT: Float, dpNPa: Float): Float {
        if (!bzNT.isFinite() || !dpNPa.isFinite()) return Float.NaN
        val dp = max(dpNPa, DP_MIN)
        val v = (ALPHA_0 + ALPHA_1 * bzNT) * (1f + ALPHA_2 * ln(dp))
        return if (v.isFinite()) v else Float.NaN
    }

    /** Estiramiento nocturno v1 declarado del desktop (NO Tsyganenko). */
    private fun tailStretchFactor(bzNT: Float): Float =
        if (!bzNT.isFinite()) 1f else 1f + (0.15f * max(0f, -bzNT)) / 5f

    /**
     * Punto de la magnetopausa en marco solar para (theta, phi) en grados.
     * theta se acota a [0, pi - 1e-3] como el desktop.
     */
    private fun solarPoint(
        thetaDeg: Float,
        phiDeg: Float,
        r0v: Float,
        av: Float,
        tail: Float,
        out: FloatArray,
    ) {
        val th = (thetaDeg * DEG_TO_RAD).coerceIn(0f, PI_F - 1e-3f)
        val ph = phiDeg * DEG_TO_RAD
        val denom = 1f + cos(th)
        val r = if (!(denom > 1e-6f)) {
            Float.POSITIVE_INFINITY
        } else {
            val rv = r0v * (2f / denom).pow(av)
            if (rv.isFinite()) rv else Float.POSITIVE_INFINITY
        }
        if (!r.isFinite()) {
            out[0] = Float.NaN; out[1] = Float.NaN; out[2] = Float.NaN
            return
        }
        var x = r * cos(th)
        if (x < 0f) x *= tail
        val rho = sqrt(max(r * r - x * x, 0f))
        out[0] = x
        out[1] = rho * cos(ph)
        out[2] = rho * sin(ph)
    }

    private fun pushSegment(
        out: FloatArray,
        offset: Int,
        a: FloatArray,
        b: FloatArray,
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
        x: Float,
        y: Float,
        z: Float,
        r: Float,
        g: Float,
        b: Float,
    ): Int {
        out[offset] = x
        out[offset + 1] = y
        out[offset + 2] = z
        out[offset + 3] = r
        out[offset + 4] = g
        out[offset + 5] = b
        return offset + FLOATS_PER_VERTEX
    }
}
