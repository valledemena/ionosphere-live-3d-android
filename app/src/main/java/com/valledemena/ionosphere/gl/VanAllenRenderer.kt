package com.valledemena.ionosphere.gl

import android.opengl.GLES20
import android.opengl.GLES30
import com.valledemena.ionosphere.core.VanAllenGeometry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Capa GL de cinturones de Van Allen (F10-r1A, paridad desktop), consumiendo la
 * geometria pura de [VanAllenGeometry.buildBelts].
 *
 * - Dos toros (L=1.5 y L=4.2-0.08*Kp) con eje dipolar IGRF, pos(3)+col(3)
 *   intercalado, `GL_LINES`, unidades R_E. El eje lo aporta el llamador.
 * - Marco geografico/dipolar (rota con el globo): [draw] recibe `mvp`
 *   (proyeccion * vista * model de la Tierra).
 * - Aditivo (GL_ONE/GL_ONE), depth test ON y depth mask OFF, estado GL con
 *   [GlState]. Interfaz de [VanAllenGeometry] escrita por otra sesion: esta
 *   capa solo la consume, nunca la edita. Sin Kp finito o geometria vacia no
 *   dibuja: no se inventa cinturon.
 */
internal class VanAllenRenderer {

    private var program = 0
    private var vao = 0
    private var vertexBuffer = 0
    private var count = 0

    private var aPosition = -1
    private var aColor = -1
    private var uMvp = -1
    private var uOpacity = -1

    fun init() {
        program = ShaderProgram.createOrZero(VERT, FRAG)
        if (program == 0) return   // sin shader la capa queda desactivada
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        aColor = GLES20.glGetAttribLocation(program, "aColor")
        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uOpacity = GLES20.glGetUniformLocation(program, "uOpacity")

        vao = IntArray(1).also { GLES30.glGenVertexArrays(1, it, 0) }[0]
        val buffers = IntArray(1).also { GLES20.glGenBuffers(1, it, 0) }
        vertexBuffer = buffers[0]
    }

    /**
     * Construye (via [VanAllenGeometry.buildBelts]) y dibuja los cinturones.
     *
     * @param mvp proyeccion * vista * model de la Tierra (marco geografico).
     * @param kp indice Kp para el L-shell exterior; no finito => no dibuja.
     * @param axis eje dipolar IGRF normalizado (3 floats).
     * @param opacity opacidad global (aditiva).
     */
    fun draw(
        mvp: FloatArray,
        kp: Double,
        axis: FloatArray,
        opacity: Float,
    ) {
        if (program == 0 || vao == 0 || vertexBuffer == 0) return
        if (!opacity.isFinite()) return
        if (!kp.isFinite() || axis.size < 3) return

        val geometry = VanAllenGeometry.buildBelts(kp, axis)
        if (geometry.isEmpty()) return
        if (geometry.size % 6 != 0) return
        if (!allFinite(geometry)) return
        val lines = geometry.size / 6
        if (lines < 2 || lines % 2 != 0) return   // GL_LINES: >=1 linea, par

        val saved = GlState.capture()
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
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, count)
            GLES30.glBindVertexArray(0)
        } finally {
            saved.restore()
        }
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

    private fun allFinite(a: FloatArray): Boolean {
        for (v in a) if (!v.isFinite()) return false
        return true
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

    private fun FloatArray.toFloatBuffer(): FloatBuffer =
        ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder())
            .asFloatBuffer().put(this).also { it.position(0) }

    private companion object {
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
    fragColor = vec4(vColor * uOpacity, 1.0);
}
"""
    }
}