# F9 Circuito HF completo Android — DISEÑO

Estado: **DISEÑO** (sin código). Worktree:
`C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`
(rama `feat/parity-desktop`, HEAD `dbaaeb6` al leer). Sin commits, sin push,
sin emulador.

Referencias leídas (solo lectura): `core/HfTraceGeometry.kt`,
`gl/HfTraceRenderer.kt`, `ui/GlobeScreen.kt` (bucle HF),
`data/model/IonosondeData.kt`, `ui/hud/HudPanel.kt`,
`core/iono/ProfileGrid.kt`; desktop `src/Ionosphere/HFTraceLayer.{h,cpp}`,
`src/Utils/IdwInterp.h`, `src/Utils/HfP533.h`, `src/Utils/HfMath.h`,
`src/Data/RadioPropagationAdapter.cpp`, `tests/test_hf_circuit.cpp`,
`tests/test_es_band.cpp`, `tests/test_es_nearest.cpp`, `src/AppRender.cpp`
(panel Circuit).

Honestidad: F9 calcula un **circuito HF de modelo** (óptica geométrica de
saltos, MUF por secante P.533 simplificada, LUF aproximada). No es un trazado
rayo-a-rayo, no es una medición de ionosonda y no afirma señal recibida.
**No PASS físico/visual/global.**

---

## Estado actual y hueco

- Android hoy: `HfTraceRenderer.kt:90-99` rellena `hopFoF2`/`hopHmF2` con un
  **único valor** (media del par TX/RX) para todos los saltos; `lufMHz = 0`
  (`GlobeScreen.kt` bucle HF); no hay matriz de bandas ni sección Circuit.
- Desktop: `HFTraceLayer.cpp:204-245` muestrea `foF2Grid`/`hmF2Grid` en cada
  punto de reflexión, calcula `mufK = hfp533::secantMuf(foF2R, lay.hopKm, hmF2R)`
  y promedia LUF en entrada/salida del salto; `HFCircuitResult` guarda
  `hopMufMHz`, `hopEsLimitMHz`, `mufMHz=min`, `fotMHz=0.85·MUF`,
  `lufMHz=max`. El panel (`AppRender.cpp:2270-2405`) muestra TX/RX, frecuencia,
  `D`, `nHops`, `h'`, `elev`, `MUF/FOT/LUF`, `hopsModel` y la matriz de
  10 bandas con `hfc::bandStateWithEs`.
- **Diferencia declarada** hoy: `HfTraceRenderer.kt:26-27,90-99` y
  `GlobeRenderer` dicen que es una aproximación. F9 la sustituye por el
  cálculo por salto.

---

## 1) Muestreo foF2/hmF2 por salto desde estaciones Android

### Fuente

`HudStore.fof2()` -> `Outcome<IonosondeData>` -> `IonosondeData.stations`
(`IonosondeData.kt:11-35`): `code`, `lat`, `lon`, `foF2?`, `hmF2?`, `stale`,
`history`, etc. Se usan solo estaciones `!stale` y con el campo `> 0` y finito.
Sin estaciones válidas no hay rejilla: **no se dibuja circuito**.

### IDW 72x72 (paridad `IdwInterp.h:56-77`)

Para cada celda `(latIdx, lonIdx)`:

```
latG = -90 + 2.5*latIdx          (180/H, H=72)
lonG = -180 + 5.0*lonIdx         (360/W, W=72)
wBg  = 0.004
med  = mediana de valores finitos > 0 de las estaciones
wSum = wBg; vSum = wBg*med
para cada estación p (no stale, valor finito > 0):
    d = distanciaGranCirculoGrados(latG,lonG, p.lat,p.lon)
    si d > 50: continuar
    w = 1/(d*d + 0.5)
    wSum += w; vSum += w*p.valor
grid[latIdx*72+lonIdx] = vSum / wSum
```

- **Radio 50°**, **fondo de mediana**, **peso `1/(d²+0.5)`**, `wBg=0.004`.
- Distancia de gran círculo (haversine en grados), no plana: los polos y el
  antimeridiano deben medir bien.
- Si no hay ningún valor `>0`: rejilla **inválida** (`valid=false`), no una
  rejilla de ceros válida (`IdwInterp.h:51-54`).
- foF2 y hmF2 son rejillas separadas; cada una con su mediana.
- **Recomendación de implementación**: Android ya tiene exactamente este IDW
  con mezcla de modelo climatológico en `core/iono/ProfileGrid.kt:150-256`
  (`interpProfiles`, `IDW_MAX_DIST_DEG`, `IDW_BACKGROUND`, `wG =
  smoothstep(55,25,nearDeg)`). Reutilizarlo:
  `foF2 = sqrt(nmF2 / FO_TO_NM)`, `hmF2` directo de `LayerProfile`. No
  duplicar otra IDW. Si se escribe una propia, debe dar los mismos números
  que la existente en las celdas dentro de tolerancia.
- `sunDir` en marco del motor (misma convención que `densityDir`, `theta=π−lon`).

### Muestreo por salto

```
D     = greatCircleKm(TX,RX)
h'    = clamp(hmF2Grid(midpoint), 140, 420)       // P2 desktop
n     = hopCountForDistance(D)                    // HfTraceGeometry.hopLayout
hopKm = D/n
para k in 0 until n:
    fr   = (k+0.5)/n                              // reflectionFraction
    (rLat,rLon) = arcPoint(TX,RX,fr)
    foF2R = sampleBilinear(foF2Grid, rLat, rLon)  // lat clamp, lon wrap
    hmF2R = sampleBilinear(hmF2Grid, rLat, rLon)
    si foF2R<=0 o hmF2R<=0 -> fallback mediana global (declarado)
                              y hopsModel++
    mufK = secantMuf(foF2R, hopKm, hmF2R)         // P.533 simplificada
```

- `sampleBilinear`: `fy=(lat+90)*H/180−0.5` (clamp), `fx=(lon+180)*W/360−0.5`
  (wrap por `fmod`), mismas fórmulas que `IdwInterp.h:251-268`.
- `hopMufMHz[k]`, `muf = min`, `fot = 0.85*muf`, `luf = max` (LUF por salto,
  §2).
- `h'` del punto medio es el del desktop (`HFTraceLayer.cpp:190-195`); no
  cambiarlo a hmF2 de cada salto sin pre-registro.
- **No promediar TX/RX** para todos los saltos: eso es lo que F9 elimina.

---

## 2) LUF honesta

### Lo que hay en el desktop (`deriveLUF`)

`RadioPropagationAdapter.cpp:96-130`:

```
si muf <= 0 -> 0
lstH   = (utcH + lon/15 + 24) mod 24
dayF   = max(0, cos((lstH-12) * pi/12))
absorb = 1.2 + 2.8*dayF*0.7
flare  = (F > 1e-7) ? 2.5*(F/1e-6)^0.75 * (0.3+0.7*dayF) : 0
luf    = clamp(0.35*muf + 0.5*(absorb+flare), 1.5, 20)
si foF2>0 y flare<=0: luf = min(luf, max(2, 0.9*foF2))
return max(2, luf)
```

- `F` = flujo X-ray 0.1-0.8 nm (`SpaceWeatherData.xray.now`); `Kp` **no entra**
  en `deriveLUF` (firma compatible, se ignora; el término auroral de Kp vive
  en `dRegionAbsorptionDb`, aviso del panel).
- Es **Sauer-Wilkinson simplificado**, no ITU-R oficial.

### Propuesta Android

Portar `deriveLUF` como función pura:

```kotlin
object HfLuf {
    fun deriveLuf(
        mufMHz: Double, foF2MHz: Double,
        latDeg: Double, lonDeg: Double, utcSec: Double,
        xrayFlux: Float, kp: Float,
    ): Double
    fun dRegionAbsorptionDb(cosChi: Double, xrayFlux: Float, kp: Float): Float
}
```

- LUF del circuito = `max` sobre saltos de `deriveLuf(mufK, foF2R, rLat, rLon,
  utc, xray, kp)` (peor absorción), como el `max` sobre saltos del desktop.
- Si `muf<=0` en un salto, su LUF es 0 y no gatea.
- **Declarar**: `LUF aproximada (Sauer-Wilkinson simplificada + SID X-ray)`,
  no P.533 oficial. Mostrar `LUF aprop.` en el HUD.
- `xray`/`Kp` ausentes: usar 0 declarado (sin flare), no inventar.

### Variante cos chi (declarada, no paridad)

La absorción D físicamente escala con `cos chi` (ángulo cenital solar). Se puede
ofrecer:

```
cosChi = dot(densityDir(rLat,rLon), sunDir)     // marco motor
absorbDb = dRegionAbsorptionDb(cosChi, xray, kp) // SID + auroral Kp
lufVariant = clamp(0.35*muf + 0.5*(base + absorbDb), 1.5, 20)
```

- Ventaja: usa el mismo `cosChi` que el volumen y Kp de forma explícita.
- Coste: **diverge del desktop** (`deriveLUF` usa hora local, no `cosChi`).
  Solo adoptarla si se pre-registra y se etiqueta `variante cos chi`; por
  defecto usar el port LST para paridad.
- `Kp` solo en `dRegionAbsorptionDb` (aviso), nunca como medición.

---

## 3) Matriz de bandas 160m..10m

Bandas y frecuencias del desktop (`AppRender.cpp:2358-2365`):

| Banda | MHz |
|---|---|
| 160 m | 1.8 |
| 80 m | 3.5 |
| 60 m | 5.3 |
| 40 m | 7.0 |
| 30 m | 10.1 |
| 20 m | 14.0 |
| 17 m | 18.1 |
| 15 m | 21.0 |
| 12 m | 24.9 |
| 10 m | 28.0 |

### Regla de estado

Para el circuito usar `hfc::bandStateWithEs` (`HFTraceLayer.h:203-210`),
literal:

```
si f < LUF                         -> CLOSED      // LUF gatea primero
si f <= FOT                        -> OPEN
si esLimit > 0 y f <= esLimit       -> MARGINAL    // apertura Es declarada
si f <= MUF                        -> MARGINAL
else                               -> CLOSED
```

- `esLimit = pathLimitWithEs(hopMufMHz, hopEsLimitMHz) = min_k max(MUF_k,
  Es_k)` (`HFTraceLayer.h:190-199`).
- **Ojo**: `bandState` sin Es (`HFTraceLayer.h:161-165`) tiene otra semántica
  para la franja `0.85·LUF..LUF` (MARGINAL). La matriz del panel usa
  `bandStateWithEs`; no mezclar ambas y decirlo.
- `FOT = 0.85·MUF`, `MUF=min sobre saltos`, `LUF=max sobre saltos`.
- Sin datos (`grid` inválido, sin estaciones): **no se pinta matriz**; texto
  `sin datos: MUF/FOT/LUF y matriz no disponibles`. No filas con 0.

### Es en Android

`IonosondeStation` **no tiene `foEs`** (`IonosondeData.kt:11-26`: foE, foF1,
hmF2, B0, B1). `Kc2gStation`/`IonosondeAdapter` tampoco lo exponen
(`IonosondeAdapter.kt:128-142,224-242`). Por tanto:

- `esLimit = 0` y columna `Es: n/d` declarada, **sin inventar fbEs**.
- La fila Es de la matriz no se colorea por Es hasta que exista fuente
  foEs (slice propio con pre-registro).
- `mufEs(foEs, hopKm)` puede quedar implementada y testeada como geometría,
  pero no se alimenta.

### Colores del arco

Por salto, el color del arco sigue `hopViableWithLuf(f, mufK, luf)`
(`HFTraceLayer.h:217-228`): `1.0` si `f<=0.85·mufK`, `0.5` si `f<=mufK`,
`0` si `f>mufK` o `f<LUF`. Verde/ámbar/rojo. `noData` gris.

---

## 4) HUD: sección Circuit del drawer

Ubicación: `MenuGroup.Group.RADIO` (F8) -> sección colapsable **“Circuit”**,
con el toggle de capa `ruta HF` ya existente. Contenido:

1. **TX / RX**: pickers por código de `IonosondeData.stations` (no índices);
   default declarado si el código elegido no existe => no dibuja.
2. **Frecuencia**: slider `1..30 MHz` (desktop `1..30`), valor mostrado.
3. **Estado**: `OFF` / `sin datos` / `stale` / `OK` (F8 `LayerStatus`),
   fuente y edad de `IonosondeData`, y `xray/Kp` usados por la LUF.
4. **Resumen**: `D km`, `N hops`, `h' km`, `elev deg`,
   `MUF / FOT / LUF MHz` (LUF marcada aproximada), `hopsModel/N`.
5. **Matriz**: 10 filas `Banda | MHz | estado (open/marginal/closed) | Es n/d`,
   con color y texto (no solo color).
6. **Sin datos**: una sola línea honesta, sin matriz ni cifras.
7. **Nota**: `modelo, no medicion; MUF P.533 simplificada; LUF aprox.; no PASS`.

No añadir aquí TX/RX duplicados en otro grupo; la capa (on/off) vive en
Radio/HF y el control del circuito en Circuit.

---

## 5) Riesgos y criterios falsables

### Riesgos

- **ALTA**: foEs inexistente en Android; si se pinta Es sin fuente se miente.
- **ALTA**: LUF aproximada puede quedar por encima de FOT/MUF o muy baja; clamp y etiqueta; no presentarla como P.533.
- **ALTA**: rejilla IDW inválida o todo-ceros tratada como dato; `valid=false` y no matriz.
- **MEDIA**: convención fila/columna de la rejilla (fila 0 = -90, col 0 = -180) y wrap de longitud; test pinneado.
- **MEDIA**: estaciones `stale` o `lat/lon=0` como reales; filtrar.
- **MEDIA**: `hopFoF2`/`hopHmF2` con tamaño distinto de `nHops`; índice fuera de rango => MUF 0 rojo engañoso; usar `NO_DATA` gris.
- **MEDIA**: mezclar `bandState` (0.85 LUF) con `bandStateWithEs` (LUF estricta); documentar.
- **MEDIA**: h' del punto medio vs hmF2 por salto; mantener paridad desktop.
- **MEDIA**: hilo: rejillas construidas en coroutine y leídas por GL; snapshot inmutable, `queueEvent`.
- **MEDIA**: época replay/TTL: usar el mismo reloj HUD para UT y edad.
- **BAJA**: coste IDW 72x72 x estaciones por tick; throttle y solo con capa/panel visibles.
- **BAJA**: `arcPoint` antípodas; ya tiene guarda.

### Criterios falsables

1. `HfGrid.idw(values, stations, 72, 72)` con una estación en (0,0) val=10: celda (0,0) ≈10 (tol); celda a 60° ≈ mediana de fondo; sin estaciones => `valid=false`.
2. Estación `NaN`/`stale`/valor <=0 se ignora; no envenena la mediana.
3. Distancia gran círculo: polo a polo = 180°, antimeridiano `lon ±180` = 0°, no distancia plana.
4. Rejilla: `latIdx=0 => -90`, `latIdx=71 => 87.5`, `lonIdx=0 => -180`, `lonIdx=71 => 175`; muestreo `lat=90` clamp y `lon=190` wrap a -170.
5. `hopFoF2`/`hopHmF2` tienen exactamente `nHops`; con dos estaciones de foF2 distinta y reflexiones cercanas a cada una, `hopMufMHz` difieren. (El valor único actual falla este test.)
6. `h' = clamp(hmF2(midpoint),140,420)` en los bordes 100/600.
7. Hueco de rejilla con fallback: se usa la mediana y `hopsModel` cuenta solo esos saltos.
8. `deriveLuf` reproduce vectores pinneados del desktop (muf, foF2, lon, utc, F) a tol `1e-6`; `muf<=0 => 0`; `F=1e-5` sube la LUF varios MHz; clamp `[2,20]` (o `[1.5,20]` interno + max 2).
9. `dRegionAbsorptionDb` es finita y sube con F y Kp; no entra en la LUF de paridad.
10. `bandState` reproduce los casos F1-F12 de `test_hf_circuit.cpp` (bordes LUF/FOT/MUF, degenerado 8/8/8/8 -> OPEN).
11. `bandStateWithEs` reproduce los casos de `test_es_band.cpp:36-37` y `test_es_nearest.cpp:38-44`; `Es=0` no abre marginal.
12. Matriz: 10 bandas exactas 1.8..28.0; estado por banda = regla de §3; sin datos => sin matriz.
13. Arco: color por salto = `hopViableWithLuf(f, mufK, luf)`; `1/0.5/0` en los bordes.
14. `MUF=min(hopMuf)`, `FOT=0.85*MUF`, `LUF=max(hopLuf)`; `noData` gris separado de rojo cerrado.
15. Entradas `NaN/Inf`, TX=RX, `D<1`, rejillas vacías: `FloatArray(0)`/sin dibujo, sin `NaN`.
16. Hilo: ninguna llamada GL fuera del hilo GL; rejillas copiadas; `HfTraceRenderer` no muta la entrada.
17. Unit tests JVM verdes (`testDebugUnitTest`) para grid, muestreo, LUF, bandas; GL en emulador `SKIP` declarado, **nunca PASS**.
18. Honestidad en HUD: `modelo`, `LUF aprox.`, `Es n/d`, edad/fuente; no `PASS` físico/visual.
