package com.valledemena.ionosphere.core

import kotlin.math.floor
import kotlin.math.min

/**
 * LUT 3D de color con muestreo trilineal (paridad F10-K con desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta el mapeo
 * declarado del bloque LUT de `shaders/composite.frag` del desktop:
 * `col = texture(u_lut3d, clamp(col,0,1) * ((N-1)/N) + 0.5/N)`, es decir
 * coordenada de centro de texel `(c*(N-1) + 0.5)/N`, que hace la LUT identidad
 * EXACTA (comentario del propio shader).
 *
 * La textura es `N^3` texeles RGBA con layout `((b*N + g)*N + r)*4` (el mismo
 * del consumidor Android `PostProcessChain.makeLutTexture`).
 *
 * Garantias: sin NaN. Textura corta o entradas no finitas -> 0 / clamp.
 */
object Lut3d {

    /** Dimension de la LUT por eje. */
    const val N: Int = 32

    private const val CHANNELS = 4

    /**
     * Coordenada de textura del centro del texel correspondiente a [c]:
     * `(clamp01(c)*(N-1) + 0.5)/N`.
     *
     * Nota: la tarea la escribia como `(c*N + 0.5)/N`; se implementa la forma
     * del desktop `(c*(N-1)+0.5)/N` porque es la que hace exacta la LUT
     * identidad (ver `composite.frag` y el KDoc de
     * `PostProcessChain.makeLutTexture`). c no finito -> centro del texel 0.
     */
    fun identityTexel(c: Float): Float {
        if (!c.isFinite()) return 0.5f / N
        return (c.coerceIn(0f, 1f) * (N - 1) + 0.5f) / N
    }

    /**
     * Muestreo trilineal de [tex] (RGBA, `N^3` texeles) en el color (r,g,b);
     * devuelve `[r,g,b]` interpolado. Entradas no finitas se acotan a 0 y la
     * textura corta devuelve `[0,0,0]`.
     */
    fun sampleTrilinear(tex: FloatArray, r: Float, g: Float, b: Float): FloatArray {
        if (tex.size < N * N * N * CHANNELS) return floatArrayOf(0f, 0f, 0f)
        val rr = if (r.isFinite()) r.coerceIn(0f, 1f) else 0f
        val gg = if (g.isFinite()) g.coerceIn(0f, 1f) else 0f
        val bb = if (b.isFinite()) b.coerceIn(0f, 1f) else 0f
        return floatArrayOf(
            sampleChannel(tex, rr, gg, bb, 0),
            sampleChannel(tex, rr, gg, bb, 1),
            sampleChannel(tex, rr, gg, bb, 2),
        )
    }

    // ---- Helpers privados ----

    private fun sampleChannel(tex: FloatArray, r: Float, g: Float, b: Float, ch: Int): Float {
        val x = r * (N - 1)
        val y = g * (N - 1)
        val z = b * (N - 1)
        val i0 = floor(x).toInt().coerceIn(0, N - 1)
        val j0 = floor(y).toInt().coerceIn(0, N - 1)
        val k0 = floor(z).toInt().coerceIn(0, N - 1)
        val i1 = min(i0 + 1, N - 1)
        val j1 = min(j0 + 1, N - 1)
        val k1 = min(k0 + 1, N - 1)
        val fx = x - i0
        val fy = y - j0
        val fz = z - k0

        val c000 = at(tex, i0, j0, k0, ch)
        val c100 = at(tex, i1, j0, k0, ch)
        val c010 = at(tex, i0, j1, k0, ch)
        val c110 = at(tex, i1, j1, k0, ch)
        val c001 = at(tex, i0, j0, k1, ch)
        val c101 = at(tex, i1, j0, k1, ch)
        val c011 = at(tex, i0, j1, k1, ch)
        val c111 = at(tex, i1, j1, k1, ch)

        val c00 = c000 * (1 - fx) + c100 * fx
        val c10 = c010 * (1 - fx) + c110 * fx
        val c01 = c001 * (1 - fx) + c101 * fx
        val c11 = c011 * (1 - fx) + c111 * fx
        val c0 = c00 * (1 - fy) + c10 * fy
        val c1 = c01 * (1 - fy) + c11 * fy
        val v = c0 * (1 - fz) + c1 * fz
        return if (v.isFinite()) v else 0f
    }

    private fun at(tex: FloatArray, i: Int, j: Int, k: Int, ch: Int): Float {
        val idx = (((k * N + j) * N + i) * CHANNELS + ch)
        return if (idx in tex.indices) tex[idx] else 0f
    }
}
