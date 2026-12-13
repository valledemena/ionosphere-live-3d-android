package com.valledemena.ionosphere.gl

import android.opengl.GLES20
import android.opengl.GLES30
import android.util.Log
import com.valledemena.ionosphere.core.SolarWindRiver

/**
 * Capa GL del rio de viento solar 3D (paridad F10-r5 con desktop), consumiendo
 * las posiciones de particula que produce `core/SolarWindRiverSim` (otra
 * sesion). La parte IMPORTANTE: es SOLO visual declarado; NO porta la fisica
 * de captura DW.74 (tested_, entrySm, footprints, cadena cuspide/transporte),
 * que queda fuera de alcance.
 *
 * - `draw` recibe las posiciones intercaladas xyz `COUNT*3` en el marco solar
 *   (+x al Sol, R_E) y el rotor 3x3 [rotToSun] que las lleva al mundo (mismo
 *   arreglo que `HeliosphereView::setSunDirection`), ya calculado por el
 *   llamador. El shader aplica `uMvp * (uRot * pos)`.
 * - Se dibuja como puntos (`GL_POINTS`, ES 300) con un punto nucleo + halo
 *   suave: `gl_PointSize` se fija por uniforme y distancia (`uPixelScale / w`),
 *   y el fragment usa `gl_PointCoord` para un nucleo brillante (cian) que se
 *   desvanece en un halo tenue (aditivo).
 * - Aditivo (GL_ONE/GL_ONE), depth test ON contra el globo y depth mask OFF,
 *   estado GL restaurado al salir (GlState.capture/restore).
 * - Sin datos validos (positions vacia o no finita, o sin COUNT*3 floats
 *   finitos) no dibuja: no se inventa el rio.
 */
internal class SolarWindRiverRenderer {

    private var program = 0
    private var vao = 0
    private var vertexBuffer = 0
    private var count = 0

    private var aPosition = -1
    private var uMvp = -1
    private var uRot = -1
    private var uPixelScale = -1
    private var uOpacity = -1

    fun init() {
        program = ShaderProgram.createOrZero(VERT, FRAG)
        if (program == 0) return   // sin shader la capa queda desactivada
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uRot = GLES20.glGetUniformLocation(program, "uRot")
        uPixelScale = GLES20.glGetUniformLocation(program, "uPixelScale")
        uOpacity = GLES20.glGetUniformLocation(program, "uOpacity")

        vao = IntArray(1).also { GLES30.glGenVertexArrays(1, it, 0) }[0]
        val buffers = IntArray(1).also { GLES20.glGenBuffers(1, it, 0) }
        vertexBuffer = buffers[0]
    }

    /**
     * Dibuja el rio como puntos aditivos (nucleo + halo) sobre las posiciones
     * recibidas.
     *
     * @param mvp proyeccion * vista (mundo ya orientado; NUNCA el `mvp` del
     *   globo que ya incluye el `model` de la Tierra, para no doblar la rotacion).
     * @param rotToSun matriz 3x3 que lleva (1,0,0) solar a `sunDir` (mundo).
     * @param positions `COUNT*3` floats xyz en el marco solar (R_E).
     * @param pixelScale base de tamano del punto (px por unidad de clip); lo
     *   ajusta el llamador segun la resolucion/zoom.
     * @param opacity opacidad global del rio (aditiva).
     */
    fun draw(
        mvp: FloatArray,
        rotToSun: FloatArray,
        positions: FloatArray,
        pixelScale: Float,
        opacity: Float,
    ) {
        if (program == 0 || vao == 0 || vertexBuffer == 0) return
        if (!pixelScale.isFinite() || !opacity.isFinite()) return
        if (rotToSun.size < 9) return
        // Sin COUNT*3 floats finitos no se dibuja (no se inventa el rio).
        if (positions.size < SolarWindRiver.COUNT * 3) return
        if (!allFinite(positions)) return

        val saved = GlState.capture()
        try {
            upload(positions)
            if (count < 1) return

            GLES20.glUseProgram(program)
            GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES20.glUniformMatrix3fv(uRot, 1, false, rotToSun, 0)
            GLES20.glUniform1f(uPixelScale, pixelScale)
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

    private fun upload(positions: FloatArray) {
        count = positions.size / 3
        GLES30.glBindVertexArray(vao)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vertexBuffer)
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER,
            positions.size * 4,
            positions.toFloatBuffer(),
            GLES20.GL_DYNAMIC_DRAW,
        )
        GLES20.glEnableVertexAttribArray(aPosition)
        GLES20.glVertexAttribPointer(aPosition, 3, GLES20.GL_FLOAT, false, 3 * 4, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES30.glBindVertexArray(0)
    }

    private companion object {
        private const val TAG = "SolarWindRiverRenderer"

        private const val VERT = """
uniform mat4 uMvp;
uniform mat3 uRot;
uniform float uPixelScale;
in vec3 aPosition;
out float vAlpha;

void main() {
    vec4 clip = uMvp * vec4(uRot * aPosition, 1.0);
    gl_Position = clip;
    // Tamano del punto por distancia (perspectiva): mayor cerca, menor lejos.
    float dist = max(clip.w, 1e-4);
    gl_PointSize = uPixelScale / dist;
    vAlpha = 1.0;
}
"""

        private const val FRAG = """
precision mediump float;

uniform float uOpacity;
in float vAlpha;
out vec4 fragColor;

void main() {
    // Nucleo (cian) + halo suave (aditivo) via gl_PointCoord: centro brillante
    // que se desvanece hacia el borde. Color declarado del rio.
    vec2 d = gl_PointCoord - vec2(0.5);
    float r = length(d) * 2.0;            // 0 centro, 1 borde
    float core = smoothstep(0.45, 0.05, r); // nucleo
    float halo = smoothstep(1.0, 0.25, r);  // halo mas amplio y tenue
    float a = (0.9 * core + 0.35 * halo) * vAlpha;
    vec3 col = mix(vec3(0.2, 0.7, 1.0), vec3(1.0), core); // cian -> nucleo blanco
    fragColor = vec4(col * a * uOpacity, 1.0);
}
"""
    }
}