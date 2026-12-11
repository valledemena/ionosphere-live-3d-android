package com.valledemena.ionosphere.gl

import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.Matrix
import com.valledemena.ionosphere.core.SphereMesh
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.cos
import kotlin.math.sin

/**
 * Luna (paridad con desktop): esfera texturizada e iluminada por el Sol.
 *
 * MODELO declarado, no efemeride: orbita circular de [ORBIT_RE] R_E en el plano
 * XZ con angulo = t * [OMEGA] rad/s (reloj de pared). El radio ilustrativo es
 * [RADIUS_RE] (el real seria ~0.27): se declara para que sea visible a la
 * distancia de camara habitual.
 *
 * La textura la carga el llamador (GlobeRenderer reusa su uploader de assets);
 * si no hay textura se dibuja el color plano declarado.
 */
class MoonRenderer {

    private val mesh = SphereMesh.unitSphere(rings = 24, segments = 48)
    private var program = 0
    private var vao = 0
    private var positionBuffer = 0
    private var normalBuffer = 0
    private var uvBuffer = 0
    private var indexBuffer = 0
    private var uMvp = -1
    private var uModel = -1
    private var uSunDir = -1
    private var uTex = -1
    private var uHasTex = -1
    private var aPos = -1
    private var aNormal = -1
    private var aUv = -1
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)

    fun init() {
        program = ShaderProgram.create(VERT, FRAG)
        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uModel = GLES20.glGetUniformLocation(program, "uModel")
        uSunDir = GLES20.glGetUniformLocation(program, "uSunDir")
        uTex = GLES20.glGetUniformLocation(program, "uTex")
        uHasTex = GLES20.glGetUniformLocation(program, "uHasTex")
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aNormal = GLES20.glGetAttribLocation(program, "aNormal")
        aUv = GLES20.glGetAttribLocation(program, "aUv")
        uploadMesh()
    }

    /**
     * @param viewProjection proyeccion * vista
     * @param textureId textura equirectangular (0 = color plano declarado)
     * @param sunDir direccion del Sol en el marco del mundo
     * @param timeSec reloj (segundos); el angulo orbital es modelo
     */
    fun draw(
        viewProjection: FloatArray,
        textureId: Int,
        sunDir: FloatArray,
        timeSec: Float,
    ) {
        if (program == 0 || vao == 0) return
        val angle = timeSec * OMEGA
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, cos(angle) * ORBIT_RE, 0f, sin(angle) * ORBIT_RE)
        Matrix.scaleM(model, 0, RADIUS_RE, RADIUS_RE, RADIUS_RE)
        Matrix.multiplyMM(mvp, 0, viewProjection, 0, model, 0)

        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(uModel, 1, false, model, 0)
        GLES20.glUniform3f(uSunDir, sunDir[0], sunDir[1], sunDir[2])
        GLES20.glUniform1i(uHasTex, if (textureId != 0) 1 else 0)
        if (textureId != 0) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLES20.glUniform1i(uTex, 0)
        }
        GLES30.glBindVertexArray(vao)
        GLES20.glDrawElements(
            GLES20.GL_TRIANGLES, mesh.indices.size, GLES20.GL_UNSIGNED_SHORT, 0,
        )
        GLES30.glBindVertexArray(0)
        if (textureId != 0) GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    fun release() {
        val buffers = intArrayOf(positionBuffer, normalBuffer, uvBuffer, indexBuffer)
        buffers.forEach { b ->
            if (b != 0) GLES20.glDeleteBuffers(1, intArrayOf(b), 0)
        }
        positionBuffer = 0; normalBuffer = 0; uvBuffer = 0; indexBuffer = 0
        if (vao != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
            vao = 0
        }
        if (program != 0) {
            GLES20.glDeleteProgram(program)
            program = 0
        }
    }

    private fun uploadMesh() {
        vao = IntArray(1).also { GLES30.glGenVertexArrays(1, it, 0) }[0]
        GLES30.glBindVertexArray(vao)
        positionBuffer = uploadFloatAttribute(aPos, mesh.positions, 3)
        normalBuffer = uploadFloatAttribute(aNormal, mesh.normals, 3)
        uvBuffer = uploadFloatAttribute(aUv, mesh.uvs, 2)
        val buffers = IntArray(1)
        GLES20.glGenBuffers(1, buffers, 0)
        indexBuffer = buffers[0]
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, indexBuffer)
        GLES20.glBufferData(
            GLES20.GL_ELEMENT_ARRAY_BUFFER,
            mesh.indices.size * 2,
            mesh.indices.toShortBuffer(),
            GLES20.GL_STATIC_DRAW,
        )
        GLES30.glBindVertexArray(0)
    }

    private fun uploadFloatAttribute(location: Int, data: FloatArray, components: Int): Int {
        val buffers = IntArray(1)
        GLES20.glGenBuffers(1, buffers, 0)
        val buffer = buffers[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer)
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER, data.size * 4, data.toFloatBuffer(), GLES20.GL_STATIC_DRAW,
        )
        GLES20.glEnableVertexAttribArray(location)
        GLES20.glVertexAttribPointer(location, components, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        return buffer
    }

    private fun FloatArray.toFloatBuffer(): FloatBuffer =
        ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder())
            .asFloatBuffer().also { it.put(this).position(0) }

    private fun ShortArray.toShortBuffer(): ShortBuffer =
        ByteBuffer.allocateDirect(size * 2).order(ByteOrder.nativeOrder())
            .asShortBuffer().also { it.put(this).position(0) }

    companion object {
        const val ORBIT_RE = 60f      // orbita modelo (R_E)
        const val RADIUS_RE = 1.0f     // radio ilustrativo (real ~0.27), declarado
        const val OMEGA = 0.02f       // rad/s, modelo no efemeride
    }

    private val VERT = """
in vec3 aPos;
in vec3 aNormal;
in vec2 aUv;
uniform mat4 uMvp, uModel;
uniform vec3 uSunDir;
out vec2 vUv;
out float vLight;
void main() {
    vUv = aUv;
    // La rotacion de modelo no cambia la normal de una esfera centrada.
    vLight = clamp(dot(normalize(aNormal), normalize(uSunDir)), 0.0, 1.0);
    gl_Position = uMvp * uModel * vec4(aPos, 1.0);
}
"""

    private val FRAG = """
precision mediump float;
in vec2 vUv;
in float vLight;
uniform sampler2D uTex;
uniform int uHasTex;
out vec4 fragColor;
void main() {
    vec3 base = (uHasTex == 1) ? texture(uTex, vUv).rgb : vec3(0.65, 0.67, 0.70);
    // Terminador suave + suelo ambiental declarado.
    float lum = 0.05 + 0.95 * vLight;
    fragColor = vec4(base * lum, 1.0);
}
"""
}
