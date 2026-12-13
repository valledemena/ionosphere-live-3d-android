package com.valledemena.ionosphere.core

/**
 * Retardo del viento solar L1 -> Tierra (paridad F10-D con desktop).
 *
 * Sin imports de Android ni de OpenGL: logica pura. Porta lo declarado de
 * `src/Utils/SolarWindDelay.h` del desktop:
 * - distancia L1-Tierra declarada [L1_KM] = 1.5e6 km (~1,5 millones de km);
 * - retardo = distancia / velocidad de la muestra (x/v), en segundos.
 *
 * La velocidad no finita o <= 0 cae al default declarado de 400 km/s (misma
 * regla que el viento por defecto del resto del proyecto).
 *
 * Garantias: sin NaN. Operaciones en ms acotadas al rango de Long.
 */
object L1Delay {

    /** Distancia L1-Tierra declarada (mismo valor que el desktop). */
    const val L1_KM: Double = 1.5e6

    /** Velocidad declarada por defecto si la entrada no es usable. */
    private const val DEFAULT_SPEED_KMS = 400.0

    /**
     * Tiempo de viaje L1 -> Tierra en segundos: `L1_KM / v`.
     * v no finita o <= 0 -> 400 km/s declarado.
     */
    fun travelSec(speedKms: Double): Double {
        val v = if (speedKms.isFinite() && speedKms > 0.0) speedKms else DEFAULT_SPEED_KMS
        val s = L1_KM / v
        return if (s.isFinite() && s > 0.0) s else L1_KM / DEFAULT_SPEED_KMS
    }

    /**
     * Instante de llegada a la Tierra (ms UTC Unix) de una observacion hecha en
     * L1: `observacion + travelSec*1000`, saturado al rango de Long.
     */
    fun arrivalUtcMs(observationUtcMs: Long, speedKms: Double): Long {
        val arrival = observationUtcMs.toDouble() + travelSec(speedKms) * 1000.0
        if (!arrival.isFinite()) return Long.MAX_VALUE
        return arrival.coerceIn(Long.MIN_VALUE.toDouble(), Long.MAX_VALUE.toDouble()).toLong()
    }

    /**
     * Edad del dato en la Tierra (s): `(now - llegada)/1000`, acotada a >= 0
     * (una observacion aun en transito tiene edad 0 declarada).
     */
    fun ageAtEarthSec(nowUtcMs: Long, observationUtcMs: Long, speedKms: Double): Double {
        val arrival = arrivalUtcMs(observationUtcMs, speedKms)
        val age = (nowUtcMs.toDouble() - arrival.toDouble()) / 1000.0
        return if (age.isFinite()) age.coerceAtLeast(0.0) else 0.0
    }
}
