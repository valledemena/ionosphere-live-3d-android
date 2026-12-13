package com.valledemena.ionosphere.gl

import android.opengl.GLES20
import android.opengl.GLES30
import com.valledemena.ionosphere.core.GeospaceOverlayGeometry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.sin

/**
 * Capa GL de overlays geospace (F10-r1B, paridad desktop): anillo Dst + grey
 * line, consumiendo la geometria pura de [GeospaceOverlayGeometry].
 *
 * - Anillo Dst en el plano ecuatorial (XZ): radio y color de
 *   [GeospaceOverlayGeometry.dstRingRadiusRe] / [dstRingColor], con el dato
 *   real de `HudStore.dst()` (no se inventa un radio).
 * - Grey line (banda del terminador): [GeospaceOverlayGeometry.greylinePoints]
 *   con el `sunDir` del frame.
 * - Pos(3)+col(3) intercalado, `GL_LINES`, unidades R_E; marco geografico
 *   (rota con el globo) => `mvp`.
 * - Aditivo (GL_ONE/GL_ONE), depth test ON y depth mask OFF, estado GL con
 *   [GlState]. Sin Dst finito o sunDir invalido no dibuja su parte; nunca
 *   inventa datos.
 */
internal class GeospaceOverlayRenderer {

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
     * Construye y dibuja el anillo Dst + greyline.
     *
     * @param mvp proyeccion * vista * model de la Tierra (marco geografico).
     * @param dstNT Dst actual (nT); no finito => no se dibuja el anillo.
     * @param sunDir direccion del Sol en el mundo; nulo/invalido => no greyline.
     * @param opacity opacidad global (aditiva).
     */
    fun draw(
        mvp: FloatArray,
        dstNT: Double,
        sunDir: FloatArray,
        opacity: Float,
    ) {
        if (program == 0 || vao == 0 || vertexBuffer == 0) return
        if (!opacity.isFinite()) return

        // Geometria: anillo Dst (si hay dato) + greyline (si sunDir valido).
        val builders = mutableListOf<FloatArray>()
        if (dstNT.isFinite()) {
            val r = GeospaceOverlayGeometry.dstRingRadiusRe(dstNT)
            val col = GeospaceOverlayGeometry.dstRingColor(dstNT)
            if (r.isFinite() && r > 0.0 && col.size >= 3) {
                builders.add(buildRing(r.toFloat(), col[0], col[1], col[2]))
            }
        }
        if (sunDir.size >= 3) {
            val grey = GeospaceOverlayGeometry.greylinePoints(sunDir)
            if (grey.isNotEmpty()) builders.add(grey)
        }
        if (builders.isEmpty()) return
        val geometry = concat(builders)
        if (geometry.isEmpty() || geometry.size % 6 != 0) return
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

    /** Anillo en el plano ecuatorial XZ con radio [r] R_E y color [cr]/[cg]/[cb]. */
    private fun buildRing(r: Float, cr: Float, cg: Float, cb: Float): FloatArray {
        val segs = RING_SEGS
        val out = FloatArray(segs * 2 * 6)
        var o = 0
        for (i in 0 until segs) {
            val a0 = 2.0 * Math.PI * i / segs
            val a1 = 2.0 * Math.PI * (i + 1) / segs
            writeVertex(out, o, cos(a0).toFloat() * r, 0f, sin(a0).toFloat() * r, cr, cg, cb)
            o += 6
            writeVertex(out, o, cos(a1).toFloat() * r, 0f, sin(a1).toFloat() * r, cr, cg, cb)
            o += 6
        }
        return out
    }

    private fun writeVertex(out: FloatArray, o: Int, x: Float, y: Float, z: Float, r: Float, g: Float, b: Float) {
        out[o] = x; out[o + 1] = y; out[o + 2] = z
        out[o + 3] = r; out[o + 4] = g; out[o + 5] = b
    }

    private fun concat(arrs: List<FloatArray>): FloatArray {
        var total = 0
        for (a in arrs) total += a.size
        if (total == 0) return FloatArray(0)
        val out = FloatArray(total)
        var o = 0
        for (a in arrs) { a.copyInto(out, o); o += a.size }
        return out
    }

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
        const val RING_SEGS = 96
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