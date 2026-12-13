package com.valledemena.ionosphere.gl

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.util.Log
import android.view.Choreographer
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import com.valledemena.ionosphere.core.FramePacer
import com.valledemena.ionosphere.core.iono.DensityVolume
import com.valledemena.ionosphere.data.model.IonosondeData
import com.valledemena.ionosphere.render.SliceEndpoints
import com.valledemena.ionosphere.render.SliceStatus
import kotlin.math.hypot
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLContext
import javax.microedition.khronos.egl.EGLDisplay

/**
 * Superficie GL con **render-on-demand**: no dibuja en bucle a pantalla completa.
 *
 * - `RENDERMODE_WHEN_DIRTY`: solo se dibuja cuando alguien lo pide.
 * - Un `Choreographer.FrameCallback` pide frames con un techo de
 *   [Rotation.TARGET_FPS] mientras la escena está viva (`start()`).
 * - `stop()` corta el callback: en background no se dibuja ni se consume batería.
 * - El contexto EGL se pide 3.1 y se acepta 3.0 como respaldo (el cuerpo de los
 *   shaders es el mismo; la cabecera la elige [ShaderProgram]).
 */
class GlobeSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    atmoSteps: Int? = null,
    atmoLightSteps: Int? = null,
) : GLSurfaceView(context, attrs) {

    private val renderer = GlobeRenderer(
        context,
        atmoStepsOverride = atmoSteps,
        atmoLightStepsOverride = atmoLightSteps,
        measure = MeasureConfig.from(context),
    )
    private val choreographer = Choreographer.getInstance()
    private var running = false

    private val pacer = FramePacer()

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                renderer.onCameraScale(detector.scaleFactor)
                return true
            }

            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                renderer.onCameraStopInertia()
                return true
            }
        },
    )
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragPx = 0f
    private var dragging = false
    private var velocityTracker: VelocityTracker? = null

    /** R3.4: null = tap fuera / sin estacion. Se entrega en el hilo de UI. */
    var onStationPick: ((String?) -> Unit)? = null

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            if (pacer.onVsync(frameTimeNanos)) requestRender()
            choreographer.postFrameCallback(this)  // sin delay: en la rejilla de vsync
        }
    }

    init {
        setEGLContextFactory(Es31ContextFactory())
        setEGLConfigChooser(8, 8, 8, 0, 16, 0)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        renderer.onStationPick = { code -> post { onStationPick?.invoke(code) } }
        // R4.6.3: retornos por cambio de estado del volumen (OFF => sin frame).
        renderer.onRenderRequest = { requestRender() }
    }

    /** R3.4: alimenta la capa de puntos; no hay fetch propio. */
    fun setStations(data: IonosondeData?) {
        renderer.setStations(data)
    }

    /** Replay: `null` = LIVE; el renderer elige el reloj. */
    fun setSolarEpoch(epochMs: Long?) {
        renderer.setSolarEpoch(epochMs)
    }

    /** R3.4: valor crudo del slider; el clamp [2,30] vive en el renderer. */
    fun setPointSize(raw: Float) {
        renderer.setPointSize(raw)
    }

    /** F7: enciende o apaga el grade de salida (vigneta/grano/CA). */
    fun setGradeEnabled(enabled: Boolean) {
        renderer.setGradeEnabled(enabled)
    }

    /** F7: parametros del grade (0 = neutro). */
    fun setGrade(vignette: Float, grain: Float, ca: Float) {
        renderer.setGrade(vignette, grain, ca)
    }

    /** F7: reloj para el grano animado. */
    fun setGradeTime(sec: Float) {
        renderer.setGradeTime(sec)
    }

    /** F6c: enciende o apaga los arcos WSPR 3D (por defecto apagados). */
    fun setShowWsprArcs(show: Boolean) {
        renderer.setShowWsprArcs(show)
    }

    /** F6c: spots WSPR con edad para los arcos. */
    fun setWsprSpots(spots: List<com.valledemena.ionosphere.core.WsprArcGeometry.Spot>) {
        renderer.setWsprSpots(spots)
    }

    /** F6b: enciende o apaga los satelites 3D (por defecto apagados). */
    fun setShowSatellites(show: Boolean) {
        renderer.setShowSatellites(show)
    }

    /** F6b: estados propagados de los satelites (ECEF, R_E). */
    fun setSatelliteStates(states: List<com.valledemena.ionosphere.core.SatelliteGeometry.SatState>) {
        renderer.setSatelliteStates(states)
    }

    /** F6a: enciende o apaga la ruta HF 3D (por defecto apagada). */
    fun setShowHfTrace(show: Boolean) {
        renderer.setShowHfTrace(show)
    }

    /** F9: circuito HF con foF2/hmF2 POR SALTO (F9) y LUF del circuito. */
    @Suppress("LongParameterList")
    fun setHfTraceParams(
        txLat: Double, txLon: Double,
        rxLat: Double, rxLon: Double,
        hVirtualKm: Double,
        freqMHz: Float,
        hopFoF2: FloatArray,
        hopHmF2: FloatArray,
        lufMHz: Double,
        apexExag: Float,
    ) {
        renderer.setHfTraceParams(
            txLat, txLon, rxLat, rxLon, hVirtualKm, freqMHz,
            hopFoF2, hopHmF2, lufMHz, apexExag,
        )
    }

    /** F6a (legado): un unico foF2/hmF2 para todos los saltos. */
    @Suppress("LongParameterList")
    fun setHfTraceParams(
        txLat: Double, txLon: Double,
        rxLat: Double, rxLon: Double,
        hVirtualKm: Double,
        freqMHz: Float,
        foF2MHz: Double,
        hmF2Km: Double,
        lufMHz: Double,
        apexExag: Float,
    ) {
        renderer.setHfTraceParams(
            txLat, txLon, rxLat, rxLon, hVirtualKm, freqMHz,
            foF2MHz, hmF2Km, lufMHz, apexExag,
        )
    }

    /** F10 ronda 5: rio de viento solar (visual declarado). */
    fun setShowRiver(show: Boolean) {
        renderer.setShowRiver(show)
    }

    /** F10 ronda 5: posiciones del rio (marco solar, R_E) o null. */
    fun setRiverParticles(positions: FloatArray?) {
        renderer.setRiverParticles(positions)
    }

    /** F10 ronda 4: lineas de campo v2 (modelo declarado). */
    fun setShowFieldLineV2(show: Boolean) {
        renderer.setShowFieldLineV2(show)
    }

    /** F10 ronda 4: overlay de funnel hacia la cuspide (visual declarado). */
    fun setMouthFunnel(show: Boolean) {
        renderer.setMouthFunnel(show)
    }

    /** F10 ronda 3: acumulacion temporal (TAA). */
    fun setTaaEnabled(enabled: Boolean) {
        renderer.setTaaEnabled(enabled)
    }

    /** F10 ronda 3: LUT 3D de color en el composite. */
    fun setLut3dEnabled(enabled: Boolean) {
        renderer.setLut3dEnabled(enabled)
    }

    /** F10 ronda 3: desenfoque radial (DOF aproximado). */
    fun setDofEnabled(enabled: Boolean) {
        renderer.setDofEnabled(enabled)
    }

    /** F10 ronda 1: enciende/apaga los cinturones de Van Allen. */
    fun setShowVanAllen(show: Boolean) {
        renderer.setShowVanAllen(show)
    }

    /** F10 ronda 1: Kp para la posicion de los cinturones. */
    fun setVanAllenParams(kp: Double) {
        renderer.setVanAllenParams(kp)
    }

    /** F10 ronda 1: enciende/apaga los overlays Geospace (Dst + greyline). */
    fun setShowGeoOverlay(show: Boolean) {
        renderer.setShowGeoOverlay(show)
    }

    /** F10 ronda 1: Dst (nT) y direccion solar para los overlays. */
    fun setGeoOverlayParams(dstNT: Double, sunDir: FloatArray) {
        renderer.setGeoOverlayParams(dstNT, sunDir)
    }

    /** F10 ronda 1: bloom por cadena mip. */
    fun setBloomMipsEnabled(enabled: Boolean) {
        renderer.setBloomMipsEnabled(enabled)
    }

    /** F8 (depuracion): congela la rotacion para A/B exacto. */
    fun setDebugFrozenRotation(frozen: Boolean) {
        renderer.setDebugFrozenRotation(frozen)
    }

    /** F8 (depuracion): distancia de camara en R_E. */
    fun setCameraDistanceRe(d: Float) {
        renderer.setCameraDistance(d)
    }

    /** F5: enciende o apaga el viento solar 3D (por defecto apagado). */
    fun setShowSolarWind(show: Boolean) {
        renderer.setShowSolarWind(show)
    }

    /** F5: parametros del viento solar (speed km/s, density cm^-3, Bz nT). */
    fun setSolarWindParams(speedKms: Float, densityCm3: Float, bzNT: Float) {
        renderer.setSolarWindParams(speedKms, densityCm3, bzNT)
    }

    /** F4: enciende o apaga la magnetosfera 3D (por defecto apagada). */
    fun setShowMagnetosphere(show: Boolean) {
        renderer.setShowMagnetosphere(show)
    }

    /** F4: viento solar para la forma Shue (Bz nT, Dp nPa). */
    fun setMagnetosphereParams(bzNT: Float, dpNPa: Float) {
        renderer.setMagnetosphereParams(bzNT, dpNPa)
    }

    /** F3: enciende o apaga la capa de aurora 3D (por defecto apagada). */
    fun setShowAurora(show: Boolean) {
        renderer.setShowAurora(show)
    }

    /** F3: grilla cruda de aurora; `null` = sin dato (no se dibuja). */
    fun setAurora(values: FloatArray?, w: Int = 0, h: Int = 0) {
        renderer.setAurora(values, w, h)
    }

    /** R4.5 P4b: enciende o apaga la cortina (por defecto apagada). */
    fun setShowSlice(show: Boolean) {
        renderer.setShowSlice(show)
    }

    /** R4.5 P4b: volumen para la cortina; hoy siempre `null` (R4.6 lo cablea). */
    fun setSliceVolume(volume: DensityVolume?) {
        renderer.setSliceVolume(volume)
    }

    /** R4.5 P4b: par A-B de estaciones; `null` = sin par valido. */
    fun setSliceEndpoints(endpoints: SliceEndpoints?) {
        renderer.setSliceEndpoints(endpoints)
    }

    /** R4.5 P4b: estado del readout de la cortina (codigos, pico y si hay malla). */
    fun sliceStatus(): SliceStatus = renderer.sliceStatus()

    /** R4.6.3 (density + chapman): enciende/apaga el pase volumetrico. */
    fun setShowVolume(show: Boolean) {
        renderer.setShowVolume(show)
    }

    /** R4.6.3: conmuta entre density y chapman sin recompilar. */
    fun setVolumeMode(mode: com.valledemena.ionosphere.render.VolumeMode) {
        renderer.setVolumeMode(mode)
    }

    /** R4.6.3: coste del volumen (16..64 pasos; ref 64). */
    fun setVolumeQuality(quality: com.valledemena.ionosphere.render.VolumeQuality) {
        renderer.setVolumeQuality(quality)
    }

    /** R4.6.3: opacidad del volumen (clamp [0,3]). */
    fun setVolumeOpacity(v: Float) {
        renderer.setVolumeOpacity(v)
    }

    /** R4.6.3: habilita el pase con un volumen nuevo. */
    fun setVolume(volume: DensityVolume?) {
        renderer.setVolume(volume)
    }

    /** R4.6.3: estado del volumen para el HUD. */
    fun volumeStatus(): com.valledemena.ionosphere.render.VolumeStatus = renderer.volumeStatus()

    /** Empieza a pedir frames. Idempotente. */
    fun start() {
        if (running) return
        running = true
        pacer.reset()
        choreographer.postFrameCallback(frameCallback)
    }

    /** Deja de pedir frames. Idempotente. */
    fun stop() {
        running = false
        choreographer.removeFrameCallback(frameCallback)
    }

    fun framesDrawn(): Int = renderer.framesDrawn

    fun textureSize(): IntArray = renderer.loadedTextureSize

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!renderer.cameraInteractive) return super.onTouchEvent(event)

        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                downX = event.x
                downY = event.y
                dragPx = 0f
                dragging = true
                renderer.onCameraStopInertia()
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                dragging = false
                dragPx = Float.MAX_VALUE
                velocityTracker?.clear()
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount == 1) {
                    dragPx = hypot(event.x - downX, event.y - downY)
                }
                if (dragging && !scaleDetector.isInProgress && event.pointerCount == 1) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    if (dx != 0f || dy != 0f) {
                        renderer.onCameraDrag(dx, dy, height)
                        lastTouchX = event.x
                        lastTouchY = event.y
                    }
                    velocityTracker?.addMovement(event)
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                dragging = false
            }
            MotionEvent.ACTION_UP -> {
                if (dragging && !scaleDetector.isInProgress) {
                    velocityTracker?.let { tracker ->
                        tracker.computeCurrentVelocity(1000)
                        renderer.onCameraFling(tracker.xVelocity, tracker.yVelocity, height)
                    }
                }
                if (dragPx <= 6f && !scaleDetector.isInProgress) {
                    renderer.requestPick(event.x, event.y, width, height)
                }
                dragging = false
                dragPx = 0f
                velocityTracker?.recycle()
                velocityTracker = null
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                dragPx = 0f
                velocityTracker?.recycle()
                velocityTracker = null
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDetachedFromWindow() {
        stop()
        // R4.5 P4b: la capa de la cortina se libera en el hilo GL, que sigue
        // vivo en este punto; si ya no lo estuviera, `queueEvent` no hace nada.
        queueEvent {
            // Todas las capas GL con vida propia (antes solo slice/volume:
            // el resto fugaba al desmontar la vista).
            renderer.disposeSliceLayer()
            renderer.disposeVolumeLayer()
            renderer.disposeAuroraLayer()
            renderer.disposeMagnetosphereLayer()
            renderer.disposeSolarWindLayer()
            renderer.disposeHfTraceLayer()
            renderer.disposeSatellitesLayer()
            renderer.disposeWsprArcsLayer()
            renderer.disposeStationPointsLayer()
            renderer.disposeStarfieldLayer()
            renderer.disposeMoonLayer()
        }
        velocityTracker?.recycle()
        velocityTracker = null
        super.onDetachedFromWindow()
    }

    /**
     * Contexto EGL 3.1 con respaldo a 3.0. Pedir 3.1 explícitamente evita
     * depender del valor por defecto del driver.
     */
    private class Es31ContextFactory : EGLContextFactory {

        override fun createContext(egl: EGL10, display: EGLDisplay, config: EGLConfig): EGLContext {
            val requested = create(egl, display, config, major = 3, minor = 1)
            if (requested !== EGL10.EGL_NO_CONTEXT && requested != null) return requested

            Log.w(TAG, "Contexto GLES 3.1 no disponible; se intenta 3.0")
            val fallback = create(egl, display, config, major = 3, minor = 0)
            return fallback ?: EGL10.EGL_NO_CONTEXT
        }

        private fun create(
            egl: EGL10,
            display: EGLDisplay,
            config: EGLConfig,
            major: Int,
            minor: Int,
        ): EGLContext? {
            val attribs = intArrayOf(
                EGL_CONTEXT_MAJOR_VERSION_KHR, major,
                EGL_CONTEXT_MINOR_VERSION_KHR, minor,
                EGL10.EGL_NONE,
            )
            val context = egl.eglCreateContext(display, config, EGL10.EGL_NO_CONTEXT, attribs)
            return if (context == EGL10.EGL_NO_CONTEXT) null else context
        }

        override fun destroyContext(egl: EGL10, display: EGLDisplay, context: EGLContext) {
            egl.eglDestroyContext(display, context)
        }
    }

    private companion object {
        private const val TAG = "GlobeSurfaceView"
        private const val EGL_CONTEXT_MAJOR_VERSION_KHR = 0x3098
        private const val EGL_CONTEXT_MINOR_VERSION_KHR = 0x30FB
    }
}
