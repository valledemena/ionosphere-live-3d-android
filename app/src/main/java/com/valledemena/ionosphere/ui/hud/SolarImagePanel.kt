package com.valledemena.ionosphere.ui.hud

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.valledemena.ionosphere.data.net.Outcome
import com.valledemena.ionosphere.data.source.SdoImageAdapter
import kotlinx.coroutines.delay

/**
 * Panel "Solar imagery" (F7c-3): tarjeta/overlay que muestra una imagen SDO
 * (disco completo AIA-304) descargada por [SdoImageAdapter]. El decode ocurre
 * en `Dispatchers.IO` dentro del adapter (fuera del hilo principal); aqui solo
 * se muestran los bytes ya decodificados.
 *
 * Sin red ni cache -> placeholder DECLARADO ("sin imagen"); nunca una imagen
 * inventada.
 */
@Composable
fun SolarImagePanel(
    adapter: SdoImageAdapter,
    modifier: Modifier = Modifier,
) {
    var outcome by remember { mutableStateOf<Outcome<android.graphics.Bitmap>?>(null) }
    val http = remember { adapter }
    LaunchedEffect(http) {
        while (true) {
            outcome = http.fetch()
            delay(60_000L)
        }
    }

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xEE0B1220)),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "SDO (AIA-304)",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            val bmp = when (val o = outcome) {
                is Outcome.Live -> o.value
                is Outcome.Cached -> o.value
                null, is Outcome.Failed -> null
            }
            if (bmp != null && !bmp.isRecycled) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Disco solar SDO AIA-304",
                    modifier = Modifier.size(180.dp),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Text(
                    text = "sin imagen (sin red ni cache)",
                    color = Color(0xFF64748B),
                    fontSize = 11.sp,
                    modifier = Modifier.height(180.dp),
                )
            }
        }
    }
}