package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** F10-D: retardo L1 -> Tierra. Criterio: valor L1 del desktop, x/v, default 400 km/s y edad acotada. */
class L1DelayTest {

    @Test
    fun l1DistanceIsTheDesktopValue() {
        assertEquals(1.5e6, L1Delay.L1_KM, 0.0)
    }

    @Test
    fun travelIsDistanceOverSpeed() {
        assertEquals(3750.0, L1Delay.travelSec(400.0), 1e-9)
        assertEquals(1500.0, L1Delay.travelSec(1000.0), 1e-9)
    }

    @Test
    fun invalidSpeedFallsToDeclaredDefault() {
        for (v in listOf(0.0, -5.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertEquals("v=$v -> 400 km/s", 3750.0, L1Delay.travelSec(v), 1e-9)
        }
    }

    @Test
    fun arrivalAddsTravelInMs() {
        assertEquals(3_750_000L, L1Delay.arrivalUtcMs(0L, 400.0))
        assertEquals(1_001_500_000L, L1Delay.arrivalUtcMs(1_000_000_000L, 1000.0))
        // Saturacion: sin overflow de Long.
        assertEquals(Long.MAX_VALUE, L1Delay.arrivalUtcMs(Long.MAX_VALUE - 1L, 400.0))
    }

    @Test
    fun ageAtEarthIsClampedToZero() {
        val obs = 1_000_000_000L
        val arrival = L1Delay.arrivalUtcMs(obs, 400.0)
        assertEquals(0.0, L1Delay.ageAtEarthSec(arrival, obs, 400.0), 1e-9)
        assertEquals(10.0, L1Delay.ageAtEarthSec(arrival + 10_000L, obs, 400.0), 1e-9)
        assertEquals("aun en transito -> 0", 0.0,
            L1Delay.ageAtEarthSec(obs + 1_000L, obs, 400.0), 0.0)
        // Velocidad invalida: mismo default, edad finita.
        assertEquals(0.0, L1Delay.ageAtEarthSec(arrival, obs, Double.NaN), 1e-9)
    }
}
