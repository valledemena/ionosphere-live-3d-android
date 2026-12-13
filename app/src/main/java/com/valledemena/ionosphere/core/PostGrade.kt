package com.valledemena.ionosphere.core

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Matematicas puras del post-proceso "grade" (paridad F7 con el desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta las formulas
 * declaradas de `shaders/composite.frag` (bloque `u_grade`) del desktop:
 * - Vignette: `d = length((uv - 0.5) * vec2(aspect, 1))`,
 *   `factor = clamp(1 - amount * smoothstep(0.35, 0.85, d), 0, 1)`.
 * - Grain: `n = fract(sin(dot(uv * resolution + time,
 *   vec2(12.9898, 78.233))) * 43758.5453)`, offset `= n - 0.5`.
 * - CA: `off = (uv - 0.5) * amount` (el rojo muestrea en `uv + off` y el azul
 *   en `uv - off`).
 *
 * DECLARADO: la interfaz no recibe resolucion ni aspecto. [vignetteFactor]
 * asume aspecto 1 (el llamante puede pre-escalar `u` por el aspecto para
 * reproducir el shader) y [grainOffset] usa resolucion 1. La CA del desktop
 * tampoco corrige aspecto.
 *
 * Garantias: ningun resultado es NaN. Parametros no finitos => neutro
 * (0 de cantidad, 0 de tiempo; la vigneta neutra es factor 1).
 */
object PostGrade {

    /** Parametros del grade. Cantidades en [0, 1]; tiempo en segundos. */
    data class Params(val vignette: Float, val grain: Float, val ca: Float, val timeSec: Float)

    // Literales del shader (composite.frag).
    private const val VIGNETTE_EDGE0 = 0.35f
    private const val VIGNETTE_EDGE1 = 0.85f
    private const val GRAIN_X = 12.9898f
    private const val GRAIN_Y = 78.233f
    private const val GRAIN_SCALE = 43758.5453f

    /**
     * Clamps declarados: [Params.vignette], [Params.grain] y [Params.ca] a
     * [0, 1]; [Params.timeSec] a >= 0. Los no finitos quedan neutros.
     */
    fun sanitize(p: Params): Params = Params(
        vignette = clamp01(p.vignette),
        grain = clamp01(p.grain),
        ca = clamp01(p.ca),
        timeSec = if (p.timeSec.isFinite()) max(0f, p.timeSec) else 0f,
    )

    /**
     * Factor de vigneta: 1 en el centro y baja hacia los bordes segun
     * `1 - amount * smoothstep(0.35, 0.85, d)`, con `d` la distancia radial
     * a (0.5, 0.5) (aspecto 1, ver cabecera) y el resultado acotado a [0, 1].
     * UV o cantidad no finitos -> 1 (neutro).
     */
    fun vignetteFactor(u: Float, v: Float, amount: Float, aspect: Float = 1f): Float {
        if (!u.isFinite() || !v.isFinite() || !amount.isFinite()) return 1f
        val a = clamp01(amount)
        if (a == 0f) return 1f
        // Aspecto como el desktop: length((uv-0.5) * vec2(aspect, 1)).
        val asp = if (aspect.isFinite() && aspect > 0f) aspect else 1f
        val dx = (u - 0.5f) * asp
        val dy = v - 0.5f
        val d = sqrt(dx * dx + dy * dy)
        return (1f - a * smoothstep(VIGNETTE_EDGE0, VIGNETTE_EDGE1, d)).coerceIn(0f, 1f)
    }

    /**
     * Offset de grano determinista en [-0.5, 0.5):
     * `fract(sin((u + t)*12.9898 + (v + t)*78.233) * 43758.5453) - 0.5`
     * (resolucion 1 declarada). Entradas no finitas -> 0.
     */
    fun grainOffset(u: Float, v: Float, timeSec: Float, resX: Float = 1f, resY: Float = 1f): Float {
        if (!u.isFinite() || !v.isFinite() || !timeSec.isFinite()) return 0f
        val t = max(0f, timeSec)
        // Escala de pixel como el desktop: dot(uv * resolucion + t, vec2(...)).
        val sx = if (resX.isFinite() && resX > 0f) resX else 1f
        val sy = if (resY.isFinite() && resY > 0f) resY else 1f
        val h = sin((u * sx + t) * GRAIN_X + (v * sy + t) * GRAIN_Y) * GRAIN_SCALE
        val n = h - floor(h)
        return (n - 0.5f).coerceIn(-0.5f, 0.5f)
    }

    /**
     * Desplazamiento radial de aberracion cromatica `[dx, dy]`:
     * `(uv - 0.5) * amount`. UV o cantidad no finitos -> `[0, 0]`;
     * cantidad acotada a [0, 1].
     */
    fun caOffset(u: Float, v: Float, amount: Float): FloatArray {
        if (!u.isFinite() || !v.isFinite() || !amount.isFinite()) return floatArrayOf(0f, 0f)
        val a = clamp01(amount)
        return floatArrayOf((u - 0.5f) * a, (v - 0.5f) * a)
    }

    // ---- Helpers privados ----

    private fun clamp01(x: Float): Float =
        if (!x.isFinite()) 0f else x.coerceIn(0f, 1f)

    /** smoothstep con semantica GLSL (e0 < e1). */
    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
