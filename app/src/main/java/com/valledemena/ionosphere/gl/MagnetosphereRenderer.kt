package com.valledemena.ionosphere.gl

import android.opengl.GLES20
import android.opengl.GLES30
import android.util.Log
import com.valledemena.ionosphere.core.MagnetosphereGeometry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/**
 * Capa GL de magnetosfera 3D (paridad F4 con desktop), consumiendo la
 * geometria pura de [MagnetosphereGeometry].
 *
 * - `draw` recibe estado de viento solar (`sunDir`, `bzNT`, `dpNPa`) y delega
 *   en [MagnetosphereGeometry.buildMagnetopause] + [MagnetosphereGeometry.buildDipoleFieldLines]
 *   para obtener los buffers intercalados pos(3)+color(3) (6 floats por
 *   vertice), dibujados con `GL_LINES`. La geometria vive en R_E en el marco
 *   solar (+x al Sol).
 * - Para llevar +x solar al mundo se construye la matriz 3x3 [uRot] que rota
 *   (1,0,0) a `sunDir` normalizado (mismo arreglo que
 *   `HeliosphereView::setSunDirection` del desktop). El llamante pasa `uMvp`
 *   como proyeccion * vista (el mundo ya incluye la orientacion de la Tierra);
 *   el shader aplica `uMvp * (uRot * pos)`.
 * - Interfaz de [MagnetosphereGeometry] escrita por otra sesion: esta capa
 *   solo la consume, nunca la edita. Sin dato valido (parametros no finitos o
 *   geometria vacia) no dibuja: no se inventa magnetosfera.
 * - Aditivo (GL_ONE/GL_ONE), depth test ON contra el globo y depth mask OFF,
 *   estado GL restaurado al salir.
 */
internal class MagnetosphereRenderer {

    private var program = 0
    private var vao = 0
    private var vertexBuffer = 0
    private var count = 0

    private var aPosition = -1
    private var aColor = -1
    private var uMvp = -1
    private var uRot = -1
    private var uOpacity = -1

    /** Ultima rotacion (1,0,0)->sunDir para no recomponerla si el Sol no se mueve. */
    private var lastSunRot: FloatArray? = null

    fun init() {
        program = ShaderProgram.create(VERT, FRAG)
        if (program == 0) {
            Log.e(TAG, "fallo al compilar el programa de magnetosfera")
            return
        }
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        aColor = GLES20.glGetAttribLocation(program, "aColor")
        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uRot = GLES20.glGetUniformLocation(program, "uRot")
        uOpacity = GLES20.glGetUniformLocation(program, "uOpacity")

        vao = IntArray(1).also { GLES30.glGenVertexArrays(1, it, 0) }[0]
        val buffers = IntArray(1).also { GLES20.glGenBuffers(1, it, 0) }
        vertexBuffer = buffers[0]
    }

    /**
     * Construye (via [MagnetosphereGeometry]) y dibuja la magnetosfera.
     *
     * @param mvp proyeccion * vista (mundo ya orientado; NUNCA el `mvp` del
     *   globo que ya incluye el `model` de la Tierra, para no doblar la rotacion).
     * @param sunDir direccion del Sol en el marco del mundo; de longitud nula
     *   o no finita no se dibuja.
     * @param bzNT componente Bz del IMF en nT; no finito => no se dibuja.
     * @param dpNPa presion dinamica en nPa; no finito => no se dibuja.
     * @param opacity opacidad global de la capa (aditiva).
     */
    fun draw(
        mvp: FloatArray,
        sunDir: FloatArray,
        bzNT: Float,
        dpNPa: Float,
        opacity: Float,
    ) {
        // Validacion usa programa/VAO/VBO validos, parametros finitos y
        // geometria con vertices finitos y de tamano par (GL_LINES).
        if (program == 0 || vao == 0 || vertexBuffer == 0) return
        if (!bzNT.isFinite() || !dpNPa.isFinite() || !opacity.isFinite()) return
        if (sunDir.size < 3) return

        val rot = rotorToSun(sunDir) ?: return

        val magPause = MagnetosphereGeometry.buildMagnetopause(bzNT, dpNPa)
        val dipole = MagnetosphereGeometry.buildDipoleFieldLines()
        // Intercalado pos(3)+color(3): concatenar los dos arrays en un solo
        // VBO y dibujarlos de una vez (ambos son GL_LINES del mismo layout).
        val geometry = concat(magPause, dipole)
        if (geometry.isEmpty()) return
        if (geometry.size % 6 != 0) return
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
            GLES20.glUniformMatrix3fv(uRot, 1, false, rot, 0)
            GLES20.glUniform1f(uOpacity, opacity)

            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
            GLES20.glBlendEquation(GLES20.GL_FUNC_ADD)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthMask(false)

            GLES30.glBindVertexArray(vao)
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, count)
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
        lastSunRot = null
    }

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

    /**
     * Matriz 3x3 que lleva (1,0,0) a `sunDir` normalizado, en column-major
     * (paridad con `HeliosphereView::setSunDirection`). Devuelve `null` si
     * `sunDir` es nulo o no finito.
     */
    private fun rotorToSun(sunDir: FloatArray): FloatArray? {
        val lenSq =
            sunDir[0] * sunDir[0] + sunDir[1] * sunDir[1] + sunDir[2] * sunDir[2]
        if (!(lenSq > 1e-10f)) return null
        val inv = 1f / kotlin.math.sqrt(lenSq)
        val s0 = sunDir[0] * inv
        val s1 = sunDir[1] * inv
        val s2 = sunDir[2] * inv

        // from = (1,0,0); cos de (from, s) = s.x
        val c = s0.coerceIn(-1f, 1f)
        if (c > 0.999999f) {
            return lastSunRot ?: IDENTITY3.copyOf()
        }
        if (c < -0.999999f) {
            // 180 deg sobre Z: (1,0,0) -> (-1,0,0)
            return ROT_Z_PI
        }

        // axis = normalize(cross(from, s)) = normalize((0, -s.z, s.y))
        val axLen = kotlin.math.sqrt(s2 * s2 + s1 * s1)
        if (axLen < 1e-7f) return lastSunRot ?: IDENTITY3.copyOf()
        val axX = 0f
        val axY = -s2 / axLen
        val axZ = s1 / axLen

        val th = acos(c)
        val co = cos(th)
        val si = sin(th)
        val oneC = 1f - co
        val x = axX; val y = axY; val z = axZ

        // Matriz de rotacion estandar A (row-major por valores), almacenada
        // column-major: a = [A00, A10, A20, A01, A11, A21, A02, A12, A22].
        val aM = FloatArray(9)
        aM[0] = co + x * x * oneC       // A00
        aM[1] = y * x * oneC + z * si   // A10
        aM[2] = z * x * oneC - y * si   // A20
        aM[3] = x * y * oneC - z * si   // A01
        aM[4] = co + y * y * oneC       // A11
        aM[5] = z * y * oneC + x * si   // A21
        aM[6] = x * z * oneC + y * si   // A02
        aM[7] = y * z * oneC - x * si   // A12
        aM[8] = co + z * z * oneC       // A22
        lastSunRot = aM
        return aM
    }

    private fun concat(vararg arrays: FloatArray): FloatArray {
        var total = 0
        for (a in arrays) total += a.size
        if (total == 0) return FloatArray(0)
        val out = FloatArray(total)
        var o = 0
        for (a in arrays) {
            a.copyInto(out, o)
            o += a.size
        }
        return out
    }

    private fun FloatArray.toFloatBuffer(): FloatBuffer =
        ByteBuffer.allocateDirect(size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(this)
            .also { it.position(0) }

    private companion object {
        private const val TAG = "MagnetosphereRenderer"

        private val IDENTITY3 = floatArrayOf(
            1f, 0f, 0f,
            0f, 1f, 0f,
            0f, 0f, 1f,
        )

        /** Rotacion 180 deg sobre Z: column-major de diag(-1,-1,1). */
        private val ROT_Z_PI = floatArrayOf(
            -1f, 0f, 0f,
            0f, -1f, 0f,
            0f, 0f, 1f,
        )

        private const val VERT = """
uniform mat4 uMvp;
uniform mat3 uRot;
in vec3 aPosition;
in vec3 aColor;
out vec3 vColor;

void main() {
    gl_Position = uMvp * vec4(uRot * aPosition, 1.0);
    vColor = aColor;
}
"""

        private const val FRAG = """
precision mediump float;

uniform float uOpacity;
in vec3 vColor;
out vec4 fragColor;

void main() {
    // Aditivo: el color por vertice ya trae la intensidad; la opacidad global
    // escala la contribucion sin premultiplicar alpha.
    fragColor = vec4(vColor * uOpacity, 1.0);
}
"""
    }
}