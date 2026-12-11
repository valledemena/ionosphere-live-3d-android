package com.valledemena.ionosphere.gl

import android.opengl.GLES20
import android.opengl.GLES30
import android.util.Log
import com.valledemena.ionosphere.core.HfTraceGeometry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Capa GL de ruta HF (paridad F6a con desktop), consumiendo la geometria pura
 * de [HfTraceGeometry.buildTrace].
 *
 * - La ruta TX->RX es una polilinea continua de varios saltos en coordenadas
 *   geograficas (lat/lon), no en el marco solar: por eso este shader NO tiene
 *   `u_rot`. El mundo ya viene orientado en `uMvp` (proyeccion * vista * model
 *   de la Tierra) y la ruta rota con el globo.
 * - `draw` recibe el conjunto de parametros del circuito ([TraceParams]) y
 *   delega en [HfTraceGeometry.buildTrace] para obtener el buffer intercalado
 *   pos(3)+color(3) (6 floats por vertice), dibujado con `GL_LINES`
 *   (segmentos por salto, pata suelo->reflexion->suelo, como el desktop).
 * - Interfaz de [HfTraceGeometry] escrita por otra sesion: esta capa solo la
 *   consume, nunca la edita. Sin parametros finitos o geometria vacia no
 *   dibuja: no se inventa ruta HF.
 * - Aditivo (GL_ONE/GL_ONE), depth test ON contra el globo y depth mask OFF,
 *   estado GL restaurado al salir.
 */
internal class HfTraceRenderer {

    /** Parametros del circuito que [buildTrace] necesita. */
    data class TraceParams(
        val txLat: Double,
        val txLon: Double,
        val rxLat: Double,
        val rxLon: Double,
        val hVirtualKm: Double,
        val freqMHz: Float,
        val foF2MHz: Double,
        val hmF2Km: Double,
        val lufMHz: Double,
        val apexExag: Float,
    )

    private var program = 0
    private var vao = 0
    private var vertexBuffer = 0
    private var count = 0

    private var aPosition = -1
    private var aColor = -1
    private var uMvp = -1
    private var uOpacity = -1

    fun init() {
        program = ShaderProgram.create(VERT, FRAG)
        if (program == 0) {
            Log.e(TAG, "fallo al compilar el programa de ruta HF")
            return
        }
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        aColor = GLES20.glGetAttribLocation(program, "aColor")
        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uOpacity = GLES20.glGetUniformLocation(program, "uOpacity")

        vao = IntArray(1).also { GLES30.glGenVertexArrays(1, it, 0) }[0]
        val buffers = IntArray(1).also { GLES20.glGenBuffers(1, it, 0) }
        vertexBuffer = buffers[0]
    }

    /**
     * Construye (via [HfTraceGeometry.buildTrace]) y dibuja la ruta HF.
     *
     * @param mvp proyeccion * vista * model de la Tierra (la ruta es
     *   geografica y debe rotar con el globo).
     * @param params parametros del circuito; con campos no finitos no dibuja.
     * @param opacity opacidad global de la capa (aditiva).
     */
    fun draw(
        mvp: FloatArray,
        params: TraceParams,
        opacity: Float,
    ) {
        // Validacion usa programa/VAO/VBO validos, parametros finitos y
        // geometria con vertices finitos y de tamano par (GL_LINES).
        if (program == 0 || vao == 0 || vertexBuffer == 0) return
        if (!opacity.isFinite()) return
        if (!finite(params)) return

        // Aproximacion declarada (paridad F6a): hopFoF2/hopHmF2 rellenos con
        // el valor unico (no hay grid de ionosonda en esta capa). El numero de
        // saltos sale del Layout puro (nunca se inventa aqui).
        val distKm = HfTraceGeometry.greatCircleKm(
            params.txLat, params.txLon, params.rxLat, params.rxLon)
        if (!(distKm >= 1.0)) return
        val layout = HfTraceGeometry.hopLayout(distKm, params.hVirtualKm)
        if (layout.nHops <= 0) return
        val hopFoF2 = FloatArray(layout.nHops) { params.foF2MHz.toFloat() }
        val hopHmF2 = FloatArray(layout.nHops) { params.hmF2Km.toFloat() }

        val geometry = HfTraceGeometry.buildTrace(
            params.txLat, params.txLon,
            params.rxLat, params.rxLon,
            params.hVirtualKm,
            params.freqMHz,
            hopFoF2,
            hopHmF2,
            params.lufMHz,
            params.apexExag,
        )
        if (geometry.size < 6 || geometry.size % 6 != 0) return
        if (!allFinite(geometry)) return
        val lines = geometry.size / 6
        if (lines < 2 || lines % 2 != 0) return   // GL_LINES: >=1 linea, par

        // DEVUELVE el estado GL que esta capa va a tocar al valor previo:
        // DEPTH_TEST, BLEND, blend func RGB+alpha, blend equation RGB+alpha,
        // depth mask, CURRENT_PROGRAM, VAO (VERTEX_ARRAY_BINDING) y
        // ARRAY_BUFFER. Se captura ANTES de upload/draw y se restaura al final
        // (even si algo lanza), conservando el estado que no se toco.
        val saved = captureState()
        try {
            upload(geometry)
            if (count < 2 || count % 2 != 0) return

            GLES20.glUseProgram(program)
            GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES20.glUniform1f(uOpacity, opacity)

            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
            GLES20.glBlendEquation(GLES20.GL_FUNC_ADD)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthMask(false)

            GLES30.glBindVertexArray(vao)
            GLES20.glDrawArrays(PRIMITIVE, 0, count)
            GLES30.glBindVertexArray(0)
        } finally {
            restoreState(saved)
        }
    }

    /**
     * Estado GL que esta capa modifica. Se captura justo antes de dibujar y se
     * devuelve tal cual al salir para no contaminar el resto de la escena.
     */
    private class SavedState(
        val depthTest: Boolean,
        val blend: Boolean,
        val blendSrcRgb: Int, val blendDstRgb: Int,
        val blendSrcAlpha: Int, val blendDstAlpha: Int,
        val eqRgb: Int, val eqAlpha: Int,
        val depthMask: Boolean,
        val program: Int,
        val vao: Int,
        val arrayBuffer: Int,
    )

    private fun captureState(): SavedState {
        val depthTest = GLES20.glIsEnabled(GLES20.GL_DEPTH_TEST)
        val blend = GLES20.glIsEnabled(GLES20.GL_BLEND)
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
        return SavedState(
            depthTest = depthTest,
            blend = blend,
            blendSrcRgb = srcRgb[0], blendDstRgb = dstRgb[0],
            blendSrcAlpha = srcA[0], blendDstAlpha = dstA[0],
            eqRgb = eqRgb[0], eqAlpha = eqAlpha[0],
            depthMask = depthMask[0],
            program = program[0],
            vao = vao[0],
            arrayBuffer = ab[0],
        )
    }

    private fun restoreState(s: SavedState) {
        if (s.blend) GLES20.glEnable(GLES20.GL_BLEND) else GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glBlendFuncSeparate(
            s.blendSrcRgb, s.blendDstRgb, s.blendSrcAlpha, s.blendDstAlpha)
        GLES20.glBlendEquationSeparate(s.eqRgb, s.eqAlpha)
        if (s.depthTest) GLES20.glEnable(GLES20.GL_DEPTH_TEST) else GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(s.depthMask)
        if (s.program != 0) GLES20.glUseProgram(s.program) else GLES20.glUseProgram(0)
        if (s.vao != 0) GLES30.glBindVertexArray(s.vao) else GLES30.glBindVertexArray(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, s.arrayBuffer)
    }

    /** True si todos los floats del buffer son finitos (barato, pre-upload). */
    private fun allFinite(a: FloatArray): Boolean {
        for (v in a) if (!v.isFinite()) return false
        return true
    }

    fun release() {
        if (vertexBuffer != 0) {
            GLES20.glDeleteBuffers(1, intArrayOf(vertexBuffer), 0)
            vertexBuffer = 0
        }
        if (vao != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
            vao = 0
        }
        if (program != 0) {
            GLES20.glDeleteProgram(program)
            program = 0
        }
        count = 0
    }

    private fun finite(p: TraceParams): Boolean =
        p.txLat.isFinite() && p.txLon.isFinite() &&
            p.rxLat.isFinite() && p.rxLon.isFinite() &&
            p.hVirtualKm.isFinite() && p.freqMHz.isFinite() &&
            p.foF2MHz.isFinite() && p.hmF2Km.isFinite() &&
            p.lufMHz.isFinite() && p.apexExag.isFinite()

    private fun upload(geometry: FloatArray) {
        count = geometry.size / 6
        GLES30.glBindVertexArray(vao)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vertexBuffer)
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER,
            geometry.size * 4,
            geometry.toFloatBuffer(),
            GLES20.GL_DYNAMIC_DRAW,
        )
        GLES20.glEnableVertexAttribArray(aPosition)
        GLES20.glVertexAttribPointer(aPosition, 3, GLES20.GL_FLOAT, false, 6 * 4, 0)
        GLES20.glEnableVertexAttribArray(aColor)
        GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, 6 * 4, 3 * 4)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES30.glBindVertexArray(0)
    }

    private fun FloatArray.toFloatBuffer(): FloatBuffer =
        ByteBuffer.allocateDirect(size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(this)
            .also { it.position(0) }

    private companion object {
        private const val TAG = "HfTraceRenderer"

        /** Segmentos GL_LINES por salto, pata suelo->reflexion->suelo (paridad desktop). */
        private const val PRIMITIVE = GLES20.GL_LINES

        private const val VERT = """
uniform mat4 uMvp;
in vec3 aPosition;
in vec3 aColor;
out vec3 vColor;

void main() {
    gl_Position = uMvp * vec4(aPosition, 1.0);
    vColor = aColor;
}
"""

        private const val FRAG = """
precision mediump float;

uniform float uOpacity;
in vec3 vColor;
out vec4 fragColor;

void main() {
    // Aditivo: el color por vertice ya trae la intensidad (viabilidad del
    // salto); la opacidad global escala la contribucion.
    fragColor = vec4(vColor * uOpacity, 1.0);
}
"""
    }
}