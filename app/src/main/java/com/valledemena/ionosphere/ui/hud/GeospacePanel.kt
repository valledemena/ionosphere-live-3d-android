package com.valledemena.ionosphere.ui.hud

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.valledemena.ionosphere.data.model.SpaceWeatherData
import com.valledemena.ionosphere.data.net.Outcome
import kotlinx.coroutines.delay
import kotlin.math.roundToLong

/**
 * Panel "Geospace" (F7c-2): RESUMEN de datos YA existentes en [HudStore],
 * sin adaptadores nuevos. Muestra solo lo que hay; "sin datos" si falta una
 * seccion. Nunca se inventa un valor.
 *
 * - Kp, F10.7 y velocidad del viento desde `store.kp()` (SpaceWeatherData).
 * - Dst desde `store.dst()`.
 * - Recuento de spots WSPR desde `store.wspr()`.
 */
@Composable
fun GeospacePanel(
    store: HudStore,
    modifier: Modifier = Modifier,
) {
    var kpEntry by remember { mutableStateOf(store.kp()) }
    var dstEntry by remember { mutableStateOf(store.dst()) }
    var wsprEntry by remember { mutableStateOf(store.wspr()) }
    LaunchedEffect(store) {
        while (true) {
            kpEntry = store.kp()
            dstEntry = store.dst()
            wsprEntry = store.wspr()
            delay(2_000L)
        }
    }

    val sw = payloadOfKp(kpEntry)
    val dst = payloadOfDst(dstEntry)
    val spots = when (val o = wsprEntry?.outcome) {
        is Outcome.Live -> o.value
        is Outcome.Cached -> o.value
        null, is Outcome.Failed -> null
    }

    Card(
        modifier = modifier.heightIn(max = 260.dp),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xEE0B1220)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = "Geospace (resumen)",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Kp", color = Color(0xFF94A3B8), fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text(if (sw != null) "%.2f".format(sw.kp.now) else "sin datos", color = Color.White, fontSize = 11.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("F10.7", color = Color(0xFF94A3B8), fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text(if (sw != null) "%.1f sfu".format(sw.f107.now) else "sin datos", color = Color.White, fontSize = 11.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("viento", color = Color(0xFF94A3B8), fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text(if (sw != null) "%.0f km/s".format(sw.wind.speed) else "sin datos", color = Color.White, fontSize = 11.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Dst", color = Color(0xFF94A3B8), fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text(if (dst != null) "${dst.now.roundToWhole()}" else "sin datos", color = Color.White, fontSize = 11.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("spots WSPR", color = Color(0xFF94A3B8), fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text(spots?.let { "${it.size}" } ?: "sin datos", color = Color.White, fontSize = 11.sp)
            }
        }
    }
}

private fun payloadOfKp(e: HudEntry<SpaceWeatherData>?): SpaceWeatherData? = when (val o = e?.outcome) {
    is Outcome.Live -> o.value
    is Outcome.Cached -> o.value
    null, is Outcome.Failed -> null
}

private fun payloadOfDst(e: HudEntry<com.valledemena.ionosphere.data.model.DstData>?): com.valledemena.ionosphere.data.model.DstData? = when (val o = e?.outcome) {
    is Outcome.Live -> o.value
    is Outcome.Cached -> o.value
    null, is Outcome.Failed -> null
}

private fun Double.roundToWhole(): Long = roundToLong()