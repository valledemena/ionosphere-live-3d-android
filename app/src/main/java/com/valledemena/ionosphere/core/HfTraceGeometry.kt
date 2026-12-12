package com.valledemena.ionosphere.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Geometria pura de la ruta HF multi-salto (paridad F6a con el desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta lo declarado de
 * `src/Ionosphere/HFTraceLayer.h/.cpp`, `src/Utils/HfMath.h` y
 * `src/Utils/HfP533.h` del desktop:
 * - geodesica haversine (R = 6371 km) y slerp exacto del arco TX->RX;
 * - layout de saltos (objetivo ~3000 km/salto, maximo 4000, techo 6) con
 *   elevacion por biseccion sobre [1, 88] grados;
 * - MUF del salto por secante P.533 simplificada (`foF2 * M(D)`,
 *   `M3000 = 1490/(hmF2+216)`, `M(D) = M3000*(D/3000)^0.24`);
 * - polilinea del circuito por salto (subida/bajada con altura virtual
 *   exagerada) y color por viabilidad frecuencia vs MUF del salto y LUF.
 *
 * Marco de las posiciones: TIERRA del motor del desktop (`DensityVolume.h`
 * `densityDir`, theta = pi - lon):
 * `x = -cos(lat)*cos(lon)`, `y = sin(lat)`, `z = cos(lat)*sin(lon)`,
 * multiplicado por `1 + altKm/6371` (esfera unidad = R_E).
 *
 * Garantias: ninguna salida contiene NaN/Infinito. Entradas no finitas se
 * sanean a defaults declarados; sin datos de saltos se devuelve
 * `FloatArray(0)`.
 */
object HfTraceGeometry {

    /** Reparto de saltos del circuito: n saltos de [hopKm], despegue [elevDeg]. */
    data class Layout(val nHops: Int, val hopKm: Double, val elevDeg: Double)

    private const val EARTH_RADIUS_KM = 6371.0
    private const val DEG = PI / 180.0
    private const val RAD = 180.0 / PI
    private const val FLOATS_PER_VERTEX = 6

    /** Muestras por pata del desktop (LEGS = 14). */
    private const val LEGS = 14

    // Clamps declarados.
    private const val H_VIRTUAL_MIN_KM = 140.0
    private const val H_VIRTUAL_MAX_KM = 420.0
    private const val H_VIRTUAL_DEFAULT_KM = 300.0
    private const val FREQ_DEFAULT_MHZ = 14.0
    private const val FREQ_MIN_MHZ = 0.5
    private const val FREQ_MAX_MHZ = 60.0
    private const val APEX_EXAG_MIN = 0.1
    private const val APEX_EXAG_MAX = 20.0

    // Colores demo-verbatim (hfc::traceColor*): abierto, marginal, cerrado.
    private const val OPEN_R = 0.10f
    private const val OPEN_G = 0.95f
    private const val OPEN_B = 0.55f
    private const val MARG_R = 0.98f
    private const val MARG_G = 0.72f
    private const val MARG_B = 0.10f
    private const val CLOSED_R = 0.95f
    private const val CLOSED_G = 0.16f
    private const val CLOSED_B = 0.16f

    /**
     * Distancia geodesica en km (haversine, R = 6371 km).
     * Entrada no finita -> 0.0 declarado (no NaN).
     */
    fun greatCircleKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        if (!lat1.isFinite() || !lon1.isFinite() || !lat2.isFinite() || !lon2.isFinite()) return 0.0
        val p1 = lat1 * DEG
        val p2 = lat2 * DEG
        val dp = p2 - p1
        val dl = (lon2 - lon1) * DEG
        // a puede salir <0 o >1 por redondeo (o lat fuera de rango): se acota
        // antes de sqrt/asin para no devolver NaN (revision de geometrias P2-7).
        val a = (sin(dp / 2.0) * sin(dp / 2.0) +
            cos(p1) * cos(p2) * sin(dl / 2.0) * sin(dl / 2.0)).coerceIn(0.0, 1.0)
        return 2.0 * EARTH_RADIUS_KM * asin(sqrt(a))
    }

    /**
     * Punto a fraccion [f] del arco TX->RX por slerp exacto (f=0 TX, f=1 RX).
     * Devuelve `[lat, lon]` en grados. Entrada no finita -> `[0, 0]`
     * declarado; arco degenerado -> el propio TX.
     */
    fun arcPoint(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
        f: Double,
    ): DoubleArray {
        if (!lat1.isFinite() || !lon1.isFinite() || !lat2.isFinite() ||
            !lon2.isFinite() || !f.isFinite()
        ) {
            return doubleArrayOf(0.0, 0.0)
        }
        val p1 = lat1 * DEG
        val l1 = lon1 * DEG
        val p2 = lat2 * DEG
        val l2 = lon2 * DEG
        val ax = cos(p1) * cos(l1)
        val ay = sin(p1)
        val az = -cos(p1) * sin(l1)
        val bx = cos(p2) * cos(l2)
        val by = sin(p2)
        val bz = -cos(p2) * sin(l2)
        val dot = (ax * bx + ay * by + az * bz).coerceIn(-1.0, 1.0)
        val omega = acos(dot)
        if (!(omega >= 1.0e-12)) return doubleArrayOf(lat1, lon1)
        val so = sin(omega)
        if (!(abs(so) > 1.0e-15)) return doubleArrayOf(lat1, lon1)
        val s1 = sin((1.0 - f) * omega) / so
        val s2 = sin(f * omega) / so
        val x = s1 * ax + s2 * bx
        val y = (s1 * ay + s2 * by).coerceIn(-1.0, 1.0)
        val z = s1 * az + s2 * bz
        return doubleArrayOf(asin(y) * RAD, atan2(-z, x) * RAD)
    }

    /**
     * Layout de saltos del desktop: `n = hopCountForDistance(D)` (objetivo
     * ~3000 km, maximo 4000 km por salto, techo 6), `hopKm = D/n` y
     * elevacion por biseccion en [1, 88] grados.
     *
     * [hVirtualKm] se acota a [140, 420]; [distKm] no positivo o no finito
     * devuelve `Layout(1, 0.0, 88.0)` declarado.
     */
    fun hopLayout(distKm: Double, hVirtualKm: Double): Layout {
        val h = hVirtualClamp(hVirtualKm)
        if (!distKm.isFinite() || distKm <= 0.0) return Layout(1, 0.0, 88.0)
        val n = hopCountForDistance(distKm)
        val hopKm = distKm / n
        return Layout(n, hopKm, elevationForHop(hopKm, h))
    }

    /**
     * MUF oblicua del salto (P.533 simplificada del desktop):
     * `foF2 * M(D)`, con `M3000 = 1490/(hmF2+216)` y
     * `M(D) = M3000 * (max(D,200)/3000)^0.24`.
     *
     * Guardas: foF2 no finito o <= 0 -> 0.0; hopKm/hmF2 no finitos -> 0.0;
     * hmF2 acotado a [100, 600] km y hopKm a [1, 20000] km.
     */
    fun secantMuf(foF2MHz: Double, hopKm: Double, hmF2Km: Double): Double {
        if (!foF2MHz.isFinite() || foF2MHz <= 0.0) return 0.0
        if (!hopKm.isFinite() || !hmF2Km.isFinite()) return 0.0
        val h = hmF2Km.coerceIn(100.0, 600.0)
        val d = hopKm.coerceIn(1.0, 20000.0)
        val m3000 = 1490.0 / (h + 216.0)
        val m = m3000 * (max(d, 200.0) / 3000.0).pow(0.24)
        val v = foF2MHz * m
        return if (v.isFinite() && v > 0.0) v else 0.0
    }

    /**
     * Ruta HF completa como GL_LINES pos(3)+col(3), esfera unidad R_E.
     *
     * Por salto `k` (nHops = [hopLayout]):
     * - MUF del salto = [secantMuf] con `hopFoF2[k]`/`hopHmF2[k]`; indices
     *   fuera de rango o valores no validos -> MUF 0 (rojo, sin inventar dato).
     * - Color por viabilidad (desktop `hopViableWithLuf`): si `LUF > 0` y
     *   `f < LUF` -> cerrado (rojo); `f <= 0.85*MUF` -> abierto (verde);
     *   `f <= MUF` -> marginal (amarillo); resto -> cerrado (rojo).
     * - Polilinea: pata 1 suelo_k->reflexion con alt = `h'*t*apexExag`;
     *   pata 2 reflexion->suelo_{k+1} con alt = `h'*(1-t)*apexExag`;
     *   LEGS=14 muestras por pata compartiendo la reflexion.
     *
     * Clamps: h' a [140, 420] km; frecuencia a [0.5, 60] MHz (default 14);
     * LUF negativa/no finita -> 0 (sin gate); apexExag a [0.1, 20]
     * (default 1). Distancia < 1 km o arrays de saltos vacios ->
     * `FloatArray(0)`.
     */
    fun buildTrace(
        txLat: Double,
        txLon: Double,
        rxLat: Double,
        rxLon: Double,
        hVirtualKm: Double,
        freqMHz: Float,
        hopFoF2: FloatArray,
        hopHmF2: FloatArray,
        lufMHz: Double,
        apexExag: Float,
    ): FloatArray {
        if (!txLat.isFinite() || !txLon.isFinite() || !rxLat.isFinite() || !rxLon.isFinite()) {
            return FloatArray(0)
        }
        if (hopFoF2.isEmpty() || hopHmF2.isEmpty()) return FloatArray(0)
        val dist = greatCircleKm(txLat, txLon, rxLat, rxLon)
        if (!(dist >= 1.0)) return FloatArray(0)

        val hV = hVirtualClamp(hVirtualKm)
        val freq = if (freqMHz.isFinite() && freqMHz > 0f)
            freqMHz.coerceIn(FREQ_MIN_MHZ.toFloat(), FREQ_MAX_MHZ.toFloat()).toDouble()
        else FREQ_DEFAULT_MHZ
        val luf = if (lufMHz.isFinite() && lufMHz > 0.0) lufMHz.coerceIn(0.0, 100.0) else 0.0
        val exag = if (apexExag.isFinite())
            apexExag.coerceIn(APEX_EXAG_MIN.toFloat(), APEX_EXAG_MAX.toFloat()).toDouble()
        else 1.0

        val lay = hopLayout(dist, hV)
        val n = lay.nHops
        // 2 patas de LEGS-1 segmentos por salto (26 segmentos/salto).
        val maxSegments = n * (2 * LEGS - 2)
        val out = FloatArray(maxSegments * 2 * FLOATS_PER_VERTEX)
        var o = 0

        for (k in 0 until n) {
            val foF2 = if (k < hopFoF2.size && hopFoF2[k].isFinite() && hopFoF2[k] > 0f)
                hopFoF2[k].toDouble() else 0.0
            val hmF2 = if (k < hopHmF2.size && hopHmF2[k].isFinite() && hopHmF2[k] > 0f)
                hopHmF2[k].toDouble() else 0.0
            val muf = if (foF2 > 0.0 && hmF2 > 0.0) secantMuf(foF2, lay.hopKm, hmF2) else 0.0
            val viable = viability(freq, muf, luf)
            val cr: Float
            val cg: Float
            val cb: Float
            when (viable) {
                1 -> { cr = OPEN_R; cg = OPEN_G; cb = OPEN_B }
                2 -> { cr = MARG_R; cg = MARG_G; cb = MARG_B }
                else -> { cr = CLOSED_R; cg = CLOSED_G; cb = CLOSED_B }
            }

            val f0 = k.toDouble() / n
            val fr = (k + 0.5) / n
            val f1 = (k + 1).toDouble() / n
            val g0 = arcPoint(txLat, txLon, rxLat, rxLon, f0)
            val rf = arcPoint(txLat, txLon, rxLat, rxLon, fr)
            val g1 = arcPoint(txLat, txLon, rxLat, rxLon, f1)

            var prevLat = Double.NaN
            var prevLon = Double.NaN
            var prevAlt = Double.NaN
            // Pata 1: suelo_k -> reflexion.
            for (j in 0 until LEGS) {
                val t = j.toDouble() / (LEGS - 1)
                val p = arcPoint(g0[0], g0[1], rf[0], rf[1], t)
                val alt = hV * t * exag
                o = emitSegment(out, o, prevLat, prevLon, prevAlt, p[0], p[1], alt, cr, cg, cb)
                prevLat = p[0]; prevLon = p[1]; prevAlt = alt
            }
            // Pata 2: reflexion -> suelo_{k+1} (t=0 es la reflexion: compartida).
            for (j in 1 until LEGS) {
                val t = j.toDouble() / (LEGS - 1)
                val p = arcPoint(rf[0], rf[1], g1[0], g1[1], t)
                val alt = hV * (1.0 - t) * exag
                o = emitSegment(out, o, prevLat, prevLon, prevAlt, p[0], p[1], alt, cr, cg, cb)
                prevLat = p[0]; prevLon = p[1]; prevAlt = alt
            }
        }
        return if (o == out.size) out else out.copyOf(o)
    }

    // ---- Helpers privados ----

    private fun hVirtualClamp(hVirtualKm: Double): Double =
        if (!hVirtualKm.isFinite()) H_VIRTUAL_DEFAULT_KM
        else hVirtualKm.coerceIn(H_VIRTUAL_MIN_KM, H_VIRTUAL_MAX_KM)

    /** Misma regla que `hfc::hopViableWithLuf` + `bandState` del desktop. */
    private fun viability(freqMHz: Double, mufMHz: Double, lufMHz: Double): Int {
        if (lufMHz > 0.0 && freqMHz < lufMHz) return 0
        if (!(mufMHz > 0.0)) return 0
        if (freqMHz <= 0.85 * mufMHz) return 1
        if (freqMHz <= mufMHz) return 2
        return 0
    }

    private fun hopCountForDistance(totalKm: Double): Int {
        var best = 1
        var bestErr = 1.0e30
        for (n in 1..6) {
            val per = totalKm / n
            if (per > 4000.0) continue
            val err = abs(per - 3000.0)
            if (err < bestErr) {
                bestErr = err
                best = n
            }
        }
        return best
    }

    private fun elevationForHop(targetKm: Double, hVirtualKm: Double): Double {
        var lo = 1.0
        var hi = 88.0
        if (hopKmAt(lo, hVirtualKm) - targetKm < 0.0) return lo
        if (hopKmAt(hi, hVirtualKm) - targetKm > 0.0) return hi
        for (it in 0 until 60) {
            val mid = 0.5 * (lo + hi)
            if (hopKmAt(mid, hVirtualKm) - targetKm > 0.0) lo = mid else hi = mid
        }
        return 0.5 * (lo + hi)
    }

    private fun hopKmAt(elevDeg: Double, hVirtualKm: Double): Double {
        val h = hVirtualKm.coerceIn(0.0, 5000.0)
        val beta = elevDeg * DEG
        val arg = ((EARTH_RADIUS_KM * cos(beta)) / (EARTH_RADIUS_KM + h)).coerceIn(-1.0, 1.0)
        val i = asin(arg)
        var halfCentral = PI / 2.0 - beta - i
        if (halfCentral < 0.0) halfCentral = 0.0
        return 2.0 * EARTH_RADIUS_KM * halfCentral
    }

    /** Color por viabilidad: 1 abierto, 2 marginal, 0 cerrado. */
    private fun emitSegment(
        out: FloatArray,
        offset: Int,
        latA: Double,
        lonA: Double,
        altA: Double,
        latB: Double,
        lonB: Double,
        altB: Double,
        r: Float,
        g: Float,
        b: Float,
    ): Int {
        if (!latA.isFinite() || !lonA.isFinite() || !altA.isFinite() ||
            !latB.isFinite() || !lonB.isFinite() || !altB.isFinite()
        ) {
            return offset
        }
        val paLat = (latA * DEG).toFloat()
        val paLon = (lonA * DEG).toFloat()
        val paR = (1.0 + altA / EARTH_RADIUS_KM).toFloat()
        val pbLat = (latB * DEG).toFloat()
        val pbLon = (lonB * DEG).toFloat()
        val pbR = (1.0 + altB / EARTH_RADIUS_KM).toFloat()
        val ax = -cos(paLat) * cos(paLon) * paR
        val ay = sin(paLat) * paR
        val az = cos(paLat) * sin(paLon) * paR
        val bx = -cos(pbLat) * cos(pbLon) * pbR
        val by = sin(pbLat) * pbR
        val bz = cos(pbLat) * sin(pbLon) * pbR
        val dx = bx - ax
        val dy = by - ay
        val dz = bz - az
        if (!(dx * dx + dy * dy + dz * dz > 1e-12f)) return offset
        var o = pushVertex(out, offset, ax, ay, az, r, g, b)
        o = pushVertex(out, o, bx, by, bz, r, g, b)
        return o
    }

    private fun pushVertex(
        out: FloatArray,
        offset: Int,
        x: Float,
        y: Float,
        z: Float,
        r: Float,
        g: Float,
        b: Float,
    ): Int {
        out[offset] = x
        out[offset + 1] = y
        out[offset + 2] = z
        out[offset + 3] = r
        out[offset + 4] = g
        out[offset + 5] = b
        return offset + FLOATS_PER_VERTEX
    }
}
