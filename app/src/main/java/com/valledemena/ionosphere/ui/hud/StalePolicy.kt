package com.valledemena.ionosphere.ui.hud

import com.valledemena.ionosphere.data.net.Outcome

/**
 * Politica de datos caducados para las capas 3D (comparacion con desktop
 * 2026-12-13, P1-3).
 *
 * Con la red caida las capas seguian dibujando la ultima geometria
 * indefinidamente: el HUD marcaba la edad en texto, pero el globo no
 * distinguia dato fresco de viejo. Regla declarada:
 *
 * - Mientras el `Outcome.Cached` sea `stale` pero no supere
 *   [MAX_STALE_FACTOR] x TTL de su fuente, se sigue dibujando (gracia: un
 *   corte de red breve no vacia la pantalla).
 * - Pasado ese margen, la capa deja de alimentarse con dato y se limpia
 *   (desaparece): mejor nada que una aurora de hace media hora.
 *
 * Puro y testeable: no conoce GL ni Compose, solo el resultado y el TTL.
 */
object StalePolicy {

    /** Margen de gracia, en multiplos del TTL de la fuente. */
    const val MAX_STALE_FACTOR = 2.0

    /** true si el resultado es cache caducada y ya paso el margen de gracia. */
    fun tooOld(outcome: Outcome<*>?, nowMs: Long, ttlMs: Long): Boolean {
        val cached = outcome as? Outcome.Cached<*> ?: return false
        if (!cached.stale) return false
        val limit = (MAX_STALE_FACTOR * ttlMs.coerceAtLeast(0L)).toLong()
        return (nowMs - cached.fetchedAtMs) > limit
    }
}
