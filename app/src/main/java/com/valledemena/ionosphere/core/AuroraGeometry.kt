package com.valledemena.ionosphere.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Geometria pura del ovalo de aurora a partir de la grilla Ovation.
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. La consume
 * `gl/AuroraRenderer` (paquete `core` para resolver su import
 * `com.valledemena.ionosphere.core.AuroraGeometry`; Kotlin no exige que la
 * ruta del fichero coincida con el paquete).
 *
 * ## Convenio lat/lon -> vec3
 * Esfera unidad (1 unidad = 1 R_E), regla de la mano derecha:
 * - lon = 0   -> +X
 * - lat = +90 -> +Y (norte)
 * - lon = 90  -> +Z
 *
 * `x = r * cos(lat) * cos(lon)`, `y = r * sin(lat)`,
 * `z = r * cos(lat) * sin(lon)`. Es el mismo convenio que el desktop
 * (`AuroraCurtains::latLonToVec`: `vec3(cl * cos(lon), sin(lat), cl * sin(lon))`),
 * para paridad F3. No es el de `render/StationPoints` (que usa otro giro en Z).
 *
 * ## Por que GL_LINES y no triangulos
 * El ovalo es una polilinea sobre la esfera: aristas entre centros de celdas
 * activas vecinas. Con lineas son 2 vertices por segmento, sin winding,
 * sin culling y sin triangulos degenerados; el shader de `AuroraRenderer`
 * consume el buffer intercalado pos(3)+color(3) tal cual. Las cortinas
 * verticales (quads de 100-250 km como el desktop) serian la variante con
 * triangulos y quedan fuera de esta geometria base.
 *
 * ## Altitud
 * [buildOval] recibe la altitud en km sobre la superficie: el radio es
 * `1 + altitudeKm / 6371`. Con la esfera unidad en R_E, la altitud 0 es la
 * superficie y la aurora tipica (100-300 km) queda en ~1.016-1.047 R_E.
 */
object AuroraGeometry {

    /** Umbral del desktop (`AuroraCurtains.cpp`: solo celdas > 8). */
    const val THRESHOLD = 8f

    /** Maximo de normalizacion del desktop (`kNormMax`). */
    const val NORM_MAX = 40f

    /** Radio terrestre medio en km (mismo valor que el desktop). */
    const val KM_PER_EARTH_RADIUS = 6371f

    /** pos(3) + color(3) por vertice. */
    const val FLOATS_PER_VERTEX = 6

    /** 2 vertices por segmento GL_LINES. */
    const val FLOATS_PER_SEGMENT = FLOATS_PER_VERTEX * 2

    private const val DEG_TO_RAD = (PI / 180.0).toFloat()

    /**
     * Clamp de intensidad: normaliza p (0-100) a 0..1 con techo [NORM_MAX].
     * No finito -> 0 (no se inventa intensidad).
     */
    fun intensityNorm(p: Float): Float =
        if (!p.isFinite()) 0f else (p / NORM_MAX).coerceIn(0f, 1f)

    /** Radio en R_E para una altitud en km (nunca por debajo de la superficie). */
    fun radiusForAltitudeKm(altitudeKm: Float): Float =
        if (!altitudeKm.isFinite()) 1f
        else (1f + altitudeKm / KM_PER_EARTH_RADIUS).coerceAtLeast(1f)

    /** Latitud del centro de la fila [row] de una grilla de [h] filas. */
    fun cellLat(row: Int, h: Int): Float = -90f + (row + 0.5f) * 180f / h

    /** Longitud del centro de la columna [col] de una grilla de [w] columnas. */
    fun cellLon(col: Int, w: Int): Float = -180f + (col + 0.5f) * 360f / w

    /** Centro de celda a vec3 (ver convenio en la cabecera). */
    fun latLonToVec3(latDeg: Float, lonDeg: Float, radius: Float = 1f): FloatArray {
        val lat = latDeg * DEG_TO_RAD
        val lon = lonDeg * DEG_TO_RAD
        val cl = cos(lat)
        return floatArrayOf(cl * cos(lon) * radius, sin(lat) * radius, cl * sin(lon) * radius)
    }

    /**
     * Convierte la grilla Ovation en vertices intercalados pos(3)+color(3)
     * para `GL_LINES`, a [altitudeKm] km sobre la esfera unidad.
     *
     * - Solo celdas con `value > 8` (umbral del desktop); NaN/Inf quedan fuera
     *   porque la comparacion es estricta.
     * - Cada arista entre dos celdas activas vecinas (este y sur, sin repetir
     *   el par) emite un segmento; el oeste/norte del vecino seria el mismo
     *   segmento, por eso no se emite.
     * - La columna final conecta con la 0 (continuidad en el antimeridiano)
     *   solo si `w > 2`; con `w <= 2` esa arista seria un duplicado.
     * - Deduplicacion: cada centro geografico (redondeado a 0.01 grados)
     *   emite aristas como maximo una vez; una grilla con coordenadas
     *   duplicadas (p.ej. w = 361 con -180 y +180) no duplica segmentos.
     * - Sin celdas activas adyacentes -> FloatArray(0): no se inventa aurora.
     */
    fun buildOval(values: FloatArray, w: Int, h: Int, altitudeKm: Float): FloatArray {
        if (w <= 0 || h <= 0 || values.size < w * h) return FloatArray(0)
        val radius = radiusForAltitudeKm(altitudeKm)
        val n = w * h

        // Celda activa y unica por coordenada (dedupe de centros).
        val active = BooleanArray(n)
        val seen = HashSet<Long>(n / 8 + 16)
        for (row in 0 until h) {
            for (col in 0 until w) {
                val idx = row * w + col
                if (!(values[idx] > THRESHOLD)) continue
                val key = cellKey(cellLat(row, h), cellLon(col, w))
                if (!seen.add(key)) continue
                active[idx] = true
            }
        }

        val wrapEast = w > 2
        var segments = 0
        for (row in 0 until h) {
            for (col in 0 until w) {
                val idx = row * w + col
                if (!active[idx]) continue
                val east = if (col + 1 < w) idx + 1 else if (wrapEast) row * w else -1
                if (east >= 0 && active[east]) segments++
                if (row + 1 < h && active[idx + w]) segments++
            }
        }
        if (segments == 0) return FloatArray(0)

        val out = FloatArray(segments * FLOATS_PER_SEGMENT)
        var o = 0
        for (row in 0 until h) {
            for (col in 0 until w) {
                val idx = row * w + col
                if (!active[idx]) continue
                val lat = cellLat(row, h)
                val lon = cellLon(col, w)
                val eastCol = if (col + 1 < w) col + 1 else 0
                val eastIdx = row * w + eastCol
                if ((col + 1 < w || wrapEast) && active[eastIdx]) {
                    o = writeVertex(out, o, lat, lon, radius, values[idx])
                    o = writeVertex(out, o, lat, cellLon(eastCol, w), radius, values[eastIdx])
                }
                if (row + 1 < h && active[idx + w]) {
                    o = writeVertex(out, o, lat, lon, radius, values[idx])
                    o = writeVertex(out, o, cellLat(row + 1, h), lon, radius, values[idx + w])
                }
            }
        }
        return out
    }

    /**
     * Color del vertice: verde O I (557.7 nm) con desplazamiento a rojo O I
     * (630 nm) en las celdas mas intensas, escalado por la intensidad
     * normalizada. Es un grado visual declarado, no fisica radiativa.
     */
    private fun writeVertex(
        out: FloatArray,
        offset: Int,
        latDeg: Float,
        lonDeg: Float,
        radius: Float,
        intensity: Float,
    ): Int {
        val lat = latDeg * DEG_TO_RAD
        val lon = lonDeg * DEG_TO_RAD
        val cl = cos(lat)
        out[offset] = cl * cos(lon) * radius
        out[offset + 1] = sin(lat) * radius
        out[offset + 2] = cl * sin(lon) * radius

        val norm = intensityNorm(intensity)
        val t = ((norm - 0.35f) / 0.65f).coerceIn(0f, 1f)
        val s = t * t * (3f - 2f * t) // smoothstep
        // Grado visual DECLARADO: la intensidad lineal (p/40) dejaba el ovalo
        // casi invisible con actividad baja (p=11 -> 0.275). sqrt comprime el
        // rango sin inventar actividad (0 sigue 0, 1 sigue 1).
        val vis = kotlin.math.sqrt(norm)
        out[offset + 3] = (0.10f + 0.90f * s) * vis
        out[offset + 4] = (1.00f - 0.88f * s) * vis
        out[offset + 5] = (0.35f - 0.17f * s) * vis
        return offset + FLOATS_PER_VERTEX
    }

    /** Clave de centro de celda cuantizado a 0.01 grados (lat, lon). */
    private fun cellKey(lat: Float, lon: Float): Long {
        val a = (lat * 100f).roundToLong()
        val b = (lon * 100f).roundToLong()
        return (a shl 32) xor (b and 0xffffffffL)
    }

    /**
     * Rasteriza celdas dispersas Ovation a la rejilla densa (maximo por celda).
     * Convencion del projecto: lon -180..180 en 5 grados, lat -90..90 en 2.5.
     */
    fun cellsToGrid(cells: List<com.valledemena.ionosphere.data.model.AuroraCell>,
                    w: Int = 72, h: Int = 72): FloatArray {
        val out = FloatArray(w * h)
        for (c in cells) {
            if (!c.lat.isFinite() || !c.lon.isFinite()) continue
            var lon = c.lon
            while (lon > 180.0) lon -= 360.0
            while (lon < -180.0) lon += 360.0
            val col = ((lon + 180.0) / 5.0).toInt().coerceIn(0, w - 1)
            val row = ((c.lat + 90.0) / 2.5).toInt().coerceIn(0, h - 1)
            val v = c.p.toFloat()
            if (v > out[row * w + col]) out[row * w + col] = v
        }
        return out
    }
}
