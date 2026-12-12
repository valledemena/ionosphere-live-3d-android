package com.valledemena.ionosphere.data.source

import com.valledemena.ionosphere.data.net.HttpClient
import com.valledemena.ionosphere.data.net.HttpResult
import com.valledemena.ionosphere.data.net.InMemoryCache
import com.valledemena.ionosphere.data.net.Outcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F6b: TleAdapter (B4 review). TLE real de ISS, degradacion honesta y techo de
 * edad del cache (un TLE viejo es una orbita falsa).
 */
class TleAdapterTest {

    private val issLine1 =
        "1 25544U 98067A   26299.59614366  .00006146  00000-0  11933-3 0  9995"
    private val issLine2 =
        "2 25544  51.6336   9.8132 0006932 312.5452  47.4951 15.49065369592128"
    private val body = "ISS (ZARYA)\n$issLine1\n$issLine2\n"

    private fun httpOk(text: String) = object : HttpClient {
        override suspend fun get(url: String, timeoutMs: Int) = HttpResult(200, text)
    }

    private fun httpFail() = object : HttpClient {
        override suspend fun get(url: String, timeoutMs: Int) = HttpResult(503, null)
    }

    @Test
    fun parsesRealTleIntoLive() = runBlocking {
        val r = TleAdapter(httpOk(body)).fetch()
        assertTrue("esperaba Live, obtuve $r", r is Outcome.Live)
        val tles = (r as Outcome.Live).value
        assertEquals(1, tles.size)
        assertEquals("ISS (ZARYA)", tles[0].name)
    }

    @Test
    fun corruptedTleIsDiscarded() = runBlocking {
        // Checksum corrupto en line1: el par no debe publicarse.
        val bad = "ISS (ZARYA)\n" + issLine1.dropLast(1) + "0\n" + issLine2 + "\n"
        assertTrue(TleAdapter(httpOk(bad)).fetch() is Outcome.Failed)
    }

    @Test
    fun noNetworkNoCacheIsFailed() = runBlocking {
        assertTrue(TleAdapter(httpFail()).fetch() is Outcome.Failed)
    }

    @Test
    fun freshCacheIsServedWithoutNetwork() = runBlocking {
        val cache = InMemoryCache()
        val t0 = 1_000_000L
        assertTrue(TleAdapter(httpOk(body), cache) { t0 }.fetch() is Outcome.Live)
        val r = TleAdapter(httpFail(), cache) { t0 + 60_000L }.fetch()
        assertTrue("esperaba Cached, obtuve $r", r is Outcome.Cached)
        assertEquals(false, (r as Outcome.Cached).stale)
    }

    @Test
    fun staleCacheIsServedAsStale() = runBlocking {
        val cache = InMemoryCache()
        val t0 = 1_000_000L
        TleAdapter(httpOk(body), cache) { t0 }.fetch()
        // Pasado el TTL (6 h) pero dentro del techo (7 dias): stale servible.
        val r = TleAdapter(httpFail(), cache) { t0 + 7L * 60 * 60 * 1000 }.fetch()
        assertTrue("esperaba Cached, obtuve $r", r is Outcome.Cached)
        assertEquals(true, (r as Outcome.Cached).stale)
    }

    @Test
    fun tooOldCacheIsNotServed() = runBlocking {
        val cache = InMemoryCache()
        val t0 = 1_000_000L
        TleAdapter(httpOk(body), cache) { t0 }.fetch()
        // Mas de 7 dias: el TLE ya no es utilizable, se declara fallo.
        val r = TleAdapter(httpFail(), cache) { t0 + 8L * 24 * 60 * 60 * 1000 }.fetch()
        assertTrue("esperaba Failed, obtuve $r", r is Outcome.Failed)
    }
}
