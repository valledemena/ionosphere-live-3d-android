package com.valledemena.ionosphere.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Nucleo del desenfoque radial de DOF (paridad F10-L con desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta lo declarado
 * del bloque DOF de `shaders/composite.frag` del desktop (DW.43 V6):
 * desenfoque RADIAL aproximado, centro nitido, peso
 * `smoothstep(0.2, 0.8, 2*distancia_al_centro)`.
 *
 * Garantias: sin NaN. Radio <= 0 o no finito -> sin taps.
 */
object DofKernel {

    private const val PI_F = PI.toFloat()

    /**
     * Offsets radiales `[dx, dy]` intercalados de [count] taps repartidos en un
     * anillo de radio [radiusPx] (2*pi*i/count). La suma vectorial se normaliza
     * a cero centrando el anillo (con count = 1 el unico tap es (radius, 0)).
     *
     * [count] acotado a 1..64. Radio <= 0 o no finito -> FloatArray(0).
     */
    fun taps(radiusPx: Float, count: Int = 8): FloatArray {
        if (!radiusPx.isFinite() || radiusPx <= 0f) return FloatArray(0)
        val n = count.coerceIn(1, 64)
        val out = FloatArray(n * 2)
        if (n == 1) {
            out[0] = radiusPx
            out[1] = 0f
            return out
        }
        var sx = 0f
        var sy = 0f
        for (i in 0 until n) {
            val a = 2f * PI_F * i / n
            out[i * 2] = radiusPx * cos(a)
            out[i * 2 + 1] = radiusPx * sin(a)
            sx += out[i * 2]
            sy += out[i * 2 + 1]
        }
        // Suma normalizada: anillo centrado => suma exactamente 0.
        val mx = sx / n
        val my = sy / n
        for (i in 0 until n) {
            out[i * 2] -= mx
            out[i * 2 + 1] -= my
        }
        return out
    }

    /**
     * Factor de foco en [0, 1]: 0 en el centro y 1 hacia el borde con
     * [strength]=1, segun `strength * smoothstep(0.2, 0.8, 2*dist)`.
     * Distancia y fuerza se acotan a [0, 1]; no finitas -> 0.
     */
    fun focusFactor(distFromCentre: Float, strength: Float): Float {
        if (!distFromCentre.isFinite() || !strength.isFinite()) return 0f
        val d = distFromCentre.coerceIn(0f, 1f) * 2f
        val s = strength.coerceIn(0f, 1f)
        val t = ((d - 0.2f) / 0.6f).coerceIn(0f, 1f)
        return s * t * t * (3f - 2f * t)
    }
}
