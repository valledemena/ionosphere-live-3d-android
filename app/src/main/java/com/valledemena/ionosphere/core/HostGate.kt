package com.valledemena.ionosphere.core

/**
 * Puerta de backoff por host de red (paridad F10-E con desktop).
 *
 * Sin imports de Android ni de OpenGL: logica pura de estado.
 *
 * Reglas documentadas (espejo de la politica de fetch del desktop):
 * - 2xx/3xx: exito -> resetea el bloqueo y el backoff al minimo.
 * - 429 y 5xx: backoff EXPONENCIAL acotado: min, 2*min, 4*min ... hasta
 *   [maxBackoffMs].
 * - 403/404: backoff BASE PERSISTENTE (siempre el minimo, sin crecer) y
 *   reinicia la escalada exponencial.
 * - Cualquier otro codigo (incluido 0 = sin respuesta HTTP): no cambia el
 *   estado; se devuelve el bloqueo vigente.
 *
 * La suma `nowMs + backoff` satura a Long.MAX_VALUE (sin overflow).
 */
class HostGate(
    minBackoffMs: Long = 30 * 60_000L,
    maxBackoffMs: Long = 6 * 3_600_000L,
) {

    private val minMs: Long = minBackoffMs.coerceAtLeast(0L)
    private val maxMs: Long = maxBackoffMs.coerceAtLeast(minMs)

    private var blockedUntil: Long = 0L
    private var nextBackoffMs: Long = minMs

    /**
     * Registra el resultado HTTP en [nowMs] y devuelve el `blockedUntil`
     * resultante (0 = sin bloqueo).
     */
    fun onResult(httpCode: Int, nowMs: Long): Long {
        when {
            httpCode in 200..399 -> {
                blockedUntil = 0L
                nextBackoffMs = minMs
            }
            httpCode == 429 || httpCode in 500..599 -> {
                val delay = if (nextBackoffMs > 0L) nextBackoffMs else minMs
                blockedUntil = saturatingAdd(nowMs, delay)
                nextBackoffMs = if (delay >= maxMs) maxMs else saturatingDouble(delay)
            }
            httpCode == 403 || httpCode == 404 -> {
                blockedUntil = saturatingAdd(nowMs, minMs)
                nextBackoffMs = minMs
            }
            else -> Unit // sin cambio declarado
        }
        return blockedUntil
    }

    /** true si [nowMs] ya alcanzo el final del bloqueo. */
    fun canFetch(nowMs: Long): Boolean = nowMs >= blockedUntil

    /** Final del bloqueo vigente en ms (0 = sin bloqueo). */
    fun blockedUntilMs(): Long = blockedUntil

    private fun saturatingDouble(delay: Long): Long =
        if (delay > Long.MAX_VALUE / 2L) Long.MAX_VALUE else delay * 2L

    private fun saturatingAdd(a: Long, b: Long): Long =
        if (b > 0L && a > Long.MAX_VALUE - b) Long.MAX_VALUE else a + b
}
