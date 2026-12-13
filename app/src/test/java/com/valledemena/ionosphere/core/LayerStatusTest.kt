package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * F8: estado presentable de una capa. Criterio: tabla de verdad completa
 * (8 combinaciones) y las cuatro etiquetas con y sin detalle.
 */
class LayerStatusTest {

    @Test
    fun stateTruthTable() {
        // flagOn = false manda: OFF en las 4 combinaciones.
        assertEquals(LayerStatus.State.OFF, LayerStatus.state(false, false, false))
        assertEquals(LayerStatus.State.OFF, LayerStatus.state(false, false, true))
        assertEquals(LayerStatus.State.OFF, LayerStatus.state(false, true, false))
        assertEquals(LayerStatus.State.OFF, LayerStatus.state(false, true, true))
        // Encendida sin dato: NO_DATA, stale no cambia nada.
        assertEquals(LayerStatus.State.NO_DATA, LayerStatus.state(true, false, false))
        assertEquals(LayerStatus.State.NO_DATA, LayerStatus.state(true, false, true))
        // Encendida con dato: STALE si viejo, OK si fresco.
        assertEquals(LayerStatus.State.STALE, LayerStatus.state(true, true, true))
        assertEquals(LayerStatus.State.OK, LayerStatus.state(true, true, false))
    }

    @Test
    fun staleDefaultsToFalse() {
        assertEquals(
            LayerStatus.state(true, true),
            LayerStatus.state(true, true, false),
        )
    }

    @Test
    fun labelsWithoutDetail() {
        assertEquals("off", LayerStatus.label(LayerStatus.State.OFF))
        assertEquals("sin datos", LayerStatus.label(LayerStatus.State.NO_DATA))
        assertEquals("stale", LayerStatus.label(LayerStatus.State.STALE))
        assertEquals("ok", LayerStatus.label(LayerStatus.State.OK))
        // Detalle vacio = sin sufijo.
        assertEquals("ok", LayerStatus.label(LayerStatus.State.OK, ""))
    }

    @Test
    fun labelsWithDetail() {
        assertEquals("ok (72x72)", LayerStatus.label(LayerStatus.State.OK, "72x72"))
        assertEquals("sin datos (HTTP 500)", LayerStatus.label(LayerStatus.State.NO_DATA, "HTTP 500"))
        assertEquals("stale (10 min)", LayerStatus.label(LayerStatus.State.STALE, "10 min"))
        assertEquals("off (flag)", LayerStatus.label(LayerStatus.State.OFF, "flag"))
    }

    @Test
    fun everyStateHasANonEmptyLabel() {
        for (s in LayerStatus.State.entries) {
            val l = LayerStatus.label(s)
            assertEquals("etiqueta no vacia para $s", true, l.isNotEmpty())
            assertEquals("sin parentesis sin detalle ($s)", false, l.contains('('))
        }
    }
}
