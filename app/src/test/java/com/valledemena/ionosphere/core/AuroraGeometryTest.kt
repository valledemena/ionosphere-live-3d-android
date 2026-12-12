package com.valledemena.ionosphere.core

import com.valledemena.ionosphere.data.model.AuroraCell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * F3: geometria pura de la aurora (sin GL). Era la unica geometria nueva sin
 * test JVM (P2 de la revision). Criterio: convenio lat/lon->vec3, altitud en km,
 * umbral >8, agregacion max en la rejilla y ausencia de NaN.
 */
class AuroraGeometryTest {

    private fun len(v: FloatArray, i: Int): Float =
        sqrt(v[i] * v[i] + v[i + 1] * v[i + 1] + v[i + 2] * v[i + 2])

    @Test
    fun latLonConvention() {
        val eq0 = AuroraGeometry.latLonToVec3(0f, 0f)
        assertEquals("lat0/lon0 => +x", 1f, eq0[0], 1e-6f)
        assertEquals(0f, eq0[1], 1e-6f)
        assertEquals(0f, eq0[2], 1e-6f)
        val north = AuroraGeometry.latLonToVec3(90f, 0f)
        assertEquals("polo norte => +y", 1f, north[1], 1e-6f)
        for (lat in listOf(-90f, -45f, 0f, 45f, 90f)) {
            for (lon in listOf(-180f, -90f, 0f, 90f, 180f)) {
                val v = AuroraGeometry.latLonToVec3(lat, lon)
                assertEquals("unitario ($lat,$lon)", 1f, len(v, 0), 1e-5f)
            }
        }
    }

    @Test
    fun altitudeInKmMapsToRadius() {
        assertEquals("0 km => 1 R_E", 1f, AuroraGeometry.radiusForAltitudeKm(0f), 0f)
        assertEquals("6371 km => 2 R_E", 2f,
            AuroraGeometry.radiusForAltitudeKm(AuroraGeometry.KM_PER_EARTH_RADIUS), 1e-5f)
        assertEquals("no finita => 1 R_E", 1f, AuroraGeometry.radiusForAltitudeKm(Float.NaN), 0f)
    }

    @Test
    fun cellCentres() {
        assertEquals(-177.5f, AuroraGeometry.cellLon(0, 72), 1e-4f)
        assertEquals(177.5f, AuroraGeometry.cellLon(71, 72), 1e-4f)
        assertEquals(-88.75f, AuroraGeometry.cellLat(0, 72), 1e-3f)
        assertEquals(88.75f, AuroraGeometry.cellLat(71, 72), 1e-3f)
    }

    @Test
    fun buildOvalThresholdsAndIsFinite() {
        val w = 72
        val h = 72
        val empty = FloatArray(w * h)
        assertEquals("sin celdas sobre umbral no hay ovalo", 0,
            AuroraGeometry.buildOval(empty, w, h, 100f).size)

        val values = FloatArray(w * h)
        values[0] = AuroraGeometry.THRESHOLD - 0.5f
        assertEquals("justo bajo el umbral no dibuja", 0,
            AuroraGeometry.buildOval(values, w, h, 100f).size)

        values[0] = 20f
        values[1] = 30f
        val oval = AuroraGeometry.buildOval(values, w, h, 100f)
        assertTrue("celdas sobre umbral dibujan", oval.isNotEmpty())
        assertEquals("pos(3)+col(3)", 0, oval.size % AuroraGeometry.FLOATS_PER_VERTEX)
        assertEquals("GL_LINES: segmentos completos", 0, oval.size % AuroraGeometry.FLOATS_PER_SEGMENT)
        val expected = 1f + 100f / AuroraGeometry.KM_PER_EARTH_RADIUS
        for (i in oval.indices step AuroraGeometry.FLOATS_PER_VERTEX) {
            assertTrue("finito", oval[i].isFinite() && oval[i + 1].isFinite() && oval[i + 2].isFinite())
            assertEquals("radio a 100 km", expected, len(oval, i), 1e-4f)
        }
    }

    @Test
    fun buildOvalIgnoresGarbage() {
        val w = 72
        val h = 72
        val values = FloatArray(w * h) { Float.NaN }
        values[10] = Float.POSITIVE_INFINITY
        val out = AuroraGeometry.buildOval(values, w, h, 100f)
        for (v in out) assertTrue("sin NaN/inf en salida: $v", v.isFinite())
    }

    @Test
    fun cellsToGridAggregatesMax() {
        val w = 72
        val h = 72
        val cells = listOf(
            AuroraCell(lat = 60.0, lon = 0.0, p = 10),
            AuroraCell(lat = 60.0, lon = 0.0, p = 50),   // mismo bin: gana el maximo
            AuroraCell(lat = -60.0, lon = 120.0, p = 20),
            AuroraCell(lat = Double.NaN, lon = 0.0, p = 99), // se descarta
        )
        val g = AuroraGeometry.cellsToGrid(cells, w, h)
        assertEquals(w * h, g.size)
        val row = ((60.0 + 90.0) / 2.5).toInt()
        val col = ((0.0 + 180.0) / 5.0).toInt()
        assertEquals("max por celda", 50f, g[row * w + col], 0f)
        val row2 = ((-60.0 + 90.0) / 2.5).toInt()
        val col2 = ((120.0 + 180.0) / 5.0).toInt()
        assertEquals(20f, g[row2 * w + col2], 0f)
        var sum = 0f
        for (v in g) sum += v
        assertEquals("solo los validos contribuyen", 70f, sum, 1e-4f)
    }
}
