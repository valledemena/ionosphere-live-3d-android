package com.valledemena.ionosphere.core

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Logica pura del circuito HF completo (paridad F9 con el desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta lo declarado
 * de `src/Utils/IdwInterp.h` (IDW de gran circulo con fondo de mediana),
 * `src/Ionosphere/HFTraceLayer.h` (`reflectionFraction`,
 * `hfc::bandStateWithEs`, `hfc::fotOfMHz`) y `src/Utils/GridDistance.h`
 * (haversine en grados) del desktop.
 *
 * - Muestreo por salto en la fraccion de reflexion `(k+0.5)/n` del arco TX->RX.
 * - Estaciones `stale` descartadas (el desktop filtra `valid && !stale`).
 * - IDW: radio 50 grados, peso `1/(d^2 + 0.5)`, fondo de mediana con peso
 *   0.004 (misma receta que `giroInterpGrid`).
 * - Matriz de bandas con las reglas de `hfc::bandStateWithEs`.
 *
 * Garantias: ninguna salida contiene NaN/Infinito. Sin estaciones se devuelve
 * el fondo declarado (medianas 0) con `usedFallback = true`.
 */
object HfCircuitMath {

    /** Estacion de ionosonda ya resuelta (valores en MHz y km). */
    data class Station(
        val latDeg: Double,
        val lonDeg: Double,
        val foF2: Double,
        val hmF2: Double,
        val stale: Boolean,
    )

    /**
     * Muestra interpolada en un punto. [hmF2MHz] conserva el nombre de la
     * interfaz pero esta en km (es la altura hmF2). [usedFallback] es true si
     * ningun dato local contribuyo (solo fondo declarado).
     */
    data class HopSample(val foF2MHz: Double, val hmF2MHz: Double, val usedFallback: Boolean)

    /** Banda de radioaficionado con su frecuencia nominal en MHz. */
    data class Band(val name: String, val freqMHz: Double)

    /** Estado de banda (mismas reglas que el desktop). */
    enum class BandState { OPEN, MARGINAL, CLOSED }

    // ---- Constantes del desktop ----
    private const val IDW_MAX_DIST_DEG = 50.0
    private const val IDW_BACKGROUND = 0.004
    private const val IDW_SMOOTH = 0.5
    private const val DEG = PI / 180.0
    private const val FOT_FACTOR = 0.85
    private const val MAX_HOPS = 64

    /** Tabla de bandas HF (MHz nominales). */
    /** Suelo y techo declarados de la LUF aproximada (MHz). */
    const val LUF_FLOOR_MHZ = 2.0
    const val LUF_CEIL_MHZ = 20.0

    val bands: List<Band> = listOf(
        Band("160m", 1.8),
        Band("80m", 3.5),
        Band("60m", 5.3),
        Band("40m", 7.0),
        Band("30m", 10.1),
        Band("20m", 14.0),
        Band("17m", 18.1),
        Band("15m", 21.0),
        Band("12m", 24.9),
        Band("10m", 28.0),
    )

    /**
     * IDW de gran circulo en (latDeg, lonDeg) sobre las estaciones no stale
     * con coordenadas finitas.
     *
     * - Fondo = mediana de los valores finitos > 0 (peso 0.004).
     * - Peso `1/(d^2+0.5)` para d <= 50 grados.
     * - Sin estaciones (o sin valores utiles) => medianas 0 y
     *   `usedFallback = true`.
     * - `usedFallback = true` tambien si solo contribuyo el fondo (ninguna
     *   estacion dentro del radio).
     */
    fun sampleAt(stations: List<Station>, latDeg: Double, lonDeg: Double): HopSample {
        if (!latDeg.isFinite() || !lonDeg.isFinite()) return HopSample(0.0, 0.0, true)
        val pts = stations.filter {
            !it.stale && it.latDeg.isFinite() && it.lonDeg.isFinite()
        }
        val medFo = medianPositive(pts.map { it.foF2 })
        val medHm = medianPositive(pts.map { it.hmF2 })

        var wFo = IDW_BACKGROUND
        var vFo = IDW_BACKGROUND * medFo
        var wHm = IDW_BACKGROUND
        var vHm = IDW_BACKGROUND * medHm
        var local = false
        for (s in pts) {
            val d = angularDistanceDeg(latDeg, lonDeg, s.latDeg, s.lonDeg)
            if (!d.isFinite() || d > IDW_MAX_DIST_DEG) continue
            val w = 1.0 / (d * d + IDW_SMOOTH)
            if (s.foF2.isFinite() && s.foF2 > 0.0) {
                wFo += w
                vFo += w * s.foF2
                local = true
            }
            if (s.hmF2.isFinite() && s.hmF2 > 0.0) {
                wHm += w
                vHm += w * s.hmF2
                local = true
            }
        }
        val fo = if (wFo > 0.0) vFo / wFo else 0.0
        val hm = if (wHm > 0.0) vHm / wHm else 0.0
        return HopSample(
            foF2MHz = if (fo.isFinite() && fo >= 0.0) fo else 0.0,
            hmF2MHz = if (hm.isFinite() && hm >= 0.0) hm else 0.0,
            usedFallback = !local,
        )
    }

    /**
     * Muestras en la fraccion de reflexion `(k+0.5)/n` de cada salto del arco
     * TX->RX (`hfc::reflectionFraction`), para `k` en `0 until n`.
     *
     * [nHops] se acota a 1..64. Coordenadas TX/RX no finitas => lista vacia
     * (no se inventa arco).
     */
    fun hopSamples(
        stations: List<Station>,
        txLat: Double,
        txLon: Double,
        rxLat: Double,
        rxLon: Double,
        nHops: Int,
    ): List<HopSample> {
        if (!txLat.isFinite() || !txLon.isFinite() || !rxLat.isFinite() || !rxLon.isFinite()) {
            return emptyList()
        }
        val n = nHops.coerceIn(1, MAX_HOPS)
        val out = ArrayList<HopSample>(n)
        for (k in 0 until n) {
            val f = (k + 0.5) / n.toDouble()
            val p = HfTraceGeometry.arcPoint(txLat, txLon, rxLat, rxLon, f)
            out.add(sampleAt(stations, p[0], p[1]))
        }
        return out
    }

    /**
     * Estado de banda con las reglas de `hfc::bandStateWithEs`:
     * 1. LUF primero: si `f < LUF` -> CLOSED.
     * 2. `f <= FOT` -> OPEN.
     * 3. `EsLimit > 0` y `f <= EsLimit` -> MARGINAL.
     * 4. `f <= MUF` -> MARGINAL.
     * 5. resto -> CLOSED.
     *
     * Entradas no finitas se sanean a 0 (frecuencia no finita -> CLOSED).
     */
    fun bandState(
        freqMHz: Double,
        lufMHz: Double,
        fotMHz: Double,
        mufMHz: Double,
        esLimitMHz: Double = 0.0,
    ): BandState {
        if (!freqMHz.isFinite()) return BandState.CLOSED
        val luf = if (lufMHz.isFinite()) lufMHz.coerceAtLeast(0.0) else 0.0
        val fot = if (fotMHz.isFinite()) fotMHz.coerceAtLeast(0.0) else 0.0
        val muf = if (mufMHz.isFinite()) mufMHz.coerceAtLeast(0.0) else 0.0
        val es = if (esLimitMHz.isFinite()) esLimitMHz.coerceAtLeast(0.0) else 0.0
        if (freqMHz < luf) return BandState.CLOSED
        if (freqMHz <= fot) return BandState.OPEN
        if (es > 0.0 && freqMHz <= es) return BandState.MARGINAL
        if (freqMHz <= muf) return BandState.MARGINAL
        return BandState.CLOSED
    }

    /**
     * LUF APROXIMADA (declarada, no la de produccion del desktop): la absorcion
     * de la capa D crece de dia (coseno del cenit solar) y con Kp, con suelo
     * 2 MHz y techo 20 MHz. Es la IDEA de `RadioPropagationAdapter::deriveLUF`,
     * sin el termino SID por flare (Android no trae flujo X-ray al circuito).
     *
     * [cosChi] = coseno del angulo cenital solar en el punto (0 = noche).
     * Sin dato solar (no finito) se asume noche (suelo).
     */
    fun lufMHz(cosChi: Double, kp: Double): Double {
        if (!cosChi.isFinite()) return LUF_FLOOR_MHZ
        val day = cosChi.coerceIn(0.0, 1.0)
        val k = if (kp.isFinite()) kp.coerceIn(0.0, 9.0) else 0.0
        val luf = LUF_FLOOR_MHZ + 8.0 * Math.pow(day, 1.5) * (1.0 + 0.08 * k)
        return luf.coerceIn(LUF_FLOOR_MHZ, LUF_CEIL_MHZ)
    }

    /**
     * Matriz de bandas: FOT = 0.85*MUF (`hfc::fotOfMHz`) y [bandState] por
     * cada banda de [bands]. MUF no finita -> 0 (todo cerrado salvo LUF/Es).
     */
    fun bandMatrix(
        lufMHz: Double,
        mufMHz: Double,
        esLimitMHz: Double = 0.0,
    ): List<Pair<Band, BandState>> {
        val muf = if (mufMHz.isFinite()) mufMHz.coerceAtLeast(0.0) else 0.0
        val fot = FOT_FACTOR * muf
        return bands.map { b -> b to bandState(b.freqMHz, lufMHz, fot, muf, esLimitMHz) }
    }

    // ---- Helpers privados ----

    /** Mediana de valores finitos > 0 (estilo `medOf` del desktop). */
    private fun medianPositive(values: List<Double>): Double {
        val v = values.filter { it.isFinite() && it > 0.0 }.sorted()
        if (v.isEmpty()) return 0.0
        return v[v.size / 2]
    }

    /**
     * Distancia angular en grados (haversine, `geo::gridDistanceDeg`).
     * Misma formula que el desktop (puede dar NaN con |lat| > 90; el IDW la
     * descarta).
     */
    private fun angularDistanceDeg(la1: Double, lo1: Double, la2: Double, lo2: Double): Double {
        val dla = (la2 - la1) * DEG
        val dlo = (lo2 - lo1) * DEG
        val a = sin(dla / 2.0) * sin(dla / 2.0) +
            cos(la1 * DEG) * cos(la2 * DEG) * sin(dlo / 2.0) * sin(dlo / 2.0)
        return 2.0 * asin(min(1.0, sqrt(a))) / DEG
    }
}
