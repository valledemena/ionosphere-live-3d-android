package com.valledemena.ionosphere

import android.content.pm.ApplicationInfo
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.valledemena.ionosphere.core.ReplaySettings
import com.valledemena.ionosphere.data.net.InMemoryCache
import com.valledemena.ionosphere.data.net.OkHttpHttpClient
import com.valledemena.ionosphere.data.source.AuroraAdapter
import com.valledemena.ionosphere.data.source.TleAdapter
import com.valledemena.ionosphere.data.source.WsprAdapter
import com.valledemena.ionosphere.data.source.DstAdapter
import com.valledemena.ionosphere.data.source.SpaceWeatherAdapter
import com.valledemena.ionosphere.data.source.ionosondes.IonosondeAdapter
import com.valledemena.ionosphere.render.AtmoShaderConstants
import com.valledemena.ionosphere.ui.GlobeScreen
import com.valledemena.ionosphere.ui.hud.HudStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * Una sola actividad, sin navegación y sin pantallas inventadas: R1 es esqueleto.
 * El HUD llega en R3.3 (`IMPLEMENTATION_SLICES.md`): el grafo de datos vive aqui
 * (release lleva el camino de red por primera vez, contrato C3).
 */
class MainActivity : ComponentActivity() {

    private val pointSizeState = mutableStateOf(11f)
    private val replaySettingsState = mutableStateOf(ReplaySettings())

    /** F8 (depuracion): los extras de revision solo se aceptan en debug. */
    private val isDebuggable: Boolean
        get() = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // R3.2b-iii rider (K1/K2): overrides de pasos por extras de lanzamiento,
        // resueltos solo aqui y solo si caen en el rango de los pins; fuera de
        // rango o ausentes el renderer queda en los defaults (12/4). Sin UI,
        // sin persistencia, sin clamp.
        val atmoSteps = intent.getIntExtra("atmoSteps", -1)
            .takeIf { it in AtmoShaderConstants.STEPS_MIN..AtmoShaderConstants.STEPS_MAX }
        val atmoLightSteps = intent.getIntExtra("atmoLightSteps", -1)
            .takeIf { it in AtmoShaderConstants.LIGHT_STEPS_MIN..AtmoShaderConstants.LIGHT_STEPS_MAX }

        // Grafo HUD R3.3: http + cache + 3 adapters + store. Solo foreground:
        // start en ON_START, stop en ON_STOP (contrato de datos s5).
        val hudStore = buildHudStore()
        // F8 (depuracion, solo debug): permite encender capas y fijar el zoom
        // desde adb para las comprobaciones en dispositivo:
        //   adb shell am start -n <pkg>/.MainActivity --es layers aurora,mag \
        //       --es zoom 25
        val debugLayers: Set<String> =
            if (isDebuggable) {
                intent.getStringExtra("layers")?.split(',')
                    ?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
            } else {
                emptySet()
            }
        val debugZoom: Float? =
            if (isDebuggable) intent.getStringExtra("zoom")?.toFloatOrNull() else null
        val debugFrozen: Boolean =
            isDebuggable && intent.getStringExtra("frozen") == "1"
        applySavedHudFlags(hudStore)   // F7 P2 (B5): persistencia de flags del HUD
        // Los extras de depuracion mandan sobre lo guardado (solo debug).
        if (debugLayers.isNotEmpty()) applyDebugLayers(hudStore, debugLayers)
        pointSizeState.value = readPointSize()
        replaySettingsState.value = readReplaySettings()
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> hudStore.start()
                    Lifecycle.Event.ON_STOP -> {
                        saveHudFlags(hudStore)   // F7 P2 (B5): persistencia de flags
                        hudStore.stop()
                    }
                    else -> Unit
                }
            },
        )

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
                    GlobeScreen(
                        initialZoom = debugZoom,
                        initialFrozen = debugFrozen,
                        atmoSteps = atmoSteps,
                        atmoLightSteps = atmoLightSteps,
                        hudStore = hudStore,
                        pointSize = pointSizeState.value,
                        onPointSizeChange = { raw ->
                            val v = raw.coerceIn(3f, 15f)
                            pointSizeState.value = v
                            savePointSize(v)
                        },
                        replaySettings = replaySettingsState.value,
                        onReplayChange = { next ->
                            val previous = replaySettingsState.value
                            replaySettingsState.value = next
                            if (previous.replaySpeed != next.replaySpeed ||
                                previous.replayLoop != next.replayLoop
                            ) {
                                saveReplayPreferences(next)
                            }
                        },
                    )
                }
            }
        }
    }

    /** Persistencia T2: solo la clave pointSize, 3..15, no finito -> 11. */
    /**
     * F7 P2 (B5): persiste los flags del HUD (el desktop usa settings.cfg).
     * Sin Context en HudStore, se hace aqui: aplicar al crear y guardar en
     * ON_STOP. Los flags son preferencias de usuario, no datos.
     */
    /** F8 (depuracion): enciende las capas pedidas por adb antes de componer. */
    private fun applyDebugLayers(store: HudStore, layers: Set<String>) {
        if ("aurora" in layers) store.setAurora3dEnabled(true)
        if ("mag" in layers) store.setMagnetosphere3dEnabled(true)
        if ("wind" in layers) store.setSolarWind3dEnabled(true)
        if ("hf" in layers) store.setHfTrace3dEnabled(true)
        if ("sats" in layers) store.setSatellites3dEnabled(true)
        if ("wspr" in layers) store.setWsprArcs3dEnabled(true)
        if ("parker" in layers) store.setParkerPanelEnabled(true)
        if ("voyager" in layers) store.setVoyagerPanelEnabled(true)
        if ("geo" in layers) store.setGeoPanelEnabled(true)
        if ("solar" in layers) store.setSolarImagePanelEnabled(true)
        if ("grade" in layers) {
            store.setGradeEnabled(true)
            store.setGradeParams(0.35f, 0.05f, 0.005f)
        }
    }

    private fun applySavedHudFlags(store: HudStore) {
        val p = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        store.setAurora3dEnabled(p.getBoolean(KEY_AURORA3D, false))
        store.setMagnetosphere3dEnabled(p.getBoolean(KEY_MAG3D, false))
        store.setSolarWind3dEnabled(p.getBoolean(KEY_SW3D, false))
        store.setHfTrace3dEnabled(p.getBoolean(KEY_HF3D, false))
        store.setSatellites3dEnabled(p.getBoolean(KEY_SAT3D, false))
        store.setWsprArcs3dEnabled(p.getBoolean(KEY_WSPR3D, false))
        store.setGradeEnabled(p.getBoolean(KEY_GRADE, false))
        store.setGradeParams(
            p.getFloat(KEY_GRADE_VIGNETTE, 0f),
            p.getFloat(KEY_GRADE_GRAIN, 0f),
            p.getFloat(KEY_GRADE_CA, 0f),
        )
        store.setParkerPanelEnabled(p.getBoolean(KEY_PARKER, false))
        store.setVoyagerPanelEnabled(p.getBoolean(KEY_VOYAGER, false))
        store.setGeoPanelEnabled(p.getBoolean(KEY_GEO, false))
        store.setSolarImagePanelEnabled(p.getBoolean(KEY_SOLAR, false))
    }

    private fun saveHudFlags(store: HudStore) {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_AURORA3D, store.isAurora3dEnabled())
            .putBoolean(KEY_MAG3D, store.isMagnetosphere3dEnabled())
            .putBoolean(KEY_SW3D, store.isSolarWind3dEnabled())
            .putBoolean(KEY_HF3D, store.isHfTrace3dEnabled())
            .putBoolean(KEY_SAT3D, store.isSatellites3dEnabled())
            .putBoolean(KEY_WSPR3D, store.isWsprArcs3dEnabled())
            .putBoolean(KEY_GRADE, store.isGradeEnabled())
            .putFloat(KEY_GRADE_VIGNETTE, store.gradeVignette())
            .putFloat(KEY_GRADE_GRAIN, store.gradeGrain())
            .putFloat(KEY_GRADE_CA, store.gradeCa())
            .putBoolean(KEY_PARKER, store.isParkerPanelEnabled())
            .putBoolean(KEY_VOYAGER, store.isVoyagerPanelEnabled())
            .putBoolean(KEY_GEO, store.isGeoPanelEnabled())
            .putBoolean(KEY_SOLAR, store.isSolarImagePanelEnabled())
            .apply()
    }

    private fun readPointSize(): Float = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getFloat(KEY_POINT_SIZE, 11f)
        .takeIf { it.isFinite() && it in 3f..15f }
        ?: 11f

    private fun savePointSize(value: Float) {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_POINT_SIZE, value)
            .apply()
    }

    /**
     * R4.2: la web no persiste timeMode/replayMinutes/replayPlaying. Al abrir
     * se vuelve a LIVE y solo sobreviven velocidad y loop.
     */
    private fun readReplaySettings(): ReplaySettings {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val speed = prefs.getFloat(KEY_REPLAY_SPEED, Float.NaN).toDouble()
        val loop = if (prefs.contains(KEY_REPLAY_LOOP)) {
            prefs.getBoolean(KEY_REPLAY_LOOP, true)
        } else {
            null
        }
        return ReplaySettings.restored(storedSpeed = speed, storedLoop = loop)
    }

    private fun saveReplayPreferences(settings: ReplaySettings) {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_REPLAY_SPEED, settings.replaySpeed.toFloat())
            .putBoolean(KEY_REPLAY_LOOP, settings.replayLoop)
            .apply()
    }

    /** Grafo del HUD: http + cache + 3 adapters R2 + store TTL (single-source). */
    private fun buildHudStore(): HudStore {
        val http = OkHttpHttpClient()
        val cache = InMemoryCache()
        return HudStore.withAdapters(
            spaceWeather = SpaceWeatherAdapter(http, cache),
            dst = DstAdapter(http, cache),
            ionosondes = IonosondeAdapter(http, cache),
            aurora = AuroraAdapter(http, cache),
            tle = TleAdapter(http, cache),
            wspr = WsprAdapter(http, cache),
            scope = CoroutineScope(Dispatchers.IO),
        )
    }

    private companion object {
        private const val PREFS = "r34-settings"
        private const val KEY_POINT_SIZE = "pointSize"
        private const val KEY_REPLAY_SPEED = "replaySpeed"
        private const val KEY_REPLAY_LOOP = "replayLoop"
        private const val KEY_AURORA3D = "aurora3d"
        private const val KEY_MAG3D = "magnetosphere3d"
        private const val KEY_SW3D = "solarWind3d"
        private const val KEY_HF3D = "hfTrace3d"
        private const val KEY_SAT3D = "satellites3d"
        private const val KEY_WSPR3D = "wsprArcs3d"
        private const val KEY_GRADE = "gradeEnabled"
        private const val KEY_GRADE_VIGNETTE = "gradeVignette"
        private const val KEY_GRADE_GRAIN = "gradeGrain"
        private const val KEY_GRADE_CA = "gradeCa"
        private const val KEY_PARKER = "parkerPanel"
        private const val KEY_VOYAGER = "voyagerPanel"
        private const val KEY_GEO = "geoPanel"
        private const val KEY_SOLAR = "solarImagePanel"
    }
}
