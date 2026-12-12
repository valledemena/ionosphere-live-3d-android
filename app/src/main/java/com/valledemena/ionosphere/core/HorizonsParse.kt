package com.valledemena.ionosphere.core

import kotlin.math.roundToLong

/**
 * Parseo puro de tablas del observador de JPL Horizons (paridad F7c).
 *
 * Sin imports de Android ni de OpenGL: solo la stdlib de Kotlin. Porta lo
 * declarado de `src/Data/VoyagerAdapter.cpp/.h` del desktop:
 *
 * - Se localiza la tabla entre las marcas `$$SOE` y `$$EOE` (si no estan, se
 *   tolera escaneando todo el texto como el desktop).
 * - Una fila valida tiene la forma `YYYY-Mon-DD HH:MM  <au>  <deldot> ...`
 *   (fecha al inicio tras espacios, hora UTC, columna 1 = rango en AU).
 * - Se toma la ULTIMA fila valida; lineas malformadas se ignoran.
 * - Sin filas validas => `Fix(probe, 0.0, "", false)` (nunca se inventa).
 *
 * Diferencia declarada: el desktop aplica la banda geocentrica de Voyager
 * (100, 200) AU al elegir fila; aqui [parseObserverTable] es generica (probe
 * arbitrario) y solo exige que el rango sea finito y positivo.
 *
 * Garantias: ningun resultado contiene NaN.
 */
object HorizonsParse {

    /**
     * Fila elegida de la tabla. [timeUtc] es el sello de la fila en el formato
     * de Horizons normalizado, p. ej. `2026-Oct-27 00:00` (UTC).
     */
    data class Fix(val probe: Int, val au: Double, val timeUtc: String, val valid: Boolean)

    private val MONTH_NAMES = arrayOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
    )
    private const val AU_MAX = 1.0e7

    /**
     * Parsea la tabla del observador en [text] y devuelve la ultima fila
     * valida etiquetada con [probe]. Texto vacio o sin filas validas =>
     * `Fix(probe, 0.0, "", false)`.
     */
    fun parseObserverTable(text: String, probe: Int): Fix {
        if (text.isEmpty()) return Fix(probe, 0.0, "", false)
        val lines = text.split('\n')
        var start = 0
        var end = lines.size
        val soe = lines.indexOfFirst { it.contains("\$\$SOE") }
        if (soe >= 0) {
            start = soe + 1
            var eoe = -1
            for (i in start until lines.size) {
                if (lines[i].contains("\$\$EOE")) {
                    eoe = i
                    break
                }
            }
            if (eoe >= 0) end = eoe
        }
        var best: Fix? = null
        for (i in start until end) {
            val f = parseRow(lines[i], probe)
            if (f != null) best = f
        }
        return best ?: Fix(probe, 0.0, "", false)
    }

    /**
     * Formatea una distancia en AU con un decimal, p. ej. `173.4 AU`.
     * No finita o negativa => `0.0 AU` declarado; acotada a 1e7 AU.
     */
    fun formatDistance(au: Double): String {
        val v = if (au.isFinite()) au.coerceIn(0.0, AU_MAX) else 0.0
        val tenths = (v * 10.0).roundToLong()
        return "${tenths / 10}.${tenths % 10} AU"
    }

    // ---- Helpers privados ----

    /** Parsea una fila `YYYY-Mon-DD HH:MM  <au> ...`; null si no encaja. */
    private fun parseRow(line: String, probe: Int): Fix? {
        val n = line.length
        var i = 0
        while (i < n && isSpaceCh(line[i])) i++
        if (i + 11 > n) return null
        var year = 0
        for (k in 0 until 4) {
            val c = line[i + k]
            if (c !in '0'..'9') return null
            year = year * 10 + (c - '0')
        }
        if (line[i + 4] != '-') return null
        val month1 = monthFromName(line, i + 5) ?: return null
        if (line[i + 8] != '-') return null
        val d1 = line[i + 9]
        val d2 = line[i + 10]
        if (d1 !in '0'..'9' || d2 !in '0'..'9') return null
        val day = (d1 - '0') * 10 + (d2 - '0')

        var p = i + 11
        while (p < n && isSpaceCh(line[p])) p++
        if (p + 5 > n) return null
        if (line[p] !in '0'..'9' || line[p + 1] !in '0'..'9' || line[p + 2] != ':' ||
            line[p + 3] !in '0'..'9' || line[p + 4] !in '0'..'9'
        ) {
            return null
        }
        val hour = (line[p] - '0') * 10 + (line[p + 1] - '0')
        val minute = (line[p + 3] - '0') * 10 + (line[p + 4] - '0')
        p += 5
        if (p >= n || !isSpaceCh(line[p])) return null
        while (p < n && isSpaceCh(line[p])) p++
        if (p >= n) return null

        if (year < 1900 || year > 2200 || day < 1 || day > 31 || hour > 23 || minute > 59) {
            return null
        }

        // Columna 1 = rango en AU: token hasta el siguiente espacio.
        val tokStart = p
        while (p < n && !isSpaceCh(line[p])) p++
        val au = line.substring(tokStart, p).toDoubleOrNull() ?: return null
        if (!au.isFinite() || !(au > 0.0) || au > AU_MAX) return null

        val stamp = year.toString().padStart(4, '0') + "-" + MONTH_NAMES[month1 - 1] +
            "-" + day.toString().padStart(2, '0') +
            " " + hour.toString().padStart(2, '0') +
            ":" + minute.toString().padStart(2, '0')
        return Fix(probe, au, stamp, true)
    }

    /** "Oct"/"OCT"/"oct" -> 10 (1..12); exige exactamente 3 letras. */
    private fun monthFromName(line: String, at: Int): Int? {
        if (at + 3 > line.length) return null
        for (m in MONTH_NAMES.indices) {
            var eq = true
            for (k in 0 until 3) {
                if (line[at + k].lowercaseChar() != MONTH_NAMES[m][k].lowercaseChar()) {
                    eq = false
                    break
                }
            }
            if (eq) return m + 1
        }
        return null
    }

    private fun isSpaceCh(c: Char): Boolean =
        c == ' ' || c == '\t' || c == '\r' || c == '\u000B'
}
