package com.valledemena.ionosphere.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Matematicas puras de la espiral de Parker para el panel 2D (paridad F7b).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta lo declarado de
 * `src/Data/ParkerMath.h/.cpp` y `src/Ionosphere/HeliosphereView.cpp` del
 * desktop:
 *
 * - omega sideral = 2*pi/(25.38 d) ([SIDEREAL_ROTATION_DAYS], de ParkerMath).
 * - k visual = ((v/omega)/AU_KM) * 0.129 ([COMPRESSION], declarada solo visual):
 *   con v = 400 km/s da k ~ 0.1204. Es la formula literal del desktop
 *   (`parkerPitchRe`), que trata el resultado como R_E/rad.
 * - r(phi) = r0 + k*phi con r0 = 8 R_E (boca visible del desktop).
 *
 * [spiralPoints] normaliza el radio maximo dibujado a [maxRadius] (default 1)
 * para pintar en un Canvas de [-1, 1] x [-1, 1].
 *
 * Garantias: nunca se devuelve NaN. Velocidad no finita -> 400 km/s declarado;
 * velocidad fuera de [200, 1200] -> acotada; phi negativo -> 0.
 */
object ParkerGeometry {

    private const val SIDEREAL_ROTATION_DAYS = 25.38
    private const val AU_KM = 1.496e8
    private const val COMPRESSION = 0.129
    private const val R0_RE = 8.0
    private const val DEFAULT_SPEED_KMS = 400.0
    private const val SPEED_MIN_KMS = 200.0
    private const val SPEED_MAX_KMS = 1200.0
    private const val SECONDS_PER_DAY = 86400.0
    private const val MAX_PHI_TURNS = 1000.0

    /**
     * k en R_E/rad (convencion declarada del desktop):
     * `((v/omega)/AU_KM) * 0.129`, con `omega = 2*pi/(25.38*86400)`.
     * Velocidad saneada: no finita -> 400; acotada a [200, 1200].
     */
    fun kRadiusPerRad(speedKms: Double): Double {
        val v = clampSpeed(speedKms)
        val omega = 2.0 * PI / (SIDEREAL_ROTATION_DAYS * SECONDS_PER_DAY)
        if (!omega.isFinite() || !(omega > 0.0)) return 0.0
        val k = (v / omega / AU_KM) * COMPRESSION
        return if (k.isFinite() && k > 0.0) k else 0.0
    }

    /**
     * Radio de la espiral a [phiRad] radianes: `r0 + k*phi` en R_E.
     * [phiRad] no finito -> r0 (inicio declarado); acotado a
     * [0, 2*pi*1000]. Velocidad saneada como en [kRadiusPerRad].
     */
    fun spiralRadius(phiRad: Double, speedKms: Double): Double {
        if (!phiRad.isFinite()) return R0_RE
        val k = kRadiusPerRad(speedKms)
        val phi = phiRad.coerceIn(0.0, 2.0 * PI * MAX_PHI_TURNS)
        val r = R0_RE + k * phi
        return if (r.isFinite() && r >= 0.0) r else R0_RE
    }

    /**
     * Espiral de Parker como pares `[x, y]` normalizados para Canvas
     * (intercalados, -1..1 con [maxRadius] = radio maximo dibujado).
     *
     * - [arms] acotado a 1..64; [turns] a 0.1..20; [segmentsPerTurn] a
     *   4..1024; [maxRadius] no finito o <= 0 -> 1.0.
     * - Cada brazo tiene `nSeg + 1` puntos con `nSeg = round(segmentsPerTurn *
     *   turns)` y paso angular `2*pi/segmentsPerTurn`; el brazo `a` arranca en
     *   `2*pi*a/arms` y avanza en sentido antihorario (`theta = base + phi`).
     * - Los brazos van concatenados: el llamante separa cada uno en tramos de
     *   `(nSeg + 1) * 2` floats.
     */
    fun spiralPoints(
        speedKms: Double,
        arms: Int = 4,
        turns: Double = 2.5,
        segmentsPerTurn: Int = 64,
        maxRadius: Double = 1.0,
    ): FloatArray {
        val nArms = arms.coerceIn(1, 64)
        val segsPerTurn = segmentsPerTurn.coerceIn(4, 1024)
        val nTurns = if (turns.isFinite()) turns.coerceIn(0.1, 20.0) else 2.5
        val rTarget = if (maxRadius.isFinite() && maxRadius > 0.0)
            maxRadius.coerceIn(1e-6, 1e6) else 1.0

        val nSeg = max(1, (segsPerTurn * nTurns).roundToInt())
        val phiStep = 2.0 * PI / segsPerTurn
        val phiMax = phiStep * nSeg
        val rMax = spiralRadius(phiMax, speedKms)
        if (!rMax.isFinite() || !(rMax > 0.0)) return FloatArray(0)
        val scale = rTarget / rMax

        val ptsPerArm = nSeg + 1
        val out = FloatArray(nArms * ptsPerArm * 2)
        var o = 0
        for (a in 0 until nArms) {
            val base = 2.0 * PI * a / nArms
            for (s in 0..nSeg) {
                val phi = phiStep * s
                val r = spiralRadius(phi, speedKms)
                val th = base + phi
                var x = r * cos(th) * scale
                var y = r * sin(th) * scale
                if (!x.isFinite()) x = 0.0
                if (!y.isFinite()) y = 0.0
                out[o] = x.toFloat()
                out[o + 1] = y.toFloat()
                o += 2
            }
        }
        return out
    }

    // ---- Helpers privados ----

    private fun clampSpeed(speedKms: Double): Double =
        if (!speedKms.isFinite()) DEFAULT_SPEED_KMS
        else speedKms.coerceIn(SPEED_MIN_KMS, SPEED_MAX_KMS)
}
