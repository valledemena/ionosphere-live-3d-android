package com.valledemena.ionosphere.data.source

import com.valledemena.ionosphere.data.net.HttpClient
import com.valledemena.ionosphere.data.net.HttpResult
import com.valledemena.ionosphere.data.net.InMemoryCache
import com.valledemena.ionosphere.data.net.Outcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * F6c: WsprAdapter (B4 review). Tabla HTML canned: parseo tolerante, descarte de
 * filas malformadas/caducadas, edad calculada en el adaptador y cache honesta.
 */
class WsprAdapterTest {

    private fun utcMs(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        LocalDateTime.of(y, mo, d, h, mi).toInstant(ZoneOffset.UTC).toEpochMilli()

    /** Fila con las 14 celdas que espera el parser: [0] fecha, [2] freq, [5] TX, [9] RX. */
    private fun row(
        date: String,
        freq: String,
        tx: String,
        rx: String,
        cells: Int = 14,
    ): String {
        val all = arrayOf(date, "x", freq, "x", "x", tx, "x", "x", "x", rx, "x", "x", "x", "x")
        val used = (0 until cells).map { all.getOrElse(it) { "x" } }
        return "<tr>" + used.joinToString("") { "<td>$it</td>" } + "</tr>"
    }

    private fun html(vararg rows: String) = "<table>" + rows.joinToString("") + "</table>"

    private fun httpOk(text: String) = object : HttpClient {
        override suspend fun get(url: String, timeoutMs: Int) = HttpResult(200, text)
    }

    private fun httpFail() = object : HttpClient {
        override suspend fun get(url: String, timeoutMs: Int) = HttpResult(503, null)
    }

    @Test
    fun parsesValidRowWithAge() = runBlocking {
        val now = utcMs(2026, 12, 12, 10, 5)
        val page = html(row("2026-12-12 10:00", "14.0971", "JO31AA", "CM87AA"))
        val r = WsprAdapter(httpOk(page)) { now }.fetch()
        assertTrue("esperaba Live, obtuve $r", r is Outcome.Live)
        val spots = (r as Outcome.Live).value
        assertEquals(1, spots.size)
        val s = spots[0]
        assertEquals(14.0971, s.freqMHz, 1e-6)
        assertEquals("edad = 5 min", 300.0, s.ageSec, 2.0)
        assertTrue("TX lat plausible: ${s.txLat}", s.txLat in 50.0..52.0)
        assertTrue("TX lon plausible: ${s.txLon}", s.txLon in 6.0..8.0)
        assertTrue("RX lat plausible: ${s.rxLat}", s.rxLat in 36.0..39.0)
    }

    @Test
    fun malformedAndExpiredRowsAreDiscarded() = runBlocking {
        val now = utcMs(2026, 12, 12, 10, 30)
        val page = html(
            row("2026-12-12 10:25", "14.0", "JO31AA", "CM87AA", cells = 13), // menos celdas
            row("2026-12-12 10:25", "14.0", "XX", "CM87AA"),                 // grid ilegal
            row("2026-12-12 09:00", "14.0", "JO31AA", "CM87AA"),             // caducado (>10 min)
            row("2026-12-12 11:30", "14.0", "JO31AA", "CM87AA"),             // futuro
            row("no-es-una-fecha", "14.0", "JO31AA", "CM87AA"),              // fecha ilegal
            row("2026-12-12 10:25", "-1.0", "JO31AA", "CM87AA"),             // freq invalida
        )
        val r = WsprAdapter(httpOk(page)) { now }.fetch()
        assertTrue("sin filas validas y sin cache => Failed, obtuve $r", r is Outcome.Failed)
    }

    @Test
    fun cacheFreshIsServedWithoutNetwork() = runBlocking {
        val cache = InMemoryCache()
        val now = utcMs(2026, 12, 12, 10, 0)
        val page = html(row("2026-12-12 09:58", "7.0", "JO31AA", "CM87AA"))
        assertTrue(WsprAdapter(httpOk(page), cache) { now }.fetch() is Outcome.Live)
        val r = WsprAdapter(httpFail(), cache) { now + 60_000L }.fetch()
        assertTrue("esperaba Cached, obtuve $r", r is Outcome.Cached)
        assertEquals(false, (r as Outcome.Cached).stale)
    }

    @Test
    fun cachedSpotAgeIsRecomputedAtReadTime() = runBlocking {
        // P1-1: la edad guardada era la del parseo; al leer cache debe
        // recalcularse contra ahora. Con TTL de cache == TTL de spot, un
        // Cached(stale) nunca puede traer spots vigentes: el caso real es
        // cache aun fresca con edad ya avanzada.
        val cache = InMemoryCache()
        val now = utcMs(2026, 12, 12, 10, 0)
        val page = html(row("2026-12-12 09:58", "7.0", "JO31AA", "CM87AA"))
        WsprAdapter(httpOk(page), cache) { now }.fetch()
        val r = WsprAdapter(httpFail(), cache) { now + 7 * 60_000L }.fetch()
        assertTrue("esperaba Cached, obtuve $r", r is Outcome.Cached)
        val c = r as Outcome.Cached
        assertEquals("aun fresca (< TTL)", false, c.stale)
        val age = c.value.first().ageSec
        assertTrue("edad recalculada ~540 s (no 120): $age", age in 530.0..550.0)
    }

    @Test
    fun expiredCachedSpotIsNotServed() = runBlocking {
        val cache = InMemoryCache()
        val now = utcMs(2026, 12, 12, 10, 0)
        val page = html(row("2026-12-12 09:58", "7.0", "JO31AA", "CM87AA"))
        WsprAdapter(httpOk(page), cache) { now }.fetch()
        // 11 min despues el spot tiene 13 min (> TTL): se descarta, no se dibuja.
        val r = WsprAdapter(httpFail(), cache) { now + 11 * 60_000L }.fetch()
        assertTrue("esperaba Failed, obtuve $r", r is Outcome.Failed)
    }
}
