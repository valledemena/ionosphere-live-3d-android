package com.valledemena.ionosphere.gl

import android.opengl.GLES20
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Random
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Fondo estelar (paridad con desktop): 4000 estrellas en una esfera unitaria.
 *
 * La proyeccion usa SOLO la rotacion de la vista (`vec4(aPos, 0.0)`) y empuja
 * el resultado al far plane, de modo que las estrellas quedan de fondo a
 * cualquier zoom. En desktop eran una esfera de radio 20 que, al alejar la
 * camara, acababa dentro de la escena.
 *
 * Sin dependencias de Android en la generacion (Random con semilla fija):
 * determinista y testeable.
 */
class StarfieldRenderer {

    private var program = 0
    private var vao = 0
    private var vbo = 0
    private var count = 0
    private var uView = -1
    private var uProjection = -1
    private var uTime = -1
    private var aPos = -1
    private var aColor = -1
    private var aSize = -1

    fun init() {
        program = ShaderProgram.createOrZero(VERT, FRAG)
        if (program == 0) return   // sin shader la capa queda desactivada
        uView = GLES20.glGetUniformLocation(program, "uView")
        uProjection = GLES20.glGetUniformLocation(program, "uProjection")
        uTime = GLES20.glGetUniformLocation(program, "uTime")
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aColor = GLES20.glGetAttribLocation(program, "aColor")
        aSize = GLES20.glGetAttribLocation(program, "aSize")

        val data = buildStarData(SEED, STAR_COUNT)
        count = data.size / FLOATS_PER_STAR
        val buffer: FloatBuffer =
            ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(data).position(0)

        val ids = IntArray(2)
        GLES30.glGenVertexArrays(1, ids, 0)
        vao = ids[0]
        GLES30.glGenBuffers(1, ids, 1)
        vbo = ids[1]
        GLES30.glBindVertexArray(vao)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER,
            data.size * 4,
            buffer,
            GLES20.GL_STATIC_DRAW,
        )
        val stride = FLOATS_PER_STAR * 4
        if (aPos >= 0) {
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, stride, 0)
        }
        if (aColor >= 0) {
            GLES20.glEnableVertexAttribArray(aColor)
            GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, stride, 3 * 4)
        }
        if (aSize >= 0) {
            GLES20.glEnableVertexAttribArray(aSize)
            GLES20.glVertexAttribPointer(aSize, 1, GLES20.GL_FLOAT, false, stride, 6 * 4)
        }
        GLES30.glBindVertexArray(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    fun draw(view: FloatArray, projection: FloatArray, timeSec: Float) {
        if (program == 0 || vao == 0 || count == 0) return
        // Captura/restauracion completa (revision P2-1: antes reseteaba a ciegas).
        val depthWas = GLES20.glIsEnabled(GLES20.GL_DEPTH_TEST)
        val blendWas = GLES20.glIsEnabled(GLES20.GL_BLEND)
        val blendSrc = IntArray(1); GLES20.glGetIntegerv(GLES20.GL_BLEND_SRC_RGB, blendSrc, 0)
        val blendDst = IntArray(1); GLES20.glGetIntegerv(GLES20.GL_BLEND_DST_RGB, blendDst, 0)
        val depthMask = BooleanArray(1); GLES20.glGetBooleanv(GLES20.GL_DEPTH_WRITEMASK, depthMask, 0)
        val prevProgram = IntArray(1); GLES20.glGetIntegerv(GLES20.GL_CURRENT_PROGRAM, prevProgram, 0)
        val prevVao = IntArray(1); GLES30.glGetIntegerv(GLES30.GL_VERTEX_ARRAY_BINDING, prevVao, 0)
        val prevAb = IntArray(1); GLES20.glGetIntegerv(GLES20.GL_ARRAY_BUFFER_BINDING, prevAb, 0)
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(uView, 1, false, view, 0)
        GLES20.glUniformMatrix4fv(uProjection, 1, false, projection, 0)
        GLES20.glUniform1f(uTime, timeSec)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES30.glBindVertexArray(vao)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, count)
        GLES30.glBindVertexArray(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, prevAb[0])
        GLES30.glBindVertexArray(prevVao[0])
        GLES20.glUseProgram(prevProgram[0])
        GLES20.glBlendFunc(blendSrc[0], blendDst[0])
        GLES20.glDepthMask(depthMask[0])
        if (blendWas) GLES20.glEnable(GLES20.GL_BLEND) else GLES20.glDisable(GLES20.GL_BLEND)
        if (depthWas) GLES20.glEnable(GLES20.GL_DEPTH_TEST) else GLES20.glDisable(GLES20.GL_DEPTH_TEST)
    }

    fun release() {
        if (vbo != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
            vbo = 0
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

    companion object {
        const val SEED = 42
        const val STAR_COUNT = 4000
        private const val FLOATS_PER_STAR = 7  // pos(3) + color(3) + size(1)

        /**
         * Genera pos(3) + color(3) + tamano(1) por estrella. Logica pura (Random
         * con semilla fija): misma salida en cada ejecucion y en cualquier device.
         */
        fun buildStarData(seed: Int, n: Int): FloatArray {
            val rng = Random(seed.toLong())
            val out = FloatArray(n * FLOATS_PER_STAR)
            // Normal del plano galactico (banda de la Via Lactea inclinada).
            var nx = 0.42f
            var ny = 0.88f
            var nz = -0.22f
            val nl = sqrt(nx * nx + ny * ny + nz * nz)
            nx /= nl; ny /= nl; nz /= nl
            var placed = 0
            while (placed < n) {
                val theta = (2.0 * Math.PI * rng.nextFloat()).toFloat()
                val phi = acos((2.0 * rng.nextFloat() - 1.0).toFloat())
                val x = sin(phi) * cos(theta)
                val y = cos(phi)
                val z = sin(phi) * sin(theta)
                // Banda: se acepta mas cerca del plano galactico.
                val b = x * nx + y * ny + z * nz
                val accept = 0.12f + 0.88f * exp(-(b / 0.28f).pow(2))
                if (rng.nextFloat() > accept) continue
                // Magnitud: muchas debiles, pocas brillantes.
                var mag = rng.nextFloat().pow(2.2f) * 6.5f - 0.4f * exp(-(b / 0.2f).pow(2))
                if (mag < 0f) mag = 0f
                // Tinte por temperatura: calido <-> blanco <-> azul frio.
                val t = rng.nextFloat()
                val r: Float
                val g: Float
                val bl: Float
                if (t < 0.5f) {
                    val k = t * 2f
                    r = 1f; g = 0.75f + 0.25f * k; bl = 0.55f + 0.45f * k
                } else {
                    val k = (t - 0.5f) * 2f
                    r = 1f - 0.35f * k; g = 1f - 0.20f * k; bl = 1f
                }
                val o = placed * FLOATS_PER_STAR
                out[o] = x; out[o + 1] = y; out[o + 2] = z
                out[o + 3] = r; out[o + 4] = g; out[o + 5] = bl
                out[o + 6] = (1f + (6.5f - mag) * 0.45f).coerceIn(1f, 4f)
                placed++
            }
            return out
        }
    }

    private val VERT = """
in vec3 aPos;
in vec3 aColor;
in float aSize;
uniform mat4 uView, uProjection;
uniform float uTime;
out vec3 vColor;
out float vAlpha;
void main() {
    // Fondo real: solo rotacion (sin traslacion de camara) y al far plane.
    vec4 vp = uView * vec4(aPos, 0.0);
    gl_Position = uProjection * vp;
    gl_Position.z = gl_Position.w * 0.9999;
    gl_PointSize = aSize;
    vColor = aColor;
    vAlpha = 0.8 + 0.2 * sin(uTime * 0.5 + aPos.x * 10.0);
}
"""

    private val FRAG = """
precision mediump float;
in vec3 vColor;
in float vAlpha;
out vec4 fragColor;
void main() {
    vec2 c = gl_PointCoord * 2.0 - 1.0;
    float d = dot(c, c);
    float a = smoothstep(1.0, 0.0, d) * vAlpha;
    fragColor = vec4(vColor, a);
}
"""
}
