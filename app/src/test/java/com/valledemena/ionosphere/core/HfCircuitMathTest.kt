package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F9: matematica pura del circuito HF completo (sin GL). Criterio: IDW de
 * gran circulo con descarte de stale, muestreo por salto, tabla de bandas y
 * reglas de estado (LUF antes que MUF/Es) con su matriz completa.
 */
class HfCircuitMathTest {

    private fun station(
        lat: Double,
        lon: Double,
        foF2: Double = 6.0,
        hmF2: Double = 300.0,
        stale: Boolean = false,
    ) = HfCircuitMath.Station(lat, lon, foF2, hmF2, stale)

    // ---- sampleAt ----

    @Test
    fun sampleAtWithoutStationsIsDeclaredFallback() {
        val s = HfCircuitMath.sampleAt(emptyList(), 0.0, 0.0)
        assertEquals(0.0, s.foF2MHz, 0.0)
        assertEquals(0.0, s.hmF2MHz, 0.0)
        assertTrue("sin estaciones => fallback", s.usedFallback)
    }

    @Test
    fun sampleAtSingleStationNearPointWins() {
        val s = HfCircuitMath.sampleAt(listOf(station(0.0, 0.0, foF2 = 6.0, hmF2 = 280.0)), 0.5, 0.5)
        assertFalse("dato local", s.usedFallback)
        // Peso local 1/(d^2+0.5) domina al fondo 0.004.
        assertTrue("foF2 cerca de la estacion: ${s.foF2MHz}", kotlin.math.abs(s.foF2MHz - 6.0) < 0.05)
        assertTrue("hmF2 cerca de la estacion: ${s.hmF2MHz}", kotlin.math.abs(s.hmF2MHz - 280.0) < 5.0)
    }

    @Test
    fun sampleAtIsWeightedByDistance() {
        val near = station(0.0, 0.0, foF2 = 4.0)
        val far = station(40.0, 0.0, foF2 = 12.0)
        val atNear = HfCircuitMath.sampleAt(listOf(near, far), 0.0, 0.0)
        val atFar = HfCircuitMath.sampleAt(listOf(near, far), 40.0, 0.0)
        assertTrue("cerca de la de 4 MHz: ${atNear.foF2MHz}", atNear.foF2MHz < 6.0)
        assertTrue("cerca de la de 12 MHz: ${atFar.foF2MHz}", atFar.foF2MHz > 10.0)
    }

    @Test
    fun sampleAtDiscardsStaleStations() {
        val s = HfCircuitMath.sampleAt(listOf(station(0.0, 0.0, stale = true)), 0.0, 0.0)
        assertTrue("stale descartada => fallback", s.usedFallback)
        assertEquals(0.0, s.foF2MHz, 0.0)
    }

    @Test
    fun sampleAtOutsideRadiusUsesBackgroundOnly() {
        // Estacion a 90 grados: fuera del radio de 50 => solo fondo.
        val s = HfCircuitMath.sampleAt(listOf(station(0.0, 0.0, foF2 = 6.0)), 0.0, 90.0)
        assertTrue("fuera de radio => fallback", s.usedFallback)
        assertEquals("fondo = mediana 6.0", 6.0, s.foF2MHz, 1e-6)
    }

    @Test
    fun sampleAtPolesAreFinite() {
        for ((lat, lon) in listOf(90.0 to 0.0, -90.0 to 0.0, 89.999 to 123.4, -89.999 to -45.0)) {
            val s = HfCircuitMath.sampleAt(
                listOf(station(90.0, 0.0, foF2 = 5.0), station(-90.0, 0.0, foF2 = 7.0)),
                lat, lon,
            )
            assertTrue("finito en polo ($lat): ${s.foF2MHz}", s.foF2MHz.isFinite())
            assertTrue("no negativo", s.foF2MHz >= 0.0)
        }
    }

    @Test
    fun sampleAtGarbageIsSafe() {
        val s = HfCircuitMath.sampleAt(
            listOf(
                station(Double.NaN, 0.0),
                station(0.0, Double.NaN),
                station(0.0, 0.0, foF2 = Double.NaN, hmF2 = Double.POSITIVE_INFINITY),
            ),
            Double.NaN, 10.0,
        )
        assertTrue(s.foF2MHz.isFinite() && s.hmF2MHz.isFinite())
        assertTrue("punto no finito => fallback", s.usedFallback)
    }

    // ---- hopSamples ----

    @Test
    fun hopSamplesCountAndFractions() {
        val st = listOf(station(0.0, 0.0, foF2 = 6.0), station(60.0, 0.0, foF2 = 8.0))
        val one = HfCircuitMath.hopSamples(st, 0.0, 0.0, 60.0, 0.0, 1)
        assertEquals(1, one.size)
        assertEquals("1 salto -> reflexion en el punto medio",
            7.0, one[0].foF2MHz, 1.0)
        val three = HfCircuitMath.hopSamples(st, 0.0, 0.0, 60.0, 0.0, 3)
        assertEquals(3, three.size)
        // Fracciones (k+0.5)/3: las muestras nunca caen exactamente en los extremos.
        for (s in three) assertFalse("hay estaciones", s.usedFallback)
    }

    @Test
    fun hopSamplesWithoutStationsAreAllFallback() {
        val hs = HfCircuitMath.hopSamples(emptyList(), 10.0, 20.0, -30.0, 40.0, 4)
        assertEquals(4, hs.size)
        for (h in hs) {
            assertTrue(h.usedFallback)
            assertEquals(0.0, h.foF2MHz, 0.0)
            assertEquals(0.0, h.hmF2MHz, 0.0)
        }
    }

    @Test
    fun hopSamplesClampAndInvalidCoordinates() {
        assertEquals(1, HfCircuitMath.hopSamples(emptyList(), 0.0, 0.0, 0.0, 10.0, 0).size)
        assertEquals(64, HfCircuitMath.hopSamples(emptyList(), 0.0, 0.0, 0.0, 10.0, 10_000).size)
        assertTrue(HfCircuitMath.hopSamples(emptyList(), Double.NaN, 0.0, 0.0, 10.0, 3).isEmpty())
    }

    // ---- bandState ----

    @Test
    fun bandStateTruthTable() {
        val closed = HfCircuitMath.BandState.CLOSED
        val open = HfCircuitMath.BandState.OPEN
        val marginal = HfCircuitMath.BandState.MARGINAL
        // LUF manda antes que todo.
        assertEquals(closed, HfCircuitMath.bandState(5.0, lufMHz = 7.0, fotMHz = 10.0, mufMHz = 12.0))
        // FOT abierto (limite inclusivo).
        assertEquals(open, HfCircuitMath.bandState(9.0, 7.0, 10.0, 12.0))
        assertEquals(open, HfCircuitMath.bandState(10.0, 7.0, 10.0, 12.0))
        // Entre FOT y MUF: marginal.
        assertEquals(marginal, HfCircuitMath.bandState(11.0, 7.0, 10.0, 12.0))
        assertEquals(marginal, HfCircuitMath.bandState(12.0, 7.0, 10.0, 12.0))
        // Por encima de MUF y sin Es: cerrado.
        assertEquals(closed, HfCircuitMath.bandState(13.0, 7.0, 10.0, 12.0))
        // Es abre marginal por encima de MUF.
        assertEquals(marginal, HfCircuitMath.bandState(14.0, 7.0, 10.0, 12.0, esLimitMHz = 15.0))
        // Es no salva el gate de LUF.
        assertEquals(closed, HfCircuitMath.bandState(6.0, 7.0, 10.0, 12.0, esLimitMHz = 15.0))
        // Frecuencia no finita => cerrado.
        assertEquals(closed, HfCircuitMath.bandState(Double.NaN, 0.0, 10.0, 12.0))
    }

    // ---- bands y matriz ----

    @Test
    fun bandTableMatchesDesktopNamesAndFrequencies() {
        val m = HfCircuitMath.bands.associate { it.name to it.freqMHz }
        assertEquals(10, HfCircuitMath.bands.size)
        assertEquals(1.8, m.getValue("160m"), 0.0)
        assertEquals(3.5, m.getValue("80m"), 0.0)
        assertEquals(5.3, m.getValue("60m"), 0.0)
        assertEquals(7.0, m.getValue("40m"), 0.0)
        assertEquals(10.1, m.getValue("30m"), 0.0)
        assertEquals(14.0, m.getValue("20m"), 0.0)
        assertEquals(18.1, m.getValue("17m"), 0.0)
        assertEquals(21.0, m.getValue("15m"), 0.0)
        assertEquals(24.9, m.getValue("12m"), 0.0)
        assertEquals(28.0, m.getValue("10m"), 0.0)
    }

    @Test
    fun bandMatrixIsCompleteAndConsistent() {
        val luf = 5.0
        val muf = 20.0
        val es = 25.0
        val m = HfCircuitMath.bandMatrix(luf, muf, es)
        assertEquals("una fila por banda", HfCircuitMath.bands.size, m.size)
        assertEquals(HfCircuitMath.bands.map { it.name }, m.map { it.first.name })
        val fot = 0.85 * muf
        for ((band, state) in m) {
            assertEquals(
                "coherente con bandState ${band.name}",
                HfCircuitMath.bandState(band.freqMHz, luf, fot, muf, es),
                state,
            )
        }
        // 160m/80m por debajo de LUF => cerradas; 20m (14) <= FOT (17) => abierta;
        // 17m (18.1) entre FOT y MUF => marginal; 10m (28) <= Es (25)? no => cerrada.
        assertEquals(HfCircuitMath.BandState.CLOSED, m.first { it.first.name == "160m" }.second)
        assertEquals(HfCircuitMath.BandState.OPEN, m.first { it.first.name == "20m" }.second)
        assertEquals(HfCircuitMath.BandState.MARGINAL, m.first { it.first.name == "17m" }.second)
        assertEquals(HfCircuitMath.BandState.CLOSED, m.first { it.first.name == "10m" }.second)
    }

    @Test
    fun bandMatrixWithoutMufClosesEverythingButRespectsLuf() {
        val m = HfCircuitMath.bandMatrix(0.0, 0.0)
        assertEquals(10, m.size)
        for ((b, s) in m) {
            assertEquals("sin MUF y sin LUF: cerrada ${b.name}", HfCircuitMath.BandState.CLOSED, s)
        }
        // Con LUF 0 y MUF 0 no hay abiertas; la no finita se sanea a 0.
        val nan = HfCircuitMath.bandMatrix(Double.NaN, Double.NaN, Double.NaN)
        for ((_, s) in nan) assertEquals(HfCircuitMath.BandState.CLOSED, s)
    }

    @Test
    fun bandMatrixEsExtendsMarginal() {
        val sinEs = HfCircuitMath.bandMatrix(0.0, 10.0, 0.0)
        val conEs = HfCircuitMath.bandMatrix(0.0, 10.0, 30.0)
        val closedSin = sinEs.count { it.second == HfCircuitMath.BandState.CLOSED }
        val closedCon = conEs.count { it.second == HfCircuitMath.BandState.CLOSED }
        assertTrue("Es abre bandas ($closedSin -> $closedCon)", closedCon < closedSin)
    }
}
