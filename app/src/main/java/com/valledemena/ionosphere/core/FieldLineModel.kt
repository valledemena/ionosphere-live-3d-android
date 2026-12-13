package com.valledemena.ionosphere.core

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Modelo analitico de primer orden de lineas de campo (paridad F10-O con
 * desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta lo declarado
 * de `src/Utils/FieldLineModel.h` del desktop:
 * - Dipolo axial SM con momento **-z** (`B0_NT = -29350` = g10 IGRF-14 2025.0,
 *   signo incluido, criterio P1-1) + campo uniforme efectivo `B_eff * z_SM`.
 * - `bEffNT = C * |B0| / r0^3` con `r0` de Shue y `C` la direccion declarada
 *   (+1 norte, -1 sur), independiente del signo de g10.
 * - Traza RK2 (punto medio) en ambos sentidos con direccion normalizada y
 *   clasificacion por condiciones de parada (esfera interna, limite exterior,
 *   cola o punto neutro).
 *
 * MODELO DECLARADO: no es dato medido, ni Tsyganenko, ni corrientes de anillo o
 * cola reales. `B_eff` no es el IMF. Es "visual-grade".
 *
 * Garantias: sin NaN. Entradas no finitas -> campo cero / traza vacia.
 */
object FieldLineModel {

    /** g10 IGRF-14 2025.0 con signo (nT). */
    const val B0_NT: Double = -29350.0

    /** Opciones de integracion y limites de parada (R_E). */
    data class Opts(
        val ds: Double = 0.05,
        val maxSteps: Int = 8000,
        val rMin: Double = 1.02,
        val rMax: Double = 30.0,
        val xTail: Double = -60.0,
    )

    /**
     * Resultado de la traza. [pointsSm] es pos(3) intercalado en SM (R_E),
     * ordenado de un extremo al otro (cola negativa -> semilla -> positiva).
     */
    data class Trace(
        val pointsSm: FloatArray,
        val closed: Boolean,
        val openTail: Boolean,
        val hitInner: Boolean,
        val hitOuter: Boolean,
        val hitTail: Boolean,
        val hitNeutral: Boolean,
    )

    /**
     * Magnitud del campo uniforme efectivo (nT): `C * |B0| / r0^3` con r0 de
     * Shue. r0 no valida (<= 0.1 o no finita) -> 0. C no finito -> 1.
     */
    fun bEffNT(bzNT: Float, dpNPa: Float, c: Double = 1.0): Double {
        val r0 = MagnetosphereGeometry.r0(bzNT, dpNPa)
        if (!r0.isFinite() || !(r0 > 0.1f)) return 0.0
        val cc = if (c.isFinite()) c else 1.0
        val v = cc * abs(B0_NT) / (r0.toDouble() * r0.toDouble() * r0.toDouble())
        return if (v.isFinite()) v else 0.0
    }

    /**
     * Campo dipolar axial SM (nT) en [p] (R_E):
     * `(B0/r^5) * (3xz, 3yz, 2z^2 - x^2 - y^2)`.
     * p invalido, r ~ 0 o resultado no finito -> (0,0,0).
     */
    fun dipoleFieldSm(p: DoubleArray): DoubleArray {
        val zero = doubleArrayOf(0.0, 0.0, 0.0)
        if (p.size < 3 || !p[0].isFinite() || !p[1].isFinite() || !p[2].isFinite()) return zero
        val x = p[0]
        val y = p[1]
        val z = p[2]
        val r2 = x * x + y * y + z * z
        if (!(r2 > 1e-12) || !r2.isFinite()) return zero
        val r = sqrt(r2)
        val r5 = r2 * r2 * r
        if (!(r5 > 1e-18) || !r5.isFinite()) return zero
        val f = B0_NT / r5
        val bx = f * 3.0 * x * z
        val by = f * 3.0 * y * z
        val bz = f * (2.0 * z * z - x * x - y * y)
        if (!bx.isFinite() || !by.isFinite() || !bz.isFinite()) return zero
        return doubleArrayOf(bx, by, bz)
    }

    /** Campo total (dipolo + uniforme `B_eff*z`), nT. bEff no finito -> 0. */
    fun totalFieldSm(p: DoubleArray, bEff: Double): DoubleArray {
        val d = dipoleFieldSm(p)
        val b = if (bEff.isFinite()) bEff else 0.0
        return doubleArrayOf(d[0], d[1], d[2] + b)
    }

    /**
     * Traza la linea de campo que pasa por [seedSm] (R_E, SM) en ambos
     * sentidos con RK2 y la clasifica.
     *
     * Guardas: seed no finito o nulo, `ds` fuera de (1e-6, 5), `maxSteps`
     * fuera de 1..200000 o `bEff` no finito -> traza vacia con contadores
     * falsos (nunca NaN).
     */
    fun trace(seedSm: DoubleArray, bEff: Double, opts: Opts = Opts()): Trace {
        val empty = Trace(FloatArray(0), false, false, false, false, false, false)
        if (seedSm.size < 3 || !seedSm[0].isFinite() || !seedSm[1].isFinite() || !seedSm[2].isFinite()) {
            return empty
        }
        if (!bEff.isFinite()) return empty
        if (!(opts.ds > 1e-6 && opts.ds < 5.0) || opts.maxSteps < 1 || opts.maxSteps > 200000) {
            return empty
        }
        val r0 = sqrt(seedSm[0] * seedSm[0] + seedSm[1] * seedSm[1] + seedSm[2] * seedSm[2])
        if (!(r0 > 0.0) || !r0.isFinite()) return empty

        val fwd = ArrayList<DoubleArray>()
        val bwd = ArrayList<DoubleArray>()
        val flagsF = BooleanArray(4) // inner, outer, tail, neutral
        val flagsB = BooleanArray(4)
        traceDir(seedSm, bEff, 1.0, opts, fwd, flagsF)
        traceDir(seedSm, bEff, -1.0, opts, bwd, flagsB)

        val count = bwd.size + 1 + fwd.size
        val points = FloatArray(count * 3)
        var o = 0
        for (i in bwd.indices.reversed()) {
            o = push(points, o, bwd[i])
        }
        o = push(points, o, seedSm)
        for (p in fwd) {
            o = push(points, o, p)
        }
        if (o != points.size) return empty

        val inner = flagsF[0] || flagsB[0]
        val outer = flagsF[1] || flagsB[1]
        val tail = flagsF[2] || flagsB[2]
        val neutral = flagsF[3] || flagsB[3]
        return Trace(
            pointsSm = points,
            closed = flagsF[0] && flagsB[0],
            openTail = tail && !(flagsF[0] && flagsB[0]),
            hitInner = inner,
            hitOuter = outer,
            hitTail = tail,
            hitNeutral = neutral,
        )
    }

    // ---- Helpers privados ----

    /** Direccion normalizada del campo total; cero si es nula o no finita. */
    private fun fieldDir(p: DoubleArray, bEff: Double): DoubleArray {
        val b = totalFieldSm(p, bEff)
        val m = sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2])
        if (!(m > 1e-15) || !m.isFinite()) return doubleArrayOf(0.0, 0.0, 0.0)
        return doubleArrayOf(b[0] / m, b[1] / m, b[2] / m)
    }

    /**
     * Un sentido de la traza (RK2). [flags] = inner, outer, tail, neutral.
     */
    private fun traceDir(
        seed: DoubleArray,
        bEff: Double,
        sign: Double,
        opts: Opts,
        out: MutableList<DoubleArray>,
        flags: BooleanArray,
    ) {
        var p = seed.copyOf()
        for (i in 0 until opts.maxSteps) {
            val d1 = fieldDir(p, bEff)
            if (length(d1) < 1e-15) {
                flags[3] = true
                return
            }
            val pm = doubleArrayOf(
                p[0] + sign * opts.ds * 0.5 * d1[0],
                p[1] + sign * opts.ds * 0.5 * d1[1],
                p[2] + sign * opts.ds * 0.5 * d1[2],
            )
            val d2 = fieldDir(pm, bEff)
            if (length(d2) < 1e-15) {
                flags[3] = true
                return
            }
            p = doubleArrayOf(
                p[0] + sign * opts.ds * d2[0],
                p[1] + sign * opts.ds * d2[1],
                p[2] + sign * opts.ds * d2[2],
            )
            out.add(p)
            if (stopReason(p, opts, flags)) return
        }
        flags[1] = true // max steps => limite declarado
    }

    /** Marca la condicion de parada alcanzada; true si hay que parar. */
    private fun stopReason(p: DoubleArray, opts: Opts, flags: BooleanArray): Boolean {
        val r = sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2])
        if (!p[0].isFinite() || !p[1].isFinite() || !p[2].isFinite() || !r.isFinite()) {
            flags[1] = true
            return true
        }
        if (r < opts.rMin) {
            flags[0] = true
            return true
        }
        if (r > opts.rMax) {
            flags[1] = true
            return true
        }
        if (p[0] < opts.xTail) {
            flags[2] = true
            return true
        }
        return false
    }

    private fun length(v: DoubleArray): Double = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])

    private fun push(out: FloatArray, offset: Int, p: DoubleArray): Int {
        out[offset] = p[0].toFloat()
        out[offset + 1] = p[1].toFloat()
        out[offset + 2] = p[2].toFloat()
        return offset + 3
    }
}
