package com.valledemena.ionosphere.gl

import android.opengl.GLES20
import android.opengl.GLES30
import android.util.Log
import com.valledemena.ionosphere.core.SatelliteGeometry
import com.valledemena.ionosphere.core.SatelliteGeometry.SatState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Capa GL de satelites 3D (paridad F6b con desktop), consumiendo la geometria
 * pura de [SatelliteGeometry.buildPoints].
 *
 * - Los satelites se pintan como `GL_POINTS` (pos3+col3 intercalado, 6 floats
 *   por vertice) en el marco geografico (lat/lon -> R_E), por lo que rota con
 *   el globo: [draw] recibe `mvp` (proyeccion * vista * model de la Tierra).
 * - [buildPoints] se recomputa SOLO cuando la lista de estados cambia (key
 *   barata: identidad de la lista); si es la misma lista no se re-suben.
 * - Shader propio con `u_mvp`, `u_pointSize` y `u_opacity` (GLES escribe
 *   `gl_PointSize` en el vertex shader; no hay GL_PROGRAM_POINT_SIZE).
 * - Interfaz de [SatelliteGeometry] escrita por otra sesion: esta capa solo la
 *   consume, nunca la edita. Sin estados validos o geometria vacia no dibuja:
 *   no se inventa un satelite.
 * - Aditivo (GL_ONE/GL_ONE), depth test ON contra el globo y depth mask OFF,
 *   estado GL restaurado al salir.
 */
internal class SatellitesRenderer {

    private var program = 0
    private var vao = 0
    private var vertexBuffer = 0
    private var count = 0

    private var aPosition = -1
    private var aColor = -1
    private var uMvp = -1
    private var uPointSize = -1
    private var uOpacity = -1

    private var lastStates: List<SatState>? = null
    private var built: FloatArray = FloatArray(0)

    fun init() {
        program = ShaderProgram.createOrZero(VERT, FRAG)
        if (program == 0) return   // sin shader la capa queda desactivada
        if (program == 0) {
            Log.e(TAG, "fallo al compilar el programa de satelites")
            return
        }
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        aColor = GLES20.glGetAttribLocation(program, "aColor")
        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uPointSize = GLES20.glGetUniformLocation(program, "uPointSize")
        uOpacity = GLES20.glGetUniformLocation(program, "uOpacity")

        vao = IntArray(1).also { GLES30.glGenVertexArrays(1, it, 0) }[0]
        val buffers = IntArray(1).also { GLES20.glGenBuffers(1, it, 0) }
        vertexBuffer = buffers[0]
    }

    /**
     * Dibuja los satelites como puntos.
     *
     * @param mvp proyeccion * vista * model de la Tierra (marco geografico).
     * @param states estados de satelites a dibujar; vacios o invalidos => no.
     * @param pointSize tamano del punto en px (GL_POINTS).
     * @param opacity opacidad global de la capa (aditiva).
     */
    fun draw(
        mvp: FloatArray,
        states: List<SatState>,
        pointSize: Float,
        opacity: Float,
    ) {
        // Validacion usa programa/VAO/VBO validos y opacidad/size finitos.
        if (program == 0 || vao == 0 || vertexBuffer == 0) return
        if (!pointSize.isFinite() || !opacity.isFinite()) return

        // key barato: si es la misma lista no se recomputa buildPoints.
        if (states !== lastStates) {
            built = SatelliteGeometry.buildPoints(states)
            lastStates = states
        }
        val geometry = built
        if (geometry.isEmpty()) return
        if (geometry.size % 6 != 0) return
        if (!allFinite(geometry)) return
        val points = geometry.size / 6
        if (points < 1) return   // GL_POINTS: >=1 punto

        // DEVUELVE el estado GL que esta capa va a tocar al valor previo:
        // DEPTH_TEST, BLEND, blend func RGB+alpha, blend equation RGB+alpha,
        // depth mask, CURRENT_PROGRAM, VAO (VERTEX_ARRAY_BINDING) y
        // ARRAY_BUFFER. Se captura ANTES de upload/draw y se restaura al final
        // (even si algo lanza), conservando el estado que no se toco.
        val saved = GlState.capture()
        try {
            upload(geometry)
            if (count < 1) return

            GLES20.glUseProgram(program)
            GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES20.glUniform1f(uPointSize, pointSize)
            GLES20.glUniform1f(uOpacity, opacity)

            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
            GLES20.glBlendEquation(GLES20.GL_FUNC_ADD)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthMask(false)

            GLES30.glBindVertexArray(vao)
            GLES20.glDrawArrays(GLES20.GL_POINTS, 0, count)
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
        lastStates = null
        built = FloatArray(0)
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

    /** True si todos los floats del buffer son finitos (barato, pre-upload). */
    private fun allFinite(a: FloatArray): Boolean {
        for (v in a) if (!v.isFinite()) return false
        return true
    }



    private companion object {
        private const val TAG = "SatellitesRenderer"

        private const val VERT = """
uniform mat4 uMvp;
uniform float uPointSize;
in vec3 aPosition;
in vec3 aColor;
out vec3 vColor;

void main() {
    vec4 clip = uMvp * vec4(aPosition, 1.0);
    gl_Position = clip;
    // Escala con la distancia (paridad de lectura con las demas capas): el
    // punto fijo de 4 px era ~1 mm en pantalla a la distancia de camara
    // habitual (auditoria F8). Se acota para no tapar el globo al acercarse.
    float depth = max(clip.w, 0.5);
    gl_PointSize = clamp(uPointSize * 6.0 / depth, uPointSize * 0.5, uPointSize * 3.0);
    vColor = aColor;
}
"""

        private const val FRAG = """
precision mediump float;

uniform float uOpacity;
in vec3 vColor;
out vec4 fragColor;

void main() {
    // Aditivo: el color por vertice escala por la opacidad global.
    fragColor = vec4(vColor * uOpacity, 1.0);
}
"""
    }
}