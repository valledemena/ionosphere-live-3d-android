package com.valledemena.ionosphere.ui.hud

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.valledemena.ionosphere.core.LayerStatus
import com.valledemena.ionosphere.core.MenuGroup
import com.valledemena.ionosphere.core.HfCircuitMath
import com.valledemena.ionosphere.data.model.DstData
import com.valledemena.ionosphere.data.model.IonosondeData
import com.valledemena.ionosphere.data.model.SpaceWeatherData
import com.valledemena.ionosphere.data.net.Outcome
import com.valledemena.ionosphere.render.SliceStatus
import com.valledemena.ionosphere.render.VOLUME_VISIBLE_DEFAULT
import com.valledemena.ionosphere.render.VolumeMode
import com.valledemena.ionosphere.render.VolumeStatus
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * HUD de produccion R3.3 (PR-B): tres secciones espejo del pin web
 * (Kp / Dst / foF2) con edad y source por seccion (contrato s4). Presenta
 * solamente: los valores salen del pin (HudKp/HudDst/HudFoF2), la edad de
 * la politica sellada (AgeLabel) y el source del payload (dynamico, nunca
 * inventado aqui). El ciclo lo manda el HudStore; esta vista solo lee.
 */
@Composable
fun HudPanel(
    store: HudStore,
    modifier: Modifier = Modifier,
    pointSize: Float = 11f,
    onPointSizeChange: (Float) -> Unit = {},
    epochMs: Long? = null,
    sliceOn: Boolean = false,
    onSliceToggle: (Boolean) -> Unit = {},
    sliceStatus: SliceStatus = SliceStatus(null, null, 0f, false),
    sliceStationCodes: List<String> = emptyList(),
    sliceCodeA: String? = null,
    sliceCodeB: String? = null,
    onSliceCodeA: (String) -> Unit = {},
    onSliceCodeB: (String) -> Unit = {},
    volumeStatus: VolumeStatus = VolumeStatus(showVolume = VOLUME_VISIBLE_DEFAULT, hasData = false),
    volumeOn: Boolean = VOLUME_VISIBLE_DEFAULT,
    volumeMode: VolumeMode = VolumeMode.DENSITY,
    onVolumeToggle: (Boolean) -> Unit = {},
    onVolumeMode: (VolumeMode) -> Unit = {},
    aurora3dEnabled: Boolean = false,
    onAurora3dToggle: (Boolean) -> Unit = {},
    magnetosphere3dEnabled: Boolean = false,
    onMagnetosphere3dToggle: (Boolean) -> Unit = {},
    fieldLineV2Enabled: Boolean = false,
    onFieldLineV2Toggle: (Boolean) -> Unit = {},
    mouthFunnelEnabled: Boolean = false,
    onMouthFunnelToggle: (Boolean) -> Unit = {},
    solarWind3dEnabled: Boolean = false,
    onSolarWind3dToggle: (Boolean) -> Unit = {},
    riverEnabled: Boolean = false,
    onRiverToggle: (Boolean) -> Unit = {},
    hfTrace3dEnabled: Boolean = false,
    onHfTrace3dToggle: (Boolean) -> Unit = {},
    satellites3dEnabled: Boolean = false,
    onSatellites3dToggle: (Boolean) -> Unit = {},
    wsprArcs3dEnabled: Boolean = false,
    onWsprArcs3dToggle: (Boolean) -> Unit = {},
    gradeEnabled: Boolean = false,
    onGradeEnabledToggle: (Boolean) -> Unit = {},
    gradeVignette: Float = 0f,
    onGradeVignette: (Float) -> Unit = {},
    gradeGrain: Float = 0f,
    onGradeGrain: (Float) -> Unit = {},
    gradeCa: Float = 0f,
    onGradeCa: (Float) -> Unit = {},
    parkerPanelEnabled: Boolean = false,
    onParkerPanelToggle: (Boolean) -> Unit = {},
    voyagerPanelEnabled: Boolean = false,
    onVoyagerPanelToggle: (Boolean) -> Unit = {},
    geoPanelEnabled: Boolean = false,
    onGeoPanelToggle: (Boolean) -> Unit = {},
    solarImagePanelEnabled: Boolean = false,
    onSolarImagePanelToggle: (Boolean) -> Unit = {},
    vanAllenLayerEnabled: Boolean = false,
    onVanAllenToggle: (Boolean) -> Unit = {},
    geoOverlayEnabled: Boolean = false,
    onGeoOverlayToggle: (Boolean) -> Unit = {},
    bloomMipsEnabled: Boolean = false,
    onBloomMipsToggle: (Boolean) -> Unit = {},
    sunRegionsEnabled: Boolean = false,
    onSunRegionsToggle: (Boolean) -> Unit = {},
    lascoDrapEnabled: Boolean = false,
    onLascoDrapToggle: (Boolean) -> Unit = {},
    taaEnabled: Boolean = false,
    onTaaToggle: (Boolean) -> Unit = {},
    lut3dEnabled: Boolean = false,
    onLut3dToggle: (Boolean) -> Unit = {},
    dofEnabled: Boolean = false,
    onDofToggle: (Boolean) -> Unit = {},
    atmoLutMode: Boolean = false,
    onAtmoLutToggle: (Boolean) -> Unit = {},
    atmoPhysicalSky: Boolean = false,
    onAtmoSkyToggle: (Boolean) -> Unit = {},
) {
    var kpEntry by remember { mutableStateOf(store.kp()) }
    var dstEntry by remember { mutableStateOf(store.dst()) }
    var fof2Entry by remember { mutableStateOf(store.fof2()) }

    // Presentacion cada segundo: el store ya throttlea la red por TTL;
    // aqui solo se lee el estado para recomponer la vista.
    LaunchedEffect(store) {
        while (true) {
            kpEntry = store.kp()
            dstEntry = store.dst()
            fof2Entry = store.fof2()
            delay(1_000L)
        }
    }

    // F8: estado del drawer persiste en HudStore (como el resto de flags).
    var menuOpen by remember { mutableStateOf(store.isMenuOpen()) }

    BoxWithConstraints(modifier = modifier) {
        val maxH = maxHeight
        Box(modifier = Modifier.fillMaxWidth()) {
            // Boton flotante para abrir/cerrar el menu lateral (>= 44 dp).
            Column(modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)) {
                FloatingActionButton(
                    onClick = {
                        menuOpen = !menuOpen
                        store.setMenuOpen(menuOpen)
                    },
                    modifier = Modifier.height(48.dp).width(48.dp),
                ) {
                    Icon(Icons.Filled.Menu, contentDescription = if (menuOpen) "Cerrar menu" else "Abrir menu")
                }
            }

            if (menuOpen) {
                // Drawer lateral: secciones agrupadas por MenuGroup (orden
                // canonico via byGroup), colapso por grupo en HudStore.
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 66.dp, end = 10.dp)
                        .heightIn(max = maxH * 0.84f)
                        .fillMaxWidth(0.86f)
                        .background(Color.Black.copy(alpha = 0.82f), RoundedCornerShape(10.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MenuSections(
                        store = store,
                        kpEntry = kpEntry, dstEntry = dstEntry, fof2Entry = fof2Entry, epochMs = epochMs,
                        pointSize = pointSize, onPointSizeChange = onPointSizeChange,
                        sliceOn = sliceOn, sliceStatus = sliceStatus, sliceCodes = sliceStationCodes,
                        sliceCodeA = sliceCodeA, sliceCodeB = sliceCodeB,
                        onSliceToggle = onSliceToggle, onSliceCodeA = onSliceCodeA, onSliceCodeB = onSliceCodeB,
                        volumeStatus = volumeStatus, volumeOn = volumeOn, volumeMode = volumeMode,
                        onVolumeToggle = onVolumeToggle, onVolumeMode = onVolumeMode,
                        auroraOn = aurora3dEnabled, onAuroraToggle = onAurora3dToggle,
                        magOn = magnetosphere3dEnabled, onMagToggle = onMagnetosphere3dToggle,
                        fieldLineV2On = fieldLineV2Enabled, onFieldLineV2Toggle = onFieldLineV2Toggle,
                        mouthFunnelOn = mouthFunnelEnabled, onMouthFunnelToggle = onMouthFunnelToggle,
                        swOn = solarWind3dEnabled, onSwToggle = onSolarWind3dToggle,
                        riverOn = riverEnabled, onRiverToggle = onRiverToggle,
                        hfOn = hfTrace3dEnabled, onHfToggle = onHfTrace3dToggle,
                        satOn = satellites3dEnabled, onSatToggle = onSatellites3dToggle,
                        wsprOn = wsprArcs3dEnabled, onWsprToggle = onWsprArcs3dToggle,
                        vanAllenOn = vanAllenLayerEnabled, onVanAllenToggle = onVanAllenToggle,
                        geoOverlayOn = geoOverlayEnabled, onGeoOverlayToggle = onGeoOverlayToggle,
                        gradeOn = gradeEnabled, onGradeToggle = onGradeEnabledToggle,
                        bloomMipsOn = bloomMipsEnabled, onBloomMipsToggle = onBloomMipsToggle,
                        taaOn = taaEnabled, onTaaToggle = onTaaToggle,
                        lut3dOn = lut3dEnabled, onLut3dToggle = onLut3dToggle,
                        dofOn = dofEnabled, onDofToggle = onDofToggle,
                        atmoLutOn = atmoLutMode, onAtmoLutToggle = onAtmoLutToggle,
                        atmoSkyOn = atmoPhysicalSky, onAtmoSkyToggle = onAtmoSkyToggle,
                        gradeVignette = gradeVignette, gradeGrain = gradeGrain, gradeCa = gradeCa,
                        onGradeVignette = onGradeVignette, onGradeGrain = onGradeGrain, onGradeCa = onGradeCa,
                        parkerOn = parkerPanelEnabled, onParkerToggle = onParkerPanelToggle,
                        voyagerOn = voyagerPanelEnabled, onVoyagerToggle = onVoyagerPanelToggle,
                        geoOn = geoPanelEnabled, onGeoToggle = onGeoPanelToggle,
                        solarImgOn = solarImagePanelEnabled, onSolarImgToggle = onSolarImagePanelToggle,
                        sunRegionsOn = sunRegionsEnabled, onSunRegionsToggle = onSunRegionsToggle,
                        lascoDrapOn = lascoDrapEnabled, onLascoDrapToggle = onLascoDrapToggle,
                    )
                }
            }
        }
    }
}

/**
 * Renderiza las secciones del drawer agrupadas por MenuGroup (orden canonico
 * de `byGroup()`). Cada grupo es colapsable (estado en HudStore). Cada fila de
 * capa muestra su estado real via LayerStatus.
 */
@Composable
private fun MenuSections(
    store: HudStore,
    kpEntry: HudEntry<SpaceWeatherData>?, dstEntry: HudEntry<DstData>?, fof2Entry: HudEntry<IonosondeData>?,
    epochMs: Long?, pointSize: Float, onPointSizeChange: (Float) -> Unit,
    sliceOn: Boolean, sliceStatus: SliceStatus, sliceCodes: List<String>,
    sliceCodeA: String?, sliceCodeB: String?,
    onSliceToggle: (Boolean) -> Unit, onSliceCodeA: (String) -> Unit, onSliceCodeB: (String) -> Unit,
    volumeStatus: VolumeStatus, volumeOn: Boolean, volumeMode: VolumeMode,
    onVolumeToggle: (Boolean) -> Unit, onVolumeMode: (VolumeMode) -> Unit,
    auroraOn: Boolean, onAuroraToggle: (Boolean) -> Unit,
    magOn: Boolean, onMagToggle: (Boolean) -> Unit,
    fieldLineV2On: Boolean, onFieldLineV2Toggle: (Boolean) -> Unit,
    mouthFunnelOn: Boolean, onMouthFunnelToggle: (Boolean) -> Unit,
    swOn: Boolean, onSwToggle: (Boolean) -> Unit,
    riverOn: Boolean, onRiverToggle: (Boolean) -> Unit,
    hfOn: Boolean, onHfToggle: (Boolean) -> Unit,
    satOn: Boolean, onSatToggle: (Boolean) -> Unit,
    wsprOn: Boolean, onWsprToggle: (Boolean) -> Unit,
    vanAllenOn: Boolean, onVanAllenToggle: (Boolean) -> Unit,
    geoOverlayOn: Boolean, onGeoOverlayToggle: (Boolean) -> Unit,
    gradeOn: Boolean, onGradeToggle: (Boolean) -> Unit,
    bloomMipsOn: Boolean, onBloomMipsToggle: (Boolean) -> Unit,
    taaOn: Boolean, onTaaToggle: (Boolean) -> Unit,
    lut3dOn: Boolean, onLut3dToggle: (Boolean) -> Unit,
    dofOn: Boolean, onDofToggle: (Boolean) -> Unit,
    atmoLutOn: Boolean, onAtmoLutToggle: (Boolean) -> Unit,
    atmoSkyOn: Boolean, onAtmoSkyToggle: (Boolean) -> Unit,
    gradeVignette: Float, gradeGrain: Float, gradeCa: Float,
    onGradeVignette: (Float) -> Unit, onGradeGrain: (Float) -> Unit, onGradeCa: (Float) -> Unit,
    parkerOn: Boolean, onParkerToggle: (Boolean) -> Unit,
    voyagerOn: Boolean, onVoyagerToggle: (Boolean) -> Unit,
    geoOn: Boolean, onGeoToggle: (Boolean) -> Unit,
    solarImgOn: Boolean, onSolarImgToggle: (Boolean) -> Unit,
    sunRegionsOn: Boolean, onSunRegionsToggle: (Boolean) -> Unit,
    lascoDrapOn: Boolean, onLascoDrapToggle: (Boolean) -> Unit,
) {
    // Contenido por grupo (puede estar vacio si MenuGroup no lo expone).
    val content: Map<MenuGroup.Group, @Composable () -> Unit> = mapOf(
        MenuGroup.Group.SPACE_WEATHER to {
            DataStatusLine(kpEntry != null)
            KpSection(kpEntry)
            DstSection(dstEntry)
            FoF2Section(fof2Entry, epochMs)
        },
        MenuGroup.Group.GLOBE to { PointSizeSection(pointSize, onPointSizeChange) },
        MenuGroup.Group.LAYERS to {
            // Sin acceso a datos de cortina/volumen en HudStore: estado solo
            // por flag (OFF/NO_DATA). Aurora/sats/wspr si exponen dato en store.
            LayerStatusLine("cortina", sliceOn, hasData = false)
            SliceSection(sliceOn, sliceStatus, sliceCodes, sliceCodeA, sliceCodeB, onSliceToggle, onSliceCodeA, onSliceCodeB)
            LayerStatusLine("volumen", volumeOn, hasData = false)
            VolumeSection(volumeStatus, volumeOn, volumeMode, onVolumeToggle, onVolumeMode)
            LayerStatusLine("aurora", auroraOn, store.aurora() != null)
            AuroraSection(auroraOn, onAuroraToggle)
            LayerStatusLine("magnetos", magOn, hasData = false)
            MagnetosphereSection(magOn, onMagToggle)
            PanelToggleSection("field v2", fieldLineV2On, onFieldLineV2Toggle)
            PanelToggleSection("funnel", mouthFunnelOn, onMouthFunnelToggle)
            LayerStatusLine("viento", swOn, hasData = false)
            SolarWindSection(swOn, onSwToggle, store.windArrivalDelayMin())
            PanelToggleSection("rio", riverOn, onRiverToggle)
            LayerStatusLine("ruta HF", hfOn, hasData = false)
            HfTraceSection(hfOn, onHfToggle)
            LayerStatusLine("sats", satOn, store.tle() != null)
            SatellitesSection(satOn, onSatToggle)
            LayerStatusLine("wspr", wsprOn, store.wspr() != null)
            WsprArcsSection(wsprOn, onWsprToggle)
            LayerStatusLine("van allen", vanAllenOn, hasData = false)
            PanelToggleSection("van allen", vanAllenOn, onVanAllenToggle)
            LayerStatusLine("overlays", geoOverlayOn, hasData = false)
            PanelToggleSection("overlays", geoOverlayOn, onGeoOverlayToggle)
        },
        MenuGroup.Group.POST to {
            GradeSection(gradeOn, onGradeToggle, gradeVignette, gradeGrain, gradeCa, onGradeVignette, onGradeGrain, onGradeCa)
            PanelToggleSection("bloom mips", bloomMipsOn, onBloomMipsToggle)
            PanelToggleSection("taa", taaOn, onTaaToggle)
            PanelToggleSection("lut 3d", lut3dOn, onLut3dToggle)
            PanelToggleSection("dof", dofOn, onDofToggle)
            // atmo lut / atmo sky: DIFERIDOS. El shader de atmosfera es un
            // artefacto verificado (W11) y aun no declara uLutMode: mostrar el
            // interruptor sin efecto seria enganoso. Se retoman en su propio
            // slice con verificacion W11.
        },
        MenuGroup.Group.RADIO to {
            // F9: matriz de bandas del circuito HF (LUF/MUF desde HudStore).
            CircuitHfSection(store = store)
        },
        MenuGroup.Group.PANELS to {
            ParkerSection(parkerOn, onParkerToggle)
            PanelToggleSection("voyager", voyagerOn, onVoyagerToggle)
            PanelToggleSection("geospace", geoOn, onGeoToggle)
            PanelToggleSection("solar img", solarImgOn, onSolarImgToggle)
            PanelToggleSection("sun regions", sunRegionsOn, onSunRegionsToggle)
            PanelToggleSection("lasco/drap", lascoDrapOn, onLascoDrapToggle)
        },
    )
    // Inserta tambien los grupos con solo items declarados sin contenido propio.
    val order: List<MenuGroup.Group> = MenuGroup.byGroup().map { it.first }
    val residual: List<MenuGroup.Group> = MenuGroup.Group.values().filter { it !in order }
    val ordered = order + residual
    for (g in ordered) {
        val body = content[g] ?: continue
        MenuGroupSection(MenuGroup.title(g), store) { body() }
    }
}

/** Seccion de grupo colapsable (estado en HudStore, touch >= 44dp). */
@Composable
private fun MenuGroupSection(title: String, store: HudStore, content: @Composable () -> Unit) {
    val collapsed = store.isMenuGroupCollapsed(title)
    Text(
        text = if (collapsed) "▸ $title" else "▾ $title",
        color = Color.White,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable { store.setMenuGroupCollapsed(title, !collapsed) }
            .padding(vertical = 10.dp),
    )
    if (!collapsed) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

/** Linea de estado de una capa con LayerStatus (touch >= 44dp). */
@Composable
private fun LayerStatusLine(label: String, on: Boolean, hasData: Boolean) {
    val st = LayerStatus.state(on, hasData)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
    ) {
        Text("$label:", color = SLATE, fontSize = 11.sp, modifier = Modifier.width(52.dp))
        Text(
            LayerStatus.label(st),
            color = if (st == LayerStatus.State.OK) Color.White else SLATE,
            fontSize = 11.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Linea de estado de una seccion de datos (sin payload = 'sin datos'). */
@Composable
private fun DataStatusLine(hasData: Boolean) {
    if (!hasData) {
        Text("· sin datos", color = SLATE, fontSize = 10.sp)
    }
}

/** Titulo del circuito F9. */
private fun circuitTitle(
    luf: Double, muf: Double, esLimit: Double,
): String {
    val lufS = if (luf.isFinite()) "%.1f".format(luf) else "--"
    val mufS = if (muf.isFinite()) "%.1f".format(muf) else "--"
    return "LUF $lufS / MUF $mufS MHz"
}

/**
 * F9: matriz de bandas del circuito HF. Usa `HfCircuitMath.bandMatrix(luf, muf,
 * esLimit)` con los valores del circuito que viven en HudStore; si no hay LUF
 * o MUF (NaN) muestra 'sin datos' por fila (nunca verde inventado).
 */
@Composable
private fun CircuitHfSection(store: HudStore) {
    val luf = store.hfCircuitLufMHz()
    val muf = store.hfCircuitMufMHz()
    val esLimit = store.hfCircuitEsLimitMHz()

    Text(
        text = circuitTitle(luf, muf, esLimit),
        color = Color.White,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
    )
    if (!luf.isFinite() || !muf.isFinite()) {
        // Sin dato del circuito: cada fila 'sin datos', nunca verde.
        HfCircuitMath.bands.forEach { band ->
            CircuitBandRow(band.name, band.freqMHz, state = null)
        }
        return
    }
    val rows = try {
        HfCircuitMath.bandMatrix(luf, muf, esLimit)
    } catch (_: Throwable) {
        emptyList()
    }
    if (rows.isEmpty()) {
        HfCircuitMath.bands.forEach { band -> CircuitBandRow(band.name, band.freqMHz, state = null) }
        return
    }
    rows.forEach { (band, state) ->
        CircuitBandRow(band.name, band.freqMHz, state)
    }
}

@Composable
private fun CircuitBandRow(name: String, mhz: Double, state: HfCircuitMath.BandState?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
    ) {
        Text(name, color = SLATE, fontSize = 11.sp, modifier = Modifier.width(64.dp))
        Text("%.4f".format(mhz), color = SLATE, fontSize = 11.sp, modifier = Modifier.width(64.dp))
        val (text, color) = when (state) {
            HfCircuitMath.BandState.OPEN -> "abierta" to Color(0xFF34D399)
            HfCircuitMath.BandState.MARGINAL -> "marginal" to Color(0xFFFDE047)
            HfCircuitMath.BandState.CLOSED -> "cerrada" to Color(0xFFF87171)
            null -> "sin datos" to SLATE
        }
        Text(text, color = color, fontSize = 11.sp, modifier = Modifier.weight(1f))
    }
}

// ---- Seccion cortina Ne(h): toggle + readout del oraculo (P4b) ----

/**
 * Toggle de la cortina y su readout. Con la capa encendida y sin volumen en
 * runtime el texto es el prompt del oraculo: la linea `A -> B  pk %.1f` solo
 * aparece cuando la GPU tiene una malla horneada (`App.cpp:5338`) **y** el
 * usuario ha elegido par. Con la capa apagada no se pinta linea
 * (`App.cpp:5336` mete todo el readout en `if (sliceOn)`).
 *
 * R4.6.2: el par que decide la linea es el del usuario (`codeA`/`codeB`), no
 * `status.codeA/B` (par horneado del renderer). Si se usara el horneado, apagar
 * y volver a encender mostraria el `pk` anterior en lugar del prompt.
 */
@Composable
private fun SliceSection(
    on: Boolean,
    status: SliceStatus,
    codes: List<String>,
    codeA: String?,
    codeB: String?,
    onToggle: (Boolean) -> Unit,
    onCodeA: (String) -> Unit,
    onCodeB: (String) -> Unit,
) {
    val state = HudSlice.panelState(
        on = on,
        codeA = codeA,
        codeB = codeB,
        codes = codes,
        peakLogNe = status.peakLogNe,
        hasData = status.hasData,
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "cortina",
            color = SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        Switch(checked = on, onCheckedChange = onToggle)
    }
    // R4.6.1: en Android no hay hover, asi que el par pin+hover del oraculo se
    // sustituye por dos selectores explicitos. Sin par valido el plan no
    // hornea y el readout se queda en el prompt (`HudSlice.PIN_PROMPT`).
    // R4.6.2: con la capa apagada se deshabilitan, no se ocultan: ocultarlos
    // cambiaria el alto del panel que R4.6.1 estabilizo.
    EndpointPicker("A", codes, codeA, state.pickersEnabled, onCodeA)
    EndpointPicker("B", codes, codeB, state.pickersEnabled, onCodeB)
    // El hueco del readout se mantiene con la capa apagada (texto vacio) para
    // que el alto del panel no salte al conmutar; el oraculo tampoco imprime
    // nada en ese estado.
    Text(
        text = state.line.orEmpty(),
        color = SLATE,
        fontSize = 11.sp,
    )
}

// ---- Seccion volumen Ne(h) (R4.6.3 density + chapman) ----

/**
 * Interruptor del pase volumetrico + pestañas de modo (`density`/`capas`).
 *
 * Los botones de modo quedan deshabilitados mientras el pase esta off: no
 * hay datos para colorear, y el cambio de pestaña sin volumen seria un
 * conmutador sin efecto. Con el pase on, el `HudVolume.hint` muestra que la
 * textura ya esta residente en la GPU.
 */
@Composable
private fun VolumeSection(
    status: VolumeStatus,
    on: Boolean,
    mode: VolumeMode,
    onToggle: (Boolean) -> Unit,
    onMode: (VolumeMode) -> Unit,
) {
    val state = HudVolume.state(status, on)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "volumen",
            color = SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        Switch(checked = on, onCheckedChange = onToggle)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = state.hint.orEmpty(),
            color = if (state.hint != null) Color.White else SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        TextButton(
            onClick = { onMode(VolumeMode.DENSITY) },
            enabled = state.modeEnabled,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Text(
                text = VolumeMode.DENSITY.hudLabel(),
                color = if (mode == VolumeMode.DENSITY) Color.White else SLATE,
                fontSize = 11.sp,
            )
        }
        TextButton(
            onClick = { onMode(VolumeMode.CHAPMAN) },
            enabled = state.modeEnabled,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Text(
                text = VolumeMode.CHAPMAN.hudLabel(),
                color = if (mode == VolumeMode.CHAPMAN) Color.White else SLATE,
                fontSize = 11.sp,
            )
        }
    }
}

// ---- Seccion aurora 3D (F3) ----

/**
 * Interruptor de la capa de aurora 3D, apagado por defecto. Solo el toggle:
 * la geometria la deciede el propietario de la superficie, no el panel.
 */
@Composable
private fun AuroraSection(
    on: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            // Honestidad de alcance: F3 dibuja el ovalo (GL_LINES), no las
            // cortinas 3D del desktop.
            text = "aurora oval",
            color = SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        Switch(checked = on, onCheckedChange = onToggle)
    }
}

// ---- Seccion magnetosfera 3D (F4) ----

/**
 * Interruptor de la capa de magnetosfera 3D, apagado por defecto. Solo el
 * toggle: los parametros de viento solar los decide el propietario de la
 * superficie (via GlobeScreen), no el panel.
 */
@Composable
private fun MagnetosphereSection(
    on: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "magnetos",
            color = SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        Switch(checked = on, onCheckedChange = onToggle)
    }
}

// ---- Seccion viento solar 3D (F5) ----

/**
 * Interruptor de la capa de viento solar 3D, apagado por defecto. Solo el
 * toggle: los parametros (velocidad/densidad/Bz) los decide el propietario de
 * la superficie (via GlobeScreen), no el panel.
 */
@Composable
private fun SolarWindSection(
    on: Boolean,
    onToggle: (Boolean) -> Unit,
    arrivalMin: Double = 0.0,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "viento",
            color = SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        Switch(checked = on, onCheckedChange = onToggle)
        if (arrivalMin > 0.0) {
            Text(
                text = "L1 +${arrivalMin.toInt()} min",
                color = SLATE,
                fontSize = 10.sp,
            )
        }
    }
}

// ---- Seccion ruta HF 3D (F6a) ----

/**
 * Interruptor de la capa de ruta HF, apagado por defecto. Solo el toggle: el
 * par TX/RX y los parametros del circuito los decide el propietario de la
 * superficie (via GlobeScreen), no el panel.
 */
@Composable
private fun HfTraceSection(
    on: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "ruta HF",
            color = SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        Switch(checked = on, onCheckedChange = onToggle)
    }
}

// ---- Seccion satelites 3D (F6b) ----

/**
 * Interruptor de la capa de satelites, apagado por defecto. Solo el toggle: los
 * estados (posiciones) los decide el propietario de la superficie (via
 * GlobeScreen), no el panel.
 */
@Composable
private fun SatellitesSection(
    on: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "sats",
            color = SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        Switch(checked = on, onCheckedChange = onToggle)
    }
}

// ---- Seccion arcos WSPR 3D (F6c) ----

/**
 * Interruptor de la capa de arcos WSPR, apagado por defecto. Solo el toggle:
 * los spots y su edad los decide el propietario de la superficie (via
 * GlobeScreen), no el panel.
 */
@Composable
private fun WsprArcsSection(
    on: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "wspr",
            color = SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        Switch(checked = on, onCheckedChange = onToggle)
    }
}

// ---- Seccion grade (F7): vigneta/grano/CA ----

/**
 * Interruptor del pase de grade (estetico, NO fisico) + 3 sliders 0..1
 * (vigneta, grano, aberracion cromatica). Todos en 0 => salida identica.
 */
@Composable
private fun GradeSection(
    enabled: Boolean,
    onEnabledToggle: (Boolean) -> Unit,
    vignette: Float,
    grain: Float,
    ca: Float,
    onVignette: (Float) -> Unit,
    onGrain: (Float) -> Unit,
    onCa: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "grade",
            color = SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        Switch(checked = enabled, onCheckedChange = onEnabledToggle)
    }
    Text(text = "estetico (no fisico)", color = SLATE_DIM, fontSize = 10.sp)
    GradeSlider("vign", vignette, onVignette)
    GradeSlider("grano", grain, onGrain)
    GradeSlider("ca", ca, onCa)
}

@Composable
private fun GradeSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            color = SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = onChange,
            valueRange = 0f..1f,
            modifier = Modifier.width(140.dp),
        )
    }
}

// ---- Seccion panel Parker (F7b) ----

/**
 * Interruptor del panel 2D de la espiral de Parker (ventana de diagnostico,
 * esquematica, estetica; no una capa 3D). Apagado por defecto.
 */
@Composable
private fun ParkerSection(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "parker",
            color = SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        Switch(checked = enabled, onCheckedChange = onToggle)
    }
}

/**
 * Interruptor generico de un panel de diagnostico (F7c): Voyager, Geospace o
 * Solar imagery. Apagado por defecto.
 */
@Composable
private fun PanelToggleSection(
    label: String,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            color = SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        Switch(checked = enabled, onCheckedChange = onToggle)
    }
}

/** Selector compacto de estacion para un extremo de la cortina. */
@Composable
private fun EndpointPicker(
    label: String,
    codes: List<String>,
    selected: String?,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    // Al deshabilitarse (capa apagada) se cierra el desplegable para no dejar
    // un menu huerfano abierto.
    LaunchedEffect(enabled) {
        if (!enabled) open = false
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            color = SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        Box {
            TextButton(
                onClick = { open = true },
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(selected ?: "--", color = Color.White, fontSize = 11.sp)
            }
            DropdownMenu(expanded = open && enabled, onDismissRequest = { open = false }) {
                codes.forEach { code ->
                    DropdownMenuItem(
                        text = { Text(code, fontSize = 12.sp) },
                        onClick = {
                            open = false
                            onSelect(code)
                        },
                    )
                }
            }
        }
    }
}

// ---- Control del tamano de punto (slider 3..15, capa T2) ----

@Composable
private fun PointSizeSection(pointSize: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "punto " + pointSize.roundToInt(),
            color = SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        Slider(
            value = pointSize.coerceIn(3f, 15f),
            onValueChange = { onChange(it.roundToInt().toFloat()) },
            valueRange = 3f..15f,
            steps = 11,
            modifier = Modifier.width(140.dp),
        )
    }
}

// ---- Seccion Kp: valor 2 dec + G-label + edad + fuente + barra 9 segmentos ----

@Composable
private fun KpSection(e: HudEntry<SpaceWeatherData>?) {
    SectionHeader("Kp", e)
    val sw = payloadOf(e)
    if (sw == null) {
        Placeholder()
        return
    }
    val kp = sw.kp.now
    Text(
        text = HudKp.format(kp),
        color = zoneColor(HudKp.zone(kp)),
        fontSize = 20.sp,
        fontWeight = FontWeight.SemiBold,
    )
    Text(text = HudKp.gLabel(sw.kp.gScale), color = SLATE, fontSize = 11.sp)
    KpBar(kp)
}

// ---- Seccion Dst: valor nT + banda + min 7d ----

@Composable
private fun DstSection(e: HudEntry<DstData>?) {
    SectionHeader("Dst", e)
    val dd = payloadOf(e)
    if (dd == null) {
        Placeholder()
        return
    }
    Text(
        text = HudDst.format(dd.now),
        color = dstColor(HudDst.band(dd.now)),
        fontSize = 20.sp,
        fontWeight = FontWeight.SemiBold,
    )
    Text(
        text = HudDst.bandName(dd.now) + "  -  min 7d " + HudDst.format(dd.min7d),
        color = SLATE,
        fontSize = 11.sp,
    )
}

// ---- Seccion foF2: una fila por estacion core, orden por codigo ----

@Composable
private fun FoF2Section(e: HudEntry<IonosondeData>?, epochMs: Long?) {
    SectionHeader("foF2", e)
    val data = payloadOf(e)
    if (data == null) {
        Placeholder()
        return
    }
    Text(
        text = HudFoF2.rows(data.stations, epochMs).joinToString("\n") { row -> row.code + "  " + row.display },
        color = Color.White,
        fontSize = 11.sp,
    )
}

// ---- piezas comunes ----

@Composable
private fun SectionHeader(title: String, e: HudEntry<*>?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(text = ageOf(e), color = SLATE, fontSize = 11.sp)
        Text(text = "@ " + sourceOf(e?.outcome), color = SLATE_DIM, fontSize = 11.sp)
    }
}

@Composable
private fun Placeholder() {
    Text(text = "...", color = SLATE, fontSize = 14.sp)
}

/** Barra de 9 segmentos: relleno clamp01(kp - i), color por segmento del pin. */
@Composable
private fun KpBar(kp: Double) {
    val fills = HudKp.fills(kp)
    Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        for (i in 0 until HudKp.SEGMENT_COUNT) {
            Box(
                Modifier
                    .width(16.dp)
                    .height(7.dp)
                    .background(Color.White.copy(alpha = 0.10f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(fills[i])
                        .fillMaxHeight()
                        .background(zoneColor(HudKp.segmentZone(i + 1))),
                )
            }
        }
    }
}

// ---- lecturas / colores ----

private val SLATE = Color(0xFF94A3B8)
private val SLATE_DIM = Color(0xFF64748B)

/** Payload del outcome sin tocar polimorfismo Honest: null si no hay dato. */
private fun <T> payloadOf(e: HudEntry<T>?): T? = when (val o = e?.outcome) {
    is Outcome.Live -> o.value
    is Outcome.Cached -> o.value
    null, is Outcome.Failed -> null
}

private fun ageOf(e: HudEntry<*>?): String = e?.ageLabel ?: AgeLabel.UNAVAILABLE

private fun sourceOf(o: Outcome<*>?): String = when (o) {
    is Outcome.Live -> o.source
    is Outcome.Cached -> o.source
    else -> "n/d"
}

/** Colores del valor Kp, extraidos del pin (text-*-400/300 de la referencia). */
private fun zoneColor(z: HudKp.Zone): Color = when (z) {
    HudKp.Zone.SEVERE -> Color(0xFFF87171)
    HudKp.Zone.STRONG -> Color(0xFFFB923C)
    HudKp.Zone.MODERATE -> Color(0xFFFDE047)
    HudKp.Zone.MINOR -> Color(0xFF34D399)
}

/** Colores del anillo Dst: exactos por banda (HudDst.color). */
private fun dstColor(b: HudDst.Band): Color = when (b) {
    HudDst.Band.INTENSE -> Color(1.0f, 0.25f, 0.2f)
    HudDst.Band.STORM -> Color(1.0f, 0.55f, 0.15f)
    HudDst.Band.UNSETTLED -> Color(0.9f, 0.75f, 0.3f)
    HudDst.Band.QUIET -> Color(0.35f, 0.55f, 1.0f)
}
