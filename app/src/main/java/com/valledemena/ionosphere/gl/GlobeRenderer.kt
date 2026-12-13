package com.valledemena.ionosphere.gl

import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.SystemClock
import android.util.Log
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.valledemena.ionosphere.R
import com.valledemena.ionosphere.core.PlaceholderGlobeTexture
import com.valledemena.ionosphere.core.SolarWindGeometry
import com.valledemena.ionosphere.core.SolarWindRiver
import com.valledemena.ionosphere.core.SatelliteGeometry
import com.valledemena.ionosphere.core.WsprArcGeometry
import com.valledemena.ionosphere.core.VanAllenGeometry
import com.valledemena.ionosphere.core.GeospaceOverlayGeometry
import com.valledemena.ionosphere.core.iono.DensityVolume
import com.valledemena.ionosphere.core.iono.SLICE_OPACITY_DEFAULT
import com.valledemena.ionosphere.core.iono.SlicePair
import com.valledemena.ionosphere.render.AtmoShaderConstants
import com.valledemena.ionosphere.render.AtmoShaderSource
import com.valledemena.ionosphere.render.EarthShaderConstants
import com.valledemena.ionosphere.render.GodRaysPass
import com.valledemena.ionosphere.render.SLICE_VISIBLE_DEFAULT
import com.valledemena.ionosphere.render.SliceEndpoints
import com.valledemena.ionosphere.render.SliceStatus
import com.valledemena.ionosphere.render.VOLUME_OPACITY_DEFAULT
import com.valledemena.ionosphere.render.VOLUME_VISIBLE_DEFAULT
import com.valledemena.ionosphere.render.VolumeMode
import com.valledemena.ionosphere.render.VolumeQuality
import com.valledemena.ionosphere.render.VolumeStatus
import com.valledemena.ionosphere.render.planSliceFrame
import com.valledemena.ionosphere.render.planVolumeFrame
import com.valledemena.ionosphere.render.volumeOpacityClamp
import com.valledemena.ionosphere.render.planSliceFrame
import com.valledemena.ionosphere.data.model.IonosondeData
import com.valledemena.ionosphere.render.STATION_POINT_REF
import com.valledemena.ionosphere.render.StationScreenPoint
import com.valledemena.ionosphere.render.stationPick
import com.valledemena.ionosphere.render.stationPointSizeClamp
import com.valledemena.ionosphere.render.stationPositions
import com.valledemena.ionosphere.core.OrbitCamera
import com.valledemena.ionosphere.core.SolarPosition
import com.valledemena.ionosphere.core.SphereMesh
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.ShortBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Renderer propio sobre GLES 3.x: un globo texturizado, sin motor de terceros.
 *
 * R1 dibuja un frame solo cuando hace falta (`RENDERMODE_WHEN_DIRTY`): el dueño
 * del ciclo de vida pide frames a un techo de FPS mientras la escena está viva.
 */
class GlobeRenderer(
    private val context: Context,
    atmoStepsOverride: Int? = null,
    atmoLightStepsOverride: Int? = null,
    measure: MeasureConfig? = null,
) : GLSurfaceView.Renderer {

    private val mesh = SphereMesh.unitSphere()

    // Configuracion de medicion opcional (measure.json externo): fija
    // camara/sol/fov del pin y permite el par ON/OFF. Sin fichero se usan los
    // defaults de produccion.
    private val interactiveCamera = measure == null
    private val camera = OrbitCamera()
    private val cameraEye = FloatArray(3)
    private val fixedSunDir: FloatArray? = measure?.sunDir
    private val sunDir = FloatArray(4)
    private val sunObject = FloatArray(4)

    /**
     * Epoca solar fijada por replay. `null` = LIVE: el Sol se recalcula con el
     * reloj de pared en cada frame. En REPLAY la fija GlobeScreen.
     */
    @Volatile
    private var sceneSolarEpochMs: Long? = null
    private val fieldOfView: Float = measure?.fov ?: 42f
    private val drawAtmosphere: Boolean = measure?.drawAtmosphere ?: true
    private val frozenModel: Boolean = measure?.frozenModel ?: false
    private val bloomEnabled: Boolean = measure?.bloom ?: true
    private val stationsEnabled: Boolean = measure?.stations ?: true
    private val captureName: String? = measure?.captureName
    private var captured = false

    init {
        if (measure != null) {
            cameraEye[0] = measure.cameraEye[0]
            cameraEye[1] = measure.cameraEye[1]
            cameraEye[2] = measure.cameraEye[2]
        } else {
            camera.writeEye(cameraEye)
        }
        if (fixedSunDir != null) {
            fixedSunDir.copyInto(sunDir)
        } else {
            SolarPosition.directionAt(sceneSolarEpochMs ?: System.currentTimeMillis()).copyInto(sunDir)
        }
    }

    private var program = 0
    private var stars: StarfieldRenderer? = null
    private var moon: MoonRenderer? = null
    private var moonTextureId = 0
    private var textureId = 0
    private var nightTextureId = 0

    // Slice A (R4 ii): plumbing RT; Slice C: cadena bloom -> ACES -> god-rays.
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var offscreen: OffscreenSurface? = null
    private var postChain: PostProcessChain? = null

    private val sunScreen = FloatArray(2)
    private val sunClip = FloatArray(4)
    private val sunPoint = FloatArray(4)

    private var vao = 0
    private var positionBuffer = 0
    private var normalBuffer = 0
    private var uvBuffer = 0
    private var indexBuffer = 0

    private var aPosition = -1
    private var aNormal = -1
    private var aUv = -1
    private var uMvp = -1
    private var uDayTex = -1
    private var uNightTex = -1
    private var uNight = -1
    private var uSunDir = -1
    private var uModel = -1
    private var uCameraPos = -1

    // R3.2b-iii: shell atmosferico. Programa y VAO propios (attr locations por programa).
    private var atmoProgram = 0
    private var atmoVao = 0
    private var atmoPositionBuffer = 0
    private var aAtmoPosition = 0
    private var uAtmoMvp = 0
    private var uAtmoModel = 0
    private var uAtmoSunDir = 0
    private var uAtmoCameraPos = 0
    private var uAtmoIntensity = 0
    private var uAtmoSteps = 0
    private var uAtmoLutMode = -1  // -1 = el shader no soporta modos (solo High)
    private var uAtmoLightSteps = 0
    // R4.6.7 (iso-bands): uniforms del glow (golden por AtmoShaderConstants).
    private var uShowIso = 0
    private var uIsoColor = 0
    private var uIsoStrength = 0

    // Rider K3: defaults de pin, override solo si la Activity resolvio un extra en rango.
    private val atmoSteps = atmoStepsOverride ?: AtmoShaderConstants.DEFAULT_STEPS
    private val atmoLightSteps = atmoLightStepsOverride ?: AtmoShaderConstants.DEFAULT_LIGHT_STEPS
    @Volatile private var showIso = false  // R4.6.7: showIso=false por defecto (D-R4.6.2)

    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val viewProjection = FloatArray(16)
    private val mvp = FloatArray(16)
    private val viewModel = FloatArray(16)

    // R3.4: capa de ionosondas aislada; el globo no se refactoriza.
    private var stationPoints: StationPointsRenderer? = null
    @Volatile private var stationsData: IonosondeData? = null
    @Volatile private var rawPointSize: Float = STATION_POINT_REF
    @Volatile private var pickRequest: PickRequest? = null
    @Volatile var onStationPick: ((String?) -> Unit)? = null

    // F3: capa de aurora 3D, apagada por defecto. `auroraValues` es la grilla
    // cruda que [AuroraRenderer] convierte con `AuroraGeometry.buildOval`
    // (intercalada pos(3)+color(3), GL_LINES, esfera unidad en R_E). Sin grilla
    // o con la capa apagada no se dibuja: no se inventa aurora.
    private var aurora: AuroraRenderer? = null
    @Volatile private var aurora3dEnabled = false
    @Volatile private var auroraValues: FloatArray? = null
    private var auroraW = 0
    private var auroraH = 0
    private var auroraAltitudeRe = 1.035f
    private var auroraOpacity = 1.0f

    // F4: capa de magnetosfera 3D, apagada por defecto. `bzNT`/`dpNPa` son los
    // parametros de viento solar que [MagnetosphereRenderer] pasa a
    // `MagnetosphereGeometry.buildMagnetopause`. Valores no finitos => no se
    // dibuja (no se inventa magnetosfera).
    private var magnetosphere: MagnetosphereRenderer? = null
    @Volatile private var magnetosphere3dEnabled = false
    @Volatile private var magnetosphereBzNT = Float.NaN
    @Volatile private var magnetosphereDpNPa = Float.NaN
    private var magnetosphereOpacity = 1.0f
    // F10-r4N: lineas de campo v2 (visual + clasificacion). OFF.
    @Volatile private var fieldLineV2Enabled = false
    // F10-r4O: overlay de funnel hacia la boca de la cuspide (solo visual). OFF.
    @Volatile private var mouthFunnelEnabled = false

    // F5: capa de viento solar 3D, apagada por defecto. `speedKms`/`densityCm3`
    // /`bzNT` son los parametros que [SolarWindRenderer] pasa a
    // `SolarWindGeometry.buildArrows`. Valores no finitos => no se dibuja (no
    // se inventa viento solar).
    private var solarWind: SolarWindRenderer? = null
    @Volatile private var solarWind3dEnabled = false
    @Volatile private var solarWindSpeedKms = Float.NaN
    @Volatile private var solarWindDensityCm3 = Float.NaN
    @Volatile private var solarWindBzNT = Float.NaN
    private var solarWindOpacity = 1.0f

    // F10 ronda 5: rio de viento solar 3D (puntos), apagado por defecto. Las
    // posiciones las entrega el propietario via setRiverParticles (COUNT*3
    // floats en marco solar); sin ellas o no finitas => no se dibuja.
    private var river: SolarWindRiverRenderer? = null
    @Volatile private var riverEnabled = false
    @Volatile private var riverPositions: FloatArray? = null
    private var riverOpacity = 1.0f

    // F6a: capa de ruta HF, apagada por defecto. Parametros del circuito en el
    // marco geografico (lat/lon); `hfTraceValid` es false hasta que el
    // propietario entrega un par TX/RX finito. Sin estaciones o valores no
    // finitos => no se dibuja (no se inventa ruta HF).
    private var hfTrace: HfTraceRenderer? = null
    @Volatile private var hfTrace3dEnabled = false
    @Volatile private var hfTraceValid = false
    @Volatile private var hfTraceTxLat = Double.NaN
    @Volatile private var hfTraceTxLon = Double.NaN
    @Volatile private var hfTraceRxLat = Double.NaN
    @Volatile private var hfTraceRxLon = Double.NaN
    @Volatile private var hfTraceHVirtualKm = Double.NaN
    @Volatile private var hfTraceFreqMHz = Float.NaN
    // F9: foF2/hmF2 POR SALTO (no un unico valor). Sin arrays validos no dibuja.
    @Volatile private var hfTraceHopFoF2: FloatArray? = null
    @Volatile private var hfTraceHopHmF2: FloatArray? = null
    @Volatile private var hfTraceLufMHz = Double.NaN
    @Volatile private var hfTraceApexExag = 1.0f
    private var hfTraceOpacity = 1.0f

    // F6b: capa de satelites, apagada por defecto. `satelliteStates` son los
    // estados (posiciones) que el renderer convierte con buildPoints; vacios
    // o invalidos => no se dibuja (no se inventa un satelite).
    private var satellites: SatellitesRenderer? = null
    @Volatile private var satellites3dEnabled = false
    @Volatile private var satelliteStates: List<SatelliteGeometry.SatState> = emptyList()
    private var satellitePointSize = 4f
    private var satelliteOpacity = 1.0f

    // F6c: capa de arcos WSPR, apagada por defecto. `wsprSpots` son los spots
    // que el renderer convierte con buildArcs; vacios o invalidos => no se
    // dibuja (no se inventa un arco).
    private var wsprArcs: WsprArcsRenderer? = null
    @Volatile private var wsprArcs3dEnabled = false
    @Volatile private var wsprSpots: List<WsprArcGeometry.Spot> = emptyList()
    private var wsprArcsOpacity = 1.0f

    // F10-r1A: cinturones de Van Allen, apagado por defecto. `vanAllenKp` es el
    // Kp para los L-shells (geometria pura); sin kp finito no se dibuja.
    private var vanAllen: VanAllenRenderer? = null
    @Volatile private var vanAllenLayerEnabled = false
    @Volatile private var vanAllenKp = Double.NaN
    private var vanAllenOpacity = 1.0f

    // F10-r1B: overlays geospace (anillo Dst + greyline), apagado por defecto.
    private var geoOverlay: GeospaceOverlayRenderer? = null
    @Volatile private var geoOverlayEnabled = false
    @Volatile private var geoOverlayDstNT = Double.NaN
    private var geoOverlayOpacity = 1.0f

    // R4.5 P4b: capa de cortina, apagada por defecto (`SliceLayer.h:41`). El
    // volumen se inyecta y hoy es null: R4.6 cablea `profileGrid` +
    // `buildDensityVolume` y con eso llega el gate visual.
    private var sliceLayer: SliceLayerRenderer? = null
    @Volatile private var sliceShow = SLICE_VISIBLE_DEFAULT
    @Volatile private var sliceEndpoints: SliceEndpoints? = null
    @Volatile private var sliceVolume: DensityVolume? = null
    private var slicePair: SlicePair? = null
    private var sliceForce = false
    @Volatile private var slicePeakLogNe = 0.0f

    /** Invitado al dueño de ciclo de vida para pedir frames (R4.6.3: `requestRender`). */
    var onRenderRequest: (() -> Unit)? = null

    // R4.6.3 (density + chapman): pase volumetrico, apagado por defecto. El
    // volumen es el mismo que alimenta la cortina; la textura 3D se sube una
    // sola vez por volumen (clave = huella) y con el interruptor OFF no hay ni
    // subida ni draw. El coste lo gobierna `volumeQuality`, nunca la atmosfera.
    private var volumeLayer: VolumeLayerRenderer? = null
    @Volatile private var volumeShow = VOLUME_VISIBLE_DEFAULT
    @Volatile private var volumeMode = VolumeMode.DENSITY
    @Volatile private var volumeQuality = VolumeQuality.HIGH
    @Volatile private var volumeOpacity = VOLUME_OPACITY_DEFAULT
    @Volatile private var volume: DensityVolume? = null
    private var volumeKey: String? = null

    private data class PickRequest(val x: Float, val y: Float, val width: Int, val height: Int)

    private var frameCount = 0
    private var lastCameraFrameMs = 0L
    private var textureWidth = 0
    private var textureHeight = 0

    /** Nº de frames dibujados desde que se creó la superficie. Solo diagnóstico. */
    val framesDrawn: Int get() = frameCount

    /** Tamaño de la textura cargada. */
    val loadedTextureSize: IntArray get() = intArrayOf(textureWidth, textureHeight)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glDisable(GLES20.GL_CULL_FACE)   // la malla es cerrada: sin culling no hay caras invisibles por winding
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)

        program = ShaderProgram.create(VERTEX_BODY, FRAGMENT_BODY)
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        aNormal = GLES20.glGetAttribLocation(program, "aNormal")
        aUv = GLES20.glGetAttribLocation(program, "aUv")
        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uDayTex = GLES20.glGetUniformLocation(program, "uDayTex")
        uNightTex = GLES20.glGetUniformLocation(program, "uNightTex")
        uNight = GLES20.glGetUniformLocation(program, "uNight")
        uSunDir = GLES20.glGetUniformLocation(program, "uSunDir")
        uModel = GLES20.glGetUniformLocation(program, "uModel")
        uCameraPos = GLES20.glGetUniformLocation(program, "uCameraPos")

        // Programa del shell: fuente sellada en AtmoShaderSource (golden 967f867).
        atmoProgram = ShaderProgram.create(AtmoShaderSource.ATMO_VERT, AtmoShaderSource.ATMO_FRAG)
        aAtmoPosition = GLES20.glGetAttribLocation(atmoProgram, "aPosition")
        uAtmoMvp = GLES20.glGetUniformLocation(atmoProgram, "uMvp")
        uAtmoModel = GLES20.glGetUniformLocation(atmoProgram, "uModel")
        uAtmoSunDir = GLES20.glGetUniformLocation(atmoProgram, "uSunDir")
        uAtmoCameraPos = GLES20.glGetUniformLocation(atmoProgram, "uCameraPos")
        uAtmoIntensity = GLES20.glGetUniformLocation(atmoProgram, "uIntensity")
        uAtmoSteps = GLES20.glGetUniformLocation(atmoProgram, "uSteps")
        uAtmoLightSteps = GLES20.glGetUniformLocation(atmoProgram, "uLightSteps")
        uAtmoLutMode = GLES20.glGetUniformLocation(atmoProgram, "uLutMode")

        uploadMesh()
        uploadAtmoMesh()

        // Fondo estelar (paridad con desktop): antes del globo, al far plane.
        stars?.release()
        stars = StarfieldRenderer().also { it.init() }

        // Luna (paridad con desktop): textura LRO y orbita modelo de 60 R_E.
        moon?.release()
        moon = MoonRenderer().also { it.init() }
        moonTextureId = uploadTextureFromAsset("moon-1k.jpg", srgb = true) ?: 0
        stationPoints = StationPointsRenderer().also { it.init() }
        // F3: capa de aurora 3D. Si la superficie se recrea, la anterior se
        // libera antes de crear la nueva (handles de un contexto perdido).
        aurora?.release()
        aurora = AuroraRenderer().also { it.init() }
        // F4: capa de magnetosfera 3D. Si la superficie se recrea, la anterior
        // se libera antes de crear la nueva (handles de un contexto perdido).
        magnetosphere?.release()
        magnetosphere = MagnetosphereRenderer().also { it.init() }
        // F5: capa de viento solar 3D. Mismo patron de ciclo de vida.
        solarWind?.release()
        solarWind = SolarWindRenderer().also { it.init() }
        // F10 r5: rio de viento solar 3D (puntos). Mismo patron de ciclo de vida.
        river?.release()
        river = SolarWindRiverRenderer().also { it.init() }
        // F6a: capa de ruta HF. Mismo patron de ciclo de vida.
        hfTrace?.release()
        hfTrace = HfTraceRenderer().also { it.init() }
        // F6b: capa de satelites. Mismo patron de ciclo de vida.
        satellites?.release()
        satellites = SatellitesRenderer().also { it.init() }
        // F6c: capa de arcos WSPR. Mismo patron de ciclo de vida.
        wsprArcs?.release()
        wsprArcs = WsprArcsRenderer().also { it.init() }
        // F10-r1A: cinturones de Van Allen. Mismo patron de ciclo de vida.
        vanAllen?.release()
        vanAllen = VanAllenRenderer().also { it.init() }
        // F10-r1B: overlays geospace (anillo Dst + greyline). Mismo patron.
        geoOverlay?.release()
        geoOverlay = GeospaceOverlayRenderer().also { it.init() }
        // R4.5 P4b: capa de cortina, apagada por defecto. Si la superficie se
        // recrea, la instancia anterior se libera antes de crear la nueva: sus
        // handles pertenecen a un contexto ya perdido y no se reutilizan, y la
        // malla horneada se da por perdida (`slicePair = null`, `force`).
        sliceLayer?.release()
        sliceLayer = SliceLayerRenderer().also { it.init() }
        volumeLayer?.release()
        volumeLayer = VolumeLayerRenderer().also { it.init() }
        volumeKey = null
        slicePair = null
        slicePeakLogNe = 0.0f
        sliceForce = sliceVolume != null

        // Uniforms estaticos del shell: 12 pasos / 4 pasos de luz, desde pins (web builders.ts L130-131).
        GLES20.glUseProgram(atmoProgram)
        pushSunCamera(uAtmoSunDir, uAtmoCameraPos)
        GLES20.glUniform1f(uAtmoIntensity, 1.0f)
        GLES20.glUniform1f(uAtmoSteps, atmoSteps.toFloat())
        GLES20.glUniform1f(uAtmoLightSteps, atmoLightSteps.toFloat())
        // R4.6.7 (iso-bands): uniforms nuevos + golden por pins.
        uShowIso = GLES20.glGetUniformLocation(atmoProgram, "uShowIso")
        uIsoColor = GLES20.glGetUniformLocation(atmoProgram, "uIsoColor")
        uIsoStrength = GLES20.glGetUniformLocation(atmoProgram, "uIsoStrength")
        GLES20.glUniform3f(uIsoColor, AtmoShaderConstants.ISO_COLOR_R, AtmoShaderConstants.ISO_COLOR_G, AtmoShaderConstants.ISO_COLOR_B)
        GLES20.glUniform1f(uIsoStrength, AtmoShaderConstants.ISO_STRENGTH)
        GLES20.glUseProgram(0)
        textureId = uploadTextureFromAsset("earth-day.jpg", srgb = true)
            ?: uploadTexture(PlaceholderGlobeTexture.TIER_MEDIUM_WIDTH, PlaceholderGlobeTexture.TIER_MEDIUM_HEIGHT)
        nightTextureId = uploadTextureFromAsset("earth-night.png", srgb = true)
            ?: uploadTextureFromBitmap(R.drawable.earth_night, srgb = true)

        lastCameraFrameMs = 0L

        Log.i(
            TAG,
            "Superficie creada: ${mesh.vertexCount} vértices, ${mesh.triangleCount} triángulos, " +
                "textura ${textureWidth}x${textureHeight}, atmo ${atmoSteps}/${atmoLightSteps}, stations=$stationsEnabled, GL ${GLES20.glGetString(GLES20.GL_VERSION)}",
        )
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        surfaceWidth = width; surfaceHeight = height
        // W3: el RT anterior se libera en cada resize (FBO + 2 renderbuffers MSAA).
        offscreen?.release()
        offscreen = null
        postChain?.release()
        postChain = null

        val extensions = GLES20.glGetString(GLES20.GL_EXTENSIONS) ?: ""
        val o = OffscreenSurface(width, height)
        o.init(extensions)
        offscreen = o

        val chain = PostProcessChain(
            width,
            height,
            o.supportsHalfFloatExtension(extensions),
        )
        chain.init()
        postChain = if (chain.isReady()) chain else null
        if (postChain == null) chain.release()
        // F8b: re-aplica el grade que el usuario tenia (la cadena nace neutra).
        postChain?.let { c ->
            c.setGradeEnabled(gradeEnabledMirror)
            c.setGrade(gradeVignetteMirror, gradeGrainMirror, gradeCaMirror)
        }

        val aspect = if (height == 0) 1f else width.toFloat() / height.toFloat()
        if (interactiveCamera) {
            Matrix.perspectiveM(projection, 0, 42f, aspect, 0.1f, 100f)
        } else {
            Matrix.perspectiveM(projection, 0, fieldOfView, aspect, 0.1f, 100f)
        }
        Matrix.setLookAtM(
            view, 0,
            cameraEye[0], cameraEye[1], cameraEye[2],
            0f, 0f, 0f,
            0f, 1f, 0f,
        )
        Matrix.multiplyMM(viewProjection, 0, projection, 0, view, 0)
    }

    override fun onDrawFrame(gl: GL10?) {
        val off = offscreen
        if (off?.isReady() == true) off.bindOffscreen()
        // Fix: glClear on MSAA RGBA16F only clears 1 of 4 samples on SwiftShader.
        // Use a fullscreen quad to clear all samples.
        off?.clearColorByQuad()
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)

        if (interactiveCamera) {
            val now = SystemClock.uptimeMillis()
            if (lastCameraFrameMs != 0L) {
                camera.update(((now - lastCameraFrameMs) / 1000f).coerceIn(0f, 0.1f))
            }
            lastCameraFrameMs = now
            camera.writeEye(cameraEye)
            Matrix.setLookAtM(
                view, 0,
                cameraEye[0], cameraEye[1], cameraEye[2],
                0f, 0f, 0f,
                0f, 1f, 0f,
            )
            Matrix.multiplyMM(viewProjection, 0, projection, 0, view, 0)
        }

        Matrix.setIdentityM(model, 0)
        if (!frozenModel && !debugFrozenRotation) {
            Matrix.rotateM(model, 0, -23.4f, 0f, 0f, 1f)   // inclinación axial declarada
        }
        // Sol real (UTC) en el marco de la textura; se pasa a mundo con la
        // misma matriz que la Tierra. Sin el giro decorativo de 60 s el
        // terminador queda sobre la longitud correcta en cada instante.
        if (fixedSunDir != null) {
            fixedSunDir.copyInto(sunDir)
        } else {
            // LIVE: reloj de pared en cada frame, sin escalones de 1 s.
            // REPLAY: época fijada por GlobeScreen, la misma que HUD/estaciones.
            val epochMs = sceneSolarEpochMs ?: System.currentTimeMillis()
            SolarPosition.directionAt(epochMs).copyInto(sunObject)
            sunObject[3] = 0f
            Matrix.multiplyMV(sunDir, 0, model, 0, sunObject, 0)
        }
        Matrix.multiplyMM(mvp, 0, viewProjection, 0, model, 0)
        Matrix.multiplyMM(viewModel, 0, view, 0, model, 0)

        stars?.draw(view, projection, SystemClock.uptimeMillis() / 1000f)

        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)

        GLES20.glUniform1i(uDayTex, 0)
        GLES20.glUniform1i(uNightTex, 1)
        GLES20.glUniform1f(uNight, EarthShaderConstants.NIGHT_DEFAULT)
        pushSunCamera(uSunDir, uCameraPos)
        GLES20.glUniformMatrix4fv(uModel, 1, false, model, 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, nightTextureId)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)

        GLES30.glBindVertexArray(vao)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, mesh.indices.size, GLES20.GL_UNSIGNED_SHORT, 0)
        GLES30.glBindVertexArray(0)

        // Luna despues del globo: depth test ON la oculta tras la Tierra.
        moon?.draw(viewProjection, moonTextureId, sunDir, SystemClock.uptimeMillis() / 1000f)

        // R3.4: puntos despues del globo (depth test ON, depth write OFF) y
        // antes de la atmosfera, como el material transparente del web.
        if (stationsEnabled) {
            stationPoints?.draw(
                data = stationsData,
                pointSize = stationPointSizeClamp(rawPointSize),
                pixelRatio = pixelRatio(),
                mvp = mvp,
                viewModel = viewModel,
                timeSeconds = SystemClock.uptimeMillis() / 1000f,
            )
            processPickRequest()
        }

        // R4.5 P4b: cortina Ne(h) despues del globo y de las estaciones, antes
        // de la atmosfera (bloque de capas de datos del oraculo, `App.cpp:4539`).
        drawSlice()

        // R4.6.3: volumen despues de la cortina y antes de la atmosfera (bloque
        // de capas de datos del oraculo). Apagado por defecto: no toca GL.
        drawVolume()

        // F3: aurora 3D despues del globo (depth test ON contra la Tierra) y
        // antes de la atmosfera (aditivo). Apagada por defecto; sin geometria
        // no dibuja nada.
        drawAurora()

        // F10-r1B: overlays geospace (anillo Dst + greyline) antes de la
        // magnetosfera (aditivo, marco geografico). Apagados por defecto; sin
        // Dst/terminador validos no dibujan nada.
        drawGeoOverlay()

        // F4: magnetosfera 3D despues de la aurora y antes de la atmosfera
        // (aditivo, marco solar al Sol). Apagada por defecto; sin parametros
        // validos no dibuja nada.
        drawMagnetosphere()

        // F5: viento solar 3D despues de la magnetosfera y antes de la
        // atmosfera (aditivo, marco solar al Sol). Apagado por defecto; sin
        // parametros validos no dibuja nada.
        drawSolarWind()

        // F6a: ruta HF despues del viento solar y antes de la atmosfera
        // (marco geografico, rota con el globo). Apagada por defecto; sin par
        // TX/RX valido no dibuja nada.
        drawHfTrace()

        // F6b: satelites despues de la ruta HF y antes de la atmosfera (marco
        // geografico, rota con el globo). Apagados por defecto; sin estados
        // validos no dibujan nada.
        drawSatellites()

        // F6c: arcos WSPR despues de los satelites y antes de la atmosfera
        // (marco geografico, rota con el globo). Apagados por defecto; sin
        // spots validos no dibujan nada.
        drawWsprArcs()

        // F10-r1A: cinturones de Van Allen despues de los arcos WSPR y antes
        // de la atmosfera (marco geografico/dipolar). Apagados por defecto;
        // sin Kp finito no dibujan nada.
        drawVanAllen()

        // F10 r5: rio de viento solar 3D (puntos nucleo+halo aditivo) tras el
        // viento solar/WSPR y antes de la atmosfera (marco solar al Sol).
        // Apagado por defecto; sin posiciones validas no dibuja nada.
        drawRiver()

        if (drawAtmosphere) {
            // Pase del shell (atmosfera): aditivo, BackSide espejado con cull front,
            // sin escribir z (mirror de web builders.ts L122-138). Restauracion completa
            // de estado: culling vuelve a desactivado (estado global del renderer),
            // depth mask y blend vuelven a sus valores previos al pase.
            // Web NO rota la Tierra (modelMatrix = identity). El ciclo dia/noche
            // viene del uSunDir horario. Android mantiene el shell sin rotacion;
            // el terminador es el mismo plano porque uSunDir ya esta en mundo.
            GLES20.glUseProgram(atmoProgram)
            GLES20.glUniformMatrix4fv(uAtmoMvp, 1, false, viewProjection, 0)
            GLES20.glUniformMatrix4fv(uAtmoModel, 1, false, IDENTITY_MATRIX, 0)
            pushSunCamera(uAtmoSunDir, uAtmoCameraPos)
            // R4.6.7 (iso-bands): glow apagado por defecto; solo activo con
            // showIso y volumen activo (sin volumen ON el glow no corre).
            GLES20.glUniform1i(uShowIso, if (showIso && sliceVolume != null) 1 else 0)
            // F10-r3M: modo de atmosfera. 0=High (default), 1=LUT, 2=physical sky.
            // Si el shader no declara uLutMode (location -1) es un no-op.
            val lutMode = if (atmoPhysicalSky) 2 else if (atmoLutMode) 1 else 0
            if (uAtmoLutMode >= 0) GLES20.glUniform1i(uAtmoLutMode, lutMode)

            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
            GLES20.glDepthMask(false)
            GLES20.glEnable(GLES20.GL_CULL_FACE)
            // SphereMesh winds its triangles CCW when seen from outside, so
            // the near hemisphere is FRONT-facing. The web draws the shell
            // with THREE.BackSide (far hemisphere): cull FRONT keeps exactly
            // that half. Culling BACK would keep the near half, where
            // t1 - t0 <= 0 and the ray march discarded every fragment.
            GLES20.glCullFace(GLES20.GL_FRONT)
            GLES30.glBindVertexArray(atmoVao)
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, mesh.indices.size, GLES20.GL_UNSIGNED_SHORT, 0)
            GLES30.glBindVertexArray(0)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glDepthMask(true)
            GLES20.glDisable(GLES20.GL_BLEND)
        }

        val chain = postChain
        if (chain != null && !bloomEnabled) chain.bloomStrength = 0f
        if (off?.isReady() == true) {
            off.resolveColor()
            if (chain != null && chain.isReady() && off.resolvedReady()) {
                val gate = updateSunGate()
                chain.render(off.resolvedTexture(), sunScreen[0], sunScreen[1], gate)
                GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
            } else {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                off.blitToDefault(surfaceWidth, surfaceHeight)
            }
        } else {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        }

        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)

        frameCount++
        if (captureName != null && !captured && frameCount >= 10) {
            captured = true
            captureFrame(captureName)
        }
    }

    /**
     * P4b: planifica y dibuja la cortina del frame (espejo de
     * `App::rebuildSlice` + `SliceLayer::render`).
     *
     * El plan es puro y vive en `render/SliceLayerPlan.kt`. Sin volumen
     * inyectado (`sliceVolume == null`) nunca hay `Rebuild`: no se sube nada a
     * la GPU y la capa no dibuja. Es la precondicion que deja el gate visual de
     * R4.5 como **NO PROBADO**, heredado por R4.6.
     */
    private fun drawSlice() {
        val layer = sliceLayer ?: return
        val plan = planSliceFrame(sliceShow, sliceVolume, sliceEndpoints, slicePair, sliceForce)
        sliceForce = false
        if (plan.hasUpload) {
            val vertices = plan.vertices
            val indices = plan.indices
            val texels = plan.texels
            if (vertices != null && indices != null && texels != null) {
                layer.upload(vertices, indices, texels, plan.seg, plan.lvl)
                slicePair = plan.pair
                slicePeakLogNe = plan.peakLogNe
            }
        }
        // `SliceLayer::render` dibuja con `visible && hasData` y no borra la
        // malla anterior cuando el par deja de ser valido.
        if (!sliceShow || !layer.hasData()) return
        layer.draw(mvp, SLICE_OPACITY_DEFAULT)
    }

    /**
     * R4.6.3 (density + chapman): planifica y dibuja el pase volumetrico Ne(h)
     * (espejo de `VolumeRenderer::render`).
     *
     * El plan es puro (`render/VolumeLayerPlan.kt`). El volumen apagado da
     * `upload == null && draw == null`: ni textura subida ni draw (cero
     * coste). Con `volume != null` pero plan sin upload y sin draw (volumen
     * nulo/invalido o sin textura residency), `hasData()` de la capa conserva
     * lo anterior (igual que la cortina).
     */
    private fun drawVolume() {
        val layer = volumeLayer ?: return
        val plan = planVolumeFrame(
            showVolume = volumeShow,
            volume = volume,
            uploadedKey = volumeKey,
            hasData = layer.hasData(),
            mode = volumeMode,
            quality = volumeQuality,
            opacity = volumeOpacity,
        )
        val upload = plan.upload
        if (upload != null) {
            layer.upload(upload)
            volumeKey = upload.fingerprint
        }
        val draw = plan.draw ?: return
        layer.draw(draw, viewProjection, cameraEye, sunDir)
    }

    /**
     * F3: dibuja la capa de aurora 3D. Solo corre con la capa encendida y
     * geometria valida presente; sin datos no se dibuja ni se toca GL.
     */
    private fun drawAurora() {
        if (!aurora3dEnabled) return
        val layer = aurora ?: return
        val values = auroraValues ?: return
        layer.draw(values, auroraW, auroraH, auroraAltitudeRe, mvp, auroraOpacity)
    }

    /**
     * F4: dibuja la capa de magnetosfera 3D. Solo corre con la capa encendida y
     * parametros finitos presentes; sin datos no se dibuja ni se toca GL.
     *
     * Se pasa `viewProjection` (no `mvp`) como clave del mundo: la geometria
     * llega en el marco solar y `MagnetosphereRenderer` la gira con su rotacion
     * (1,0,0)->sunDir que ya apunta al Sol en el mundo, asi que aplicarle el
     * `model` de la Tierra (que `mvp` ya incluye) seria doblar la rotacion.
     */
    private fun drawMagnetosphere() {
        val layer = magnetosphere ?: return
        if (!magnetosphereBzNT.isFinite() || !magnetosphereDpNPa.isFinite()) return
        // F4: capa base de la magnetosfera (magnetopausa + dipolo grado 1).
        if (magnetosphere3dEnabled) {
            layer.draw(viewProjection, sunDir, magnetosphereBzNT, magnetosphereDpNPa, magnetosphereOpacity)
        }
        // F10-r4N: lineas de campo v2 (dipolo + B_eff). OFF por defecto.
        if (fieldLineV2Enabled) {
            layer.drawFieldLineV2(viewProjection, sunDir, magnetosphereBzNT, magnetosphereDpNPa, magnetosphereOpacity)
        }
        // F10-r4O: overlay de funnel (visual declarado, no captura DW.74).
        if (mouthFunnelEnabled) {
            layer.drawFunnel(viewProjection, sunDir, magnetosphereBzNT, magnetosphereDpNPa, magnetosphereOpacity)
        }
    }

    /**
     * F5: dibuja la capa de viento solar 3D. Solo corre con la capa encendida
     * y parametros finitos presentes; sin datos no se dibuja ni se toca GL.
     *
     * Se pasa `viewProjection` (no `mvp`) por el mismo motivo que la
     * magnetosfera: la geometria llega en el marco solar y `SolarWindRenderer`
     * la gira con su rotacion (1,0,0)->sunDir que ya apunta al Sol en el mundo.
     */
    private fun drawSolarWind() {
        if (!solarWind3dEnabled) return
        val layer = solarWind ?: return
        if (!solarWindSpeedKms.isFinite() || !solarWindDensityCm3.isFinite() || !solarWindBzNT.isFinite()) return
        val params = SolarWindGeometry.WindParams(solarWindSpeedKms, solarWindDensityCm3, solarWindBzNT)
        // F8b: el flujo animado avanza con el reloj de pared en cada frame.
        layer.setTime(System.nanoTime() / 1e9f)
        layer.draw(viewProjection, sunDir, params, solarWindOpacity)
    }

    /**
     * F10 r5: dibuja el rio de viento solar 3D (puntos nucleo+halo, aditivo).
     * Solo corre con la capa encendida y posiciones validas (COUNT*3 floats
     * finitos); sin datos no se dibuja (no se inventa el rio). El rio vive en
     * el marco solar (+x al Sol) y se gira con el rotor del Sol al mundo.
     */
    private fun drawRiver() {
        if (!riverEnabled) return
        val layer = river ?: return
        val pos = riverPositions ?: return
        if (pos.size < SolarWindRiver.COUNT * 3) return
        val rot = sunRotorToWorld(sunDir) ?: return
        val pixelScale = RIVER_PIXEL_SCALE
        layer.draw(viewProjection, rot, pos, pixelScale, riverOpacity)
    }

    /**
     * Matriz 3x3 (column-major) que lleva (1,0,0) a `sunDir` normalizado, el
     * mismo arreglo que `HeliosphereView::setSunDirection`. Devuelve null si
     * `sunDir` es nulo o no finito. Usado por [drawRiver] (marco solar +x).
     */
    private fun sunRotorToWorld(sunDir: FloatArray): FloatArray? {
        val lenSq = sunDir[0] * sunDir[0] + sunDir[1] * sunDir[1] + sunDir[2] * sunDir[2]
        if (!(lenSq > 1e-10f)) return null
        val inv = 1f / kotlin.math.sqrt(lenSq)
        val s0 = sunDir[0] * inv
        val s1 = sunDir[1] * inv
        val s2 = sunDir[2] * inv
        val c = s0.coerceIn(-1f, 1f)
        if (kotlin.math.abs(c) > 0.999999f) {
            // +x ya alinea (o anti-alinea) con sunDir.
            if (c < 0f) return SUN_ROT_PI
            return IDENTITY3
        }
        val axLen = kotlin.math.sqrt(s2 * s2 + s1 * s1)
        if (axLen < 1e-7f) return IDENTITY3
        val axY = -s2 / axLen
        val axZ = s1 / axLen
        val th = kotlin.math.acos(c)
        val co = kotlin.math.cos(th)
        val si = kotlin.math.sin(th)
        val oneC = 1f - co
        // Matriz de rotacion estandar A (row-major por valores) en column-major.
        val a = FloatArray(9)
        a[0] = co                       // A00
        a[1] = axZ * si                 // A10
        a[2] = -axY * si                // A20
        a[3] = -axZ * si                // A01
        a[4] = co + axY * axY * oneC    // A11
        a[5] = axY * axZ * oneC         // A21
        a[6] = axY * si                 // A02
        a[7] = axY * axZ * oneC         // A12
        a[8] = co + axZ * axZ * oneC    // A22
        return a
    }

    /**
     * F6a: dibuja la capa de ruta HF. Solo corre con la capa encendida, un par
     * TX/RX valido y parametros finitos; sin datos no se dibuja ni se toca GL.
     *
     * La ruta es geografica (lat/lon) y debe rotar con el globo: se pasa `mvp`
     * (no `viewProjection`), como hace la aurora. El renderer rellena
     * hopFoF2/hopHmF2 con el valor unico (aproximacion declarada) y llama a
     * `HfTraceGeometry.buildTrace`.
     */
    private fun drawHfTrace() {
        if (!hfTrace3dEnabled) return
        val layer = hfTrace ?: return
        if (!hfTraceValid) return
        if (!hfTraceTxLat.isFinite() || !hfTraceTxLon.isFinite() ||
            !hfTraceRxLat.isFinite() || !hfTraceRxLon.isFinite()
        ) {
            return
        }
        // F9: sin arrays validos por salto no se dibuja.
        val hopFoF2 = hfTraceHopFoF2
        val hopHmF2 = hfTraceHopHmF2
        if (hopFoF2 == null || hopHmF2 == null || hopFoF2.isEmpty() || hopHmF2.isEmpty()) return
        val p = HfTraceRenderer.TraceParams(
            txLat = hfTraceTxLat,
            txLon = hfTraceTxLon,
            rxLat = hfTraceRxLat,
            rxLon = hfTraceRxLon,
            hVirtualKm = hfTraceHVirtualKm,
            freqMHz = hfTraceFreqMHz,
            hopFoF2 = hopFoF2,
            hopHmF2 = hopHmF2,
            lufMHz = hfTraceLufMHz,
            apexExag = hfTraceApexExag,
        )
        layer.draw(mvp, p, hfTraceOpacity)
    }

    /**
     * F6b: dibuja la capa de satelites. Solo corre con la capa encendida y
     * estados validos presentes; sin datos no se dibuja ni se toca GL.
     *
     * Los satelites son geograficos (lat/lon) y deben rotar con el globo: se
     * pasa `mvp` (no `viewProjection`), como la ruta HF.
     */
    private fun drawSatellites() {
        if (!satellites3dEnabled) return
        val layer = satellites ?: return
        layer.draw(mvp, satelliteStates, satellitePointSize, satelliteOpacity)
    }

    /**
     * F6c: dibuja la capa de arcos WSPR. Solo corre con la capa encendida y
     * spots validos presentes; sin datos no se dibuja ni se toca GL.
     *
     * Los arcos son geograficos (lat/lon) y deben rotar con el globo: se pasa
     * `mvp` (no `viewProjection`), como la ruta HF.
     */
    private fun drawWsprArcs() {
        if (!wsprArcs3dEnabled) return
        val layer = wsprArcs ?: return
        layer.draw(mvp, wsprSpots, wsprArcsOpacity)
    }

    /**
     * F10-r1A: dibuja los cinturones de Van Allen. Solo con la capa encendida y
     * Kp finito; sin datos no dibuja. Marco geografico/dipolar: `mvp`.
     */
    private fun drawVanAllen() {
        if (!vanAllenLayerEnabled) return
        val layer = vanAllen ?: return
        if (!vanAllenKp.isFinite()) return
        layer.draw(mvp, vanAllenKp, VAN_ALLEN_AXIS, vanAllenOpacity)
    }

    /**
     * F10-r1B: dibuja los overlays geospace (anillo Dst + greyline). Solo con
     * la capa encendida y Dst/sunDir validos; sin datos no dibuja. Marco
     * geografico: `mvp` (el greyline usa el terminator del sunDir del frame).
     */
    private fun drawGeoOverlay() {
        if (!geoOverlayEnabled) return
        val layer = geoOverlay ?: return
        layer.draw(mvp, geoOverlayDstNT, sunDir, geoOverlayOpacity)
    }

    /**
     * Guarda el framebuffer ya presentado a PNG (sin HUD ni barras del
     * sistema, que viven en capas distintas). Solo corre si `measure.json`
     * declara `capture`.
     */
    private fun captureFrame(name: String) {
        val w = surfaceWidth
        val h = surfaceHeight
        if (w <= 0 || h <= 0) return
        val pixels = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        pixels.rewind()
        val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        raw.copyPixelsFromBuffer(pixels)
        val flipped = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(flipped)
        val flip = android.graphics.Matrix().apply {
            postScale(1f, -1f)
            postTranslate(0f, h.toFloat())
        }
        canvas.drawBitmap(raw, flip, null)
        val dir = context.getExternalFilesDir(null)
        val file = java.io.File(dir, name)
        java.io.FileOutputStream(file).use {
            flipped.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        Log.i(TAG, "captura de medicion: ${file.absolutePath} ${w}x${h}")
    }

    /**
     * C7: gate CPU de proyeccion solar. El pase de god-rays solo corre cuando
     * el punto subsolar mira a la camara y cae dentro del encuadre; si no
     * aporta, se hace skip y la imagen post-ACES se presenta directa.
     */
    private fun updateSunGate(): Boolean {
        val len = kotlin.math.sqrt(sunDir[0] * sunDir[0] + sunDir[1] * sunDir[1] + sunDir[2] * sunDir[2])
        sunPoint[0] = sunDir[0] / len
        sunPoint[1] = sunDir[1] / len
        sunPoint[2] = sunDir[2] / len
        sunPoint[3] = 1f
        val facingCamera = sunPoint[2] > 0f
        Matrix.multiplyMV(sunClip, 0, viewProjection, 0, sunPoint, 0)
        val w = sunClip[3]
        if (w == 0f) return false
        val ndcX = sunClip[0] / w
        val ndcY = sunClip[1] / w
        sunScreen[0] = ndcX * 0.5f + 0.5f
        sunScreen[1] = ndcY * 0.5f + 0.5f
        return facingCamera && GodRaysPass.sunContributes(w, ndcX, ndcY)
    }

    private fun uploadMesh() {
        vao = IntArray(1).also { GLES30.glGenVertexArrays(1, it, 0) }[0]
        GLES30.glBindVertexArray(vao)
        positionBuffer = uploadFloatAttribute(aPosition, mesh.positions, 3)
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

    /** Malla del shell: la misma esfera unitaria, escalada por el pin ATM_R. */
    private fun uploadAtmoMesh() {
        atmoVao = IntArray(1).also { GLES30.glGenVertexArrays(1, it, 0) }[0]
        GLES30.glBindVertexArray(atmoVao)

        val scaled = mesh.positions.map { it * AtmoShaderConstants.ATM_R }.toFloatArray()
        atmoPositionBuffer = uploadFloatAttribute(aAtmoPosition, scaled, 3)

        // Indices compartidos con la malla del planeta (mismo teselado): el ELEMENT
        // buffer queda vinculado dentro de este VAO.
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, indexBuffer)

        GLES30.glBindVertexArray(0)
    }

    /** Sol y camara: mismos valores para los dos programas (Earth y shell), una sola fuente. */
    private fun pushSunCamera(uSunDir: Int, uCameraPos: Int) {
        GLES20.glUniform3f(uSunDir, sunDir[0], sunDir[1], sunDir[2])
        GLES20.glUniform3f(uCameraPos, cameraEye[0], cameraEye[1], cameraEye[2])
    }

    private fun uploadFloatAttribute(location: Int, data: FloatArray, components: Int): Int {
        val buffers = IntArray(1)
        GLES20.glGenBuffers(1, buffers, 0)
        val buffer = buffers[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer)
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER,
            data.size * 4,
            data.toFloatBuffer(),
            GLES20.GL_STATIC_DRAW,
        )
        GLES20.glEnableVertexAttribArray(location)
        GLES20.glVertexAttribPointer(location, components, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        return buffer
    }

    private fun uploadTexture(width: Int, height: Int): Int {
        val pixels = PlaceholderGlobeTexture.generate(width, height)
        val bytes = PlaceholderGlobeTexture.toRgbaBytes(pixels)
        val buffer = ByteBuffer.allocateDirect(bytes.size)
            .order(ByteOrder.nativeOrder())
            .put(bytes)
        buffer.position(0)

        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        val id = textures[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            GLES20.GL_RGBA,
            width,
            height,
            0,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            buffer,
        )
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)

        textureWidth = width
        textureHeight = height
        return id
    }

    private fun uploadTextureFromBitmap(resId: Int, srgb: Boolean = false): Int {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }
        val bmp = BitmapFactory.decodeResource(context.applicationContext.resources, resId, opts)
        return uploadBitmap(bmp, srgb)
    }

    /** D5: NASA original assets, byte-exact, decoded straight from app assets.
     *
     * Se leen a memoria y se decodifican con `decodeByteArray`: el APK guarda
     * estos assets sin comprimir y `decodeStream` puede devolver `null`
     * ("incomplete input") aunque el fichero este intacto, cayendo entonces al
     * placeholder sin que se note.
     *
     * `earth-night.png` de NASA trae un chunk `zTXt` de 23.7 MB (85% del
     * fichero) que el decodificador PNG de Android rechaza. El asset del APK
     * queda byte-exacto; solo se descartan los chunks auxiliares de texto en
     * memoria antes de decodificar.
     */
    private fun uploadTextureFromAsset(name: String, srgb: Boolean = false): Int? {
        return try {
            val raw = context.assets.open(name).use { it.readBytes() }
            val bytes = PngAssetSanitizer.withoutTextChunks(raw)
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            if (bmp == null) {
                Log.w(TAG, "asset $name no decodifica (${bytes.size}/${raw.size} B)")
                return null
            }
            Log.i(TAG, "asset $name ${raw.size} B -> ${bmp.width}x${bmp.height}")
            uploadBitmap(bmp, srgb)
        } catch (e: Throwable) {
            Log.w(TAG, "asset $name no disponible: $e")
            null
        }
    }

    private fun uploadBitmap(bmp: Bitmap?, srgb: Boolean = false): Int {
        if (bmp == null) return 0
        val pixels = IntArray(bmp.width * bmp.height)
        bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val buffer = ByteBuffer.allocateDirect(pixels.size * 4).order(ByteOrder.nativeOrder())
        for (px in pixels) {
            buffer.put(((px shr 16) and 0xFF).toByte())
            buffer.put(((px shr 8) and 0xFF).toByte())
            buffer.put((px and 0xFF).toByte())
            buffer.put(((px ushr 24) and 0xFF).toByte())
        }
        buffer.position(0)
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        val tid = textures[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tid)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0,
            if (srgb) GLES30.GL_SRGB8_ALPHA8 else GLES20.GL_RGBA, bmp.width, bmp.height,
            0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer
        )
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        textureWidth = bmp.width
        textureHeight = bmp.height
        bmp.recycle()
        return tid
    }



    val cameraInteractive: Boolean get() = interactiveCamera

    /** R3.4: datos de estaciones desde el HudStore (sin fetch propio). */
    fun setStations(data: IonosondeData?) {
        stationsData = data
    }

    /**
     * Replay: fija la época solar de la escena. `null` vuelve a LIVE y el Sol
     * se recalcula con el reloj de pared en cada frame.
     */
    fun setSolarEpoch(epochMs: Long?) {
        sceneSolarEpochMs = epochMs
    }

    /** R3.4: valor crudo del slider; el clamp [2,30] se aplica al dibujar. */
    fun setPointSize(raw: Float) {
        rawPointSize = raw
    }

    /**
     * R4.5 P4b: enciende o apaga la cortina. Por defecto apagada
     * (`SliceLayer.h:41`, `visible=false`).
     */
    fun setShowSlice(show: Boolean) {
        sliceShow = show
    }

    /**
     * R4.6.7 (iso-bands): activa/desactiva el glow de bandas en el raymarch
     * del shell atmosferico. Por defecto off (D-R4.6.2). UI deshabilitada sin
     * volumen activo (`sliceVolume != null`): el glow apaga aunque sea `true`.
     */
    fun setShowIso(show: Boolean) {
        showIso = show
    }

    /** R4.6.7: estado del glow de bandas (UI de disable sin volumen ON). */
    fun isShowIso(): Boolean = showIso

    /**
     * R4.6.3 (density + chapman): enciende/apaga el pase volumetrico. Por
     * defecto off (`VolumeRenderer.h`, `visible=false`).
     */
    fun setShowVolume(show: Boolean) {
        if (volumeShow == show) return
        volumeShow = show
        requestFrame()
    }

    /** R4.6.3: conmuta entre `DENSITY` y `CHAPMAN` sin recompilar (uniform). */
    fun setVolumeMode(mode: VolumeMode) {
        if (volumeMode == mode) return
        volumeMode = mode
        requestFrame()
    }

    /** R4.6.3: variable de coste del volumen (16..64 pasos; ref=64). */
    fun setVolumeQuality(quality: VolumeQuality) {
        if (volumeQuality == quality) return
        volumeQuality = quality
        requestFrame()
    }

    /** R4.6.3: opacidad del volumen clamp [0,3] (`volumeOpacityClamp`). */
    fun setVolumeOpacity(v: Float) {
        if (volumeOpacity == volumeOpacityClamp(v)) return
        volumeOpacity = volumeOpacityClamp(v)
        requestFrame()
    }

    /** R4.6.3: habilita el pase con una nueva textura 3D en pocos frames. */
    fun setVolume(volume: DensityVolume?) {
        if (this.volume === volume) return
        this.volume = volume
    }

    /** R4.6.3: estado del volumen para el HUD. */
    fun volumeStatus(): VolumeStatus = VolumeStatus(
        showVolume = volumeShow,
        hasData = volumeLayer?.hasData() == true,
    )

    /**
     * R4.5 P4b: volumen activo para la cortina. `null` = no hay volumen en
     * runtime (estado de R4.5: R4.4 entrego el volumen puro y nadie lo cablea
     * todavia). Un volumen nuevo fuerza rehorneado, como `rebuildSlice(true)`
     * cuando llegan datos (`App.cpp:2745`).
     */
    fun setSliceVolume(volume: DensityVolume?) {
        if (sliceVolume === volume) return
        sliceVolume = volume
        sliceForce = volume != null
    }

    /**
     * R4.5 P4b: par A-B de estaciones. `null` = sin par valido. El cambio de
     * codigos lo detecta el plan por comparacion (`rebuildSlice(false)`).
     */
    fun setSliceEndpoints(endpoints: SliceEndpoints?) {
        if (sliceEndpoints == endpoints) return
        sliceEndpoints = endpoints
    }

    /** R4.5 P4b: estado que el HUD necesita para el readout de la cortina. */
    fun sliceStatus(): SliceStatus = SliceStatus(
        codeA = slicePair?.codeA,
        codeB = slicePair?.codeB,
        peakLogNe = slicePeakLogNe,
        hasData = sliceLayer?.hasData() == true,
    )

    /** R4.5 P4b: libera la capa. Idempotente y sin GL si ya estaba liberada. */
    fun disposeSliceLayer() {
        sliceLayer?.release()
        sliceLayer = null
        slicePair = null
        slicePeakLogNe = 0.0f
    }

    /** R4.6.3: libera el pase volumetrico. Idempotente sin GL si ya estaba liberada. */
    fun disposeVolumeLayer() {
        volumeLayer?.release()
        volumeLayer = null
        volumeKey = null
    }

    // ---- F3 aurora 3D ----

    /**
     * F3: enciende/apaga la capa de aurora 3D. Por defecto apagada. Solo
     * dibuja con geometria presente (`setAurora`).
     */
    fun setShowAurora(show: Boolean) {
        if (aurora3dEnabled == show) return
        aurora3dEnabled = show
        requestFrame()
    }

    /**
     * F3: alimenta la grilla cruda de aurora (que [AuroraRenderer] convierte
     * con `AuroraGeometry.buildOval`). `null` (o sin datos validos) => no se
     * dibuja; nada se fabrica aqui.
     */
    fun setAurora(
        values: FloatArray?,
        w: Int = 0,
        h: Int = 0,
        altitudeRe: Float = 1.035f,
    ) {
        if (auroraValues === values) return
        // Publicacion segura (JMM): campos planos ANTES del volatile. El hilo
        // GL lee auroraValues primero y ve los demas escritos (revision A2).
        auroraW = w
        auroraH = h
        auroraAltitudeRe = altitudeRe
        auroraValues = values
        requestFrame()
    }

    /** F3: libera la capa. Idempotente sin GL si ya estaba liberada. */
    /** F1: libera el fondo estelar. */
    fun disposeStarfieldLayer() {
        stars?.release()
        stars = null
    }

    /** F2: libera la Luna y su textura. */
    fun disposeMoonLayer() {
        moon?.release()
        moon = null
        if (moonTextureId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(moonTextureId), 0)
            moonTextureId = 0
        }
    }

    /** R3.4: libera los puntos de estaciones. */
    fun disposeStationPointsLayer() {
        stationPoints?.release()
        stationPoints = null
    }

    fun disposeAuroraLayer() {
        aurora?.release()
        aurora = null
        auroraValues = null
    }

    // ---- F4 magnetosfera 3D ----

    /**
     * F4: enciende/apaga la capa de magnetosfera 3D. Por defecto apagada. Solo
     * dibuja con parametros finitos presentes (`setMagnetosphereParams`).
     */
    /** F8 (depuracion): fija la distancia de camara en R_E (clamp del renderer). */
    /** Pruebas en dispositivo: congela la rotacion para un A/B exacto. */
    fun setDebugFrozenRotation(frozen: Boolean) {
        debugFrozenRotation = frozen
        requestFrame()
    }

    @Volatile private var debugFrozenRotation = false

    fun setCameraDistance(d: Float) {
        camera.setDistance(d)
        requestFrame()
    }

    fun setShowMagnetosphere(show: Boolean) {
        if (magnetosphere3dEnabled == show) return
        magnetosphere3dEnabled = show
        requestFrame()
    }

    /** F10-r4N: enciende/apaga las lineas de campo v2. OFF por defecto. */
    fun setShowFieldLineV2(show: Boolean) {
        if (fieldLineV2Enabled == show) return
        fieldLineV2Enabled = show
        requestFrame()
    }

    /** F10-r4O: enciende/apaga el overlay de funnel (visual, no captura). OFF. */
    fun setMouthFunnel(show: Boolean) {
        if (mouthFunnelEnabled == show) return
        mouthFunnelEnabled = show
        requestFrame()
    }

    /**
     * F4: alimenta el estado del viento solar. `bzNT`/`dpNPa` no finitos => la
     * capa no dibuja (no se inventa magnetosfera). `null` no procede: usa NaN.
     */
    fun setMagnetosphereParams(bzNT: Float, dpNPa: Float) {
        if (magnetosphereBzNT == bzNT && magnetosphereDpNPa == dpNPa) return
        magnetosphereBzNT = bzNT
        magnetosphereDpNPa = dpNPa
        requestFrame()
    }

    /** F4: libera la capa. Idempotente sin GL si ya estaba liberada. */
    fun disposeMagnetosphereLayer() {
        magnetosphere?.release()
        magnetosphere = null
    }

    // ---- F5 viento solar 3D ----

    /**
     * F5: enciende/apaga la capa de viento solar 3D. Por defecto apagada. Solo
     * dibuja con parametros finitos presentes (`setSolarWindParams`).
     */
    fun setShowSolarWind(show: Boolean) {
        if (solarWind3dEnabled == show) return
        solarWind3dEnabled = show
        requestFrame()
    }

    /**
     * F5: alimenta el estado del viento solar. Valores no finitos => la capa
     * no dibuja (no se inventa viento solar).
     */
    fun setSolarWindParams(speedKms: Float, densityCm3: Float, bzNT: Float) {
        if (solarWindSpeedKms == speedKms && solarWindDensityCm3 == densityCm3 && solarWindBzNT == bzNT) return
        solarWindSpeedKms = speedKms
        solarWindDensityCm3 = densityCm3
        solarWindBzNT = bzNT
        requestFrame()
    }

    /** F10-r5: enciende/apaga el rio de viento solar 3D. OFF por defecto. */
    fun setShowRiver(show: Boolean) {
        if (riverEnabled == show) return
        riverEnabled = show
        requestFrame()
    }

    /**
     * F10-r5: entrega las posiciones de las particulas del rio (COUNT*3 floats
     * en marco solar, R_E). Sin ellas o si son no finitas/de tamano incorrecto
     * el rio no dibuja (no se inventa). `null` vacia el rio.
     */
    fun setRiverParticles(positions: FloatArray?) {
        if (positions == null) {
            if (riverPositions != null) requestFrame()
            riverPositions = null
            return
        }
        if (!positions.all { it.isFinite() }) return           // no acepta no finitos
        if (positions.size < SolarWindRiver.COUNT * 3) return  // no acepta cortos
        riverPositions = positions
        requestFrame()
    }

    /** F5: libera la capa. Idempotente sin GL si ya estaba liberada. */
    fun disposeSolarWindLayer() {
        solarWind?.release()
        solarWind = null
    }

    // ---- F6a ruta HF 3D ----

    /**
     * F6a: enciende/apaga la capa de ruta HF. Por defecto apagada. Solo dibuja
     * con par TX/RX valido presente (`setHfTraceParams`).
     */
    fun setShowHfTrace(show: Boolean) {
        if (hfTrace3dEnabled == show) return
        hfTrace3dEnabled = show
        requestFrame()
    }

    /**
     * F6a: alimenta el circuito HF. Si `tx`/`rx` son finitos (hay estaciones)
     * la capa puede dibujar; parametros no finitos => no dibuja (no se inventa
     * ruta HF). El renderer pasa hopFoF2/hopHmF2 tal cual a buildTrace.
     */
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
        hfTraceTxLat = txLat
        hfTraceTxLon = txLon
        hfTraceRxLat = rxLat
        hfTraceRxLon = rxLon
        hfTraceHVirtualKm = hVirtualKm
        hfTraceFreqMHz = freqMHz
        hfTraceHopFoF2 = hopFoF2
        hfTraceHopHmF2 = hopHmF2
        hfTraceLufMHz = lufMHz
        hfTraceApexExag = apexExag
        // Solo se marca valido cuando ambos extremos Y las arrays por salto
        // son validas (no vacias).
        hfTraceValid = txLat.isFinite() && txLon.isFinite() &&
            rxLat.isFinite() && rxLon.isFinite() &&
            hopFoF2.isNotEmpty() && hopHmF2.isNotEmpty()
        requestFrame()
    }

    /**
     * F6a (legado): variante con un unico foF2/hmF2 (un salto). Se mantiene
     * para no romper usuarios del API hasta que IMPLEMENTADOR pase las arrays
     * por salto; internamente rellena arrays de un elemento.
     */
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
        setHfTraceParams(
            txLat, txLon, rxLat, rxLon, hVirtualKm, freqMHz,
            floatArrayOf(foF2MHz.toFloat()), floatArrayOf(hmF2Km.toFloat()),
            lufMHz, apexExag,
        )
    }

    /** F6a: libera la capa. Idempotente sin GL si ya estaba liberada. */
    fun disposeHfTraceLayer() {
        hfTrace?.release()
        hfTrace = null
        hfTraceValid = false
    }

    // ---- F6b satelites 3D ----

    /**
     * F6b: enciende/apaga la capa de satelites. Por defecto apagada. Solo
     * dibuja con estados validos presentes (`setSatelliteStates`).
     */
    fun setShowSatellites(show: Boolean) {
        if (satellites3dEnabled == show) return
        satellites3dEnabled = show
        requestFrame()
    }

    /**
     * F6b: alimenta los estados (posiciones) de los satelites. Una lista vacia
     * o sin estados validos => no se dibuja (no se inventa un satelite). El
     * renderer recomputa `buildPoints` solo si la lista cambia (key barato).
     */
    fun setSatelliteStates(states: List<SatelliteGeometry.SatState>) {
        if (satelliteStates === states) return
        satelliteStates = states
        requestFrame()
    }

    /** F6b: libera la capa. Idempotente sin GL si ya estaba liberada. */
    fun disposeSatellitesLayer() {
        satellites?.release()
        satellites = null
        satelliteStates = emptyList()
    }

    // ---- F6c arcos WSPR 3D ----

    /**
     * F6c: enciende/apaga la capa de arcos WSPR. Por defecto apagada. Solo
     * dibuja con spots validos presentes (`setWsprSpots`).
     */
    fun setShowWsprArcs(show: Boolean) {
        if (wsprArcs3dEnabled == show) return
        wsprArcs3dEnabled = show
        requestFrame()
    }

    /**
     * F6c: alimenta los spots WSPR. Una lista vacia o sin spots validos => no
     * se dibuja (no se inventa un arco). El renderer recomputa `buildArcs` solo
     * si la lista cambia (key barato).
     */
    fun setWsprSpots(spots: List<WsprArcGeometry.Spot>) {
        if (wsprSpots === spots) return
        wsprSpots = spots
        requestFrame()
    }

    /** F6c: libera la capa. Idempotente sin GL si ya estaba liberada. */
    fun disposeWsprArcsLayer() {
        wsprArcs?.release()
        wsprArcs = null
        wsprSpots = emptyList()
    }

    // ---- F10-r1A Van Allen belts ----

    /**
     * F10-r1A: enciende/apaga los cinturones de Van Allen. OFF por defecto.
     * Solo dibuja con Kp finito (`setVanAllenParams`).
     */
    fun setShowVanAllen(show: Boolean) {
        if (vanAllenLayerEnabled == show) return
        vanAllenLayerEnabled = show
        requestFrame()
    }

    /** F10-r1A: Kp para los L-shells. NaN => no dibuja (no inventa cinturon). */
    fun setVanAllenParams(kp: Double) {
        if (vanAllenKp == kp) return
        vanAllenKp = kp
        requestFrame()
    }

    /** F10-r1A: libera la capa. Idempotente sin GL. */
    fun disposeVanAllenLayer() {
        vanAllen?.release()
        vanAllen = null
    }

    // ---- F10-r1B Geospace overlays (Dst ring + greyline) ----

    /**
     * F10-r1B: enciende/apaga los overlays geospace. OFF por defecto. Solo
     * dibuja con Dst finito y/o sunDir valido.
     */
    fun setShowGeoOverlay(show: Boolean) {
        if (geoOverlayEnabled == show) return
        geoOverlayEnabled = show
        requestFrame()
    }

    /** F10-r1B: Dst actual (nT) para el anillo. NaN => no se dibuja el anillo. */
    fun setGeoOverlayParams(dstNT: Double, sunDir: FloatArray) {
        geoOverlayDstNT = dstNT
        // sunDir se lee del frame; aqui no hace falta duplicarlo.
        requestFrame()
    }

    /** F10-r1B: libera la capa. Idempotente sin GL. */
    fun disposeGeoOverlayLayer() {
        geoOverlay?.release()
        geoOverlay = null
    }

    // ---- F7 post-process grade ----

    /**
     * F7: enciende/apaga el pase de grade (vigneta/grano/CA). OFF por defecto.
     * Estetico, no fisico; con parametros neutros no cambia la salida.
     */
    // F8b (auditoria): el estado del grade vive tambien aqui. La cadena se
    // recrea en cada onSurfaceChanged y sin espejo el efecto se perdia en
    // silencio con el switch en ON.
    private var gradeEnabledMirror = false
    private var gradeVignetteMirror = 0f
    private var gradeGrainMirror = 0f
    private var gradeCaMirror = 0f

    fun setGradeEnabled(enabled: Boolean) {
        gradeEnabledMirror = enabled
        postChain?.setGradeEnabled(enabled)
        requestFrame()
    }

    /** F7: parametros del grade (0..1), clamp en el pase. */
    fun setGrade(vignette: Float, grain: Float, ca: Float) {
        gradeVignetteMirror = vignette
        gradeGrainMirror = grain
        gradeCaMirror = ca
        postChain?.setGrade(vignette, grain, ca)
        requestFrame()
    }

    /** F7: reloj del grano (grano quieto no 'vive'). */
    fun setGradeTime(sec: Float) {
        postChain?.setGradeTime(sec)
        requestFrame()   // el grano solo anima si alguien pide frames (WHEN_DIRTY)
    }

    /** F10-r1C: bloom por cadena mip. OFF por defecto; con OFF salida identica. */
    fun setBloomMipsEnabled(enabled: Boolean) {
        postChain?.setBloomMipsEnabled(enabled)
        requestFrame()
    }

    /** F10-r3J: TAA. OFF por defecto; con OFF salida identica. */
    fun setTaaEnabled(enabled: Boolean) {
        postChain?.setTaaEnabled(enabled)
        requestFrame()
    }

    /** F10-r3J: resetea el historial de TAA (camara o dato cambiaron). */
    fun resetTaa() {
        postChain?.resetTaa()
    }

    /** F10-r3K: LUT 3D de color. OFF por defecto (identidad exacta). */
    fun setLut3dEnabled(enabled: Boolean) {
        postChain?.setLut3dEnabled(enabled)
        requestFrame()
    }

    /** F10-r3L: DOF radial aproximado. OFF por defecto. */
    fun setDofEnabled(enabled: Boolean) {
        postChain?.setDofEnabled(enabled)
        requestFrame()
    }

    // ---- F10-r3M: modos de atmosfera (LUT / physical sky). OFF por defecto;
    // el modo High (u_lutMode=0) sigue siendo el default. El shader debe
    // declarar `u_lutMode`; si no, glUniform1i sobre un location -1 es no-op.
    @Volatile private var atmoLutMode = false
    @Volatile private var atmoPhysicalSky = false

    fun setAtmoLutMode(enabled: Boolean) {
        if (atmoLutMode == enabled) return
        atmoLutMode = enabled
        requestFrame()
    }

    fun setAtmoPhysicalSky(enabled: Boolean) {
        if (atmoPhysicalSky == enabled) return
        atmoPhysicalSky = enabled
        requestFrame()
    }

    private fun requestFrame() {
        onRenderRequest?.invoke()
    }

    /** R3.4: encola un tap; la proyeccion se resuelve en el hilo GL. */
    fun requestPick(x: Float, y: Float, width: Int, height: Int) {
        pickRequest = PickRequest(x, y, width, height)
    }

    private fun pixelRatio(): Float =
        context.resources.displayMetrics.density.coerceIn(1f, 2f)

    private fun processPickRequest() {
        val req = pickRequest ?: return
        pickRequest = null
        val data = stationsData
        if (data == null || data.stations.isEmpty()) {
            onStationPick?.invoke(null)
            return
        }

        val positions = stationPositions(data.stations)
        val points = ArrayList<StationScreenPoint>(data.stations.size)
        val pos = FloatArray(4)
        val world = FloatArray(4)
        val clip = FloatArray(4)
        val eyeLen = kotlin.math.sqrt(
            cameraEye[0] * cameraEye[0] + cameraEye[1] * cameraEye[1] + cameraEye[2] * cameraEye[2],
        ).coerceAtLeast(1e-6f)

        for (i in data.stations.indices) {
            pos[0] = positions[i * 3]
            pos[1] = positions[i * 3 + 1]
            pos[2] = positions[i * 3 + 2]
            pos[3] = 1f
            Matrix.multiplyMV(world, 0, model, 0, pos, 0)
            Matrix.multiplyMV(clip, 0, mvp, 0, pos, 0)
            val w = clip[3]
            if (w <= 0f) continue
            val ndcZ = clip[2] / w
            if (ndcZ > 1f) continue

            val sx = (clip[0] / w + 1f) * 0.5f * req.width
            val sy = (1f - clip[1] / w) * 0.5f * req.height
            val worldLen = kotlin.math.sqrt(
                world[0] * world[0] + world[1] * world[1] + world[2] * world[2],
            ).coerceAtLeast(1e-6f)
            val facing = (
                world[0] * cameraEye[0] + world[1] * cameraEye[1] + world[2] * cameraEye[2]
                ) / (worldLen * eyeLen) >= 0f
            points.add(StationScreenPoint(data.stations[i].code, sx, sy, facing))
        }
        onStationPick?.invoke(stationPick(points, req.x, req.y, 0f))
    }

    fun onCameraDrag(dxPx: Float, dyPx: Float, viewportHeight: Int) {
        if (interactiveCamera) camera.dragFromPixels(dxPx, dyPx, viewportHeight)
    }

    fun onCameraFling(xVelocityPxPerSecond: Float, yVelocityPxPerSecond: Float, viewportHeight: Int) {
        if (interactiveCamera) {
            camera.flingFromPixels(xVelocityPxPerSecond, yVelocityPxPerSecond, viewportHeight)
        }
    }

    fun onCameraScale(scaleFactor: Float) {
        if (interactiveCamera) camera.scaleBy(scaleFactor)
    }

    fun onCameraStopInertia() {
        if (interactiveCamera) camera.stopInertia()
    }

    companion object {
        private const val TAG = "GlobeRenderer"
        private val IDENTITY_MATRIX = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }

        /**
         * Eje dipolar IGRF declarado para los cinturones de Van Allen: norte
         * geografico +Y (paridad con el default del desktop `VanAllenBelts`
         * `axis_=+Y` cuando no se inyecta IGRF).
         */
        private val VAN_ALLEN_AXIS = floatArrayOf(0f, 1f, 0f)

        // F10 r5: tamano de punto del rio (px por unidad de distancia clip).
        private const val RIVER_PIXEL_SCALE = 40f

        /** Identidad 3x3 y rotacion 180 deg sobre Z (column-major). */
        private val IDENTITY3 = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        private val SUN_ROT_PI = floatArrayOf(-1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 1f)

        private const val VERTEX_BODY = """
uniform mat4 uMvp;
uniform mat4 uModel;
in vec3 aPosition;
in vec3 aNormal;
in vec2 aUv;
out vec3 vNormal;
out vec2 vUv;
out vec3 vFragPos;

void main() {
    vNormal = (uModel * vec4(aNormal, 0.0)).xyz;
    vFragPos = (uModel * vec4(aPosition, 1.0)).xyz;
    vUv = aUv;
    gl_Position = uMvp * vec4(aPosition, 1.0);
}
        """

        private val FRAGMENT_BODY = """
precision mediump float;

in vec3 vNormal;
in vec2 vUv;
in vec3 vFragPos;
uniform sampler2D uDayTex;
uniform sampler2D uNightTex;
uniform vec3 uSunDir;
uniform float uNight;
uniform vec3 uCameraPos;

out vec4 fragColor;

void main() {
    float dayAmount = smoothstep(${EarthShaderConstants.DAY_NIGHT_TERMINATOR_LOW}, ${EarthShaderConstants.DAY_NIGHT_TERMINATOR_HIGH}, dot(normalize(vNormal), normalize(uSunDir)));
    float band = smoothstep(${EarthShaderConstants.NIGHT_BAND_LOW}, ${EarthShaderConstants.NIGHT_BAND_MID}, dot(normalize(vNormal), normalize(uSunDir))) * (1.0 - smoothstep(${EarthShaderConstants.NIGHT_BAND_MID}, ${EarthShaderConstants.NIGHT_BAND_HIGH}, dot(normalize(vNormal), normalize(uSunDir))));

    vec3 dayTex = texture(uDayTex, vUv).rgb;
    vec3 dayCol = dayTex * (0.12 + 1.05 * dayAmount);
    dayCol += vec3(0.38, 0.13, 0.03) * band * (0.35 + 0.65 * dayAmount);

    float ocean = smoothstep(${EarthShaderConstants.OCEAN_THRESHOLD_LOW}, ${EarthShaderConstants.OCEAN_THRESHOLD_HIGH}, dayTex.b - max(dayTex.r, dayTex.g));
    vec3 hv = normalize(normalize(uSunDir) + normalize(uCameraPos - vFragPos));
    float spec = pow(max(dot(normalize(vNormal), hv), 0.0), ${EarthShaderConstants.SPECULAR_POWER}) * ocean * dayAmount;
    dayCol += vec3(1.0, 0.95, 0.85) * (${EarthShaderConstants.GLITTER} * spec);

    vec3 nightTex = texture(uNightTex, vUv).rgb;
    vec3 nightCol = nightTex * (${EarthShaderConstants.NIGHT_MULTIPLIER} * uNight) + vec3(${EarthShaderConstants.AMBIENT_NIGHT_R}, ${EarthShaderConstants.AMBIENT_NIGHT_G}, ${EarthShaderConstants.AMBIENT_NIGHT_B});
    vec3 col = mix(nightCol, dayCol, dayAmount);
    fragColor = vec4(col, 1.0);
}
    """
    }
}
