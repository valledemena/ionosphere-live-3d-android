package com.valledemena.ionosphere.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Geometria pura de los arcos WSPR (paridad F6c con el desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta lo declarado de
 * `src/Ionosphere/WsprArcs.cpp/.h` del desktop:
 * - color por banda (tabla fija de `wspr.ts`: 160m violeta ... 6m magenta,
 *   gris si la banda no esta en la tabla);
 * - arco de gran circulo (slerp) a altura ionosferica dibujada;
 * - alpha por edad sobre el TTL declarado de 10 min y techo de 40 arcos.
 *
 * Marco de salida: el del motor del desktop (`RefShells/GridLayer`),
 * `phi = pi/2 - radians(lat)`, `theta = pi - radians(lon)`,
 * `x = r*sin(phi)*cos(theta)`, `y = r*cos(phi)`, `z = r*sin(phi)*sin(theta)`,
 * con 1 unidad = 1 R_E y `r = 1 + altKm/6371`.
 *
 * La altura base y el abombamiento son una ELECCION DE PANTALLA declarada
 * (no fisica): base ~190 km y bulge 0.06 R_E del desktop.
 *
 * Garantias: nunca se devuelve NaN/Infinito. Coordenadas no finitas o fuera
 * de rango se descartan; edades no finitas se descartan; todo lo demas se
 * acota.
 */
object WsprArcGeometry {

    /** Spot WSPR ya resuelto: ruta TX->RX, frecuencia y edad en segundos. */
    data class Spot(
        val txLat: Double,
        val txLon: Double,
        val rxLat: Double,
        val rxLon: Double,
        val freqMHz: Double,
        val ageSec: Double,
    )

    private const val FLOATS_POS = 3
    private const val FLOATS_VERTEX = 6
    private const val DEG = PI / 180.0
    private const val EARTH_RADIUS_KM = 6371.0

    // Desktop WsprArcs.cpp (eleccion de pantalla declarada).
    private const val BASE_ALT_KM = 190.0              // kBaseRadius 1.03 R_E
    private const val BULGE_KM = 0.06 * 6371.0         // kBulge 0.06 R_E
    private const val ARC_SEGMENTS = 32
    private const val MAX_ARCS = 40
    private const val TTL_SEC = 600.0                  // 10 min
    private const val ALPHA_BASE = 0.80f
    private const val ALPHA_MIN = 0.12f

    // Tabla fija de bandas (port de la tabla de wspr.ts; rangos de aficionado
    // declarados, MHz, inclusivos). Orden: 160m..6m.
    private val BAND_LO = doubleArrayOf(
        1.8, 3.5, 5.3, 7.0, 10.1, 14.0, 18.068, 21.0, 24.89, 28.0, 50.0,
    )
    private val BAND_HI = doubleArrayOf(
        2.0, 4.0, 5.4, 7.3, 10.15, 14.35, 18.168, 21.45, 24.99, 29.7, 54.0,
    )
    private val BAND_R = floatArrayOf(
        0.55f, 0.35f, 0.30f, 0.20f, 0.30f, 1.00f, 1.00f, 1.00f, 1.00f, 1.00f, 0.90f,
    )
    private val BAND_G = floatArrayOf(
        0.35f, 0.50f, 0.80f, 0.90f, 0.95f, 0.85f, 0.65f, 0.45f, 0.30f, 0.20f, 0.30f,
    )
    private val BAND_B = floatArrayOf(
        1.00f, 1.00f, 1.00f, 0.70f, 0.40f, 0.20f, 0.15f, 0.10f, 0.30f, 0.50f, 1.00f,
    )
    private val UNKNOWN_COLOR = floatArrayOf(0.60f, 0.60f, 0.60f)

    /**
     * Color `[r,g,b]` por banda de radioaficionado derivada de [freqMHz]:
     * 160m violeta, 80m azul, 60m celeste, 40m verde-teal, 30m verde,
     * 20m amarillo, 17m naranja, 15m naranja-rojo, 12m rojo, 10m rosa,
     * 6m magenta; fuera de la tabla o no finito -> gris (0.6, 0.6, 0.6).
     */
    fun bandColor(freqMHz: Double): FloatArray {
        if (!freqMHz.isFinite()) return UNKNOWN_COLOR.copyOf()
        for (i in BAND_LO.indices) {
            if (freqMHz >= BAND_LO[i] && freqMHz <= BAND_HI[i]) {
                return floatArrayOf(BAND_R[i], BAND_G[i], BAND_B[i])
            }
        }
        return UNKNOWN_COLOR.copyOf()
    }

    /**
     * Vertices pos(3) intercalados del arco de gran circulo TX->RX para
     * GL_LINES: [segments] segmentos, 2 vertices cada uno.
     *
     * `r(t) = 1 + baseAltKm/6371 + bulgeKm/6371 * sin(pi t) * min(1, ang/2)`:
     * la altitud base y el abombamiento (mayor en trayectos largos) son una
     * eleccion de pantalla declarada, no fisica. Slerp exacto con fallback
     * normalizado si el arco es degenerado (mismo criterio que el desktop).
     *
     * [segments] se acota a 1..512; altitudes a [0, 100000] km; lat a
     * [-90, 90]. Entrada no finita -> FloatArray(0).
     */
    fun arcPoints(
        txLat: Double,
        txLon: Double,
        rxLat: Double,
        rxLon: Double,
        baseAltKm: Double,
        bulgeKm: Double,
        segments: Int = 32,
    ): FloatArray {
        if (!txLat.isFinite() || !txLon.isFinite() || !rxLat.isFinite() || !rxLon.isFinite() ||
            !baseAltKm.isFinite() || !bulgeKm.isFinite()
        ) {
            return FloatArray(0)
        }
        val segs = segments.coerceIn(1, 512)
        val rBase = 1.0 + baseAltKm.coerceIn(0.0, 100000.0) / EARTH_RADIUS_KM
        val rBulge = bulgeKm.coerceIn(0.0, 100000.0) / EARTH_RADIUS_KM
        val a = unitVec(txLat, txLon)
        val b = unitVec(rxLat, rxLon)
        val dot = (a[0] * b[0] + a[1] * b[1] + a[2] * b[2]).coerceIn(-1.0, 1.0)
        val ang = acos(dot)
        val sinAng = sin(ang)
        val bulgeScale = min(1.0, ang / 2.0)

        val out = FloatArray(segs * 2 * FLOATS_POS)
        var o = 0
        for (i in 0 until segs) {
            for (k in 0..1) {
                val t = (i + k).toDouble() / segs
                var dx: Double
                var dy: Double
                var dz: Double
                if (abs(sinAng) < 1e-5) {
                    dx = a[0] + (b[0] - a[0]) * t
                    dy = a[1] + (b[1] - a[1]) * t
                    dz = a[2] + (b[2] - a[2]) * t
                    val len = sqrt(dx * dx + dy * dy + dz * dz)
                    if (len > 1e-9) {
                        dx /= len; dy /= len; dz /= len
                    } else {
                        dx = 1.0; dy = 0.0; dz = 0.0
                    }
                } else {
                    val s1 = sin((1.0 - t) * ang) / sinAng
                    val s2 = sin(t * ang) / sinAng
                    dx = s1 * a[0] + s2 * b[0]
                    dy = s1 * a[1] + s2 * b[1]
                    dz = s1 * a[2] + s2 * b[2]
                    val len = sqrt(dx * dx + dy * dy + dz * dz)
                    if (len > 1e-9) {
                        dx /= len; dy /= len; dz /= len
                    } else {
                        dx = a[0]; dy = a[1]; dz = a[2]
                    }
                }
                val r = rBase + rBulge * sin(PI * t) * bulgeScale
                out[o] = (dx * r).toFloat()
                out[o + 1] = (dy * r).toFloat()
                out[o + 2] = (dz * r).toFloat()
                o += FLOATS_POS
            }
        }
        return out
    }

    /**
     * Arcos WSPR como GL_LINES pos(3)+col(3), esfera unidad R_E.
     *
     * - Toma como maximo [maxArcs] spots validos (acotado a 0..4096).
     * - Descarta spots con coordenadas no finitas o |lat| > 90 y edades no
     *   finitas; la edad se acota a [0, 1e9] y se descarta si supera
     *   [maxAgeSec] (TTL, default 600 s = 10 min).
     * - Alpha por edad (desktop): `0.80 * clamp(1 - edad/TTL, 0.12, 1)`, doblado
     *   en el RGB del color de banda (el contrato no lleva canal alfa).
     * - Geometria: [arcPoints] con base 190 km y bulge 0.06 R_E (382,26 km),
     *   32 segmentos.
     *
     * Sin spots validos -> FloatArray(0): no se inventan arcos.
     */
    fun buildArcs(spots: List<Spot>, maxAgeSec: Double = 600.0, maxArcs: Int = 40): FloatArray {
        val cap = maxArcs.coerceIn(0, 4096)
        if (cap == 0 || spots.isEmpty()) return FloatArray(0)
        val ttl = if (maxAgeSec.isFinite() && maxAgeSec > 0.0)
            maxAgeSec.coerceIn(1.0, 86400.0) else TTL_SEC

        val out = FloatArray(cap * ARC_SEGMENTS * 2 * FLOATS_VERTEX)
        var o = 0
        var used = 0
        for (s in spots) {
            if (used >= cap) break
            if (!s.txLat.isFinite() || !s.txLon.isFinite() ||
                !s.rxLat.isFinite() || !s.rxLon.isFinite()
            ) {
                continue
            }
            if (s.txLat < -90.0 || s.txLat > 90.0 || s.rxLat < -90.0 || s.rxLat > 90.0) continue
            if (!s.ageSec.isFinite()) continue
            val age = s.ageSec.coerceIn(0.0, 1.0e9)
            if (age > ttl) continue

            val fade = (1.0 - age / ttl).coerceIn(ALPHA_MIN.toDouble(), 1.0).toFloat()
            val alpha = ALPHA_BASE * fade
            val col = bandColor(s.freqMHz)
            val pts = arcPoints(s.txLat, s.txLon, s.rxLat, s.rxLon, BASE_ALT_KM, BULGE_KM, ARC_SEGMENTS)
            val nVerts = pts.size / FLOATS_POS
            for (vi in 0 until nVerts) {
                out[o] = pts[vi * 3]
                out[o + 1] = pts[vi * 3 + 1]
                out[o + 2] = pts[vi * 3 + 2]
                out[o + 3] = col[0] * alpha
                out[o + 4] = col[1] * alpha
                out[o + 5] = col[2] * alpha
                o += FLOATS_VERTEX
            }
            ++used
        }
        return if (o == out.size) out else out.copyOf(o)
    }

    // ---- Helpers privados ----

    /** Vector unidad del marco del motor (ver cabecera). Lat se acota. */
    private fun unitVec(latDeg: Double, lonDeg: Double): DoubleArray {
        val lat = latDeg.coerceIn(-90.0, 90.0) * DEG
        val lon = lonDeg * DEG
        val phi = PI / 2.0 - lat
        val theta = PI - lon
        val sp = sin(phi)
        return doubleArrayOf(sp * cos(theta), cos(phi), sp * sin(theta))
    }
}
