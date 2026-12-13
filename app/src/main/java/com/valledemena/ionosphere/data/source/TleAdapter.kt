package com.valledemena.ionosphere.data.source

import com.valledemena.ionosphere.core.HostGate
import com.valledemena.ionosphere.core.SatelliteGeometry
import com.valledemena.ionosphere.core.SatelliteGeometry.Tle
import com.valledemena.ionosphere.data.net.HttpClient
import com.valledemena.ionosphere.data.net.NetCache
import com.valledemena.ionosphere.data.net.Outcome
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** CelesTrak NORAD visual group (TLE de 2 lineas por satelite). */
private const val URL_TLE = "https://celestrak.org/NORAD/elements/gp.php?GROUP=visual&FORMAT=tle"

/** TTL declarado de los elementos orbitales (paridad con el ritmo del resto de datos). */
private const val SATELLITES_TTL_MS = 6L * 60 * 60 * 1000L // 6 h

private const val CACHE_KEY = "satellites.tle"
private const val MAX_CACHED_AGE_MS = 7L * 24 * 60 * 60 * 1000  // 7 dias

private const val SOURCE = "CelesTrak visual TLE"

/**
 * Adaptador de elementos orbitales TLE desde CelesTrak (F6b).
 *
 * - Fetch de un solo GET al grupo `visual` de NORAD; cada satelite trae un
 *   triple `(nombre, line1, line2)` en texto plano.
 * - Parseo con [SatelliteGeometry.parseTle] gateado por
 *   [SatelliteGeometry.checksumOk]: cualquier linea con checksum invalido o
 *   par no parseable se descarta (nunca se inventa un satelite).
 * - Cache [NetCache] con TTL declarado [SATELLITES_TTL_MS]: si hay cache fresco
 *   se responde [Outcome.Cached] sin tocar la red; si el fetch falla o queda
 *   vacio se degrada a cache stale o [Outcome.Failed]. Nunca datos inventados.
 * - Almacenado como JSON (espejo serializable de [Tle]) para no depender de
 *   anotar el modelo puro de otra sesion.
 */
class TleAdapter(
    private val http: HttpClient,
    private val cache: NetCache? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    // Puerta de host pura (F10 ronda 2): backoff exponencial 429/5xx y
    // base persistente 403/404; en memoria (se pierde al cerrar, declarado).
    private val hostGate = HostGate()

    suspend fun fetch(): Outcome<List<Tle>> {
        val now = clock()
        val cached = loadCached(now)
        // Cache fresco: se responde sin red.
        cached?.let { if (!it.stale) return Outcome.Cached(it.tles, it.source, it.fetchedAtMs, false) }

        // Puerta de host: tras un fallo no se reintenta hasta el backoff.
        if (!hostGate.canFetch(now)) {
            return if (cached != null) {
                Outcome.Cached(cached.tles, cached.source, cached.fetchedAtMs, true)
            } else {
                Outcome.Failed(IllegalStateException("CelesTrak en backoff"))
            }
        }
        val resp = runCatching { http.get(URL_TLE) }
        val httpResult = resp.getOrNull()
        val body = httpResult?.let { if (it.ok) it.body else null }
        // La puerta clasifica el codigo HTTP (200/3xx resetea, 429/5xx crece,
        // 403/404 base). Sin respuesta HTTP (excepcion) no cambia el estado.
        if (httpResult != null) hostGate.onResult(httpResult.code, now)

        if (body != null) {
            val parsed = parseTles(body)
            if (parsed.isNotEmpty()) {
                val source = SOURCE
                cache?.store(
                    CACHE_KEY,
                    source,
                    json.encodeToString(
                        TleCache.serializer(),
                        TleCache(parsed.map { TleCacheRow(it.name, it.line1, it.line2) }),
                    ),
                    now,
                )
                return Outcome.Live(parsed, source, now)
            }
        }

        // Sin datos frescos: degradacion honesta.
        // Un cache mas viejo que MAX_CACHED_AGE_MS no se sirve: TLE caducado
        // = orbita erronea (antes se servia para siempre como stale).
        if (cached != null && now - cached.fetchedAtMs <= MAX_CACHED_AGE_MS)
            return Outcome.Cached(cached.tles, cached.source, cached.fetchedAtMs, true)
        val cause = resp.exceptionOrNull() ?: NullPointerException("CelesTrak body vacio o no-200")
        return Outcome.Failed(cause)
    }

    private suspend fun loadCached(now: Long): CachedTles? {
        val hit = cache?.load(CACHE_KEY) ?: return null
        val rows = runCatching {
            json.decodeFromString(TleCache.serializer(), hit.rawJson).rows
        }.getOrNull()
        if (rows == null || rows.isEmpty()) return null
        val tles = rows.mapNotNull { r ->
            // El cache es fiable por construccion (se guardo parseado), pero se
            // re-valida por seguridad.
            SatelliteGeometry.parseTle(r.name, r.line1, r.line2)
        }
        if (tles.isEmpty()) return null
        return CachedTles(tles, hit.source, hit.fetchedAtMs, (now - hit.fetchedAtMs) >= SATELLITES_TTL_MS)
    }

    /** Recorre las lineas del cuerpo TLE en triples `(nombre, line1, line2)`. */
    private fun parseTles(body: String): List<Tle> {
        val lines = body.lines().map { it.trim() }
        val out = mutableListOf<Tle>()
        var pendingName: String? = null
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            when {
                line.startsWith("1 ") -> {
                    val line1 = line
                    val line2 = if (i + 1 < lines.size) lines[i + 1] else ""
                    if (line2.startsWith("2 ") &&
                        SatelliteGeometry.checksumOk(line1) &&
                        SatelliteGeometry.checksumOk(line2)
                    ) {
                        SatelliteGeometry.parseTle(pendingName, line1, line2)?.let { out.add(it) }
                    }
                    i += 2
                    pendingName = null
                }
                line.startsWith("2 ") -> { /* linea 2 huerfana: se ignora */ }
                else -> pendingName = line
            }
            i += 1
        }
        return out
    }

    private data class CachedTles(
        val tles: List<Tle>,
        val source: String,
        val fetchedAtMs: Long,
        val stale: Boolean,
    )

    @Serializable
    private data class TleCacheRow(val name: String?, val line1: String, val line2: String)

    @Serializable
    private data class TleCache(val rows: List<TleCacheRow>)
}