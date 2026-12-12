# F7c Paneles restantes Android (Voyager, Geospace, Solar imagery) — DISEÑO

Estado: **DISEÑO** (sin código). Worktree:
`C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`
(rama `feat/parity-desktop`). Sin commits, sin push, sin emulador.

Referencias leídas (solo lectura): `ui/hud/HudPanel.kt`, `ui/hud/HudStore.kt`,
`ui/hud/ParkerPanel.kt`, `data/source/ionosondes/IonosondeAdapter.kt`,
`data/net/HttpClient.kt`, `data/net/NetCache.kt`,
`data/net/OkHttpHttpClient.kt`; desktop `src/UI/VoyagerPanel.cpp`,
`GeospacePanel.cpp`, `SolarImagesPanel.cpp`, `src/Data/VoyagerAdapter.cpp`,
`SdoImageAdapter.cpp`, `SolImageAdapter.cpp/.h`.

Honestidad: estos paneles **presentan datos de fuentes externas o modelos
declarados**. No son mediciones propias, no hay PASS físico/visual/global, y sin
dato no se pinta ninguna cifra ni imagen sintética.

Estado leído del worktree: **no existen** paneles Voyager, Geospace ni Solar
imagery en Android. Sí existen `HudPanel`/`HudStore` (patrón de secciones y
flags F3-F7), `ParkerPanel` (patrón Compose Canvas + flag OFF),
`SpaceWeatherData` (kp/xray/protons/sunspots/forecast/mag/f107/wind),
`DstData` (con tormentas GST de DONKI), `IonosondeData`, `WsprArcGeometry.Spot`
si F6c está cableado, `HttpClient` **solo GET** y `NetCache`/`FileNetCache`.

Prioridad: **Voyager > Geospace (resumen con datos existentes) > Solar imagery**.

---

## A) Panel Voyager (prioridad 1)

### Fuente de datos

- **JPL Horizons API**: `https://ssd.jpl.nasa.gov/api/horizons.api` (HTTPS).
- **POST** `application/x-www-form-urlencoded`, un POST por sonda:
  - `format=text`
  - `COMMAND='-31'` (Voyager 1) y `COMMAND='-32'` (Voyager 2)
  - `OBJ_DATA='NO'`, `MAKE_EPHEM='YES'`, `EPHEM_TYPE='OBSERVER'`,
    `CENTER='500@399'` (geocéntrico)
  - `START_TIME` = hoy−3 d, `STOP_TIME` = hoy+1 d, `STEP_SIZE='1d'`,
    `QUANTITIES='20'` (rango aparente)
- **Nota Android ALTA**: `HttpClient` hoy solo expone
  `suspend fun get(url, timeoutMs)`. Voyager exige POST; hay que añadir
  `post(url, body, contentType, timeoutMs)` (o una interfaz hermana) e
  implementarlo en `OkHttpHttpClient` con `RequestBody`. Sin esto Voyager no
  puede funcionar; no hay alternativa GET verificada de Horizons.
- Respuesta de texto: filas `YYYY-Mon-DD HH:MM  <au> ...`; se aceptan filas con
  rango en `(100, 200) AU` (banda geocéntrica de las Voyager), se descarta el
  resto.
- Se elige la fila **más reciente `<= ahora`**; si todas son futuras, la más
  temprana (declarado, nunca se inventa interpolación).

### TTL / caché

- **TTL 6 h** para caché servida (`kCacheTtlSec = 6 h` desktop).
- Caché en disco (JSON o texto propio) con el snapshot (`au`, fecha de fila,
  `fetchEpoch`, `source`). No cachear una respuesta parcial: solo snapshot válido.
- **Sin red**: si hay caché `<= 6 h`, se muestra etiquetada `cached, <edad>`
  (nunca `live`); si no, `No Voyager range available` + motivo. **Nunca
  distancia sintética.**
- Un `Refresh` manual (botón) puede forzar el fetch aunque el TTL no haya
  vencido: es una acción explícita del usuario, dos POST pequeños.
- Sin puerta compleja: TTL 6 h + un fetch en vuelo; respetar `Retry-After` si
  aparece (patrón `FetchGate` del proyecto).

### Qué muestra

Por sonda (V1, V2): nombre, **rango AU** (`%.3f`), fecha/hora UTC de la fila,
**tiempo-luz** de ida (`range/c`, en horas y en días-luz), **potencia recibida
W** (presupuesto de enlace declarado, no telemetría), **factor de barrido**
(compresión declarada del tránsito real a 10 s). Pie: fuente JPL Horizons,
última descarga UTC, edad, `live`/`cached`, nota del adaptador. Sin fila:
`no range` + error, sin cifras.

### API propuesta

```kotlin
data class VoyagerFix(val au: Double, val timeUtc: Double, val date: String, val valid: Boolean)
data class VoyagerProbe(
    val fix: VoyagerFix,
    val lightHours: Double,
    val receivedW: Double,
    val pulseFactor: Double,
)
data class VoyagerSnapshot(
    val v1: VoyagerProbe, val v2: VoyagerProbe,
    val timeUtc: Double, val valid: Boolean,
    val fromCache: Boolean, val note: String,
)

class VoyagerAdapter(
    private val http: HttpClient,   // requiere extension POST
    private val cache: NetCache? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun fetch(): Outcome<VoyagerSnapshot>
}

object VoyagerMath {   // puro, JVM
    fun lightTimeSec(au: Double): Double
    fun friisReceivedW(au: Double): Double
    fun pulseLapse(lightSec: Double, sweepMs: Double = 10_000.0): Double
    fun parseRows(text: String): List<VoyagerFix>
    fun pickCurrentRow(rows: List<VoyagerFix>, nowUtc: Double): VoyagerFix?
}

@Composable
fun VoyagerPanel(store: HudStore, modifier: Modifier = Modifier)
```

### Flag HudStore

`voyagerPanelEnabled` OFF por defecto, con `setVoyagerPanelEnabled` /
`isVoyagerPanelEnabled`, mismo patrón F3-F7. El panel no descarga por sí solo:
el ciclo lo gobierna el dueño de la app.

### Riesgos

- **ALTA**: `HttpClient` sin POST; sin extensión no hay Voyager.
- **ALTA**: JPL Horizons limita peticiones; cachear 6 h, un fetch en vuelo,
  `Retry-After`, no martillear.
- **MEDIA**: caché vieja presentada como live; etiqueta y edad obligatorias.
- **MEDIA**: parseo de filas de tabla (cabeceras, documentación al final,
  líneas con `n.a.`); solo filas con fecha+rango válidos.
- **MEDIA**: hilo de red y snapshot; `@Volatile`/inmutable, sin bloquear UI.
- **MEDIA**: respuesta grande (texto de Horizons); límite de body y timeout.
- **BAJA**: formulario con comillas y URL-encoding; construir el body exacto.
- **BAJA**: `CENTER` equivocado u otro target con rango parecido; validar banda.

### Criterios falsables

1. `VoyagerMath.lightTimeSec(150) = 150·1.496e8/299792.458 ≈ 74 900 s ≈ 20.8 h`;
   `au<=0` o no finito => 0.
2. `friisReceivedW(150)` positivo finito y decreciente con AU; `au<=0` => 0.
3. `pulseLapse` = `max(1, round(lightSec*1000/sweepMs))`; entrada no válida => 1.
4. `parseRows` acepta una fila válida de la banda 100-200 AU y descarta
   cabeceras, documentación y filas fuera de banda; nunca `NaN`.
5. `pickCurrentRow` elige la última fila `<= now`; si todas son futuras, la más
   temprana; lista vacía => null.
6. Cache con edad `< 6 h`: se sirve sin red y se etiqueta `cached`; edad
   `> 6 h`: inválido, no se muestran números.
7. Fallo de red con caché válida: conserva el snapshot anterior con edad;
   fallo sin caché: `No Voyager range available`, sin cifras.
8. POST: el cliente envía `Content-Type: application/x-www-form-urlencoded` y
   el body con `COMMAND`, `CENTER`, `QUANTITIES`; un fake HTTP verifica el body.
9. Non-200, body vacío o fila ilegible no sobrescriben la caché buena.
10. Panel con flag OFF no se compone; ON no toca GL.
11. Honestidad: `no range, no claim`, potencia = presupuesto de enlace declarado,
    tiempo-luz = rango/c; no `PASS`.

---

## B) Panel Geospace (prioridad 2: resumen con datos existentes)

### Fuente de datos

En F7c **no se añaden adaptadores de red nuevos**. El resumen usa lo ya disponible
en `HudStore`:

- `kp()` -> `SpaceWeatherData`: Kp actual, clase X-ray (`xray.xrayClass`),
  protones (`protons.now`), manchas (`sunspots.regions`), `forecast`, `f107`,
  `mag.series`, `wind`.
- `dst()` -> `DstData`: Dst actual y tormentas GST de DONKI (`gst`).
- `fof2()` -> `IonosondeData`: nº estaciones, fuentes y edades.
- `wspr()` si F6c está cableado: `List<Spot>` (bandas, SNR, edad TTL).
- `aurora()`: nº celdas Ovation si está disponible.

Secciones del panel desktop **sin adaptador Android** (CME WSA-ENLIL, NWS storm
cells, DONKI flares dedicado, DONKI RBE): se muestran como
`no disponible en Android` con su fuente declarada, **nunca con cifras 0**.
Las tormentas GST de DONKI sí están disponibles vía `DstData.gst`; se listan
las más recientes (fecha, Kp si existe, enlace si existe).

### TTL / caché / sin red

- Cada sección hereda el TTL/caché de su `HudStore.Slot` (`DataTtl`), que ya
  sirve `Cached` con edad y `Failed` honesto. El panel no hace red propia.
- Sin red: cada sección muestra su `ageLabel`/`Failed` o `no disponible`;
  no se rellenan ceros ni datos sintéticos.

### Qué muestra

Resumen compacto por tarjetas/filas:
`Kp`, `Dst`, `X-ray class`, `protones`, `manchas`, `foF2 estaciones`,
`WSPR spots por banda` (si hay), `GST recientes`, `forecast` y `f107`.
Cada fila: valor, fuente y edad. Pie: `Resumen de fuentes existentes; sin dato
no hay fila`.

### API propuesta

```kotlin
data class GeospaceSummary(
    val kp: Double?,
    val dst: Double?,
    val xrayClass: String?,
    val protons: Double?,
    val sunspots: Int?,
    val ionosondeStations: Int?,
    val wsprSpots: Int?,
    val wsprByBand: Map<String, Int>,
    val gstCount: Int?,
    val forecastMaxKp: Double?,
    val f107: Double?,
)

object GeospaceSummaryMath {   // puro, JVM
    fun from(
        sw: SpaceWeatherData?,
        dst: DstData?,
        iono: IonosondeData?,
        wspr: List<WsprArcGeometry.Spot>?,
    ): GeospaceSummary
    fun bandCounts(spots: List<WsprArcGeometry.Spot>): Map<String, Int>
}

@Composable
fun GeospacePanel(store: HudStore, modifier: Modifier = Modifier)
```

### Flag HudStore

`geospacePanelEnabled` OFF por defecto (`setGeospacePanelEnabled` /
`isGeospacePanelEnabled`).

### Riesgos

- **ALTA**: duplicar el HUD principal y tapar el globo; panel compacto,
  colapsable, con scroll y cierre.
- **MEDIA**: presentar `Cached`/`stale` como fresco; edad por fila.
- **MEDIA**: confundir "sin adaptador" con "valor 0"; usar `no disponible`.
- **MEDIA**: hilo de datos vs Compose; snapshots inmutables.
- **BAJA**: demasiadas filas en móvil; resumir y ordenar por relevancia.

### Criterios falsables

1. `GeospaceSummaryMath.from` con payloads válidos produce los campos Kp/Dst/
   X-ray/protones/manchas/foF2/forecast/f107 esperados.
2. Cualquier payload `null`/`Failed` deja `null` ese campo; nunca `0` por defecto.
3. `bandCounts` agrupa por banda canónica y no crea bandas desconocidas.
4. Sección sin adaptador (CME/NWS/flares/RBE) muestra `no disponible`, no filas
   con ceros.
5. `DstData.gst` no vacío lista tormentas; vacío muestra `sin tormentas GST`.
6. Sin red: se ve la edad/`Failed` y no se inventan valores.
7. Flag OFF no compone el panel; ON no toca GL ni abre red nueva.
8. No `PASS`; el resumen no es medición propia.

---

## C) Panel Solar imagery (prioridad 3)

### Fuente de datos

Dos productos principales (desktop `SolImageAdapter`):

- **LASCO C2** (SOHO, NASA/ESA): `https://soho.nascom.nasa.gov/data/realtime/c2/1024/latest.jpg`
  (espejo declarado `.../512/latest.jpg` si 1024 falla).
- **D-RAP global** (NOAA SWPC): `https://services.swpc.noaa.gov/images/d-rap/global.png`
  (salida de modelo declarada, no medición).

SDO opcional (desktop `SdoImageAdapter`, TTL 15 min):
`https://sdo.gsfc.nasa.gov/assets/img/latest/latest_512_0304.jpg` y
`..._HMIIF.jpg`. Se puede incluir como tercer producto o dejar para F7d.

Todo es **HTTPS**: no hay riesgo cleartext en estas URLs. Permiso necesario:
solo `INTERNET` (ya usado por los adaptadores); no se necesita permiso de
almacenamiento si se usa el directorio de caché de la app.

### TTL / caché

- TTL declarado **15 min** (SDO lo fija; para LASCO/D-RAP usar el mismo por
  coherencia visual), con caché de disco por producto.
- Caché binario: `[8 B epoch UTC uint64 LE][cuerpo HTTP exacto]`, escritura
  atómica (tmp+rename), un fichero por producto. Rechazar `<= 8 B`, cuerpo
  `> 6 MB`, epoch fuera de `[2000, 2100)` o imagen no decodificable.
- **Sin red**: servir la última imagen buena con su hora y edad (`cached`), o
  placeholder si no hay ninguna. **Nunca imagen sintética.**
- Un fallo de refresh **conserva** la imagen anterior con su hora real; el
  error se muestra bajo ella. Non-200/body vacío no sobrescriben la caché.
- Límites de tráfico: cuerpo máximo 6 MB, timeout 15 s por descarga, 2 productos
  secuenciales como mucho.

### Qué muestra

Dos celdas (LASCO C2 y D-RAP) con la imagen decodificada, fuente/atribución,
UTC de descarga, edad, `live`/`cached`, dimensiones px, y error de refresh si
lo hubo. D-RAP rotulado `salida de modelo, no medición`; LASCO
`coronógrafo`. Sin imagen: `No image available yet` + motivo.

### API propuesta

```kotlin
enum class SolProduct { LascoC2, DrapGlobal }

data class SolImage(
    val product: SolProduct,
    val bytes: ByteArray,      // cuerpo exacto JPEG/PNG
    val timeUtc: Double,       // fetch o cache
    val fromCache: Boolean,
    val valid: Boolean,
)

class SolImageAdapter(
    private val http: HttpClient,
    private val cacheDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun fetch(product: SolProduct): Outcome<SolImage>
}

object SolImageMath {   // puro, JVM
    fun isJpeg(b: ByteArray): Boolean
    fun isPng(b: ByteArray): Boolean
    fun writeCache(file: File, body: ByteArray, epochSec: Long): Boolean
    fun readCache(file: File, maxBodyBytes: Int = 6 * 1024 * 1024): Pair<ByteArray, Long>?
}

@Composable
fun SolarImagesPanel(store: HudStore, modifier: Modifier = Modifier)
```

- Decodificar con `BitmapFactory.decodeByteArray` en `Dispatchers.Default`/`IO`,
  nunca en el hilo principal; reciclar bitmaps viejos; `maxWidth/maxHeight`
  declarados si hace falta (`inSampleSize` para D-RAP grande).
- Mostrar con `Image(bitmap.asImageBitmap())` en Compose.
- No GL, no shader.

### Flag HudStore

`solarImagesPanelEnabled` OFF por defecto
(`setSolarImagesPanelEnabled` / `isSolarImagesPanelEnabled`).

### Riesgos

- **ALTA**: imagen grande (6 MB comprimida, hasta 4096 px) y OOM al decodificar;
  `inSampleSize`/`inPreferredConfig` y reciclado obligatorios.
- **ALTA**: decodificar en el hilo principal (jank/ANR); usar IO/Default.
- **MEDIA**: caché corrupta o parcial; validar cabecera, tamaño y magic.
- **MEDIA**: imagen vieja presentada como fresca; edad y `cached` visibles.
- **MEDIA**: fallo de refresh borra la imagen buena; conservar la anterior.
- **MEDIA**: hilo de red vs UI; snapshot inmutable y `@Volatile`.
- **BAJA**: redirects de SOHO; seguir y limitar a 5.
- **BAJA**: contenido no-imagen (HTML de error); validar magic JPEG/PNG antes de
  decodificar.

### Criterios falsables

1. `SolImageMath.isJpeg/isPng` reconocen solo los magic correctos; HTML/texto
   => false.
2. Round-trip de caché: `writeCache([8B epoch][body])` -> `readCache` devuelve
   el mismo `body` y `epoch`.
3. Caché rechazada si `<= 8 B`, cuerpo `> 6 MB`, epoch inválido o fichero
   corrupto; el adaptador lo ignora sin crash.
4. Descarga no-200/body vacío/no-imagen: no sobrescribe la caché y conserva la
   imagen anterior con su hora.
5. Sin red y con caché: se muestra la imagen `cached` con edad; sin caché:
   placeholder, no imagen sintética.
6. TTL 15 min: caché fresca no toca red; vencida reintenta una vez.
7. Decodificación fuera del hilo principal (test de dispatcher) y bitmap viejo
   reciclado; memoria acotada por producto.
8. Dos productos como máximo por ciclo y body acotado a 6 MB.
9. Flag OFF no compone el panel; ON no toca GL.
10. Honestidad: D-RAP = modelo; LASCO = coronógrafo; no `PASS`.

---

## Transversal a los tres paneles

- Un `HudStore` flag OFF por panel (`voyagerPanelEnabled`,
  `geospacePanelEnabled`, `solarImagesPanelEnabled`) y su toggle en
  `HudPanel`/`GlobeScreen`.
- Sin red propia en el panel: el ciclo de datos lo gobierna el dueño de la app
  (coroutine + TTL), igual que `HudStore`.
- HUD móvil: tarjetas colapsables, altura acotada, scroll, no tapar el globo.
- `Outcome.Live/Cached/Failed` siempre con `ageLabel`; nunca `live` si es
  `Cached`.
- No `PASS` visual/global sin captura reproducible; los paneles son
  presentación, no una medición propia.
