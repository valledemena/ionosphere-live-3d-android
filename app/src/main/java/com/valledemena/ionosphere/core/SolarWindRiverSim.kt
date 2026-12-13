package com.valledemena.ionosphere.core

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Simulacion pura del rio de viento solar (paridad F10-P con desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta lo declarado
 * de `src/Ionosphere/SolarWindRiverSim.h` del desktop:
 * - mulberry32 con semilla fija (misma aritmetica de 32 bits);
 * - nacimiento en `x = 18 - rand*43`, disco de radio 12 R_E en (y,z);
 * - avance `x -= (v/6371)*60*dt` (exageracion visual x60 declarada);
 * - desvio radial de (y,z) cuando la particula cae dentro de la magnetopausa
 *   de Shue por `obstaclePush` (98% del radio);
 * - reciclado a `x < -28` con respawn determinista.
 *
 * Marco: SOLAR (+x hacia el Sol), 1 unidad = 1 R_E.
 *
 * Garantias: sin NaN. `dt` se acota a [0, 0.1] en [Sim.step]; el push se acota
 * a [1, 1e6].
 *
 * Nota declarada: el desktop usa `kSeed = 0x5EED1963`; la interfaz Android
 * declara el default `seed = 1963`. Para paridad exacta con el desktop hay que
 * pasar `0x5EED1963`.
 */
object SolarWindRiver {

    /** Particulas del rio (demo web). */
    const val COUNT: Int = 400

    private const val SPAWN_X = 18f
    private const val SPAWN_SPAN = 43f
    private const val SPAWN_RADIUS = 12f
    private const val RECYCLE_X = -28f
    private const val EXAGGERATION = 60f
    private const val KM_PER_EARTH_RADIUS = 6371f
    private const val CLEARANCE = 0.98f
    private const val DP_COEF = 1.6726e-6f
    private const val DEFAULT_SEED = 1963
    private const val PUSH_MAX = 1.0e6f
    private const val DT_MAX = 0.1f
    private const val PI_F = PI.toFloat()

    /**
     * Desplazamiento por frame en R_E: `(v/6371)*60*dt`.
     * dt <= 0, velocidad <= 0 o no finitos -> 0 (sin mover).
     */
    fun stepLength(dt: Float, speedKms: Float): Float {
        if (!dt.isFinite() || !speedKms.isFinite()) return 0f
        if (!(dt > 0f) || !(speedKms > 0f)) return 0f
        val d = (speedKms / KM_PER_EARTH_RADIUS) * EXAGGERATION * dt
        return if (d.isFinite() && d >= 0f) d else 0f
    }

    /**
     * Factor de empuje radial: > 1 si la particula esta dentro de la cavidad
     * de Shue (98% del radio), 1 si esta fuera. Se aplica solo a (y, z).
     *
     * Guardas: r ~ 0, entradas no finitas o radio Shue no valido -> 1.
     * El factor se acota a [1, 1e6] (finito).
     */
    fun obstaclePush(x: Float, y: Float, z: Float, bzNT: Float, dpNPa: Float): Float {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return 1f
        val r = sqrt(x * x + y * y + z * z)
        if (!(r > 1e-6f) || !r.isFinite()) return 1f
        val c = (x / r).coerceIn(-1f, 1f)
        val rmp = MagnetosphereGeometry.radius(acos(c), bzNT, dpNPa) * CLEARANCE
        if (!rmp.isFinite() || !(rmp > 0f)) return 1f
        if (!(r < rmp)) return 1f
        return (rmp / r).coerceIn(1f, PUSH_MAX)
    }

    /**
     * Estado de las 400 particulas. [seed] alimenta mulberry32; el default de
     * la interfaz es 1963 (el desktop usa 0x5EED1963).
     */
    class Sim(seed: Int = DEFAULT_SEED) {

        private val seedValue: Int = seed

        // mulberry32: estado de 32 bits (Int con aritmetica envolvente).
        private var rngA: Int = seed

        private val pos = FloatArray(COUNT * 3)

        init {
            reset()
        }

        /** Reinicia las 400 particulas con la distribucion inicial de la web. */
        fun reset() {
            rngA = seedValue
            for (i in 0 until COUNT) respawn(i)
        }

        /**
         * Avanza el rio. [dt] en segundos se acota a [0, 0.1]; viento en sus
         * unidades habituales (km/s, cm^-3, nT).
         */
        fun step(dt: Float, speedKms: Float, densityCm3: Float, bzNT: Float) {
            val d = if (dt.isFinite()) dt.coerceIn(0f, DT_MAX) else 0f
            val dist = stepLength(d, speedKms)
            if (dist <= 0f) return
            val dp = dynamicPressure(densityCm3, speedKms)
            for (i in 0 until COUNT) {
                val base = i * 3
                pos[base] -= dist
                val push = obstaclePush(pos[base], pos[base + 1], pos[base + 2], bzNT, dp)
                if (push > 1f) {
                    pos[base + 1] *= push
                    pos[base + 2] *= push
                }
                if (pos[base] < RECYCLE_X) respawn(i)
            }
        }

        /** Copia de las posiciones: COUNT*3 floats intercalados, marco solar. */
        fun positions(): FloatArray = pos.copyOf()

        private fun respawn(i: Int) {
            val base = i * 3
            pos[base] = SPAWN_X - next() * SPAWN_SPAN
            val a = next() * 2f * PI_F
            val rr = sqrt(next()) * SPAWN_RADIUS
            pos[base + 1] = cos(a) * rr
            pos[base + 2] = sin(a) * rr
        }

        /** mulberry32 identico al desktop/web (32 bits con envolvente). */
        private fun next(): Float {
            rngA += 0x6d2b79f5
            var t = rngA
            t = (t xor (t ushr 15)) * (t or 1)
            t = t xor (t + (t xor (t ushr 7)) * (t or 61))
            val u = (t xor (t ushr 14)).toLong() and 0xffffffffL
            return (u.toDouble() / 4294967296.0).toFloat()
        }
    }

    // ---- Helpers privados ----

    /** Dp[nPa] = 1.6726e-6 * n[cm^-3] * v[km/s]^2 (ShueMath.dynamicPressure). */
    private fun dynamicPressure(densityCm3: Float, speedKms: Float): Float {
        if (!densityCm3.isFinite() || !speedKms.isFinite()) return 0f
        val n = max(densityCm3, 0f)
        val v = DP_COEF * n * speedKms * speedKms
        return if (v.isFinite() && v >= 0f) v else 0f
    }
}
