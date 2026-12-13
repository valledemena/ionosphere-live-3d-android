package com.valledemena.ionosphere.core

/**
 * Estado presentable de una capa/panel del HUD (paridad F8).
 *
 * Sin imports de Android ni de OpenGL: es un enum + funciones puras.
 * Resuelve un unico estado a partir de tres senales del llamante:
 * interruptor, existencia de dato y antiguedad.
 */
object LayerStatus {

    /** Estado presentable de la capa. */
    enum class State { OFF, NO_DATA, STALE, OK }

    /**
     * Estado a partir de las senales:
     * - `flagOn = false` -> [State.OFF] (manda sobre todo lo demas);
     * - encendida sin dato -> [State.NO_DATA] (`stale` no cambia nada);
     * - encendida con dato viejo -> [State.STALE];
     * - encendida con dato fresco -> [State.OK].
     */
    fun state(flagOn: Boolean, hasData: Boolean, stale: Boolean = false): State = when {
        !flagOn -> State.OFF
        !hasData -> State.NO_DATA
        stale -> State.STALE
        else -> State.OK
    }

    /**
     * Etiqueta corta del estado: "off", "sin datos", "stale" u "ok".
     * Con [detail] no vacio se anade el sufijo ` (detail)`.
     */
    fun label(s: State, detail: String = ""): String {
        val base = when (s) {
            State.OFF -> "off"
            State.NO_DATA -> "sin datos"
            State.STALE -> "stale"
            State.OK -> "ok"
        }
        return if (detail.isEmpty()) base else "$base ($detail)"
    }
}
