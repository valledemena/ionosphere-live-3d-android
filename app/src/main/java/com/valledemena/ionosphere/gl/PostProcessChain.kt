package com.valledemena.ionosphere.gl

import android.opengl.GLES20
import android.opengl.GLES30
import com.valledemena.ionosphere.render.BloomPass
import com.valledemena.ionosphere.render.GodRaysPass
import com.valledemena.ionosphere.render.ToneMapPass

/**
 * Slice C (R4 ii): cadena de post-proceso real.
 *
 * Secuencia por frame:
 *   scene HDR -> bloom (umbral + horizontal + vertical) -> ACES tone map
 *   -> grade (vigneta/grano/CA, solo si gradeEnabled) -> god-rays post-ACES
 *   -> default framebuffer.
 *
 * El grade (F7) corre DESPUES del tone map, sobre el LDR ya sRGB, porque es un
 * look de salida (estetico, no fisico) que debe afectar a los pixeles que se
 * muestran; si ninguna vigneta/grano/CA esta activa la salida es identica.
 *
 * Todo el estado GL que toca se restaura en [render]; el host recupera
 * depth test y viewport on-screen.
 */
class PostProcessChain(
    private val width: Int,
    private val height: Int,
    private val halfFloat: Boolean,
) {
    private var quadVao = 0
    private var quadVbo = 0

    private var thresholdProgram = 0
    private var horizontalProgram = 0
    private var verticalProgram = 0
    private var toneProgram = 0
    private var godRaysProgram = 0
    private var gradeProgram = 0

    private var bloomFboA = 0
    private var bloomTexA = 0
    private var bloomFboB = 0
    private var bloomTexB = 0
    private var ldrFbo = 0
    private var ldrTex = 0
    private var gradeFbo = 0
    private var gradeTex = 0
    // Mip downs: nivel i a res bloomWidth/2^(i+1) (1/4, 1/8, 1/16 del HDR).
    private val mipA = IntArray(MIP_LEVELS)
    private val mipTexA = IntArray(MIP_LEVELS)
    private val mipB = IntArray(MIP_LEVELS)
    private val mipTexB = IntArray(MIP_LEVELS)
    private val mipW = IntArray(MIP_LEVELS)
    private val mipH = IntArray(MIP_LEVELS)
    private var mipCombineFbo = 0
    private var mipCombineTex = 0

    private val bloomWidth = maxOf(1, width / 2)
    private val bloomHeight = maxOf(1, height / 2)

    private var uThreshold = -1
    private var uBlurDirection = -1
    private var uToneScene = -1
    private var uToneBloom = -1
    private var uToneBloomStrength = -1
    private var uToneExposure = -1
    private var uRaysScene = -1
    private var uRaysSun = -1
    private var uRaysAspect = -1
    private var uRaysDecay = -1
    private var uRaysMaxRadius = -1
    private var uRaysGain = -1

    // ---- Pase de grade (F7): vigneta/grano/CA sobre el LDR tone-mapped ----
    private var uGradeScene = -1
    private var uGradeVignette = -1
    private var uGradeGrain = -1
    private var uGradeCa = -1
    private var uGradeTime = -1
    private var uGradeResolution = -1

    // ---- Bloom por cadena mip (F10-r1C): 3 down + subida aditiva ----
    private var mipCombineProgram = 0
    private var uCombScene = -1
    private var uCombM0 = -1
    private var uCombM1 = -1
    private var uCombM2 = -1

    private var ready = false

    /** Interruptor del pase de grade (estetico, no fisico). OFF por defecto. */
    private var gradeEnabled = false
    private var gradeVignette = 0f
    private var gradeGrain = 0f
    private var gradeCa = 0f
    private var gradeTimeSec = 0f

    /** Ganancia del bloom en el tone map; 0 lo apaga para la medicion W11. */
    var bloomStrength: Float = BloomPass.STRENGTH

    /**
     * F10-r1C: bloom por cadena mip (3 down 1/4,1/8,1/16 + subida aditiva sobre
     * el bloom base 1/2). OFF por defecto; con OFF la salida es identica.
     */
    private var bloomMipsEnabled = false

    fun setBloomMipsEnabled(enabled: Boolean) {
        bloomMipsEnabled = enabled
    }

    /**
     * Enciende/apaga el pase de grade (estetico, no fisico). OFF por defecto.
     */
    fun setGradeEnabled(enabled: Boolean) {
        gradeEnabled = enabled
    }

    /**
     * Parametros del grade: vigneta, grano y aberracion cromatica, clamp 0..1.
     * Con 0 todos, la salida es identica (neutro).
     */
    fun setGrade(vignette: Float, grain: Float, ca: Float) {
        gradeVignette = vignette.coerceIn(0f, 1f)
        gradeGrain = grain.coerceIn(0f, 1f)
        gradeCa = ca.coerceIn(0f, 1f)
    }

    /** Avanza el reloj del grano (grano quieto no 'vive'). */
    fun setGradeTime(sec: Float) {
        if (sec.isFinite()) gradeTimeSec = sec
    }

    fun isReady(): Boolean = ready

    fun init() {
        try {
            val vao = IntArray(1)
            GLES30.glGenVertexArrays(1, vao, 0)
            quadVao = vao[0]
            GLES30.glBindVertexArray(quadVao)
            val verts = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
            val buffers = IntArray(1)
            GLES20.glGenBuffers(1, buffers, 0)
            quadVbo = buffers[0]
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVbo)
            GLES20.glBufferData(
                GLES20.GL_ARRAY_BUFFER,
                verts.size * 4,
                verts.toFloatBuffer(),
                GLES20.GL_STATIC_DRAW,
            )
            GLES20.glEnableVertexAttribArray(0)
            GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, 0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
            GLES30.glBindVertexArray(0)

            thresholdProgram = ShaderProgram.create(QUAD_VERT, BloomPass.THRESHOLD_FRAGMENT)
            horizontalProgram = ShaderProgram.create(QUAD_VERT, BloomPass.HORIZONTAL_FRAGMENT)
            verticalProgram = ShaderProgram.create(QUAD_VERT, BloomPass.VERTICAL_FRAGMENT)
            toneProgram = ShaderProgram.create(QUAD_VERT, ToneMapPass.FRAGMENT)
            godRaysProgram = ShaderProgram.create(QUAD_VERT, GodRaysPass.FRAGMENT)
            gradeProgram = ShaderProgram.create(QUAD_VERT, GradePass.FRAGMENT)

            uThreshold = GLES20.glGetUniformLocation(thresholdProgram, "uThreshold")
            uBlurDirection = GLES20.glGetUniformLocation(horizontalProgram, "uDirection")
            uToneScene = GLES20.glGetUniformLocation(toneProgram, "uScene")
            uToneBloom = GLES20.glGetUniformLocation(toneProgram, "uBloom")
            uToneBloomStrength = GLES20.glGetUniformLocation(toneProgram, "uBloomStrength")
            uToneExposure = GLES20.glGetUniformLocation(toneProgram, "uExposure")
            uRaysScene = GLES20.glGetUniformLocation(godRaysProgram, "uScene")
            uRaysSun = GLES20.glGetUniformLocation(godRaysProgram, "uSunScreen")
            uRaysAspect = GLES20.glGetUniformLocation(godRaysProgram, "uAspect")
            uRaysDecay = GLES20.glGetUniformLocation(godRaysProgram, "uDecay")
            uRaysMaxRadius = GLES20.glGetUniformLocation(godRaysProgram, "uMaxRadius")
            uRaysGain = GLES20.glGetUniformLocation(godRaysProgram, "uGain")
            uGradeScene = GLES20.glGetUniformLocation(gradeProgram, "uScene")
            uGradeVignette = GLES20.glGetUniformLocation(gradeProgram, "uVignette")
            uGradeGrain = GLES20.glGetUniformLocation(gradeProgram, "uGrain")
            uGradeCa = GLES20.glGetUniformLocation(gradeProgram, "uCa")
            uGradeTime = GLES20.glGetUniformLocation(gradeProgram, "uTimeSec")
            uGradeResolution = GLES20.glGetUniformLocation(gradeProgram, "uResolution")

            // F10-r1C: programa de combina aditiva de los 3 mips sobre el bloom.
            mipCombineProgram = ShaderProgram.create(QUAD_VERT, MIP_COMBINE_FRAGMENT)
            uCombScene = GLES20.glGetUniformLocation(mipCombineProgram, "uScene")
            uCombM0 = GLES20.glGetUniformLocation(mipCombineProgram, "uM0")
            uCombM1 = GLES20.glGetUniformLocation(mipCombineProgram, "uM1")
            uCombM2 = GLES20.glGetUniformLocation(mipCombineProgram, "uM2")

            val a = makeTarget(bloomWidth, bloomHeight)
            bloomFboA = a[0]
            bloomTexA = a[1]
            val b = makeTarget(bloomWidth, bloomHeight)
            bloomFboB = b[0]
            bloomTexB = b[1]
            val l = makeTarget(width, height)
            ldrFbo = l[0]
            ldrTex = l[1]
            val g = makeTarget(width, height)
            gradeFbo = g[0]
            gradeTex = g[1]

            // F10-r1C: mip downs (1/4, 1/8, 1/16 del HDR) + combine aditivo (1/2).
            for (i in 0 until MIP_LEVELS) {
                mipW[i] = maxOf(1, bloomWidth / (1 shl (i + 1)))
                mipH[i] = maxOf(1, bloomHeight / (1 shl (i + 1)))
                val a = makeTarget(mipW[i], mipH[i])
                mipA[i] = a[0]; mipTexA[i] = a[1]
                val b = makeTarget(mipW[i], mipH[i])
                mipB[i] = b[0]; mipTexB[i] = b[1]
            }
            val comb = makeTarget(bloomWidth, bloomHeight)
            mipCombineFbo = comb[0]
            mipCombineTex = comb[1]

            ready = bloomFboA != 0 && bloomFboB != 0 && ldrFbo != 0 && gradeFbo != 0
        } catch (e: Throwable) {
            ready = false
            release()
        }
    }

    private fun makeTarget(w: Int, h: Int): IntArray {
        val f = IntArray(1)
        GLES30.glGenFramebuffers(1, f, 0)
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        val tex = t[0]
        val format = if (halfFloat) GLES30.GL_RGBA16F else GLES30.GL_RGBA8
        val type = if (halfFloat) GLES30.GL_HALF_FLOAT else GLES20.GL_UNSIGNED_BYTE
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, format, w, h, 0,
            GLES20.GL_RGBA, type, null,
        )
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, f[0])
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D, tex, 0,
        )
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
            GLES30.glDeleteFramebuffers(1, f, 0)
            return intArrayOf(0, 0)
        }
        return intArrayOf(f[0], tex)
    }

    /**
     * Pinta la cadena completa. [sunU]/[sunV] es la posicion del sol en UV
     * (0..1); cuando [godRays] es false el pase se omite (CPU gate).
     */
    fun render(sceneTex: Int, sunU: Float, sunV: Float, godRays: Boolean) {
        // El KDoc promete restaurar: se guarda y se devuelve el estado de
        // depth/blend que este pase modifica (revision F7 P1-1).
        val depthWas = GLES20.glIsEnabled(GLES20.GL_DEPTH_TEST)
        val blendWas = GLES20.glIsEnabled(GLES20.GL_BLEND)
        if (!ready) return
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES30.glBindVertexArray(quadVao)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA)
        GLES20.glViewport(0, 0, bloomWidth, bloomHeight)
        GLES20.glUseProgram(thresholdProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sceneTex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(thresholdProgram, "uScene"), 0)
        GLES20.glUniform1f(uThreshold, BloomPass.THRESHOLD)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboB)
        GLES20.glViewport(0, 0, bloomWidth, bloomHeight)
        GLES20.glUseProgram(horizontalProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bloomTexA)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(horizontalProgram, "uScene"), 0)
        val horizontal = BloomPass.horizontalDirection(1f / bloomWidth)
        GLES20.glUniform2f(uBlurDirection, horizontal[0], horizontal[1])
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA)
        GLES20.glViewport(0, 0, bloomWidth, bloomHeight)
        GLES20.glUseProgram(verticalProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bloomTexB)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(verticalProgram, "uScene"), 0)
        val vertical = BloomPass.verticalDirection(1f / bloomHeight)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(verticalProgram, "uDirection"), vertical[0], vertical[1])
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        // F10-r1C: bloom por cadena mip (3 down + subida aditiva).
        val bloomTex = runMipBloom(bloomTexA)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, ldrFbo)
        GLES20.glViewport(0, 0, width, height)
        GLES20.glUseProgram(toneProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sceneTex)
        GLES20.glUniform1i(uToneScene, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bloomTex)
        GLES20.glUniform1i(uToneBloom, 1)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUniform1f(uToneBloomStrength, bloomStrength)
        GLES20.glUniform1f(uToneExposure, 1.12f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        // Orden del grade (F7): pasa DESPUES del tone map, sobre el LDR ya
        // sRGB, porque vigneta/grano/CA son un look de salida que debe afectar
        // a los pixeles mostrados, no al espacio HDR/lineal previo al ACES.
        // Con gradeEnabled OFF no se paga el pase (se usa el ldr tex directo).
        if (gradeEnabled) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, gradeFbo)
            GLES20.glViewport(0, 0, width, height)
            GLES20.glUseProgram(gradeProgram)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ldrTex)
            GLES20.glUniform1i(uGradeScene, 0)
            GLES20.glUniform1f(uGradeVignette, gradeVignette)
            GLES20.glUniform1f(uGradeGrain, gradeGrain)
            GLES20.glUniform1f(uGradeCa, gradeCa)
            GLES20.glUniform1f(uGradeTime, gradeTimeSec)
            GLES20.glUniform2f(uGradeResolution, width.toFloat(), height.toFloat())
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        GLES30.glBindVertexArray(0)
        GLES20.glUseProgram(0)

        if (godRays) {
            GLES30.glBindVertexArray(quadVao)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, width, height)
            GLES20.glUseProgram(godRaysProgram)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (gradeEnabled) gradeTex else ldrTex)
            GLES20.glUniform1i(uRaysScene, 0)
            GLES20.glUniform2f(uRaysSun, sunU, sunV)
            GLES20.glUniform1f(uRaysAspect, width.toFloat() / height.toFloat())
            GLES20.glUniform1f(uRaysDecay, GodRaysPass.DECAY)
            GLES20.glUniform1f(uRaysMaxRadius, GodRaysPass.MAX_RADIUS)
            GLES20.glUniform1f(uRaysGain, GodRaysPass.GAIN)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glBindVertexArray(0)
            GLES20.glUseProgram(0)
        } else {
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, if (gradeEnabled) gradeFbo else ldrFbo)
            GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, width, height)
            GLES30.glBlitFramebuffer(
                0, 0, width, height, 0, 0, width, height,
                GLES20.GL_COLOR_BUFFER_BIT, GLES20.GL_NEAREST,
            )
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, 0)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        if (depthWas) GLES20.glEnable(GLES20.GL_DEPTH_TEST) else GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        if (blendWas) GLES20.glEnable(GLES20.GL_BLEND) else GLES20.glDisable(GLES20.GL_BLEND)
    }

    /**
     * F10-r1C: si `bloomMipsEnabled`, calcula 3 mip downs (1/4,1/8,1/16) con
     * blur separado (H luego V) y hace la subida aditiva sobre el bloom base
     * (1/2) en [mipCombineTex]. Sin el flag devuelve [sourceTex] (identidad).
     */
    private fun runMipBloom(sourceTex: Int): Int {
        if (!bloomMipsEnabled) return sourceTex
        if (!ready) return sourceTex

        // Down+blur por nivel: H de prev -> mipA, V de mipA -> mipB (blur, no
        // toca GL_ state del frame). La resolucion menor se logra con el
        // viewport 1/2 y direccion de blur sobre el tex de arriba.
        var prevTex = sourceTex
        var prevW = bloomWidth
        var prevH = bloomHeight
        for (i in 0 until MIP_LEVELS) {
            // H pass: fuente = prevTex, destino = mipA[i] (mitad).
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, mipA[i])
            GLES20.glViewport(0, 0, mipW[i], mipH[i])
            GLES20.glUseProgram(horizontalProgram)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, prevTex)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(horizontalProgram, "uScene"), 0)
            val h = BloomPass.horizontalDirection(1f / prevW)
            GLES20.glUniform2f(uBlurDirection, h[0], h[1])
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            // V pass: fuente = mipA[i], destino = mipB[i].
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, mipB[i])
            GLES20.glUseProgram(verticalProgram)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, mipTexA[i])
            GLES20.glUniform1i(GLES20.glGetUniformLocation(verticalProgram, "uScene"), 0)
            val v = BloomPass.verticalDirection(1f / prevH)
            GLES20.glUniform2f(GLES20.glGetUniformLocation(verticalProgram, "uDirection"), v[0], v[1])
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            prevTex = mipTexB[i]
            prevW = mipW[i]
            prevH = mipH[i]
        }

        // Subida aditiva: combine = base + w0*m0 + w1*m1 + w2*m2 en mipCombine
        // (1/2). Los mips mas pequenos se leen con LINEAR (upsample).
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, mipCombineFbo)
        GLES20.glViewport(0, 0, bloomWidth, bloomHeight)
        GLES20.glUseProgram(mipCombineProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sourceTex); GLES20.glUniform1i(uCombScene, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, mipTexB[0]); GLES20.glUniform1i(uCombM0, 1)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, mipTexB[1]); GLES20.glUniform1i(uCombM1, 2)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE3); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, mipTexB[2]); GLES20.glUniform1i(uCombM2, 3)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        return mipCombineTex
    }

    fun release() {
        if (bloomTexA != 0) GLES20.glDeleteTextures(1, intArrayOf(bloomTexA), 0)
        if (bloomTexB != 0) GLES20.glDeleteTextures(1, intArrayOf(bloomTexB), 0)
        if (ldrTex != 0) GLES20.glDeleteTextures(1, intArrayOf(ldrTex), 0)
        if (gradeTex != 0) GLES20.glDeleteTextures(1, intArrayOf(gradeTex), 0)
        if (mipCombineTex != 0) GLES20.glDeleteTextures(1, intArrayOf(mipCombineTex), 0)
        for (i in 0 until MIP_LEVELS) {
            if (mipTexA[i] != 0) GLES20.glDeleteTextures(1, intArrayOf(mipTexA[i]), 0)
            if (mipTexB[i] != 0) GLES20.glDeleteTextures(1, intArrayOf(mipTexB[i]), 0)
            if (mipA[i] != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(mipA[i]), 0)
            if (mipB[i] != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(mipB[i]), 0)
        }
        if (bloomFboA != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(bloomFboA), 0)
        if (bloomFboB != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(bloomFboB), 0)
        if (ldrFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(ldrFbo), 0)
        if (gradeFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(gradeFbo), 0)
        if (mipCombineFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(mipCombineFbo), 0)
        if (quadVbo != 0) GLES20.glDeleteBuffers(1, intArrayOf(quadVbo), 0)
        if (quadVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(quadVao), 0)
        if (thresholdProgram != 0) GLES20.glDeleteProgram(thresholdProgram)
        if (horizontalProgram != 0) GLES20.glDeleteProgram(horizontalProgram)
        if (verticalProgram != 0) GLES20.glDeleteProgram(verticalProgram)
        if (toneProgram != 0) GLES20.glDeleteProgram(toneProgram)
        if (godRaysProgram != 0) GLES20.glDeleteProgram(godRaysProgram)
        if (gradeProgram != 0) GLES20.glDeleteProgram(gradeProgram)
        if (mipCombineProgram != 0) GLES20.glDeleteProgram(mipCombineProgram)
        bloomTexA = 0
        bloomTexB = 0
        ldrTex = 0
        gradeTex = 0
        mipCombineTex = 0
        bloomFboA = 0
        bloomFboB = 0
        ldrFbo = 0
        gradeFbo = 0
        mipCombineFbo = 0
        for (i in 0 until MIP_LEVELS) { mipTexA[i] = 0; mipTexB[i] = 0; mipA[i] = 0; mipB[i] = 0 }
        quadVbo = 0
        quadVao = 0
        thresholdProgram = 0
        horizontalProgram = 0
        verticalProgram = 0
        toneProgram = 0
        godRaysProgram = 0
        gradeProgram = 0
        mipCombineProgram = 0
        ready = false
    }

    private companion object {
        private const val MIP_LEVELS = 3

        private const val MIP_COMBINE_FRAGMENT = """
precision mediump float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uScene; // bloom base 1/2
uniform sampler2D uM0;    // mip 1/4
uniform sampler2D uM1;    // mip 1/8
uniform sampler2D uM2;    // mip 1/16
void main() {
    vec3 base = texture(uScene, vUv).rgb;
    vec3 m0 = texture(uM0, vUv).rgb * 0.5;
    vec3 m1 = texture(uM1, vUv).rgb * 0.25;
    vec3 m2 = texture(uM2, vUv).rgb * 0.125;
    fragColor = vec4(base + m0 + m1 + m2, 1.0);
}
"""

        private val QUAD_VERT = """
            precision highp float;
            layout(location = 0) in vec2 aPos;
            out vec2 vUv;
            void main() {
                vUv = aPos * 0.5 + vec2(0.5);
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """.trimIndent()
    }
}

