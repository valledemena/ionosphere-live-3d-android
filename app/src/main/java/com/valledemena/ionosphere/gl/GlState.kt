package com.valledemena.ionosphere.gl

import android.opengl.GLES20
import android.opengl.GLES30

/**
 * Estado GL que las capas de datos modifican y deben devolver tal cual (B1 de
 * la revision: el mismo bloque estaba duplicado en seis renderers).
 *
 * Captura: DEPTH_TEST, BLEND, blend func RGB+alpha, blend equation RGB+alpha,
 * depth mask, CURRENT_PROGRAM, VAO (VERTEX_ARRAY_BINDING) y ARRAY_BUFFER.
 * Restaura todo; el estado que la capa no toco queda igual.
 *
 * Uso (hilo GL):
 * ```
 * val saved = GlState.capture()
 * try { ... } finally { saved.restore() }
 * ```
 */
internal class GlState private constructor(
    private val depthTest: Boolean,
    private val blend: Boolean,
    private val blendSrcRgb: Int,
    private val blendDstRgb: Int,
    private val blendSrcAlpha: Int,
    private val blendDstAlpha: Int,
    private val eqRgb: Int,
    private val eqAlpha: Int,
    private val depthMask: Boolean,
    private val program: Int,
    private val vao: Int,
    private val arrayBuffer: Int,
) {

    fun restore() {
        if (blend) GLES20.glEnable(GLES20.GL_BLEND) else GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glBlendFuncSeparate(blendSrcRgb, blendDstRgb, blendSrcAlpha, blendDstAlpha)
        GLES20.glBlendEquationSeparate(eqRgb, eqAlpha)
        if (depthTest) GLES20.glEnable(GLES20.GL_DEPTH_TEST) else GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(depthMask)
        GLES20.glUseProgram(program)
        GLES30.glBindVertexArray(vao)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, arrayBuffer)
    }

    companion object {
        fun capture(): GlState {
            val srcRgb = IntArray(1); GLES20.glGetIntegerv(GLES20.GL_BLEND_SRC_RGB, srcRgb, 0)
            val dstRgb = IntArray(1); GLES20.glGetIntegerv(GLES20.GL_BLEND_DST_RGB, dstRgb, 0)
            val srcA = IntArray(1); GLES20.glGetIntegerv(GLES20.GL_BLEND_SRC_ALPHA, srcA, 0)
            val dstA = IntArray(1); GLES20.glGetIntegerv(GLES20.GL_BLEND_DST_ALPHA, dstA, 0)
            val eqRgb = IntArray(1); GLES20.glGetIntegerv(GLES20.GL_BLEND_EQUATION_RGB, eqRgb, 0)
            val eqAlpha = IntArray(1); GLES20.glGetIntegerv(GLES20.GL_BLEND_EQUATION_ALPHA, eqAlpha, 0)
            val depthMask = BooleanArray(1); GLES20.glGetBooleanv(GLES20.GL_DEPTH_WRITEMASK, depthMask, 0)
            val program = IntArray(1); GLES20.glGetIntegerv(GLES20.GL_CURRENT_PROGRAM, program, 0)
            val vao = IntArray(1); GLES20.glGetIntegerv(GLES30.GL_VERTEX_ARRAY_BINDING, vao, 0)
            val ab = IntArray(1); GLES20.glGetIntegerv(GLES20.GL_ARRAY_BUFFER_BINDING, ab, 0)
            return GlState(
                depthTest = GLES20.glIsEnabled(GLES20.GL_DEPTH_TEST),
                blend = GLES20.glIsEnabled(GLES20.GL_BLEND),
                blendSrcRgb = srcRgb[0], blendDstRgb = dstRgb[0],
                blendSrcAlpha = srcA[0], blendDstAlpha = dstA[0],
                eqRgb = eqRgb[0], eqAlpha = eqAlpha[0],
                depthMask = depthMask[0],
                program = program[0],
                vao = vao[0],
                arrayBuffer = ab[0],
            )
        }
    }
}
