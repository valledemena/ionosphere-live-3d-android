package com.valledemena.ionosphere.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Geometria pura del viento solar (paridad F5 con el desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta lo declarado de:
 * - `src/Ionosphere/SolarWindLayer.cpp` (flechas sobre el globo, color de la
 *   rampa web `SolarWindRamp.h`).
 * - `src/Ionosphere/HeliosphereView.cpp` + `src/Data/ParkerMath.h` (espiral de
 *   Parker visual, 12 brazos x 64 segmentos).
 *
 * Marco de salida: SOLAR, +x hacia el Sol, 1 unidad = 1 R_E para ambas
 * funciones. El llamante rota +x a la direccion solar viva.
 *
 * Formato: pos(3) + col(3) intercalados para `GL_LINES` (6 floats por vertice).
 *
 * Valores no finitos o fuera de rango se sanean a los defaults declarados
 * ([DEFAULT_SPEED_KMS], [DEFAULT_DENSITY_CM3], [DEFAULT_BZ_NT]); nunca se
 * propaga NaN a los vertices.
 */
object SolarWindGeometry {

    /** Estado del viento solar (mismas magnitudes que el desktop). */
    data class WindParams(val speedKms: Float, val densityCm3: Float, val bzNT: Float)

    /**
     * Contrato UNICO de "velocidad utilizable", compartido por la geometria y
     * el panel Parker (antes cada uno repetia la condicion):
     * finita y estrictamente positiva.
     */
    fun isUsableSpeed(speedKms: Double): Boolean = speedKms.isFinite() && speedKms > 0.0
    fun isUsableSpeed(speedKms: Float): Boolean = isUsableSpeed(speedKms.toDouble())

    /**
     * Viento utilizable para dibujar: velocidad usable, densidad finita y no
     * negativa, Bz finito. Con esto false NO se inventan flechas: la salida es
     * vacia (la saneacion a defaults solo aplica a valores usables fuera de
     * rango, nunca a datos invalidos).
     */
    fun isUsable(p: WindParams): Boolean =
        isUsableSpeed(p.speedKms) &&
            p.densityCm3.isFinite() && p.densityCm3 >= 0f &&
            p.bzNT.isFinite()

    private const val FLOATS_PER_VERTEX = 6
    private const val PI_F = PI.toFloat()

    // ---- Defaults declarados del desktop (SolarWindLayer.h / web) ----
    private const val DEFAULT_SPEED_KMS = 400f
    private const val DEFAULT_DENSITY_CM3 = 5f
    private const val DEFAULT_BZ_NT = 0f

    // Clamps plausibles de entrada.
    private const val SPEED_MIN = 50f
    private const val SPEED_MAX = 2000f
    private const val DENSITY_MAX = 100f
    private const val BZ_ABS_MAX = 50f
    private const val ARROW_COUNT_MAX = 1024

    // ---- Flechas: cascara esferica declarada 12-18 R_E ----
    private const val ARROW_R_MIN = 12f
    private const val ARROW_R_MAX = 18f
    /** Normalizacion declarada de la velocidad para la longitud. */
    private const val SPEED_NORM_REF_KMS = 800f
    /** Longitud maxima (R_E) con speedN = 1. */
    private const val ARROW_LEN_MAX_RE = 2.0f
    private const val GOLDEN_ANGLE_RAD = 2.39996323f

    // ---- Parker (HeliosphereView.cpp) ----
    private const val PARKER_R0_RE = 8f
    private const val PARKER_SPEED_KMS = 400.0
    private const val PARKER_COMPRESSION = 0.129f
    private const val SIDEREAL_ROTATION_DAYS = 25.38
    private const val AU_KM = 1.496e8
    private const val ARMS_MAX = 512
    private const val SEGMENTS_MAX = 2048
    /** k declarado de respaldo: ((400/omega)/AU_KM)*0.129 ~ 0.1204 R_E/rad. */
    private const val PARKER_PITCH_FALLBACK = 0.120377f

    // ---- Rampa de color web (SolarWindRamp.h) ----
    private val STOP_T = floatArrayOf(0.00f, 0.32f, 0.55f, 0.78f, 1.00f)
    private val STOP_R = floatArrayOf(0.45f, 0.95f, 1.00f, 1.00f, 1.00f)
    private val STOP_G = floatArrayOf(0.22f, 0.25f, 0.48f, 0.78f, 0.95f)
    private val STOP_B = floatArrayOf(0.95f, 0.80f, 0.16f, 0.28f, 0.78f)

    /**
     * Flechas de viento como GL_LINES pos(3)+col(3), marco solar, R_E.
     *
     * - [count] anclas deterministas (Fibonacci sobre la esfera; se acota a
     *   0..1024). Radio del ancla: `12 + 6*(i+0.5)/count`, en [12, 18) R_E.
     * - Direccion: proyeccion tangencial del flujo antisolar (-x) en el ancla,
     *   como el desktop; si es degenerada, `cross(+x, P)`, y si tambien lo es,
     *   +y. Nunca NaN.
     * - Longitud: proporcional a la velocidad normalizada
     *   `speedN = clamp(v/800, 0.05, 1)`; `len = 2*speedN*(0.4+0.6*flowFactor)`
     *   con `flowFactor = clamp(1 - P.x, 0.15, 1)` (modulacion del desktop).
     * - Color: rampa web exacta (velocidad manda, Bz sur enrojece, densidad
     *   sube brillo) con semilla estable `frac(i*0.61803398875)`.
     */
    fun buildArrows(p: WindParams, count: Int = 24): FloatArray {
        // Sin dato utilizable no hay flechas: no se inventa viento.
        if (!isUsable(p)) return FloatArray(0)

        val n = count.coerceIn(0, ARROW_COUNT_MAX)
        if (n == 0) return FloatArray(0)

        val speed = if (p.speedKms.isFinite() && p.speedKms > 0f)
            p.speedKms.coerceIn(SPEED_MIN, SPEED_MAX) else DEFAULT_SPEED_KMS
        val density = if (p.densityCm3.isFinite() && p.densityCm3 >= 0f)
            p.densityCm3.coerceIn(0f, DENSITY_MAX) else DEFAULT_DENSITY_CM3
        val bz = if (p.bzNT.isFinite()) p.bzNT.coerceIn(-BZ_ABS_MAX, BZ_ABS_MAX)
        else DEFAULT_BZ_NT

        val speedN = (speed / SPEED_NORM_REF_KMS).coerceIn(0.05f, 1f)
        val out = FloatArray(n * 2 * FLOATS_PER_VERTEX)
        var o = 0
        for (i in 0 until n) {
            // Direccion de ancla en esfera unidad (Fibonacci).
            val y = 1f - 2f * (i + 0.5f) / n
            val rxy = sqrt(max(1f - y * y, 0f))
            val ang = i * GOLDEN_ANGLE_RAD
            val ux = rxy * cos(ang)
            val uz = rxy * sin(ang)

            // Radio del ancla en la cascara 12-18 R_E.
            val radius = ARROW_R_MIN + (ARROW_R_MAX - ARROW_R_MIN) * (i + 0.5f) / n
            val tailX = ux * radius
            val tailY = y * radius
            val tailZ = uz * radius

            // Tangente del flujo antisolar: antiSun - dot(antiSun, P)*P, con
            // antiSun = (-1, 0, 0) y |P| = 1.
            val dot = -ux
            var tx = -1f - dot * ux
            var ty = -dot * y
            var tz = -dot * uz
            var tl = sqrt(tx * tx + ty * ty + tz * tz)
            if (!(tl > 1e-5f) || !tl.isFinite()) {
                // Fallback del desktop: perpendicular al Sol (aqui +x).
                tx = 0f
                ty = -uz
                tz = y
                tl = sqrt(ty * ty + tz * tz)
                if (!(tl > 1e-5f) || !tl.isFinite()) {
                    tx = 0f; ty = 1f; tz = 0f; tl = 1f
                }
            }
            tx /= tl; ty /= tl; tz /= tl

            val flowFactor = (1f - ux).coerceIn(0.15f, 1f)
            val len = ARROW_LEN_MAX_RE * speedN * (0.4f + 0.6f * flowFactor)
            val headX = tailX + tx * len
            val headY = tailY + ty * len
            val headZ = tailZ + tz * len

            val seed = frac(i * 0.61803398875f)
            val speedRamp = sat((speed - 250f) / 650f)
            val southN = sat(-bz / 15f)
            val t = sat(0.28f + 0.55f * speedRamp - 0.16f * southN + 0.13f * seed)
            var s = 0
            while (s < STOP_T.size - 2 && t > STOP_T[s + 1]) s++
            val span = STOP_T[s + 1] - STOP_T[s] + 1e-6f
            val f = (t - STOP_T[s]) / span
            val bright = 0.86f + 0.14f * sat(density / 20f)
            val cr = (STOP_R[s] + f * (STOP_R[s + 1] - STOP_R[s])) * bright
            val cg = (STOP_G[s] + f * (STOP_G[s + 1] - STOP_G[s])) * bright
            val cb = (STOP_B[s] + f * (STOP_B[s + 1] - STOP_B[s])) * bright

            o = pushVertex(out, o, tailX, tailY, tailZ, cr, cg, cb)
            o = pushVertex(out, o, headX, headY, headZ, cr, cg, cb)
        }
        return out
    }

    /**
     * Espiral de Parker visual como GL_LINES pos(3)+col(3), marco solar, R_E.
     *
     * Formula del desktop (`HeliosphereView.cpp`):
     * `r(phi) = r0 + k*phi`, `theta = base + phi`, punto
     * `(r*cos theta, 0, r*sin theta)` en el plano XZ; `r0 = 8 R_E`;
     * `k = ((v/omega)/AU_KM) * 0.129` con `v = 400 km/s` y
     * `omega = 2*pi/(25.38 d)` -> k ~ 0.1204 (el valor se calcula, no se
     * hardcodea; [PARKER_PITCH_FALLBACK] es solo defensa).
     *
     * - [arms] acotado a 1..512 y [segments] a 1..2048 (defaults del desktop:
     *   12 x 64).
     * - Color del shader del desktop (azul -> purpura con el radio) con su
     *   alfa premultiplicado, ya que el contrato no lleva canal alfa.
     */
    fun buildParkerSpiral(arms: Int = 12, segments: Int = 64): FloatArray {
        val na = arms.coerceIn(1, ARMS_MAX)
        val ns = segments.coerceIn(1, SEGMENTS_MAX)
        val k = parkerPitchRe()
        if (!k.isFinite() || k <= 0f) return FloatArray(0)

        val rMax = PARKER_R0_RE + k * 2f * PI_F
        if (!rMax.isFinite() || !(rMax > 0f)) return FloatArray(0)

        val out = FloatArray(na * ns * 2 * FLOATS_PER_VERTEX)
        var o = 0
        for (a in 0 until na) {
            val base = 2f * PI_F * a / na
            for (s in 0 until ns) {
                val p0 = 2f * PI_F * s / ns
                val p1 = 2f * PI_F * (s + 1) / ns
                o = parkerVertex(out, o, base, p0, k, rMax)
                o = parkerVertex(out, o, base, p1, k, rMax)
            }
        }
        return out
    }

    // ---- Helpers privados ----

    /** k visual en R_E/rad: ((v/omega)/AU_KM) * compresion, como el desktop. */
    private fun parkerPitchRe(): Float {
        if (!(SIDEREAL_ROTATION_DAYS > 0.0) || !(AU_KM > 0.0)) return PARKER_PITCH_FALLBACK
        val omega = 2.0 * PI / (SIDEREAL_ROTATION_DAYS * 86400.0)
        if (!omega.isFinite() || !(omega > 0.0)) return PARKER_PITCH_FALLBACK
        val k = (PARKER_SPEED_KMS / omega / AU_KM) * PARKER_COMPRESSION
        return if (k.isFinite() && k > 0.0) k.toFloat() else PARKER_PITCH_FALLBACK
    }

    private fun parkerVertex(
        out: FloatArray,
        offset: Int,
        base: Float,
        phi: Float,
        k: Float,
        rMax: Float,
    ): Int {
        val r = PARKER_R0_RE + k * phi
        val th = base + phi
        val x = r * cos(th)
        val z = r * sin(th)
        val vR = (r / rMax).coerceIn(0f, 1f)
        // Shader del desktop: mix(azul, purpura, vR) con alfa 0.22*(1-0.6*vR).
        val alpha = 0.22f * (1f - 0.6f * vR)
        val cr = (0.20f + (0.75f - 0.20f) * vR) * alpha
        val cg = (0.70f + (0.35f - 0.70f) * vR) * alpha
        val cb = (1.00f + (1.00f - 1.00f) * vR) * alpha
        return pushVertex(out, offset, x, 0f, z, cr, cg, cb)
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

    private fun sat(v: Float): Float = if (v.isNaN()) 0f else v.coerceIn(0f, 1f)

    private fun frac(v: Float): Float {
        if (!v.isFinite()) return 0f
        val f = v - kotlin.math.floor(v)
        return if (f < 0f) f + 1f else f
    }
}
