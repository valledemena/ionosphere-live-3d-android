package com.valledemena.ionosphere.data.source

import com.valledemena.ionosphere.core.HorizonsParse
import com.valledemena.ionosphere.core.HostGate
import com.valledemena.ionosphere.core.HorizonsParse.Fix
import com.valledemena.ionosphere.data.net.HttpClient
import com.valledemena.ionosphere.data.net.NetCache
import com.valledemena.ionosphere.data.net.Outcome
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder

private const val HORIZONS_URL = "https://ssd.jpl.nasa.gov/api/horizons.api"

/** TTL declarado de las efemerides Voyager (paridad desktop kCacheTtlSec). */
private const val VOYAGER_TTL_MS = 6L * 60 * 60 * 1000L // 6 h

private const val CACHE_KEY = "voyager.fixes"
private const val SOURCE = "JPL Horizons (Voyager 1/2)"

/** Rangos geocentricos de las dos Voyager en AU (descarta cualquier otro cuerpo). */
private const val AU_MIN = 100.0
private const val AU_MAX = 200.0

/**
 * Adaptador de distancias Voyager 1/2 desde JPL Horizons (F7c-1).
 *
 * - Una peticion GET por sonda (`-31` Voyager 1, `-32` Voyager 2) a Horizons
 *   con ephem OBSERVER; OkHttp sigue redirecciones. `HttpClient` solo expone
 *   GET, y Horizons acepta los mismos parametros como query.
 * - Cada cuerpo se parsea con [HorizonsParse.parseObserverTable]; se descartan
 *   filas fuera de la banda (100, 200) AU o no validas. Nunca se inventa una
 *   distancia.
 * - Cache [NetCache] con TTL declarado [VOYAGER_TTL_MS]; cache fresco ->
 *   [Outcome.Cached]; sin red/cache -> [Outcome.Failed]. Honesto.
 */
class VoyagerAdapter(
    private val http: HttpClient,
    private val cache: NetCache? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    // Puerta de host pura (F10 ronda 2): backoff exponencial 429/5xx y base
    // persistente 403/404 sobre JPL Horizons; en memoria (se pierde al cerrar).
    private val hostGate = HostGate()

    /** Velocidad del viento solar km/s para fechar el rango (no usado exterior). */
    suspend fun fetch(): Outcome<List<Fix>> {
        val now = clock()
        val cached = loadCached(now)
        cached?.let { if (!it.stale) return Outcome.Cached(it.fixes, it.source, it.fetchedAtMs, false) }

        // Puerta de host: tras un fallo no se reintenta hasta el backoff.
        if (!hostGate.canFetch(now)) {
            return if (cached != null) {
                Outcome.Cached(cached.fixes, cached.source, cached.fetchedAtMs, true)
            } else {
                Outcome.Failed(IllegalStateException("Horizons en backoff"))
            }
        }

        val fixes = mutableListOf<Fix>()
        var anyFetch = false
        var anyOk = false
        val errors = mutableListOf<String>()
        for (probe in PROBES) {
            val resp = runCatching { http.get(horizonsUrl(probe.command)) }
            val httpResult = resp.getOrNull()
            // La puerta clasifica el codigo HTTP (200/3xx resetea, 429/5xx crece,
            // 403/404 base). Sin respuesta HTTP no cambia el estado.
            if (httpResult != null) hostGate.onResult(httpResult.code, now)
            val text = httpResult?.let { if (it.ok) it.body else null }
            if (resp.isFailure) errors.add("$probe.name: ${resp.exceptionOrNull()?.message}")
            if (text == null) continue
            anyFetch = true
            val fix = HorizonsParse.parseObserverTable(text, probe.id)
            if (fix.valid && fix.au in AU_MIN..AU_MAX) {
                fixes.add(fix)
                anyOk = true
            }
        }

        if (anyOk) {
            val source = SOURCE
            val out = fixes.sortedBy { it.probe }
            cache?.store(
                CACHE_KEY,
                source,
                json.encodeToString(FixesCache.serializer(), FixesCache(out.map {
                    FixRow(it.probe, it.au, it.timeUtc, it.valid)
                })),
                now,
            )
            return Outcome.Live(out, source, now)
        }

        if (cached != null) return Outcome.Cached(cached.fixes, cached.source, cached.fetchedAtMs, true)
        val cause = if (errors.isNotEmpty()) {
            java.io.IOException("Horizons: ${errors.joinToString("; ")}")
        } else {
            NullPointerException("Horizons body vacio o no-200")
        }
        return Outcome.Failed(cause)
    }

    private suspend fun loadCached(now: Long): CachedFixes? {
        val hit = cache?.load(CACHE_KEY) ?: return null
        val rows = runCatching { json.decodeFromString(FixesCache.serializer(), hit.rawJson).fixes }.getOrNull()
        if (rows == null || rows.isEmpty()) return null
        val fixes = rows.mapNotNull { r ->
            if (!r.au.isFinite() || r.au !in AU_MIN..AU_MAX) null
            else Fix(r.probe, r.au, r.timeUtc, r.valid)
        }
        if (fixes.isEmpty()) return null
        return CachedFixes(fixes, hit.source, hit.fetchedAtMs, (now - hit.fetchedAtMs) >= VOYAGER_TTL_MS)
    }

    private fun horizonsUrl(command: String): String {
        val q = StringBuilder()
        q.append("format=text")
        q.append("&COMMAND='").append(command).append("'")
        q.append("&OBJ_DATA='NO'&MAKE_EPHEM='YES'&EPHEM_TYPE='OBSERVER'&CENTER='500@399'")
        q.append("&START_TIME='").append(enc(startDate())).append("'")
        q.append("&STOP_TIME='").append(enc(stopDate())).append("'")
        q.append("&STEP_SIZE='1d'&QUANTITIES='20'")
        return "$HORIZONS_URL?$q"
    }

    private fun startDate(): String = currentUtcDay(-3)
    private fun stopDate(): String = currentUtcDay(+1)

    private fun currentUtcDay(daysOffset: Long): String {
        val ms = clock()
        // Fecha UTC del dia (offset en dias); calendario simple sin libreria.
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = ms
        cal.add(java.util.Calendar.DAY_OF_MONTH, daysOffset.toInt())
        return "%04d-%02d-%02d".format(
            cal.get(java.util.Calendar.YEAR),
            cal.get(java.util.Calendar.MONTH) + 1,
            cal.get(java.util.Calendar.DAY_OF_MONTH),
        )
    }

    private fun enc(s: String): String =
        URLEncoder.encode(s, Charsets.UTF_8.name())

    private data class CachedFixes(
        val fixes: List<Fix>,
        val source: String,
        val fetchedAtMs: Long,
        val stale: Boolean,
    )

    private data class Probe(val id: Int, val name: String, val command: String)

    private companion object {
        val PROBES = listOf(
            Probe(id = -31, name = "Voyager 1", command = "-31"),
            Probe(id = -32, name = "Voyager 2", command = "-32"),
        )
    }

    @Serializable
    private data class FixRow(val probe: Int, val au: Double, val timeUtc: String, val valid: Boolean)

    @Serializable
    private data class FixesCache(val fixes: List<FixRow>)
}