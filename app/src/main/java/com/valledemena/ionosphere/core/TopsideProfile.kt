package com.valledemena.ionosphere.core

import kotlin.math.exp
import kotlin.math.floor

/**
 * Perfil topside NeQuick-2 parametrizado (paridad F10-I con desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta la forma
 * declarada de `src/Utils/TopsideProfile.h` del desktop:
 *
 *   H(z)  = H0 * (1 + kR*kG*z / (kR*H0 + kG*z))
 *   Ne(z) = NmF2 * 4*e / (1+e)^2 ,  e = exp(-z/H)
 *   NmF2  = 1.24e10 * foF2^2
 *
 * con `kG = 0.125`, `kR = 100`, `kTecu = 1e16` y `z = h - hmF2`.
 *
 * El TEC del tramo usa la regla trapezoidal con paso [stepKm] e incluye el
 * RESTO PARCIAL del ultimo tramo (P2-15 del desktop: antes se descartaba y un
 * rango menor que un paso daba 0).
 *
 * Nota declarada: el desktop usa H0 por defecto 70 km; la interfaz Android
 * declara 150 km. Es el unico cambio de constante respecto al C++.
 *
 * Garantias: sin NaN. Entradas no finitas o imposibles -> 0.
 */
object TopsideProfile {

    private const val G = 0.125
    private const val R = 100.0
    private const val NM_COEF = 1.24e10
    private const val TECU = 1.0e16

    /**
     * Densidad electronica (el/m^3) a [hKm] para una capa F2 de [foF2MHz] y
     * [hmF2Km]. Por debajo del pico (h <= hmF2) devuelve NmF2; encima sigue el
     * perfil topside. Entradas no finitas, foF2 <= 0, hmF2 <= 0 o h0 <= 0 -> 0.
     */
    fun topsideNe(hKm: Double, foF2MHz: Double, hmF2Km: Double, h0: Double = 150.0): Double {
        if (!hKm.isFinite() || !foF2MHz.isFinite() || !hmF2Km.isFinite() || !h0.isFinite()) return 0.0
        if (!(h0 > 0.0) || !(hmF2Km > 0.0) || !(foF2MHz > 0.0)) return 0.0
        val nmF2 = NM_COEF * foF2MHz * foF2MHz
        val z = hKm - hmF2Km
        if (z <= 0.0) return nmF2
        val ne = neFromNm(nmF2, z, h0)
        return if (ne.isFinite() && ne >= 0.0) ne else 0.0
    }

    /**
     * TEC (TECU) entre [hStartKm] y [hTopKm] para un pico [nmF2] en [hmF2Km],
     * trapezoidal de paso [stepKm] con resto parcial.
     *
     * Guardas del desktop: nmF2 > 0, hmF2 > 0, step > 0, hTop > hStart,
     * hStart >= hmF2 (y h0 > 0). Cualquier otra cosa -> 0.
     */
    fun topsideTecSegment(
        nmF2: Double,
        hmF2Km: Double,
        hStartKm: Double,
        hTopKm: Double,
        stepKm: Double = 20.0,
        h0: Double = 150.0,
    ): Double {
        if (!nmF2.isFinite() || !hmF2Km.isFinite() || !hStartKm.isFinite() ||
            !hTopKm.isFinite() || !stepKm.isFinite() || !h0.isFinite()
        ) {
            return 0.0
        }
        if (!(nmF2 > 0.0) || !(hmF2Km > 0.0) || !(stepKm > 0.0) ||
            !(hTopKm > hStartKm) || !(hStartKm >= hmF2Km) || !(h0 > 0.0)
        ) {
            return 0.0
        }
        val span = hTopKm - hStartKm
        val n = floor(span / stepKm).toInt()
        if (n < 1) {
            // P2-15: rango menor que un paso -> un unico trapecio completo.
            val n0 = neFromNm(nmF2, hStartKm - hmF2Km, h0)
            val n1 = neFromNm(nmF2, hTopKm - hmF2Km, h0)
            val v = 0.5 * (n0 + n1) * span * 1000.0 / TECU
            return if (v.isFinite() && v >= 0.0) v else 0.0
        }
        var sum = 0.0
        var hPrev = hStartKm
        var nPrev = neFromNm(nmF2, hPrev - hmF2Km, h0)
        for (i in 1..n) {
            val h = hStartKm + i * stepKm
            val nv = neFromNm(nmF2, h - hmF2Km, h0)
            sum += 0.5 * (nPrev + nv) * (h - hPrev) * 1000.0
            hPrev = h
            nPrev = nv
        }
        // P2-15: resto parcial [hStart + n*step, hTop] con trapecio final.
        if (hPrev < hTopKm) {
            val nv = neFromNm(nmF2, hTopKm - hmF2Km, h0)
            sum += 0.5 * (nPrev + nv) * (hTopKm - hPrev) * 1000.0
        }
        val tec = sum / TECU
        return if (tec.isFinite() && tec >= 0.0) tec else 0.0
    }

    // ---- Helpers privados ----

    private fun neFromNm(nmF2: Double, zKm: Double, h0: Double): Double {
        if (!(zKm > 0.0)) return nmF2
        val h = scaleHeight(zKm, h0)
        if (!(h > 0.0) || !h.isFinite()) return 0.0
        val e = exp(-zKm / h)
        if (!e.isFinite()) return 0.0
        val den = 1.0 + e
        val ne = nmF2 * 4.0 * e / (den * den)
        return if (ne.isFinite() && ne >= 0.0) ne else 0.0
    }

    private fun scaleHeight(zKm: Double, h0: Double): Double {
        if (!(zKm > 0.0)) return h0
        val den = R * h0 + G * zKm
        if (!(den > 0.0) || !den.isFinite()) return 0.0
        val h = h0 * (1.0 + R * G * zKm / den)
        return if (h.isFinite()) h else 0.0
    }
}
