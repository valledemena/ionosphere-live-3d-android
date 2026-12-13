package com.valledemena.ionosphere.ui.hud

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.valledemena.ionosphere.data.model.SunspotRegion
import com.valledemena.ionosphere.data.net.Outcome
import com.valledemena.ionosphere.data.source.SdoImageAdapter
import com.valledemena.ionosphere.data.source.SolImageAdapter
import com.valledemena.ionosphere.data.source.SolImageAdapter.Product
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

/** Producto de imagen solar seleccionable (F10-r2H). */
private enum class SolarProduct(val label: String) { SDO("SDO"), LASCO("LASCO"), DRAP("D-RAP") }

/**
 * Panel "Solar imagery" (F7c-3 + F10-r2G/H): tarjeta/overlay que muestra el
 * disco solar (SDO AIA-304) y, opcionalmente, LASCO C2 / D-RAP via
 * [SolImageAdapter].
 *
 * - Selector de producto (SDO / LASCO / D-RAP). El decode corre en
 *   `Dispatchers.IO` (dentro de cada adapter); aqui solo se muestran bytes ya
 *   decodificados. Sin imagen ni cache -> placeholder declarado.
 * - F10-r2G: sobre la imagen SDO se dibujan las regiones activas
 *   (`SpaceWeatherData.sunspots.regions`) en sus coordenadas heliograficas,
 *   solo si `store` trae el dato y `sunRegionsEnabled`. Proyeccion ORTOGRAFICA
 *   declarada del disco completo (centrado, radio = mitad): x = R*cos(lat)*sin(lon),
 *   y = R*sin(lat) (y hacia abajo en la imagen); se omiten las regiones en la
 *   cara oculta (cos(lat)*cos(lon) < 0). Tooltip: numero de region.
 * - Nunca inventa un dato: sin imagen o sin manchas no dibuja marcadores.
 */
@Composable
fun SolarImagePanel(
    adapter: SdoImageAdapter,
    solAdapter: SolImageAdapter? = null,
    store: HudStore? = null,
    modifier: Modifier = Modifier,
) {
    var product by remember { mutableStateOf(SolarProduct.SDO) }
    var sdoOutcome by remember { mutableStateOf<Outcome<android.graphics.Bitmap>?>(null) }
    var solOutcome by remember { mutableStateOf<Map<SolImageAdapter.Product, Outcome<android.graphics.Bitmap>>?>(null) }
    var sunspots by remember { mutableStateOf<List<SunspotRegion>>(emptyList()) }

    LaunchedEffect(adapter, solAdapter) {
        while (true) {
            sdoOutcome = adapter.fetch()
            val sol = solAdapter
            if (sol != null) {
                val lasco = sol.fetch(SolImageAdapter.Product.LASCO_C2)
                val drap = sol.fetch(SolImageAdapter.Product.DRAP)
                solOutcome = mapOf(
                    SolImageAdapter.Product.LASCO_C2 to lasco,
                    SolImageAdapter.Product.DRAP to drap,
                )
            } else {
                solOutcome = null
            }
            val sw = store?.kp()?.let { e ->
                when (val o = e.outcome) {
                    is Outcome.Live -> o.value
                    is Outcome.Cached -> o.value
                    null, is Outcome.Failed -> null
                }
            }
            sunspots = sw?.sunspots?.regions.orEmpty()
            delay(60_000L)
        }
    }

    val showMarkers = store?.isSunRegionsEnabled() == true && product == SolarProduct.SDO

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
            SolarProductSelector(product, solAdapter != null, store?.isLascoDrapEnabled() == true) { product = it }
            val (bmp, title) = when (product) {
                SolarProduct.SDO -> bmpOf(sdoOutcome) to "SDO (AIA-304)"
                SolarProduct.LASCO -> bmpOf(solOutcome?.get(Product.LASCO_C2)) to "Lasco C2 (SOHO)"
                SolarProduct.DRAP -> bmpOf(solOutcome?.get(Product.DRAP)) to "D-RAP (NOAA)"
            }
            Text(text = title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (bmp != null && !bmp.isRecycled) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = title,
                    modifier = Modifier.size(180.dp),
                    contentScale = ContentScale.Fit,
                )
                if (showMarkers && sunspots.isNotEmpty()) {
                    Canvas(modifier = Modifier.size(180.dp)) {
                        val r = size.minDimension * 0.5f
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.5f
                        sunspots.forEach { s ->
                            val mark = projectSunspot(s, r)
                            if (mark != null) {
                                drawCircle(
                                    color = Color(0xFFFF5A3C),
                                    radius = 4f,
                                    center = Offset(cx + mark.first, cy + mark.second),
                                )
                            }
                        }
                    }
                } else if (showMarkers) {
                    Text(text = "sin manchas", color = Color(0xFF94A3B8), fontSize = 10.sp)
                }
            } else {
                Text(
                    text = "sin imagen (sin red ni cache)",
                    color = Color(0xFF64748B),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun SolarProductSelector(
    current: SolarProduct,
    hasSol: Boolean,
    lascoDrapEnabled: Boolean,
    onSelect: (SolarProduct) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SolarProduct.entries.forEach { p ->
            val enabled = p == SolarProduct.SDO || (hasSol && lascoDrapEnabled)
            TextButton(
                onClick = { if (enabled) onSelect(p) },
                enabled = enabled,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = p.label,
                    color = if (p == current) Color.White else if (enabled) Color(0xFF94A3B8) else Color(0xFF4B5563),
                    fontSize = 11.sp,
                )
            }
        }
    }
}

private fun bmpOf(o: Outcome<android.graphics.Bitmap>?): android.graphics.Bitmap? = when (o) {
    is Outcome.Live -> o.value
    is Outcome.Cached -> o.value
    null, is Outcome.Failed -> null
}

/**
 * Proyeccion ortografica declarada (disco completo centrado): devuelve
 * (dx, dy) en px de la region, o null si esta en la cara oculta o invalida.
 */
private fun projectSunspot(s: SunspotRegion, r: Float): Pair<Float, Float>? {
    if (!s.lat.isFinite() || !s.lon.isFinite()) return null
    val lat = Math.toRadians(s.lat)
    val lon = Math.toRadians(s.lon)
    val cl = cos(lat)
    // cara oculta (lado opuesto al observador): cos(lat)*cos(lon) < 0
    if (cl * cos(lon) < 0.0) return null
    val x = (r * cl * sin(lon)).toFloat()
    val y = (r * sin(lat)).toFloat()
    return x to y
}