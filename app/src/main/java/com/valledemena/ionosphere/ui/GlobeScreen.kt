package com.valledemena.ionosphere.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.valledemena.ionosphere.core.AuroraGeometry
import com.valledemena.ionosphere.core.HfTraceGeometry
import com.valledemena.ionosphere.core.HfCircuitMath
import com.valledemena.ionosphere.core.L1Delay
import com.valledemena.ionosphere.core.SatelliteGeometry
import com.valledemena.ionosphere.core.SolarWindRiver
import com.valledemena.ionosphere.core.WsprArcGeometry
import com.valledemena.ionosphere.core.ReplaySettings
import com.valledemena.ionosphere.core.SolarPosition
import com.valledemena.ionosphere.core.iono.F107_DEFAULT
import com.valledemena.ionosphere.core.iono.buildVolumeFromStations
import com.valledemena.ionosphere.core.replayEpochMs
import com.valledemena.ionosphere.core.solarEpochForScene
import com.valledemena.ionosphere.core.sampledAt
import com.valledemena.ionosphere.core.tick
import com.valledemena.ionosphere.data.DataTtl
import com.valledemena.ionosphere.data.model.IonosondeData
import com.valledemena.ionosphere.data.net.Outcome
import com.valledemena.ionosphere.data.net.OkHttpHttpClient
import com.valledemena.ionosphere.data.net.InMemoryCache
import com.valledemena.ionosphere.data.source.VoyagerAdapter
import com.valledemena.ionosphere.data.source.SdoImageAdapter
import com.valledemena.ionosphere.data.source.SolImageAdapter
import com.valledemena.ionosphere.gl.GlobeSurfaceView
import com.valledemena.ionosphere.render.SLICE_VISIBLE_DEFAULT
import com.valledemena.ionosphere.render.SliceEndpoints
import com.valledemena.ionosphere.render.SliceStatus
import com.valledemena.ionosphere.ui.hud.HudEntry
import com.valledemena.ionosphere.ui.hud.StalePolicy
import com.valledemena.ionosphere.ui.hud.HudPanel
import com.valledemena.ionosphere.ui.hud.HudStore
import com.valledemena.ionosphere.ui.hud.ParkerPanel
import com.valledemena.ionosphere.ui.hud.GeospacePanel
import com.valledemena.ionosphere.ui.hud.SolarImagePanel
import com.valledemena.ionosphere.ui.hud.StationPopup
import com.valledemena.ionosphere.ui.hud.VoyagerPanel
import com.valledemena.ionosphere.ui.hud.StationPopupModel
import com.valledemena.ionosphere.ui.hud.TimeBar
import com.valledemena.ionosphere.render.VolumeMode
import com.valledemena.ionosphere.render.VolumeQuality
import com.valledemena.ionosphere.render.VolumeStatus
import com.valledemena.ionosphere.render.VOLUME_VISIBLE_DEFAULT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Globo a pantalla completa + HUD de produccion (R3.3) + capa de ionosondas
 * y popup (R3.4).
 *
 * El ciclo de vida manda:
 *  - `ON_RESUME` reanuda el contexto GL; `ON_PAUSE` lo suspende
 *    (con `preserveEGLContextOnPause` el contexto sobrevive al background).
 *  - `ON_START` empieza a pedir frames a la rejilla de vsync; `ON_STOP` los
 *    corta.
 * Nada se dibuja con la app en background, y no hay ningún hilo propio: el
 * `Choreographer` del `GlobeSurfaceView` es el único que pide frames.
 */
@Composable
fun GlobeScreen(
    modifier: Modifier = Modifier,
    atmoSteps: Int? = null,
    atmoLightSteps: Int? = null,
    hudStore: HudStore? = null,
    pointSize: Float = 11f,
    onPointSizeChange: (Float) -> Unit = {},
    replaySettings: ReplaySettings = ReplaySettings(),
    onReplayChange: (ReplaySettings) -> Unit = {},
    // F8 (depuracion, solo debug): zoom inicial en R_E desde adb.
    initialZoom: Float? = null,
    // F8 (depuracion, solo debug): congela la rotacion para A/B exacto.
    initialFrozen: Boolean = false,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var view by remember { mutableStateOf<GlobeSurfaceView?>(null) }
    var fof2Entry by remember { mutableStateOf<HudEntry<IonosondeData>?>(null) }
    var selectedCode by remember { mutableStateOf<String?>(null) }
    var isResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    // R4.5 P4b: la cortina arranca apagada (`SliceLayer.h:41`); el estado del
    // readout sale del renderer, no se inventa aqui.
    // F3: toggle de la aurora 3D (estado canonico en HudStore) y datos.
    var aurora3d by remember { mutableStateOf(hudStore?.isAurora3dEnabled() ?: false) }
    // F4: toggle de la magnetosfera 3D (estado canonico en HudStore).
    var magnetosphere3d by remember {
        mutableStateOf(hudStore?.isMagnetosphere3dEnabled() ?: false)
    }
    // F5: toggle del viento solar 3D (estado canonico en HudStore).
    var solarWind3d by remember {
        mutableStateOf(hudStore?.isSolarWind3dEnabled() ?: false)
    }
    // F6a: toggle de la ruta HF 3D (estado canonico en HudStore).
    var hfTrace3d by remember {
        mutableStateOf(hudStore?.isHfTrace3dEnabled() ?: false)
    }
    // F6b: toggle de satelites 3D (estado canonico en HudStore).
    var satellites3d by remember {
        mutableStateOf(hudStore?.isSatellites3dEnabled() ?: false)
    }
    // F6c: toggle de arcos WSPR 3D (estado canonico en HudStore).
    var wsprArcs3d by remember {
        mutableStateOf(hudStore?.isWsprArcs3dEnabled() ?: false)
    }
    // F10 ronda 1: Van Allen, overlays Geospace y bloom mips (estado en HudStore).
    // F10 ronda 3: TAA, LUT 3D y DOF (estado en HudStore).
    // F10 ronda 4: lineas v2 y funnel (estado en HudStore).
    var fieldLineV2 by remember { mutableStateOf(hudStore?.isFieldLineV2Enabled() ?: false) }
    var mouthFunnel by remember { mutableStateOf(hudStore?.isMouthFunnelEnabled() ?: false) }
    var riverEnabled by remember { mutableStateOf(hudStore?.isRiverEnabled() ?: false) }
    val riverSim = remember { SolarWindRiver.Sim(seed = 1963) }
    var taaEnabled by remember { mutableStateOf(hudStore?.isTaaEnabled() ?: false) }
    var lut3dEnabled by remember { mutableStateOf(hudStore?.isLut3dEnabled() ?: false) }
    var dofEnabled by remember { mutableStateOf(hudStore?.isDofEnabled() ?: false) }
    var vanAllenLayer by remember { mutableStateOf(hudStore?.isVanAllenLayerEnabled() ?: false) }
    var geoOverlay by remember { mutableStateOf(hudStore?.isGeoOverlayEnabled() ?: false) }
    var bloomMips by remember { mutableStateOf(hudStore?.isBloomMipsEnabled() ?: false) }
    // F7: grade de salida (vigneta/grano/CA), estetico. Estado canonico en HudStore.
    var gradeEnabled by remember { mutableStateOf(hudStore?.isGradeEnabled() ?: false) }
    var gradeVignette by remember { mutableStateOf(hudStore?.gradeVignette() ?: 0f) }
    var gradeGrain by remember { mutableStateOf(hudStore?.gradeGrain() ?: 0f) }
    var gradeCa by remember { mutableStateOf(hudStore?.gradeCa() ?: 0f) }
    // F7b: panel 2D de la espiral de Parker (ventana de diagnostico). OFF.
    var parkerPanel by remember { mutableStateOf(hudStore?.isParkerPanelEnabled() ?: false) }
    // F7c-1: panel Voyager (distancias V1/V2). OFF por defecto.
    var voyagerPanel by remember { mutableStateOf(hudStore?.isVoyagerPanelEnabled() ?: false) }
    // Cache real (antes cache=null: la cache del adaptador estaba muerta).
    val voyagerAdapter = remember {
        VoyagerAdapter(http = OkHttpHttpClient(), cache = InMemoryCache())
    }
    // F7c-2: panel Geospace (resumen de datos existentes). OFF por defecto.
    var geoPanel by remember { mutableStateOf(hudStore?.isGeoPanelEnabled() ?: false) }
    // F7c-3: panel de imagen solar (SDO). OFF por defecto.
    var solarImagePanel by remember { mutableStateOf(hudStore?.isSolarImagePanelEnabled() ?: false) }
    val solarCtx = LocalContext.current
    val solarImageAdapter = remember(solarCtx) {
        SdoImageAdapter(cacheDir = java.io.File(solarCtx.cacheDir, "sdo"))
    }
    // F10 ronda 2: LASCO C2 + D-RAP (mismo patron de cache en disco).
    val solImageAdapter = remember(solarCtx) {
        SolImageAdapter(cacheDir = java.io.File(solarCtx.cacheDir, "sol"))
    }
    var sliceOn by remember { mutableStateOf(SLICE_VISIBLE_DEFAULT) }
    var sliceStatus by remember { mutableStateOf(SliceStatus(null, null, 0f, false)) }
    // R4.6.1: par A-B de la cortina elegido en el HUD y catalogo de estaciones
    // del payload vivo. Sin par valido el plan no hornea: el readout sigue en
    // el prompt del oraculo.
    var sliceCodeA by remember { mutableStateOf<String?>(null) }
    var sliceCodeB by remember { mutableStateOf<String?>(null) }
    // R4.6.3 (density + chapman): pase volumetrico, apagado por defecto.
    var volumeOn by remember { mutableStateOf(VOLUME_VISIBLE_DEFAULT) }
    var volumeMode by remember { mutableStateOf(VolumeMode.DENSITY) }
    var volumeStatus by remember { mutableStateOf(VolumeStatus(VOLUME_VISIBLE_DEFAULT, false)) }
    val data = payloadOf(fof2Entry)
    val sceneEpochMs = replayEpochMs(nowMs, replaySettings)
    val solarEpochMs = solarEpochForScene(nowMs, replaySettings)
    val displayData = data?.sampledAt(sceneEpochMs)
    val stationsByCode = remember(data) {
        data?.stations?.associateBy { it.code } ?: emptyMap()
    }
    val stationCodes = remember(data) { data?.stations?.map { it.code }?.sorted() ?: emptyList() }

    DisposableEffect(lifecycleOwner, view) {
        val surfaceView = view
        if (surfaceView == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        isResumed = true
                        surfaceView.onResume()
                    }
                    Lifecycle.Event.ON_PAUSE -> {
                        isResumed = false
                        surfaceView.onPause()
                    }
                    Lifecycle.Event.ON_START -> surfaceView.start()
                    Lifecycle.Event.ON_STOP -> surfaceView.stop()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                isResumed = true
                surfaceView.onResume()
                surfaceView.start()
            } else if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                isResumed = false
                surfaceView.start()
            } else {
                isResumed = false
            }
            onDispose {
                isResumed = false
                lifecycleOwner.lifecycle.removeObserver(observer)
                surfaceView.stop()
                surfaceView.onPause()
            }
        }
    }

    // Un solo reloj para TimeBar, HUD y estaciones. Se congela en background.
    LaunchedEffect(isResumed) {
        if (!isResumed) return@LaunchedEffect
        nowMs = System.currentTimeMillis()
        while (true) {
            delay(1_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    // El render solo consume la capa de datos ya existente (C1): HudStore.fof2().
    LaunchedEffect(hudStore) {
        if (hudStore == null) return@LaunchedEffect
        while (true) {
            fof2Entry = hudStore.fof2()
            delay(1_000L)
        }
    }

    LaunchedEffect(view) {
        view?.onStationPick = { code -> selectedCode = code }
    }

    LaunchedEffect(view, initialZoom) {
        val surfaceView = view ?: return@LaunchedEffect
        if (initialZoom != null) surfaceView.setCameraDistanceRe(initialZoom)
    }

    LaunchedEffect(view, initialFrozen) {
        val surfaceView = view ?: return@LaunchedEffect
        if (initialFrozen) surfaceView.setDebugFrozenRotation(true)
    }
    LaunchedEffect(view, displayData) {
        view?.setStations(displayData)
    }
    LaunchedEffect(view, solarEpochMs) {
        view?.setSolarEpoch(solarEpochMs)
    }
    LaunchedEffect(view, pointSize) {
        view?.setPointSize(pointSize)
    }

    // R4.5 P4b: toggle de la cortina + refresco del readout al mismo ritmo que
    // el resto del HUD. Sin volumen inyectado, `hasData` es false y el panel
    // muestra el prompt del oraculo.
    LaunchedEffect(view, aurora3d) {
        view?.setShowAurora(aurora3d)
    }

    LaunchedEffect(view, magnetosphere3d) {
        view?.setShowMagnetosphere(magnetosphere3d)
    }

    LaunchedEffect(view, solarWind3d) {
        view?.setShowSolarWind(solarWind3d)
    }

    LaunchedEffect(view, hfTrace3d) {
        view?.setShowHfTrace(hfTrace3d)
    }

    LaunchedEffect(view, satellites3d) {
        view?.setShowSatellites(satellites3d)
    }

    LaunchedEffect(view, wsprArcs3d) {
        view?.setShowWsprArcs(wsprArcs3d)
    }

    LaunchedEffect(view, gradeEnabled, gradeVignette, gradeGrain, gradeCa) {
        val surfaceView = view ?: return@LaunchedEffect
        surfaceView.setGradeEnabled(gradeEnabled)
        // Sliders 0..1 (UI) -> magnitudes del desktop: grano 0..0.15 y CA
        // 0..0.02 (con 0..1 directo la CA desplazaba media pantalla).
        surfaceView.setGrade(gradeVignette, gradeGrain * 0.15f, gradeCa * 0.02f)
        while (gradeEnabled) {
            surfaceView.setGradeTime(System.currentTimeMillis() / 1000f)
            delay(66L)   // ~15 fps para el grano animado
        }
    }

    // F6c: alimenta los arcos con los spots WSPR (edad decidida en el adaptador).
    LaunchedEffect(view, hudStore, wsprArcs3d) {
        val surfaceView = view ?: return@LaunchedEffect
        while (true) {
            val wsprOutcome = hudStore?.wspr()?.outcome
            val spots = when (wsprOutcome) {
                is Outcome.Live -> wsprOutcome.value
                is Outcome.Cached -> wsprOutcome.value
                else -> null
            }
            val wsprTooOld = StalePolicy.tooOld(
                wsprOutcome, System.currentTimeMillis(), DataTtl.WSPR_MS,
            )
            if (!wsprArcs3d || wsprTooOld || spots.isNullOrEmpty()) {
                surfaceView.setWsprSpots(emptyList())
            } else {
                surfaceView.setWsprSpots(spots)
            }
            delay(1_000L)
        }
    }

    // F6b: propaga los TLE al instante actual (Kepler 2 cuerpos declarado).
    LaunchedEffect(view, hudStore, satellites3d) {
        val surfaceView = view ?: return@LaunchedEffect
        while (true) {
            val tleOutcome = hudStore?.tle()?.outcome
            val tles = when (tleOutcome) {
                is Outcome.Live -> tleOutcome.value
                is Outcome.Cached -> tleOutcome.value
                else -> null
            }
            // Cache caducada mas alla del margen de gracia: se limpia.
            val tleTooOld = StalePolicy.tooOld(tleOutcome, System.currentTimeMillis(), DataTtl.TLE_MS)
            if (!satellites3d || tleTooOld) {
                surfaceView.setSatelliteStates(emptyList())
            } else if (!tles.isNullOrEmpty()) {
                val nowMs = System.currentTimeMillis()
                surfaceView.setSatelliteStates(
                    tles.map { SatelliteGeometry.propagate(it, nowMs) }.filter { it.valid },
                )
            }
            delay(10_000L)
        }
    }

    // F6a: circuito HF declarado entre la estacion seleccionada (o la primera
    // con dato) y la estacion con dato mas lejana: ruta larga. foF2/hmF2 del par
    // se promedian (aproximacion declarada) y la frecuencia es fija 14 MHz.
    LaunchedEffect(view, displayData, selectedCode, hfTrace3d) {
        val surfaceView = view ?: return@LaunchedEffect
        val withData = displayData?.stations?.filter {
            !it.stale && (it.foF2 ?: 0.0) > 0.0 && (it.hmF2 ?: 0.0) > 0.0
        } ?: emptyList()
        if (!hfTrace3d || withData.size < 2) {
            surfaceView.setHfTraceParams(
                Double.NaN, 0.0, Double.NaN, 0.0, 0.0, 14f, 0.0, 0.0, 0.0, 1f,
            )
            return@LaunchedEffect
        }
        val tx = withData.firstOrNull { it.code == selectedCode } ?: withData.first()
        val rx = withData.filter { it.code != tx.code }.maxByOrNull {
            HfTraceGeometry.greatCircleKm(tx.lat, tx.lon, it.lat, it.lon)
        } ?: run {
            // Sin RX no se deja la ruta anterior: se limpia (auditoria F8).
            surfaceView.setHfTraceParams(
                Double.NaN, 0.0, Double.NaN, 0.0, 0.0, 14f, 0.0, 0.0, 0.0, 1f,
            )
            return@LaunchedEffect
        }
        val hm = ((tx.hmF2 ?: 0.0) + (rx.hmF2 ?: 0.0)) / 2.0
        // F9: muestreo POR SALTO desde las estaciones (IDW) y LUF/MUF del circuito.
        val stations = withData.map {
            HfCircuitMath.Station(it.lat, it.lon, it.foF2 ?: 0.0, it.hmF2 ?: 0.0, it.stale)
        }
        val distKm = HfTraceGeometry.greatCircleKm(tx.lat, tx.lon, rx.lat, rx.lon)
        val layout = HfTraceGeometry.hopLayout(distKm, hm)
        val hops = HfCircuitMath.hopSamples(stations, tx.lat, tx.lon, rx.lat, rx.lon, layout.nHops)
        val hopFo = FloatArray(hops.size) { hops[it].foF2MHz.toFloat() }
        val hopHm = FloatArray(hops.size) { hops[it].hmF2MHz.toFloat() }
        // MUF del circuito = peor salto (minimo).
        var mufMHz = Double.MAX_VALUE
        for (k in hops.indices) {
            val m = HfTraceGeometry.secantMuf(hops[k].foF2MHz, layout.hopKm, hops[k].hmF2MHz)
            if (m < mufMHz) mufMHz = m
        }
        if (hops.isEmpty() || !mufMHz.isFinite()) mufMHz = 0.0
        // LUF aproximada (declarada): cenit solar en el punto medio del circuito.
        val mid = HfTraceGeometry.arcPoint(tx.lat, tx.lon, rx.lat, rx.lon, 0.5)
        val sunDir = SolarPosition.directionAt(solarEpochMs ?: nowMs)
        val upLat = mid[0] * Math.PI / 180.0
        val upLon = mid[1] * Math.PI / 180.0
        val cosChi = sunDir[0] * Math.cos(upLat) * Math.cos(upLon) +
            sunDir[1] * Math.sin(upLat) +
            sunDir[2] * Math.cos(upLat) * Math.sin(upLon)
        val swData = when (val o = hudStore?.kp()?.outcome) {
            is Outcome.Live -> o.value
            is Outcome.Cached -> o.value
            else -> null
        }
        val kp = swData?.kp?.now ?: 0.0
        val lufMHz = HfCircuitMath.lufMHz(cosChi, kp)
        hudStore?.setHfCircuit(lufMHz, mufMHz, 0.0)   // Es: sin foEs => n/d
        surfaceView.setHfTraceParams(
            tx.lat, tx.lon, rx.lat, rx.lon, hm, 14f, hopFo, hopHm, lufMHz, 1f,
        )
    }

    // F5: parametros del viento solar desde SpaceWeatherData.wind (sin dato no
    // dibuja). Se alimenta junto al ciclo de la magnetosfera.
    LaunchedEffect(view, hudStore) {
        val surfaceView = view ?: return@LaunchedEffect
        while (true) {
            val swOutcome = hudStore?.kp()?.outcome
            val sw = when (swOutcome) {
                is Outcome.Live -> swOutcome.value
                is Outcome.Cached -> swOutcome.value
                else -> null
            }
            val windTooOld = StalePolicy.tooOld(
                swOutcome, System.currentTimeMillis(), DataTtl.SPACE_WEATHER_MS,
            )
            val wind = sw?.wind
            if (windTooOld || wind == null || !wind.speed.isFinite() || !wind.density.isFinite() ||
                !wind.bz.isFinite() || wind.speed <= 0.0 || wind.density < 0.0) {
                surfaceView.setSolarWindParams(Float.NaN, Float.NaN, Float.NaN)
            } else {
                surfaceView.setSolarWindParams(
                    wind.speed.toFloat(),
                    wind.density.toFloat(),
                    wind.bz.toFloat(),
                )
                // Lo medido en L1 tarda en llegar a la Tierra: edad honesta.
                hudStore?.setWindArrivalDelayMin(L1Delay.travelSec(wind.speed) / 60.0)
            }
            delay(2_000L)
        }
    }

    // F4: parametros del viento solar (SpaceWeatherData.wind) para la forma Shue.
    // Dp = 1.6726e-6 * n[cm^-3] * v[km/s]^2 nPa. Sin dato valido no se dibuja.
    LaunchedEffect(view, hudStore) {
        val surfaceView = view ?: return@LaunchedEffect
        while (true) {
            val swOutcome = hudStore?.kp()?.outcome
            val sw = when (swOutcome) {
                is Outcome.Live -> swOutcome.value
                is Outcome.Cached -> swOutcome.value
                else -> null
            }
            // Cache caducada mas alla del margen de gracia: sin forma.
            if (StalePolicy.tooOld(swOutcome, System.currentTimeMillis(), DataTtl.SPACE_WEATHER_MS)) {
                surfaceView.setMagnetosphereParams(Float.NaN, Float.NaN)
                delay(2_000L)
                continue
            }
            val wind = sw?.wind
            // density <= 0 => sin dato (el adapter rellena 0.0 por campos
            // ausentes; "densidad medida 0" no existe en el viento solar).
            if (wind == null || !wind.bz.isFinite() || !wind.density.isFinite() ||
                !wind.speed.isFinite() || wind.speed <= 0.0 || wind.density <= 0.0) {
                surfaceView.setMagnetosphereParams(Float.NaN, Float.NaN)
            } else {
                val dpNPa = (1.6726e-6 * wind.density * wind.speed * wind.speed).toFloat()
                surfaceView.setMagnetosphereParams(wind.bz.toFloat(), dpNPa)
            }
            delay(2_000L)
        }
    }

    // F10 ronda 1: Van Allen (Kp), overlays Geospace (Dst + sol) y bloom mips.
    LaunchedEffect(view, vanAllenLayer) {
        view?.setShowVanAllen(vanAllenLayer)
    }
    LaunchedEffect(view, geoOverlay) {
        view?.setShowGeoOverlay(geoOverlay)
    }
    LaunchedEffect(view, bloomMips) {
        view?.setBloomMipsEnabled(bloomMips)
    }
    LaunchedEffect(view, taaEnabled) {
        view?.setTaaEnabled(taaEnabled)
    }
    LaunchedEffect(view, lut3dEnabled) {
        view?.setLut3dEnabled(lut3dEnabled)
    }
    LaunchedEffect(view, dofEnabled) {
        view?.setDofEnabled(dofEnabled)
    }
    LaunchedEffect(view, fieldLineV2) {
        view?.setShowFieldLineV2(fieldLineV2)
    }
    LaunchedEffect(view, mouthFunnel) {
        view?.setMouthFunnel(mouthFunnel)
    }

    LaunchedEffect(view, riverEnabled, hudStore) {
        val surfaceView = view ?: return@LaunchedEffect
        surfaceView.setShowRiver(riverEnabled)
        if (!riverEnabled) {
            surfaceView.setRiverParticles(null)
            return@LaunchedEffect
        }
        riverSim.reset()
        while (true) {
            val sw = when (val o = hudStore?.kp()?.outcome) {
                is Outcome.Live -> o.value
                is Outcome.Cached -> o.value
                else -> null
            }
            val wind = sw?.wind
            val speed = if (wind != null && wind.speed.isFinite() && wind.speed > 0.0)
                wind.speed.toFloat() else 400f
            val density = if (wind != null && wind.density.isFinite() && wind.density >= 0.0)
                wind.density.toFloat() else 5f
            val bz = if (wind != null && wind.bz.isFinite()) wind.bz.toFloat() else 0f
            riverSim.step(0.05f, speed, density, bz)
            surfaceView.setRiverParticles(riverSim.positions())
            delay(50L)
        }
    }
    LaunchedEffect(view, hudStore, solarEpochMs) {
        val surfaceView = view ?: return@LaunchedEffect
        while (true) {
            val swOutcome = hudStore?.kp()?.outcome
            val sw = when (swOutcome) {
                is Outcome.Live -> swOutcome.value
                is Outcome.Cached -> swOutcome.value
                else -> null
            }
            if (!StalePolicy.tooOld(swOutcome, System.currentTimeMillis(), DataTtl.SPACE_WEATHER_MS)) {
                surfaceView.setVanAllenParams(sw?.kp?.now ?: 0.0)
            }
            val dstOutcome = hudStore?.dst()?.outcome
            val dst = when (dstOutcome) {
                is Outcome.Live -> dstOutcome.value.now
                is Outcome.Cached -> dstOutcome.value.now
                else -> Double.NaN
            }
            val sun = SolarPosition.directionAt(solarEpochMs ?: nowMs)
            surfaceView.setGeoOverlayParams(dst, floatArrayOf(sun[0].toFloat(), sun[1].toFloat(), sun[2].toFloat()))
            delay(2_000L)
        }
    }

    // F3: alimenta la aurora 3D con la rejilla Ovation real (sin dato no dibuja).
    LaunchedEffect(view, hudStore) {
        val surfaceView = view ?: return@LaunchedEffect
        if (hudStore == null) return@LaunchedEffect
        while (true) {
            val auroraOutcome = hudStore.aurora()?.outcome
            val data = when (auroraOutcome) {
                is Outcome.Live -> auroraOutcome.value
                is Outcome.Cached -> auroraOutcome.value
                else -> null
            }
            val auroraTooOld = StalePolicy.tooOld(
                auroraOutcome, System.currentTimeMillis(), DataTtl.AURORA_MS,
            )
            if (auroraTooOld || data == null || data.cells.isEmpty()) {
                surfaceView.setAurora(null)
            } else {
                surfaceView.setAurora(AuroraGeometry.cellsToGrid(data.cells), 72, 72)
            }
            delay(2_000L)
        }
    }

    LaunchedEffect(view, sliceOn) {
        val surfaceView = view ?: return@LaunchedEffect
        surfaceView.setShowSlice(sliceOn)
        while (true) {
            sliceStatus = surfaceView.sliceStatus()
            delay(1_000L)
        }
    }

    // R4.6.2: al apagar la cortina el oraculo vacia el par del usuario
    // (`App.cpp:5321-5322`) y, como todo el readout vive dentro de
    // `if (sliceOn)` (`App.cpp:5336`), con la capa apagada no hay linea. Se
    // limpian solo los codigos del usuario, no el par horneado ni el volumen
    // del renderer: el oraculo tampoco invalida la malla al desmarcar.
    LaunchedEffect(sliceOn) {
        if (!sliceOn) {
            sliceCodeA = null
            sliceCodeB = null
        }
    }

    // R4.6.1: defaults del par A-B cuando llega catalogo. Se mantiene la
    // eleccion del usuario mientras sus codigos sigan existiendo.
    LaunchedEffect(stationCodes) {
        if (stationCodes.isEmpty()) {
            sliceCodeA = null
            sliceCodeB = null
        } else {
            if (sliceCodeA !in stationCodes) sliceCodeA = stationCodes.first()
            val b = sliceCodeB
            if (b == null || b !in stationCodes || b == sliceCodeA) {
                sliceCodeB = stationCodes.firstOrNull { it != sliceCodeA }
            }
        }
    }

    LaunchedEffect(view, sliceCodeA, sliceCodeB, stationsByCode) {
        val surfaceView = view ?: return@LaunchedEffect
        val a = sliceCodeA?.let { stationsByCode[it] }
        val b = sliceCodeB?.let { stationsByCode[it] }
        val endpoints = if (a != null && b != null && a.code != b.code) {
            SliceEndpoints(
                codeA = a.code,
                latA = a.lat.toFloat(),
                lonA = a.lon.toFloat(),
                codeB = b.code,
                latB = b.lat.toFloat(),
                lonB = b.lon.toFloat(),
            )
        } else {
            null
        }
        surfaceView.setSliceEndpoints(endpoints)
    }

    // R4.6.3: interruptor + conmutador de modos del volumen; conmutar sin
    // textura residente es sin efecto, asi que la conmutacion queda deshabilitada
    // desde el HUD (D-R4.6.3: "conmutacion en runtime sin recompilar").
    LaunchedEffect(view, volumeOn) {
        val surfaceView = view ?: return@LaunchedEffect
        surfaceView.setShowVolume(volumeOn)
        while (true) {
            volumeStatus = surfaceView.volumeStatus()
            delay(1_000L)
        }
    }

    LaunchedEffect(view, volumeMode, volumeOn) {
        val surfaceView = view ?: return@LaunchedEffect
        surfaceView.setVolumeMode(volumeMode)
    }

    // R4.6.1: volumen Ne(h) vivo desde las ionosondas. Se rehornea solo al
    // cambiar el payload o al cruzar un escalon solar de 10 min: 72x72x48
    // celdas no caben en el hilo de UI, y el Sol se mueve despacio. Apagada la
    // capa no se construye nada (delta ON/OFF limpio para el protocolo R4.6.5).
    val solarVolumeStepMs = sliceVolumeSolarStepMs(nowMs, solarEpochMs)
    LaunchedEffect(view, sliceOn, volumeOn, data, solarVolumeStepMs) {
        val surfaceView = view ?: return@LaunchedEffect
        if ((!sliceOn && !volumeOn) || data == null) {
            surfaceView.setSliceVolume(null)
            surfaceView.setVolume(null)
            return@LaunchedEffect
        }
        val sun = SolarPosition.directionAt(solarVolumeStepMs).map { it.toDouble() }.toDoubleArray()
        val f107 = f107Of(hudStore)
        val volume = withContext(Dispatchers.Default) {
            buildVolumeFromStations(data.stations, sun, solarVolumeStepMs / 1000L, f107)
        }
        surfaceView.setSliceVolume(volume)
        // R4.6.3: el pase raymarche por el mismo volumen; apagado, lo vacia.
        surfaceView.setVolume(if (volumeOn) volume else null)
    }

    // R4.2: mismo intervalo que el oráculo (500 ms, dt = 0.5). El efecto no se
    // reinicia al cambiar de minuto: lee el estado más reciente en cada tick.
    val latestReplay by rememberUpdatedState(replaySettings)
    val latestOnReplayChange by rememberUpdatedState(onReplayChange)
    LaunchedEffect(
        isResumed,
        replaySettings.timeMode,
        replaySettings.replayPlaying,
        replaySettings.replaySpeed,
        replaySettings.replayLoop,
    ) {
        if (!isResumed) return@LaunchedEffect
        var lastTickNanos = System.nanoTime()
        while (true) {
            delay(500L)
            val nowNanos = System.nanoTime()
            val dtSec = (nowNanos - lastTickNanos) / 1_000_000_000.0
            lastTickNanos = nowNanos
            val current = latestReplay
            val next = current.tick(dtSec)
            if (next != current) latestOnReplayChange(next)
        }
    }

    LaunchedEffect(data, selectedCode) {
        if (selectedCode != null && data?.stations?.none { it.code == selectedCode } != false) {
            selectedCode = null
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                GlobeSurfaceView(context, atmoSteps = atmoSteps, atmoLightSteps = atmoLightSteps)
                    .also { view = it }
            },
        )
        if (hudStore != null) {
            HudPanel(
                store = hudStore,
                pointSize = pointSize,
                onPointSizeChange = onPointSizeChange,
                epochMs = sceneEpochMs,
                sliceOn = sliceOn,
                onSliceToggle = { sliceOn = it },
                sliceStatus = sliceStatus,
                sliceStationCodes = stationCodes,
                sliceCodeA = sliceCodeA,
                sliceCodeB = sliceCodeB,
                onSliceCodeA = { sliceCodeA = it },
                onSliceCodeB = { sliceCodeB = it },
                volumeOn = volumeOn,
                volumeMode = volumeMode,
                volumeStatus = volumeStatus,
                onVolumeToggle = { volumeOn = it },
                onVolumeMode = { volumeMode = it },
                vanAllenLayerEnabled = vanAllenLayer,
                onVanAllenToggle = { on ->
                    vanAllenLayer = on
                    hudStore.setVanAllenLayerEnabled(on)
                    view?.setShowVanAllen(on)
                },
                geoOverlayEnabled = geoOverlay,
                onGeoOverlayToggle = { on ->
                    geoOverlay = on
                    hudStore.setGeoOverlayEnabled(on)
                    view?.setShowGeoOverlay(on)
                },
                bloomMipsEnabled = bloomMips,
                onBloomMipsToggle = { on ->
                    bloomMips = on
                    hudStore.setBloomMipsEnabled(on)
                    view?.setBloomMipsEnabled(on)
                },
                taaEnabled = taaEnabled,
                onTaaToggle = { on ->
                    taaEnabled = on
                    hudStore.setTaaEnabled(on)
                    view?.setTaaEnabled(on)
                },
                lut3dEnabled = lut3dEnabled,
                onLut3dToggle = { on ->
                    lut3dEnabled = on
                    hudStore.setLut3dEnabled(on)
                    view?.setLut3dEnabled(on)
                },
                dofEnabled = dofEnabled,
                onDofToggle = { on ->
                    dofEnabled = on
                    hudStore.setDofEnabled(on)
                    view?.setDofEnabled(on)
                },
                fieldLineV2Enabled = fieldLineV2,
                onFieldLineV2Toggle = { on ->
                    fieldLineV2 = on
                    hudStore.setFieldLineV2Enabled(on)
                    view?.setShowFieldLineV2(on)
                },
                mouthFunnelEnabled = mouthFunnel,
                onMouthFunnelToggle = { on ->
                    mouthFunnel = on
                    hudStore.setMouthFunnelEnabled(on)
                    view?.setMouthFunnel(on)
                },
                riverEnabled = riverEnabled,
                onRiverToggle = { on ->
                    riverEnabled = on
                    hudStore.setRiverEnabled(on)
                    view?.setShowRiver(on)
                },
                aurora3dEnabled = aurora3d,
                onAurora3dToggle = { on ->
                    aurora3d = on
                    hudStore.setAurora3dEnabled(on)
                    view?.setShowAurora(on)
                },
                magnetosphere3dEnabled = magnetosphere3d,
                onMagnetosphere3dToggle = { on ->
                    magnetosphere3d = on
                    hudStore.setMagnetosphere3dEnabled(on)
                    view?.setShowMagnetosphere(on)
                },
                solarWind3dEnabled = solarWind3d,
                onSolarWind3dToggle = { on ->
                    solarWind3d = on
                    hudStore.setSolarWind3dEnabled(on)
                    view?.setShowSolarWind(on)
                },
                hfTrace3dEnabled = hfTrace3d,
                onHfTrace3dToggle = { on ->
                    hfTrace3d = on
                    hudStore.setHfTrace3dEnabled(on)
                    view?.setShowHfTrace(on)
                },
                satellites3dEnabled = satellites3d,
                onSatellites3dToggle = { on ->
                    satellites3d = on
                    hudStore.setSatellites3dEnabled(on)
                    view?.setShowSatellites(on)
                },
                wsprArcs3dEnabled = wsprArcs3d,
                onWsprArcs3dToggle = { on ->
                    wsprArcs3d = on
                    hudStore.setWsprArcs3dEnabled(on)
                    view?.setShowWsprArcs(on)
                },
                gradeEnabled = gradeEnabled,
                onGradeEnabledToggle = { on ->
                    gradeEnabled = on
                    hudStore.setGradeEnabled(on)
                    // F8/grade: al encender la primera vez con sliders a 0,
                    // aplica defaults visibles (vign 0.35, grain 0.05, ca 0.005).
                    val eff = hudStore.gradeDefaultsIfFirstEnable(on)
                    gradeVignette = eff[0]
                    gradeGrain = eff[1]
                    gradeCa = eff[2]
                    hudStore.setGradeParams(eff[0], eff[1], eff[2])
                },
                gradeVignette = gradeVignette,
                onGradeVignette = { v ->
                    gradeVignette = v
                    hudStore.setGradeParams(v, gradeGrain, gradeCa)
                },
                gradeGrain = gradeGrain,
                onGradeGrain = { v ->
                    gradeGrain = v
                    hudStore.setGradeParams(gradeVignette, v, gradeCa)
                },
                gradeCa = gradeCa,
                onGradeCa = { v ->
                    gradeCa = v
                    hudStore.setGradeParams(gradeVignette, gradeGrain, v)
                },
                parkerPanelEnabled = parkerPanel,
                onParkerPanelToggle = { on ->
                    parkerPanel = on
                    hudStore.setParkerPanelEnabled(on)
                },
                voyagerPanelEnabled = voyagerPanel,
                onVoyagerPanelToggle = { on ->
                    voyagerPanel = on
                    hudStore.setVoyagerPanelEnabled(on)
                },
                geoPanelEnabled = geoPanel,
                onGeoPanelToggle = { on ->
                    geoPanel = on
                    hudStore.setGeoPanelEnabled(on)
                },
                solarImagePanelEnabled = solarImagePanel,
                onSolarImagePanelToggle = { on ->
                    solarImagePanel = on
                    hudStore.setSolarImagePanelEnabled(on)
                },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            )
        }

        TimeBar(
            settings = replaySettings,
            onChange = onReplayChange,
            nowMs = nowMs,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(10.dp),
        )

        val popup = StationPopupModel.contentFor(
            data = displayData,
            code = selectedCode,
            ageLabel = fof2Entry?.ageLabel ?: "unavailable",
        )
        if (popup != null) {
            StationPopup(
                content = popup,
                onDismiss = { selectedCode = null },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 16.dp, end = 16.dp, bottom = 132.dp),
            )
        }

        // F7b: panel 2D de la espiral de Parker (ventana de diagnostico, OFF).
        if (parkerPanel && hudStore != null) {
            ParkerPanel(
                store = hudStore,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 10.dp, top = 10.dp),
            )
        }

        // F7c-1: panel Voyager (distancias V1/V2 en AU). OFF por defecto.
        if (voyagerPanel) {
            VoyagerPanel(
                adapter = voyagerAdapter,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 10.dp),
            )
        }

        // F7c-2: panel Geospace (resumen). OFF por defecto.
        if (geoPanel && hudStore != null) {
            GeospacePanel(
                store = hudStore,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 10.dp),
            )
        }

        // F7c-3: panel de imagen solar SDO. OFF por defecto.
        if (solarImagePanel) {
            SolarImagePanel(
                adapter = solarImageAdapter,
                solAdapter = solImageAdapter,
                store = hudStore,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 10.dp),
            )
        }

        // Panel de diagnostico (debug-only; en release dataPanelFactory es null
        // y este call es un no-op - ver DataPanelHost.kt).
        DataPanelHost()
    }
}

/** Escalon solar del volumen: 10 min, muy por debajo del movimiento real. */
private const val SOLAR_VOLUME_STEP_MS = 600_000L

/**
 * Epoca con la que se hornea el volumen Ne(h), redondeada al escalon solar.
 *
 * En LIVE [solarEpochForScene] devuelve `null` a proposito: el renderer lee el
 * reloj en cada frame para mover el terminador. El volumen no puede hacer eso
 * (se hornea en [Dispatchers.Default] y se sube como textura), asi que su
 * epoca de LIVE es `nowMs`; en REPLAY manda la epoca de escena. Redondear hacia
 * abajo deja el efecto estable dentro del escalon y lo rehornea al cruzarlo.
 */
internal fun sliceVolumeSolarStepMs(nowMs: Long, solarEpochMs: Long?): Long =
    ((solarEpochMs ?: nowMs) / SOLAR_VOLUME_STEP_MS) * SOLAR_VOLUME_STEP_MS

/**
 * F10.7 del payload de clima espacial. Solo alimenta la mezcla climatologica
 * lejos de las estaciones; si no hay valor usable se declara [F107_DEFAULT]
 * en vez de inventar uno por celda.
 */
private fun f107Of(store: HudStore?): Double {
    val sw = when (val o = store?.kp()?.outcome) {
        is Outcome.Live -> o.value
        is Outcome.Cached -> o.value
        else -> null
    } ?: return F107_DEFAULT
    val value = sw.f107.now
    return if (value.isFinite() && value > 0.0) value else F107_DEFAULT
}

private fun payloadOf(e: HudEntry<IonosondeData>?): IonosondeData? = when (val o = e?.outcome) {
    is Outcome.Live -> o.value
    is Outcome.Cached -> o.value
    null, is Outcome.Failed -> null
}
