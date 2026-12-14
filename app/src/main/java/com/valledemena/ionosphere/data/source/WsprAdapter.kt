package com.valledemena.ionosphere.data.source

import com.valledemena.ionosphere.core.HostGate
import com.valledemena.ionosphere.core.WsprArcGeometry
import com.valledemena.ionosphere.core.WsprArcGeometry.Spot
import com.valledemena.ionosphere.data.net.HttpClient
import com.valledemena.ionosphere.data.net.NetCache
import com.valledemena.ionosphere.data.net.Outcome
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val URL_WSPR = "http://wsprnet.org/olddb?mode=html&band=all"
private const val WSPR_TTL_MS = 10 * 60 * 1000L   // 10 min (paridad desktop kSpotTtlSec)
private const val SPOT_CAP = 40                    // techo de spots/arcos (paridad kSpotCap)
private const val FUTURE_SLACK_MS = 5 * 60 * 1000L // tolerancia a relojes adelantados
private const val CELL_COUNT = 14
private const val CACHE_KEY = "wspr.arcs"
private const val SOURCE = "WSPRnet olddb HTML"

/**
 * Adaptador de spots WSPR desde WSPRnet (F6c).
 *
 * - Un solo GET a la tabla HTML de `olddb` (misma fuente que el desktop);
 *   OkHttp sigue el 302 a www.wsprnet.org automaticamente.
 * - MUY tolerante a HTML malformado: se descartan filas sin 14 celdas, fechas
 *   o grids ilegibles, frecuencias fuera de banda y spots caducados. Nunca se
 *   inventa un spot.
 * - **Edad decidida aqui**: el adaptador calcula `ageSec = (now - timeUtc)/1000`
 *   por spot (clamp a >= 0), y el consumidor solo filtra por edad. Se documenta
 *   para que IMPLEMENTADOR no re-calcule.
 * - Cache [NetCache] con TTL declarado [WSPR_TTL_MS]; cache fresco ->
 *   [Outcome.Cached] sin red; sin red/cache -> [Outcome.Failed]. Nunca datos
 *   sinteticos.
 */
class WsprAdapter(
    private val http: HttpClient,
    private val cache: NetCache? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    // Puerta de host pura (F10 ronda 2): backoff exponencial 429/5xx y base
    // persistente 403/404 sobre wsprnet; en memoria (se pierde al cerrar).
    private val hostGate = HostGate()

    suspend fun fetch(): Outcome<List<Spot>> {
        val now = clock()
        val cached = loadCached(now)
        cached?.let { if (!it.stale) return Outcome.Cached(it.spots, it.source, it.fetchedAtMs, false) }

        // Puerta de host: tras un fallo no se reintenta hasta el backoff.
        if (!hostGate.canFetch(now)) {
            return if (cached != null) {
                Outcome.Cached(cached.spots, cached.source, cached.fetchedAtMs, true)
            } else {
                Outcome.Failed(IllegalStateException("WSPRnet en backoff"))
            }
        }

        val resp = runCatching { http.get(URL_WSPR) }
        val httpResult = resp.getOrNull()
        val body = httpResult?.let { if (it.ok) it.body else null }
        // La puerta clasifica el codigo HTTP (200/3xx resetea, 429/5xx crece,
        // 403/404 base). Sin respuesta HTTP no cambia el estado.
        if (httpResult != null) hostGate.onResult(httpResult.code, now)

        if (body != null) {
            val parsed = parseTable(body, now)
            if (parsed.isNotEmpty()) {
                val source = SOURCE
                cache?.store(
                    CACHE_KEY,
                    source,
                    json.encodeToString(
                        WsprCache.serializer(),
                        WsprCache(parsed.map { SpotCacheRow(it.txLat, it.txLon, it.rxLat, it.rxLon, it.freqMHz, it.ageSec) }),
                    ),
                    now,
                )
                return Outcome.Live(parsed, source, now)
            }
        }

        if (cached != null) return Outcome.Cached(cached.spots, cached.source, cached.fetchedAtMs, true)
        val cause = resp.exceptionOrNull() ?: NullPointerException("WSPR body vacio o no-200")
        return Outcome.Failed(cause)
    }

    private suspend fun loadCached(now: Long): CachedSpots? {
        val hit = cache?.load(CACHE_KEY) ?: return null
        val rows = runCatching { json.decodeFromString(WsprCache.serializer(), hit.rawJson).spots }.getOrNull()
        if (rows == null || rows.isEmpty()) return null
        val spots = rows.mapNotNull { r ->
            if (!r.txLat.isFinite() || !r.txLon.isFinite() ||
                !r.rxLat.isFinite() || !r.rxLon.isFinite() ||
                !r.freqMHz.isFinite() || !r.ageSec.isFinite()
            ) null
            else {
                // La edad guardada era la del momento del parseo: se reconstruye
                // el instante absoluto del spot y se recalcula contra `now`
                // (antes un spot cacheado hacia horas volvia con alfa fresco).
                val spotUtcMs = hit.fetchedAtMs - (r.ageSec * 1000.0).toLong()
                val ageSec = ((now - spotUtcMs) / 1000.0).coerceAtLeast(0.0)
                if (ageSec > WSPR_TTL_MS / 1000.0) null
                else Spot(r.txLat, r.txLon, r.rxLat, r.rxLon, r.freqMHz, ageSec)
            }
        }
        if (spots.isEmpty()) return null
        return CachedSpots(spots, hit.source, hit.fetchedAtMs, (now - hit.fetchedAtMs) >= WSPR_TTL_MS)
    }

    /**
     * Parsea la tabla HTML de WSPRnet, tolerante a filas malformadas. Devuelve
     * los spots frescos (edad <= TTL, no en el futuro) hasta [SPOT_CAP].
     */
    private fun parseTable(html: String, nowMs: Long): List<Spot> {
        val out = mutableListOf<Spot>()
        var pos = 0
        while (out.size < SPOT_CAP) {
            val rowStart = findIgnoreCase(html, "<tr", pos) ?: break
            val rowEnd = findIgnoreCase(html, "</tr>", rowStart)
            val row = if (rowEnd == null) html.substring(rowStart) else html.substring(rowStart, rowEnd)
            pos = if (rowEnd == null) html.length else rowEnd + 5

            val cells = parseCells(row)
            if (cells.size < CELL_COUNT) continue

            val timeUtcMs = parseDateUtcMs(cells[0]) ?: continue
            val ageMs = nowMs - timeUtcMs
            if (ageMs > WSPR_TTL_MS) continue        // caducado
            if (timeUtcMs > nowMs + FUTURE_SLACK_MS) continue // futuro imposible

            val freq = cells.getOrNull(2)?.toDoubleOrNull() ?: continue
            if (!(freq > 0.0)) continue

            val txG = cells.getOrNull(5) ?: ""
            val rxG = cells.getOrNull(9) ?: ""
            val tx = maidenheadToLatLon(txG) ?: continue
            val rx = maidenheadToLatLon(rxG) ?: continue

            val ageSec = (ageMs.coerceAtLeast(0L)) / 1000.0
            out.add(Spot(tx.first, tx.second, rx.first, rx.second, freq, ageSec))
        }
        return out
    }

    /** Celdas `<td>`/`<th>` de una fila, ya limpias de tags/entidades. */
    private fun parseCells(row: String): List<String> {
        val cells = mutableListOf<String>()
        var cur = 0
        while (cells.size < CELL_COUNT) {
            val td = findIgnoreCase(row, "<td", cur)
            val th = findIgnoreCase(row, "<th", cur)
            val open = when {
                td == null && th == null -> break
                td == null -> th!!
                th == null -> td!!
                td < th -> td
                else -> th
            }
            val gt = row.indexOf('>', open + 2)
            if (gt < 0) break
            val close = findIgnoreCase(row, "</t", gt + 1) ?: break
            cells.add(stripTags(row.substring(gt + 1, close)))
            cur = close + 1
        }
        return cells
    }

    /**
     * "YYYY-MM-DD HH:MM" UTC (o separador 'T'/'t') -> epoch ms; null si no
     * encaja el formato. Solo fecha publica sin segundos (como el desktop).
     */
    private fun parseDateUtcMs(s: String): Long? {
        val t = s.trim()
        if (t.length < 16) return null
        val sep1 = (t[4] == '-') && (t[7] == '-') && (t[13] == ':')
        val sep3 = (t[10] == ' ' || t[10] == 'T')
        if (!sep1 || !sep3) return null
        val y = t.substring(0, 4).toIntOrNull() ?: return null
        val mo = t.substring(5, 7).toIntOrNull() ?: return null
        val d = t.substring(8, 10).toIntOrNull() ?: return null
        val h = t.substring(11, 13).toIntOrNull() ?: return null
        val mi = t.substring(14, 16).toIntOrNull() ?: return null
        if (mo !in 1..12 || d !in 1..31 || h !in 0..23 || mi !in 0..59) return null
        val sec = daysFromCivil(y, mo, d) * 86400L + h * 3600L + mi * 60L
        return sec * 1000L
    }

    /** Maidenhead (4 o 6 chars) -> Pair(lat, lon); null si ilegal. */
    private fun maidenheadToLatLon(raw: String): Pair<Double, Double>? {
        val g = raw.filter { !it.isWhitespace() }.uppercase()
        if (g.length != 4 && g.length != 6) return null
        if (g[0] < 'A' || g[0] > 'R' || g[1] < 'A' || g[1] > 'R') return null
        if (g[2] < '0' || g[2] > '9' || g[3] < '0' || g[3] > '9') return null
        if (g.length == 6 && (g[4] < 'A' || g[4] > 'X' || g[5] < 'A' || g[5] > 'X')) return null
        val lonB = (g[0] - 'A') * 20.0 - 180.0 + (g[2] - '0') * 2.0
        val latB = (g[1] - 'A') * 10.0 - 90.0 + (g[3] - '0') * 1.0
        return if (g.length == 6) {
            val lat = latB + ((g[5] - 'A') + 0.5) / 24.0
            val lon = lonB + ((g[4] - 'A') + 0.5) / 12.0
            lat to lon
        } else {
            (latB + 0.5) to (lonB + 1.0)
        }
    }

    private fun daysFromCivil(y0: Int, m: Int, d: Int): Long {
        var y = y0
        y -= if (m <= 2) 1 else 0
        val era = (if (y >= 0) y else y - 399) / 400L
        val yoe = y - era * 400
        val doy = (153L * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    private fun stripTags(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '<') {
                val gt = s.indexOf('>', i + 1)
                if (gt < 0) break
                i = gt
            } else {
                sb.append(c)
            }
            i++
        }
        return sb.toString().replace("&nbsp;", " ").trim()
    }

    private fun findIgnoreCase(hay: String, needle: String, from: Int): Int? {
        if (needle.isEmpty() || from > hay.length - needle.length) return null
        val lower = hay.lowercase()
        return lower.indexOf(needle.lowercase(), from).takeIf { it >= 0 }
    }

    private data class CachedSpots(
        val spots: List<Spot>,
        val source: String,
        val fetchedAtMs: Long,
        val stale: Boolean,
    )

    @Serializable
    private data class SpotCacheRow(
        val txLat: Double, val txLon: Double,
        val rxLat: Double, val rxLon: Double,
        val freqMHz: Double, val ageSec: Double,
    )

    @Serializable
    private data class WsprCache(val spots: List<SpotCacheRow>)
}