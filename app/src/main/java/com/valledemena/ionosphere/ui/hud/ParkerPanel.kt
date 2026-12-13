package com.valledemena.ionosphere.ui.hud

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.valledemena.ionosphere.core.ParkerGeometry
import com.valledemena.ionosphere.core.SolarWindGeometry
import com.valledemena.ionosphere.data.model.SpaceWeatherData
import com.valledemena.ionosphere.data.net.Outcome
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Panel "Parker spiral" 2D (F7b): tarjeta/overlay con un Canvas que dibuja la
 * espiral de Parker cenital usando [ParkerGeometry.spiralPoints] y la velocidad
 * viva de [SpaceWeatherData.wind.speed] (via [HudStore.kp], que trae el payload
 * de SpaceWeatherData completo).
 *
 * - Sin viento valido (speed no finita o <= 0, o sin payload) NO se dibuja la
 *   espiral: solo un placeholder declarado ("Sin viento: no hay espiral").
 * - [ParkerGeometry.spiralPoints] devuelve un `FloatArray` intercalado `x,y`
 *   (2 floats por punto, plano cenital), con `arms` brazos de igual longitud;
 *   aqui se dibuja cada brazo como una polilinea independiente.
 * - Esquema DECLARADO (no fisica ni prevision): "snapshot" con el v vivo.
 */
@Composable
fun ParkerPanel(
    store: HudStore,
    modifier: Modifier = Modifier,
) {
    var swEntry by remember { mutableStateOf(store.kp()) }
    LaunchedEffect(store) {
        while (true) {
            swEntry = store.kp()
            delay(1_000L)
        }
    }
    val sw = payloadOf(swEntry)
    val speedKms = sw?.wind?.speed

    Card(
        modifier = modifier.heightIn(max = 320.dp),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xEE0B1220)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Parker spiral",
                color = Color.White,
                fontSize = 14.sp,
            )
            Text(
                text = if (speedKms != null && SolarWindGeometry.isUsableSpeed(speedKms!!))
                    "v_sw ${speedKms.roundToInt()} km/s"
                else
                    "Sin viento: no hay espiral",
                color = if (speedKms != null && SolarWindGeometry.isUsableSpeed(speedKms!!))
                    Color(0xFFFBBF24) else Color(0xFF64748B),
                fontSize = 11.sp,
            )

            val hasWind = speedKms != null && SolarWindGeometry.isUsableSpeed(speedKms)
            // placeholder declarado: sin viento no se dibuja la espiral
            val points = if (hasWind) ParkerGeometry.spiralPoints(speedKms) else FloatArray(0)

            val arms = rasterizeArms(points, armsCount = 4)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 240.dp)
                    .background(Color(0xFF0A0E16), RoundedCornerShape(6.dp)),
            ) {
                val side = minOf(size.width, size.height)
                val center = Offset(size.width * 0.5f, size.height * 0.5f)
                val half = side * 0.44f

                // Rejilla esquematica: circulos de radio 1/3 y 2/3 del encuadre.
                val grid = Color(0xFF607696).copy(alpha = 0.30f)
                drawCircle(color = grid, radius = half * 1f / 3f, center = center, style = Stroke(1f))
                drawCircle(color = grid, radius = half * 2f / 3f, center = center, style = Stroke(1f))

                if (arms.isNotEmpty()) {
                    val spiralCol = Color(0xFFFF7F50) // coral, estetico
                    arms.forEach { arm ->
                        if (arm.size >= 2) {
                            val path = Path()
                            arm.forEachIndexed { i, p ->
                                val px = center.x + p.first.toFloat() * half
                                val py = center.y - p.second.toFloat() * half
                                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                            }
                            drawPath(path = path, color = spiralCol, style = Stroke(width = 2f))
                        }
                    }
                }

                // Sol y Tierra esquematicos (Tierra en +x).
                drawCircle(color = Color(0xFFFB9A00), radius = 5f, center = center)
                drawCircle(color = Color(0xFF38BDF8), radius = 3f, center = Offset(center.x + half, center.y))
            }

            Text(
                text = "2D esquematico, Tierra fija en +x. v_sw en vivo. Sin viento, sin espiral.",
                color = Color(0xFF64748B),
                fontSize = 10.sp,
            )
        }
    }
}

/** Extrae el payload SpaceWeatherData de un HudEntry (o null). */
private fun payloadOf(e: HudEntry<SpaceWeatherData>?): SpaceWeatherData? = when (val o = e?.outcome) {
    is Outcome.Live -> o.value
    is Outcome.Cached -> o.value
    null, is Outcome.Failed -> null
}

/**
 * Convierte el `FloatArray` intercalado `x,y` de [ParkerGeometry.spiralPoints]
 * en `armsCount` polilinas independientes. Supone que cada brazo tiene la misma
 * cantidad de puntos (paridad desktop: un brazo por `arms`). Si la longitud no
 * cuadra, devuelve una sola polilinea con todos los puntos o vacia.
 */
private fun rasterizeArms(flat: FloatArray, armsCount: Int): List<List<Pair<Double, Double>>> {
    if (flat.size < 4) return emptyList()
    val total = flat.size / 2
    val perArm = if (armsCount > 0) total / armsCount else total
    if (perArm < 2) return emptyList()
    val out = mutableListOf<List<Pair<Double, Double>>>()
    for (a in 0 until armsCount) {
        val start = a * perArm * 2
        val end = minOf(start + perArm * 2, flat.size)
        val arm = ArrayList<Pair<Double, Double>>(perArm)
        var i = start
        while (i + 1 < end) {
            val x = flat[i].toDouble()
            val y = flat[i + 1].toDouble()
            if (x.isFinite() && y.isFinite()) arm.add(x to y)
            i += 2
        }
        if (arm.isNotEmpty()) out.add(arm)
    }
    return out
}