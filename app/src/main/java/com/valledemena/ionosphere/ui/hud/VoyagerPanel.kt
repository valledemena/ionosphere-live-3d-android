package com.valledemena.ionosphere.ui.hud

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.foundation.layout.heightIn
import com.valledemena.ionosphere.core.HorizonsParse
import com.valledemena.ionosphere.core.HorizonsParse.Fix
import com.valledemena.ionosphere.data.source.VoyagerAdapter
import com.valledemena.ionosphere.data.net.Outcome
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Panel "Voyager" (F7c-1): tarjeta/overlay con las distancias de Voyager 1 y 2
 * en AU y su fecha, desde [VoyagerAdapter] (JPL Horizons). Sin dato valido se
 * muestra "sin datos"; nunca se inventa una distancia.
 */
@Composable
fun VoyagerPanel(
    adapter: VoyagerAdapter,
    modifier: Modifier = Modifier,
) {
    var outcome by remember { mutableStateOf<Outcome<List<Fix>>?>(null) }
    val http = remember { adapter }
    LaunchedEffect(http) {
        while (true) {
            outcome = http.fetch()
            delay(60_000L)
        }
    }

    Card(
        modifier = modifier.heightIn(max = 260.dp),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xEE0B1220)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Voyager (JPL Horizons)",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            val fixes = when (val o = outcome) {
                is Outcome.Live -> o.value
                is Outcome.Cached -> o.value
                null, is Outcome.Failed -> emptyList()
            }
            if (fixes.isEmpty()) {
                Text(text = "sin datos", color = Color(0xFF64748B), fontSize = 11.sp)
            } else {
                val v1 = fixes.firstOrNull { it.probe == -31 }
                val v2 = fixes.firstOrNull { it.probe == -32 }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Voyager 1", color = Color(0xFF94A3B8), fontSize = 11.sp,
                        modifier = Modifier.weight(1f))
                    Text(distOrPlain(v1), color = Color.White, fontSize = 11.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Voyager 2", color = Color(0xFF94A3B8), fontSize = 11.sp,
                        modifier = Modifier.weight(1f))
                    Text(distOrPlain(v2), color = Color.White, fontSize = 11.sp)
                }
            }
            Text(
                text = "Esquematico: distancia geocentrica en AU (JPL Horizons). Sin red, sin dato.",
                color = Color(0xFF64748B),
                fontSize = 10.sp,
            )
        }
    }
}

private fun distOrPlain(fix: Fix?): String =
    if (fix != null && fix.valid) {
        val au = fix.au
        val d = if (au.isFinite()) HorizonsParse.formatDistance(au) else "n.d."
        "$d  @ ${fix.timeUtc}"
    } else {
        "sin datos"
    }