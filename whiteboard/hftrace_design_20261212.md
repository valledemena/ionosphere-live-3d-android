# F6a Ruta HF Android — DISEÑO

Estado: **DISEÑO** (sin código). Worktree:
`C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`
(rama `feat/parity-desktop`). Sin commits, sin push, sin emulador.

Referencias leídas (solo lectura): `gl/GlobeRenderer.kt`, `gl/SolarWindRenderer.kt`,
`gl/HfTraceRenderer.kt`, `gl/ShaderProgram.kt`, `data/model/IonosondeData.kt`,
`ui/hud/HudStore.kt`, `ui/hud/HudPanel.kt`, `core/HfTraceGeometry.kt`,
`core/iono/ProfileGrid.kt`, `core/iono/VolumeSamples.kt`, `core/iono/DensityVolume.kt`;
desktop `src/Ionosphere/HFTraceLayer.h/.cpp`, `src/AppLoop.cpp` (bloque HF),
`src/Utils/HfMath.h`, `src/Utils/HfP533.h`.

Honestidad: F6a dibuja una **ruta HF multi-salto de modelo** (óptica geométrica
de saltos + MUF P.533 simplificada). **No** es un trazado rayo-a-rayo real, no
es una medición de ionosonda, no hay precipitación ni pérdidas físicas
completas, no hay LUF inventada. **No PASS físico/visual/global.**

---

## 1) Qué dibujar en F6a

Ruta **TX -> RX** sobre el globo, multi-salto:

- Geodésica real TX-RX (haversine, `R=6371 km`);
  `n = hopCountForDistance(D)` (objetivo ~3000 km/salto, máx 4000, techo 6),
  `hopKm = D/n`.
- Arco por salto:
  - `pata 1`: suelo_k -> punto de reflexión, 14 muestras (`LEGS=14`);
  - `pata 2`: reflexión -> suelo_{k+1}, 14 muestras compartiendo la reflexión
    (`13` nuevas) => 27 muestras únicas por salto.
  - Altura visual lineal: `h'·t` en subida y `h'·(1-t)` en bajada,
    `h' = clamp(hmF2(punto medio), 140, 420) km`, multiplicada por la
    exageración declarada (`apexExag`, 1..5 estilo slider `Explode`) y con
    offset de ápice declarado si aplica.
  - Posición: `densityDir(lat,lon) · (1 + altKm/6371)`, esfera unidad `R_E`.
- Color **por salto** según viabilidad (frecuencia del panel vs MUF del salto y LUF):
  - **verde** si `f <= 0.85·MUF` (abierto, tipo FOT);
  - **amarillo/ámbar** si `f <= MUF` (marginal);
  - **rojo** si `f > MUF` o `f < LUF` (cerrado);
  - **gris** si no hay dato fresco (`noData`), distinto de rojo.
- La polilínea es continua TX->RX; el color cambia por tramo de salto.
- Se puede dibujar TX/RX como puntos/etiquetas en una fase posterior; F6a
  mínimo = ruta.

**Fuera de F6a**: pulso viajero con shader ribbon (el desktop lo tiene; en
Android F6a puede empezar por `GL_LINES` pos+color), perfil de tubo/halo,
matriz de bandas completa, LUF real sin fuente, Es, y cualquier afirmación
de "señal recibida".

Estado leído del worktree: **ya existen** `HfTraceGeometry`, `HfTraceRenderer`,
wiring `GlobeRenderer.setShowHfTrace/setHfTraceParams/disposeHfTraceLayer`,
toggle en `HudStore/HudPanel` y `drawHfTrace()` tras F5 y antes de la
atmósfera. **Gaps de diseño** frente al desktop: `HfTraceRenderer` rellena
`hopFoF2/hopHmF2` con un **valor único** para todos los saltos (no muestrea
la rejilla por salto); no hay fuente de TX/RX/rejillas cableada en
`GlobeScreen`; `GL_LINE_STRIP` sobre pares de segmentos; blend `ONE/ONE`
sin restaurar; sin LUF real ni pulso. Este documento fija el objetivo.

---

## 2) De dónde salen TX/RX y las rejillas

### TX/RX

`HudStore.fof2()` entrega `Outcome<IonosondeData>`; `IonosondeData.stations`
viene de `IonosondeAdapter` (NOAA/URSI + kc2g en failover). Cada
`IonosondeStation` trae `code`, `name`, `lat`, `lon`, `foF2`, `muf3000`,
`history`, `foE`, `foF1`, `hmF2`, `B0`, `B1`, `stale`.

- TX/RX se resuelven **por código** contra esa lista (no por índice):
  - TX = selección UI, si no `pinnedCode`, si no default declarado
    (desktop usa `DB049`);
  - RX = selección UI, si no default declarado (desktop `EG931`).
- Se descartan estaciones `stale` o con `lat==0 && lon==0` sin coordenada
  real (misma guarda que desktop).
- Si TX o RX no existen en el catálogo: **no se dibuja** (no se inventan
  coordenadas).
- `IonosondeAdapter` produce **estaciones**, no rejillas: las rejillas no
  vienen del adapter.

### Rejillas foF2/hmF2 72×72

Construidas en Android desde las estaciones (paridad `s4OperativeGrid`):

- `interpProfiles(samples, lonRes=72, latRes=72, sunDir, epochSec, f107)`
  (`core/iono/ProfileGrid.kt`) devuelve `List<LayerProfile>` con `foF2` y
  `hmF2` por celda. `samples = stations.map { stationToProfileSample(it, epochMs) }`.
- Fila 0 = lat `-90`; col 0 = lon `-180`; paso `180/72`, `360/72`; muestreo
  bilineal con **lat clamp y lon wrap** (antimeridiano).
- Alternativa ya existente: `extractPeakGrids(volume)` sobre el `DensityVolume`
  72×72 da `hmKm` y `logNe` pico; `foF2` se derivaría de `ne` pico, no se
  presenta como medida directa. Preferir `interpProfiles` para foF2/hmF2.
- Relleno declarado de hueco (océano/sin estación): mediana de las muestras
  válidas de foF2/hmF2 del epoch, rotulada como modelo (desktop M-12b). Un
  hueco sin relleno => MUF 0 => rojo `closed`; debe distinguirse de `noData`
  gris para no mentir.
- `f107` de `SpaceWeatherData.f107`; `epoch` = reloj HUD/replay;
  `sunDir` en marco motor.
- **LUF**: no hay fuente LUF en Android (desktop usa `radioInterpGrid`).
  F6a: `lufMHz = 0` => sin gate LUF y rótulo `LUF no disponible`; **no
  fabricar LUF**. Si se quiere LUF, slice F6b con fuente y criterio propios.

---

## 3) API propuesta

Física pura separada de GL (patrón `HfTraceGeometry`):

```kotlin
data class HfCircuitInput(
    val txLat: Double, val txLon: Double,
    val rxLat: Double, val rxLon: Double,
    val freqMHz: Float,
    val hVirtualKm: Double,          // clamp [140,420]
    val apexExag: Float = 1f,        // clamp declarado
    val apexOffsetKm: Float = 0f,
    val noData: Boolean = false,
    val foF2Grid: FloatArray? = null, // 72x72 row-major
    val hmF2Grid: FloatArray? = null,
    val gridW: Int = 72, val gridH: Int = 72,
    val lufMHz: Double = 0.0,         // 0 = sin LUF
    val fallbackFoF2MHz: Double = 0.0,
    val fallbackHmF2Km: Double = 0.0,
)

data class HfCircuitResult(
    val valid: Boolean,
    val distKm: Double,
    val nHops: Int,
    val hVirtualKm: Double,
    val elevDeg: Double,
    val hopMufMHz: DoubleArray,
    val mufMHz: Double,              // min sobre saltos
    val fotMHz: Double,              // 0.85·MUF
    val lufMHz: Double,
    val hopsModel: Int,
)

object HfCircuit {
    fun compute(input: HfCircuitInput): HfCircuitResult
}
```

GL:

```kotlin
internal class HfTraceRenderer {
    fun init()
    fun draw(
        mvp: FloatArray,            // projection*view*model Tierra (ruta geográfica)
        input: HfCircuitInput,      // o TraceParams ya calculado
        opacity: Float = 1f,
    )
    fun release()
}
```

- `HfTraceGeometry.buildTrace` recibe `hopFoF2/hopHmF2` **por salto**, no un
  escalar repetido.
- Shader ES 300: `in vec3 aPosition; in vec3 aColor; out vec3 vColor;`
  `uniform mat4 uMvp; uniform float uOpacity;` frag `precision mediump float;
  in vec3 vColor; out vec4 fragColor;`.
- Sin `u_rot`: la ruta es geográfica y rota con el globo vía `mvp`.
- Sin datos válidos: no dibujar.

---

## 4) Blending / depth / orden

- Aditivo: `GL_BLEND` ON, `glBlendFunc(GL_SRC_ALPHA, GL_ONE)` (el ribbon desktop
  usa `SRC_ALPHA, ONE`), `GL_FUNC_ADD`. Si `fragColor.a=1` y el color ya lleva
  la opacidad, `ONE/ONE` es equivalente; con alpha variable usar
  `SRC_ALPHA/ONE`.
- `GL_DEPTH_TEST` ON, `glDepthMask(false)`; la Tierra oculta la ruta trasera.
- `glDisable(GL_CULL_FACE)` para líneas; restaurar.
- Restaurar: blend on/off, src/dst, ecuación, depth mask/test, cull, programa,
  VAO, VBO.
- Orden en `GlobeRenderer.onDrawFrame`: Tierra -> Luna -> estaciones ->
  slice -> volume -> aurora -> magnetosfera -> viento solar -> **ruta HF** ->
  atmósfera -> post (ya está así en el worktree).
- Un solo draw (`GL_LINES` o `GL_LINE_STRIP` con continuidad garantizada).
- Primitiva: **preferir `GL_LINES`** al estilo desktop (pares de vértices) para
  no conectar saltos no contiguos si un segmento se descarta por no finito.
  Si se mantiene `GL_LINE_STRIP`, verificar continuidad exacta entre
  segmentos consecutivos.

---

## 5) Riesgos

### Física / datos
- **ALTA**: un único foF2/hmF2 para todos los saltos no es paridad; el color por salto deja de reflejar la ionosfera en el punto de reflexión.
- **ALTA**: presentar rojo por MUF=0 (sin dato) como "banda cerrada física"; separar `noData` gris de `closed` rojo.
- **MEDIA**: rejilla 72×72 con convención de centros/esquinas o lon sin wrap; error de celda en el antimeridiano.
- **MEDIA**: estaciones `stale` o `lat/lon=0` usadas como reales.
- **MEDIA**: LUF inventada o `lufMHz` negativa; F6a debe declarar ausencia.
- **MEDIA**: MUF P.533 simplificada (`M3000=1490/(hmF2+216)`, `M(D)=M3000·(D/3000)^0.24`) no es el modelo completo; declararlo.
- **MEDIA**: `h'` fuera [140,420], `hmF2` inválido, `D<1 km`, TX=RX, antipodal, `arcPoint` degenerado.
- **BAJA**: flujo sin pulso; no afirmar "señal".

### Estado GL
- **MEDIA**: blend/depth no restaurados; los renderers F3/F4/F5 actuales usan `ONE/ONE` y desactivan blend al salir.
- **MEDIA**: atributos/uniformes `-1`; ES 300 con `attribute/varying/gl_FragColor`.
- **MEDIA**: `LINE_STRIP` conectando puntos lejanos si se descarta un segmento.
- **BAJA**: `FloatBuffer` mal posicionado.

### Hilos / UI
- **MEDIA**: `HudStore` actualiza en coroutine y el renderer lee en hilo GL; usar snapshot inmutable `@Volatile` y `queueEvent`.
- **MEDIA**: TTL/stale de ionosondas; época de replay; `f107`.
- **MEDIA**: no hay wiring TX/RX/rejillas en `GlobeScreen`; el toggle HF existe pero la ruta no se alimenta.
- **BAJA**: coste de rebuild de rejilla 72×72 por tick; throttle declarado.

---

## 6) Criterios de aceptación falsables

1. `HfCircuit.compute` puro (sin GL) y `HfTraceRenderer.init/draw/release`; `release` idempotente.
2. `greatCircleKm` reproduce pares conocidos (tol 0.5%), incluido antipodal sin `NaN`.
3. `arcPoint(f=0)=TX`, `f=1)=RX`, `f=0.5` equidistante; TX=RX devuelve TX sin `NaN`.
4. `hopCountForDistance`: `D<=4000` -> 1; `D~6000` -> 2; `D~12000` -> 4; nunca >6; `hopKm=D/n`.
5. `elevationForHop` dentro `[1,88]` y monótona; `hopKmAt` consistente con bisección.
6. `secantMuf`: positiva con `foF2>0`; 0 con `foF2<=0`/`NaN`; monótona en `foF2`; `hmF2` clamp.
7. `h'` = clamp(hmF2 medio, 140, 420); con `hmF2=NaN` y fallback declarado se usa el fallback y se cuenta `hopsModel`.
8. Rejilla: `interpProfiles` produce 72×72; celda `(latIdx,lonIdx)` corresponde a `lat=-90+180/72·latIdx`, `lon=-180+360/72·lonIdx` (centros/esquinas según la convención documentada); `sampleGrid` con lat clamp y lon wrap.
9. **Per-hop**: dos valores distintos de foF2 en los puntos de reflexión de dos saltos producen `hopMufMHz` distintos y colores distintos. (El valor único actual falla este criterio.)
10. Colores por salto: `f < LUF` rojo; `f <= 0.85·MUF` verde; `f <= MUF` ámbar; resto rojo; `noData` gris independiente.
11. Geometría: `buildTrace` vacío si `D<1`, TX/RX no finitos o arrays de saltos vacíos; no vacío en caso válido; **0 `NaN/Inf`** en salida.
12. Para cada vértice emitido: `|r - (1+altKm/6371)| <= 1e-6`, `alt` en `[0, h'·apexExag+offset]`, `alt=0` en el suelo de cada salto, máximo en la reflexión.
13. `apexExag` clamp `[0.1,20]` (o el declarado) y `apexOffset` no genera altitudes negativas.
14. TX/RX desde `IonosondeData`: códigos existentes resuelven coordenadas; `stale` se excluye; código ausente -> no draw.
11b. Sin rejillas válidas no se dibuja; con rejilla válida y `foF2=0` en un salto, ese salto es rojo/`noData` según se declare, nunca verde.
15. GL: `GL_BLEND` ON durante el draw, primitiva correcta, `depthMask=false`, depth test ON; al salir se restauran blend func/on, depth mask/test, programa, VAO y VBO.
16. `glGetAttribLocation != -1` y `glGetUniformLocation != -1`; shader ES 300 sin `attribute/varying/gl_FragColor`.
17. Hilos: ninguna llamada GL fuera del hilo GL; `setHfTraceParams` por `queueEvent`; snapshot inmutable de rejillas (copias).
18. Unit tests JVM puros verdes (`testDebugUnitTest`), incluido el caso per-hop y los guards `NaN`.
19. GL test opcional: `SKIP` declarado sin emulador; **nunca PASS**.
20. Honestidad: HUD con `modelo`, fuente y edad; `noData` visible; `LUF no disponible` si aplica; no `PASS físico/visual/global`; no se afirma señal recibida ni trayectoria rayo real.
