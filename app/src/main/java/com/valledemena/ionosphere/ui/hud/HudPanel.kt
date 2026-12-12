package com.valledemena.ionosphere.ui.hud

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
    solarWind3dEnabled: Boolean = false,
    onSolarWind3dToggle: (Boolean) -> Unit = {},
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

    BoxWithConstraints(modifier = modifier) {
        // R4.6.1: con la seccion de cortina el panel ya no cabe en pantalla, y
        // sin scroll la fila del par A-B quedaba inalcanzable (el interruptor
        // solo se alcanzaba cortando la red para que la lista foF2 encogiera).
        // El tope de altura deja libres los 132 dp inferiores de la TimeBar.
        Column(
            modifier = Modifier
                .heightIn(max = maxHeight * 0.84f)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KpSection(kpEntry)
            DstSection(dstEntry)
            FoF2Section(fof2Entry, epochMs)
            PointSizeSection(pointSize, onPointSizeChange)
            SliceSection(
                on = sliceOn,
                status = sliceStatus,
                codes = sliceStationCodes,
                codeA = sliceCodeA,
                codeB = sliceCodeB,
                onToggle = onSliceToggle,
                onCodeA = onSliceCodeA,
                onCodeB = onSliceCodeB,
            )
            VolumeSection(
                status = volumeStatus,
                on = volumeOn,
                mode = volumeMode,
                onToggle = onVolumeToggle,
                onMode = onVolumeMode,
            )
            AuroraSection(
                on = aurora3dEnabled,
                onToggle = onAurora3dToggle,
            )
            MagnetosphereSection(
                on = magnetosphere3dEnabled,
                onToggle = onMagnetosphere3dToggle,
            )
            SolarWindSection(
                on = solarWind3dEnabled,
                onToggle = onSolarWind3dToggle,
            )
            HfTraceSection(
                on = hfTrace3dEnabled,
                onToggle = onHfTrace3dToggle,
            )
            SatellitesSection(
                on = satellites3dEnabled,
                onToggle = onSatellites3dToggle,
            )
            WsprArcsSection(
                on = wsprArcs3dEnabled,
                onToggle = onWsprArcs3dToggle,
            )
            GradeSection(
                enabled = gradeEnabled,
                onEnabledToggle = onGradeEnabledToggle,
                vignette = gradeVignette,
                grain = gradeGrain,
                ca = gradeCa,
                onVignette = onGradeVignette,
                onGrain = onGradeGrain,
                onCa = onGradeCa,
            )
            ParkerSection(
                enabled = parkerPanelEnabled,
                onToggle = onParkerPanelToggle,
            )
            PanelToggleSection("voyager", voyagerPanelEnabled, onVoyagerPanelToggle)
            PanelToggleSection("geospace", geoPanelEnabled, onGeoPanelToggle)
            PanelToggleSection("solar img", solarImagePanelEnabled, onSolarImagePanelToggle)
        }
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
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "viento",
            color = SLATE,
            fontSize = 11.sp,
            modifier = Modifier.width(52.dp),
        )
        Switch(checked = on, onCheckedChange = onToggle)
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
