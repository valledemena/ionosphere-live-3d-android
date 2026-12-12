package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F7c-1: parseo puro de tablas de observador de JPL Horizons. Sin red.
 * Criterio: ultima fila valida, tolerancia a malformadas, nunca inventa
 * distancia y ningun resultado contiene NaN.
 */
class HorizonsParseTest {

    private val table = """
        ${'$'}${'$'}SOE
         2026-Oct-26 00:00  173.1000000000  1.2
         2026-Oct-27 00:00  173.2000000000  1.2
        ${'$'}${'$'}EOE
    """.trimIndent()

    @Test
    fun parsesLastValidRowBetweenMarkers() {
        val f = HorizonsParse.parseObserverTable(table, -31)
        assertTrue("valido", f.valid)
        assertEquals("probe etiquetado", -31, f.probe)
        assertEquals("ultima fila", 173.2, f.au, 1e-9)
        assertEquals("sello UTC", "2026-Oct-27 00:00", f.timeUtc)
    }

    @Test
    fun withoutMarkersScansWholeText() {
        val f = HorizonsParse.parseObserverTable(" 2026-Oct-26 00:00  100.5 0.0", -32)
        assertTrue(f.valid)
        assertEquals(100.5, f.au, 1e-9)
        assertEquals(-32, f.probe)
    }

    @Test
    fun malformedRowsAreIgnored() {
        val text = """
            basura sin fecha
             2026-Xxx-26 00:00 1.0
             2026-Oct-26 25:00 1.0
             2026-Oct-26 00:00 -5.0
             2026-Oct-26 00:00 1.0e99
             2026-Oct-26 12:34  99.5 0.0
        """.trimIndent()
        val f = HorizonsParse.parseObserverTable(text, -31)
        assertTrue("la unica fila buena gana", f.valid)
        assertEquals(99.5, f.au, 1e-9)
        assertEquals("2026-Oct-26 12:34", f.timeUtc)
    }

    @Test
    fun emptyOrGarbageIsInvalidAndNotNaNGarbage() {
        for (text in listOf("", "nada", "${'$'}${'$'}SOE\n${'$'}${'$'}EOE")) {
            val f = HorizonsParse.parseObserverTable(text, -31)
            assertFalse("invalido: '$text'", f.valid)
            assertEquals(0.0, f.au, 0.0)
            assertEquals("", f.timeUtc)
            assertTrue(f.au.isFinite())
        }
    }

    @Test
    fun formatsDistance() {
        assertEquals("173.4 AU", HorizonsParse.formatDistance(173.38))
        assertEquals("173.4 AU", HorizonsParse.formatDistance(173.4))
        assertEquals("0.0 AU", HorizonsParse.formatDistance(Double.NaN))
        assertEquals("0.0 AU", HorizonsParse.formatDistance(-5.0))
        assertEquals("10000000.0 AU", HorizonsParse.formatDistance(1e9))
    }
}
