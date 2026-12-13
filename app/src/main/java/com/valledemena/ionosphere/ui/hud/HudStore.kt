package com.valledemena.ionosphere.ui.hud

import com.valledemena.ionosphere.data.DataTtl
import com.valledemena.ionosphere.data.model.AuroraData
import com.valledemena.ionosphere.data.model.DstData
import com.valledemena.ionosphere.data.model.IonosondeData
import com.valledemena.ionosphere.data.model.SpaceWeatherData
import com.valledemena.ionosphere.data.net.Outcome
import com.valledemena.ionosphere.core.SatelliteGeometry
import com.valledemena.ionosphere.core.WsprArcGeometry
import com.valledemena.ionosphere.data.source.AuroraAdapter
import com.valledemena.ionosphere.data.source.TleAdapter
import com.valledemena.ionosphere.data.source.WsprAdapter
import com.valledemena.ionosphere.data.source.DstAdapter
import com.valledemena.ionosphere.data.source.SpaceWeatherAdapter
import com.valledemena.ionosphere.data.source.ionosondes.IonosondeAdapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Seccion del HUD: cada una con su adapter, su TTL y su ciclo propio. */
enum class HudSection { KP, DST, FOF2, AURORA, TLE, WSPR }

/**
 * Valor presentable: outcome crudo del adapter + etiqueta de edad con la
 * politica de edad sellada (C4-C5). El consumidor (panel de release en PR-B)
 * lee `outcome` para el valor/fuente y `ageLabel` para la edad.
 */
data class HudEntry<out T>(val outcome: Outcome<T>, val ageLabel: String)

/**
 * Fuente colgable por seccion. Seam para tests: fakes via lambda sin tocar
 * la capa de datos (`data/` es intocable en la fila).
 */
fun interface HudSource<T> {
    suspend fun fetch(): Outcome<T>
}

/**
 * Ciclo del HUD: un tick (por defecto 1 s) intenta refresco por seccion,
 * throttled por su TTL del pin (`DataTtl`, single-source). Solo foreground:
 * `start()`/`stop()` explicitos por el contrato de datos (s5). Por diseno no
 * conoce ni inventa ninguna fuente: el `source` vive en el payload.
 *
 * Los adapters R2 ya traen cache: el Outcome.Cached del adapter alimenta el
 * modo offline con edad honesta; aqui solo se presentan.
 */
class HudStore internal constructor(
    swSource: HudSource<SpaceWeatherData>,
    dstSource: HudSource<DstData>,
    fof2Source: HudSource<IonosondeData>,
    auroraSource: HudSource<AuroraData>,
    tleSource: HudSource<List<SatelliteGeometry.Tle>>,
    wsprSource: HudSource<List<WsprArcGeometry.Spot>>,
    private val clock: () -> Long,
    private val scope: CoroutineScope,
    private val tickMs: Long = 1_000L,
) {

    private class Slot<T>(val ttlMs: Long, val source: HudSource<T>) {
        @Volatile var lastAttemptAt: Long = Long.MIN_VALUE
        @Volatile var entry: HudEntry<T>? = null

        /** Un intento throttled: true si hubo red en este tick. */
        suspend fun attempt(nowMs: Long): Boolean {
            val goodAt = when (val o = entry?.outcome) {
                is Outcome.Live -> o.fetchedAtMs
                is Outcome.Cached -> if (o.stale) null else o.fetchedAtMs
                null, is Outcome.Failed -> null
            }
            // valor bueno no vencido: sin red (throttle por TTL)
            if (goodAt != null && nowMs - goodAt < ttlMs) return false
            // sin valor bueno (o vencido): maximo un intento por TTL
            if (goodAt == null && lastAttemptAt != Long.MIN_VALUE && nowMs - lastAttemptAt < ttlMs) {
                return false
            }
            lastAttemptAt = nowMs
            entry = present(safeFetch(), nowMs)
            return true
        }

        private suspend fun safeFetch(): Outcome<T> =
            try {
                source.fetch()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Outcome.Failed(t)
            }

        private fun present(o: Outcome<T>, nowMs: Long): HudEntry<T> = HudEntry(
            outcome = o,
            ageLabel = when (o) {
                is Outcome.Live -> AgeLabel.live(nowMs, o.fetchedAtMs)
                is Outcome.Cached -> AgeLabel.cache(nowMs - o.fetchedAtMs, o.stale)
                is Outcome.Failed -> AgeLabel.UNAVAILABLE
            },
        )
    }

    private val kpSlot = Slot(DataTtl.SPACE_WEATHER_MS, swSource)
    private val dstSlot = Slot(DataTtl.DST_MS, dstSource)
    private val fof2Slot = Slot(DataTtl.IONOSONDES_DATA_MS, fof2Source)
    private val auroraSlot = Slot(DataTtl.AURORA_MS, auroraSource)
    private val tleSlot = Slot(DataTtl.TLE_MS, tleSource)
    private val wsprSlot = Slot(DataTtl.WSPR_MS, wsprSource)

    // F3: interruptor de la aurora 3D, apagado por defecto. Estado canonico
    // del toggle; el panel lo presenta y el propietario de la superficie lo
    // lee para propagarlo al renderer.
    @Volatile private var aurora3dEnabled = false

    fun setAurora3dEnabled(show: Boolean) {
        aurora3dEnabled = show
    }

    fun isAurora3dEnabled(): Boolean = aurora3dEnabled

    // F4: interruptor de la magnetosfera 3D, apagado por defecto. Mismo patron
    // que [aurora3dEnabled]: el panel lo presenta y el propietario de la
    // superficie lo propaga al renderer.
    @Volatile private var magnetosphere3dEnabled = false

    fun setMagnetosphere3dEnabled(show: Boolean) {
        magnetosphere3dEnabled = show
    }

    fun isMagnetosphere3dEnabled(): Boolean = magnetosphere3dEnabled

    // F10-r4N/O: lineas de campo v2 + overlay funnel. OFF por defecto.
    @Volatile private var fieldLineV2Enabled = false

    fun setFieldLineV2Enabled(show: Boolean) {
        fieldLineV2Enabled = show
    }

    fun isFieldLineV2Enabled(): Boolean = fieldLineV2Enabled

    @Volatile private var mouthFunnelEnabled = false

    fun setMouthFunnelEnabled(show: Boolean) {
        mouthFunnelEnabled = show
    }

    fun isMouthFunnelEnabled(): Boolean = mouthFunnelEnabled

    // F5: interruptor del viento solar 3D, apagado por defecto. Mismo patron
    // que [magnetosphere3dEnabled]: el panel lo presenta y el propietario de
    // la superficie lo propaga al renderer.
    @Volatile private var solarWind3dEnabled = false

    // F10 ronda 2: retardo L1->Tierra del viento (min). Lo calcula GlobeScreen
    // con L1Delay y el HUD lo muestra: el dato medido en L1 llega ~1 h despues.
    private var windArrivalDelayMin = 0.0
    fun setWindArrivalDelayMin(min: Double) {
        windArrivalDelayMin = if (min.isFinite() && min >= 0.0) min else 0.0
    }
    fun windArrivalDelayMin(): Double = windArrivalDelayMin

    fun setSolarWind3dEnabled(show: Boolean) {
        solarWind3dEnabled = show
    }

    fun isSolarWind3dEnabled(): Boolean = solarWind3dEnabled

    // F10 ronda 5: interruptor del rio de viento solar 3D (puntos), apagado por
    // defecto. El propietario de la superficie lo propaga al renderer.
    @Volatile private var riverEnabled = false

    fun setRiverEnabled(show: Boolean) {
        riverEnabled = show
    }

    fun isRiverEnabled(): Boolean = riverEnabled

    // F6a: interruptor de la ruta HF 3D, apagado por defecto. Mismo patron que
    // [solarWind3dEnabled]: el panel lo presenta y el propietario de la
    // superficie lo propaga al renderer.
    @Volatile private var hfTrace3dEnabled = false

    fun setHfTrace3dEnabled(show: Boolean) {
        hfTrace3dEnabled = show
    }

    fun isHfTrace3dEnabled(): Boolean = hfTrace3dEnabled

    // F6b: interruptor de los satelites 3D, apagado por defecto. Mismo patron:
    // el panel lo presenta y el propietario de la superficie lo propaga.
    @Volatile private var satellites3dEnabled = false

    fun setSatellites3dEnabled(show: Boolean) {
        satellites3dEnabled = show
    }

    fun isSatellites3dEnabled(): Boolean = satellites3dEnabled

    // F6c: interruptor de los arcos WSPR 3D, apagado por defecto. Mismo patron:
    // el panel lo presenta y el propietario de la superficie lo propaga.
    @Volatile private var wsprArcs3dEnabled = false

    fun setWsprArcs3dEnabled(show: Boolean) {
        wsprArcs3dEnabled = show
    }

    fun isWsprArcs3dEnabled(): Boolean = wsprArcs3dEnabled

    // F10-r1A: cinturones de Van Allen 3D, apagado por defecto.
    @Volatile private var vanAllenLayerEnabled = false

    fun setVanAllenLayerEnabled(show: Boolean) {
        vanAllenLayerEnabled = show
    }

    fun isVanAllenLayerEnabled(): Boolean = vanAllenLayerEnabled

    // F10-r1B: overlays geospace (anillo Dst + greyline), apagado por defecto.
    @Volatile private var geoOverlayEnabled = false

    fun setGeoOverlayEnabled(show: Boolean) {
        geoOverlayEnabled = show
    }

    fun isGeoOverlayEnabled(): Boolean = geoOverlayEnabled

    // F7: estado del grade (vigneta/grano/CA). Estetico, no fisico. El toggle
    // apagado por defecto; los 3 valores 0..1 con signo neutro en 0.
    @Volatile private var gradeEnabled = false
    @Volatile private var gradeVignette = 0f
    @Volatile private var gradeGrain = 0f
    @Volatile private var gradeCa = 0f

    fun setGradeEnabled(enabled: Boolean) {
        gradeEnabled = enabled
    }

    fun isGradeEnabled(): Boolean = gradeEnabled

    fun setGradeParams(vignette: Float, grain: Float, ca: Float) {
        gradeVignette = vignette.coerceIn(0f, 1f)
        gradeGrain = grain.coerceIn(0f, 1f)
        gradeCa = ca.coerceIn(0f, 1f)
    }

    fun gradeVignette(): Float = gradeVignette
    fun gradeGrain(): Float = gradeGrain
    fun gradeCa(): Float = gradeCa

    // F10-r1C: bloom por cadena mip, apagado por defecto. Con OFF la salida
    // post-proceso es identica a la actual.
    @Volatile private var bloomMipsEnabled = false

    fun setBloomMipsEnabled(enabled: Boolean) {
        bloomMipsEnabled = enabled
    }

    fun isBloomMipsEnabled(): Boolean = bloomMipsEnabled

    // F10-r3J: acumulacion temporal (TAA). OFF.
    @Volatile private var taaEnabled = false

    fun setTaaEnabled(enabled: Boolean) {
        taaEnabled = enabled
    }

    fun isTaaEnabled(): Boolean = taaEnabled

    // F10-r3K: LUT 3D de color. OFF.
    @Volatile private var lut3dEnabled = false

    fun setLut3dEnabled(enabled: Boolean) {
        lut3dEnabled = enabled
    }

    fun isLut3dEnabled(): Boolean = lut3dEnabled

    // F10-r3L: DOF radial aproximado. OFF.
    @Volatile private var dofEnabled = false

    fun setDofEnabled(enabled: Boolean) {
        dofEnabled = enabled
    }

    fun isDofEnabled(): Boolean = dofEnabled

    // F10-r3M: modos de atmosfera LUT / physical sky. OFF (High por defecto).
    @Volatile private var atmoLutMode = false
    @Volatile private var atmoPhysicalSky = false

    fun setAtmoLutMode(enabled: Boolean) {
        atmoLutMode = enabled
    }

    fun isAtmoLutMode(): Boolean = atmoLutMode

    fun setAtmoPhysicalSky(enabled: Boolean) {
        atmoPhysicalSky = enabled
    }

    fun isAtmoPhysicalSky(): Boolean = atmoPhysicalSky

    // F7b: panel 2D de la espiral de Parker, apagado por defecto. Es una
    // ventana de diagnostico (esquematica, estetica), no una capa 3D.
    @Volatile private var parkerPanelEnabled = false

    fun setParkerPanelEnabled(enabled: Boolean) {
        parkerPanelEnabled = enabled
    }

    fun isParkerPanelEnabled(): Boolean = parkerPanelEnabled

    // F7c-1: panel de Voyager (distancias V1/V2), apagado por defecto.
    @Volatile private var voyagerPanelEnabled = false

    fun setVoyagerPanelEnabled(enabled: Boolean) {
        voyagerPanelEnabled = enabled
    }

    fun isVoyagerPanelEnabled(): Boolean = voyagerPanelEnabled

    // F7c-2: panel Geospace (resumen de datos existentes), apagado por defecto.
    @Volatile private var geoPanelEnabled = false

    fun setGeoPanelEnabled(enabled: Boolean) {
        geoPanelEnabled = enabled
    }

    fun isGeoPanelEnabled(): Boolean = geoPanelEnabled

    // F7c-3: panel de imagen solar (SDO), apagado por defecto.
    @Volatile private var solarImagePanelEnabled = false

    fun setSolarImagePanelEnabled(enabled: Boolean) {
        solarImagePanelEnabled = enabled
    }

    fun isSolarImagePanelEnabled(): Boolean = solarImagePanelEnabled

    // F10-r2G: marcadores de regiones activas sobre el disco SDO, OFF.
    @Volatile private var sunRegionsEnabled = false

    fun setSunRegionsEnabled(enabled: Boolean) {
        sunRegionsEnabled = enabled
    }

    fun isSunRegionsEnabled(): Boolean = sunRegionsEnabled

    // F10-r2H: productos LASCO C2 y D-RAP en el panel solar, OFF.
    @Volatile private var lascoDrapEnabled = false

    fun setLascoDrapEnabled(enabled: Boolean) {
        lascoDrapEnabled = enabled
    }

    fun isLascoDrapEnabled(): Boolean = lascoDrapEnabled

    // ---- F8: estado del menu lateral (drawer) ----
    // Abierto/cerrado persistido como el resto de flags; colapso por seccion
    // se guarda por nombre (evita dependencia al enum de core en el store).
    @Volatile private var menuOpen = false
    private val collapsedGroups = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    fun setMenuOpen(open: Boolean) {
        menuOpen = open
    }

    fun isMenuOpen(): Boolean = menuOpen

    /** true si la seccion [groupName] esta colapsada (por defecto expandida). */
    fun isMenuGroupCollapsed(groupName: String): Boolean =
        collapsedGroups[groupName] == true

    fun setMenuGroupCollapsed(groupName: String, collapsed: Boolean) {
        if (collapsed) collapsedGroups[groupName] = true else collapsedGroups.remove(groupName)
    }

    // ---- F8/grade: defaults visibles la primera vez que se enciende ----
    @Volatile private var gradeInitialized = false

    /**
     * Al encender el grade por primera vez con los tres sliders a 0, aplica
     * defaults visibles (vignette 0.35, grain 0.05, ca 0.005). El usuario puede
     * bajarlos. Devuelve los parametros efectivos [vignette, grain, ca].
     */
    fun gradeDefaultsIfFirstEnable(enabled: Boolean): FloatArray {
        if (enabled && !gradeInitialized) {
            gradeInitialized = true
            if (gradeVignette == 0f && gradeGrain == 0f && gradeCa == 0f) {
                gradeVignette = 0.35f
                gradeGrain = 0.05f
                gradeCa = 0.005f
            }
        }
        return floatArrayOf(gradeVignette, gradeGrain, gradeCa)
    }

    // ---- F9: estado del circuito HF (LUF / MUF / esLimit) para la matriz de
    // bandas del HUD. Lo rellena el propietario (GlobeScreen) vía setHfCircuit.
    @Volatile private var hfCircuitLufMHz = Double.NaN
    @Volatile private var hfCircuitMufMHz = Double.NaN
    @Volatile private var hfCircuitEsLimitMHz = 0.0

    fun setHfCircuit(lufMHz: Double, mufMHz: Double, esLimitMHz: Double) {
        hfCircuitLufMHz = lufMHz
        hfCircuitMufMHz = mufMHz
        hfCircuitEsLimitMHz = esLimitMHz
    }

    fun hfCircuitLufMHz(): Double = hfCircuitLufMHz
    fun hfCircuitMufMHz(): Double = hfCircuitMufMHz
    fun hfCircuitEsLimitMHz(): Double = hfCircuitEsLimitMHz

    /** Un tick del ciclo: intento throttled por seccion. */
    suspend fun refresh(): Map<HudSection, Boolean> {
        val nowMs = clock()
        return mapOf(
            HudSection.KP to kpSlot.attempt(nowMs),
            HudSection.DST to dstSlot.attempt(nowMs),
            HudSection.FOF2 to fof2Slot.attempt(nowMs),
            HudSection.AURORA to auroraSlot.attempt(nowMs),
            HudSection.TLE to tleSlot.attempt(nowMs),
            HudSection.WSPR to wsprSlot.attempt(nowMs),
        )
    }

    // ---- lecturas para el consumidor (null = sin intento todavia) ----

    fun kp(): HudEntry<SpaceWeatherData>? = kpSlot.entry
    fun dst(): HudEntry<DstData>? = dstSlot.entry
    fun fof2(): HudEntry<IonosondeData>? = fof2Slot.entry
    fun aurora(): HudEntry<AuroraData>? = auroraSlot.entry
    fun tle(): HudEntry<List<SatelliteGeometry.Tle>>? = tleSlot.entry
    fun wspr(): HudEntry<List<WsprArcGeometry.Spot>>? = wsprSlot.entry

    // ---- ciclo foreground-only (DATA_CONTRACT s5) ----

    private var job: Job? = null

    /** Arranca el ciclo; idempotente (sin doble job). */
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            while (coroutineContext.isActive) {
                try {
                    refresh()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    // sin propagar: la seccion reintenta por TTL en el proximo tick
                }
                delay(tickMs)
            }
        }
    }

    /** Detiene el ciclo; idempotente. */
    fun stop() {
        job?.cancel()
        job = null
    }

    fun isRunning(): Boolean = job?.isActive == true

    companion object {
        /**
         * Grafo real: adapters R2 como fuentes, clock inyectable, scope del
         * llamador. El TTL de cada seccion sale de `DataTtl` (single-source).
         */
        fun withAdapters(
            spaceWeather: SpaceWeatherAdapter,
            dst: DstAdapter,
            ionosondes: IonosondeAdapter,
            aurora: AuroraAdapter,
            tle: TleAdapter,
            wspr: WsprAdapter,
            clock: () -> Long = System::currentTimeMillis,
            scope: CoroutineScope,
            tickMs: Long = 1_000L,
        ): HudStore = HudStore(
            swSource = HudSource<SpaceWeatherData> { spaceWeather.fetch() },
            dstSource = HudSource<DstData> { dst.fetch() },
            fof2Source = HudSource<IonosondeData> { ionosondes.fetch() },
            auroraSource = HudSource<AuroraData> { aurora.fetch() },
            tleSource = HudSource<List<SatelliteGeometry.Tle>> { tle.fetch() },
            wsprSource = HudSource<List<WsprArcGeometry.Spot>> { wspr.fetch() },
            clock = clock,
            scope = scope,
            tickMs = tickMs,
        )
    }
}
