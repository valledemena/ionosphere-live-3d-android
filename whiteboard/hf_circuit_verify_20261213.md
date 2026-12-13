# F9 Circuito HF completo Android — verificación previa (2026-12-13)

**Estado: F6a commiteado con valor único por circuito; F9 (per-salto + LUF + matriz) en curso concurrente y sin compilar en este snapshot; sin `PASS`.** Solo lectura; no código; no emulador; no commits/pushes.

Categorías: `CONFIRMADO`, `HIPOTESIS`, `NO VERIFICADO`, `NO MEDIBLE`.

## Alcance

- Worktree `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`, rama `feat/parity-desktop`, `HEAD 973729e`. Único output: este fichero, UTF-8 sin BOM. No PowerShell para reescribir ficheros completos.
- **Concurrente en curso (no de esta verificación):** `gl/HfTraceRenderer.kt` modificado a mitad de tarea — `TraceParams` ya declara `hopFoF2/hopHmF2: FloatArray` por salto (líneas 39–40) pero `GlobeRenderer.kt:739-742,1289-1290` aún usa los campos viejos `foF2MHz/hmF2Km`. Build rojo (§Build). Todo lo de «estado actual» puede moverse: re-escanear al aterrizar F9.
- Android leído: `core/HfTraceGeometry.kt`, `gl/HfTraceRenderer.kt`, `gl/GlobeRenderer.kt` (puerta/setters HF), `ui/GlobeScreen.kt` (bucle HF líneas 334–360), `data/model/IonosondeData.kt`, `ui/hud/HudPanel.kt` (sección HF: solo toggle «ruta HF», sin matriz ni textos de banda).
- Desktop `origin/master` (= `HEAD 4c6e3cd` en el repo desktop): `src/Ionosphere/HFTraceLayer.{h,cpp}`, `tests/test_hf_circuit.cpp`, `tests/test_hf_luf.cpp`, `src/Data/RadioPropagationAdapter.{h,cpp}`.

## CONFIRMADO

### Hoy en Android (F6a commiteado)

- `GlobeScreen` calcula **un solo** `fo` y un solo `hm` (media TX/RX) y una `freq` fija de 14 MHz, `lufMHz=0`, `apexExag=1` (`GlobeScreen.kt:355-359`). El renderer rellena `hopFoF2[k]=foF2MHz`, `hopHmF2[k]=hmF2Km` uniformes para todos los saltos (KDoc del renderer, cambios F9 en curso los sustituyen por arrays).
- La geometría pura **ya soporta** por salto: `buildTrace(..., hopFoF2: FloatArray, hopHmF2: FloatArray, ...)` con `muf_k = secantMuf(foF2[k], hopKm, hmF2[k])` y salto sin dato → `muf=0` rojo (`HfTraceGeometry.kt:168-172,222`). Falta quien rellene los arrays por salto y la LUF real.
- Color actual por salto: `viability` (líneas 270–274): `luf>0 && f<luf → cerrado`; `f<=0,85·MUF → abierto`; `f<=MUF → marginal`; resto cerrado. Es `hopViableWithLuf` desktop, **no** la matriz de circuito (`bandStateWithEs` con MUF/LUF/FOT de circuito).
- `HudPanel` sección HF: solo el switch `ruta HF` (`HudPanel.kt:509-520`) y una línea de estado de capa con `hasData=false` fijo (`:240`). No hay frecuencia seleccionable, ni MUF/FOT/LUF, ni matriz de bandas en UI.
- Puerta de dibujo: `hfTrace3dEnabled && hfTraceValid && TX/RX finitos` (`GlobeRenderer.kt:715-723`) y en renderer `finite(params)`, `distKm>=1`, geometría no vacía y `count` par/finito (verificado en la revisión de paridad).

### Cómo lo hace desktop (referencia F9)

- **Muestreo por salto:** en `update()`, por cada salto se muestrea la **reflexión** `(k+0,5)/n` en grids 72×72 (`foF2Grid`, `hmF2Grid` vía `sampleGrid` bilineal con centros a mitad de celda y wrap antimeridiano), la LUF se muestrea en **entrada/salida** del salto (1/4 y 3/4) y se promedia, y `foEsNear` busca la estación Es más cercana dentro de 300 km. Hueco de grid → mediana global declarada (`fallbackFoF2/HmF2`, contado en `hopsModel`).
- **Agregados de circuito (`HFCircuitResult`):** `mufMHz = min` sobre saltos, `fotMHz = 0,85·muf`, `lufMHz = max` sobre saltos, `esLimitMHz = max` sobre saltos. Son extremos independientes: nada garantiza `luf<=fot` por construcción (ver §2, invariante con inversión).
- **Matriz (`bandStateWithEs`):** orden estricto — `f<luf → CLOSED`; `f<=fot → OPEN`; `esLimit>0 && f<=esLimit → MARGINAL`; `f<=muf → MARGINAL`; resto cerrado. Ojo: difiere de `bandState` clásico, que permite MARGINAL desde `0,85·luf` **por debajo** de LUF; la variante con Es y la viabilidad por salto (`hopViableWithLuf`) cortan en `f<luf`. Para F9 hay que elegir la semántica de circuito (`bandStateWithEs`) para la matriz y no mezclarla con el color por salto sin declararlo.
- **LUF real (`RadioPropagationAdapter.deriveLUF`):** `luf = clamp(0,35·muf + 0,5·(absorb+flareAbsorb), …)` con absorción diurna `1,2+2,8·dayF·0,7`, término de flare por flujo X-ray (0 si `F≤1e-7`) y **cap solo en calma** `min(luf, max(2,0,9·foF2))` si no hay flare. Fixture verificado en `test_hf_luf`: calma 4,59 MHz, flare 9,159 MHz (con `muf=10`, `foF2=8`, lat 40, lon 60, 12:00 UTC). Sin red el adapter desktop cae a **mock simulado marcado**; Android no tiene ese adapter: la LUF F9 debe derivarse de datos reales (foF2, flujo X-ray ya presente en `SpaceWeatherData.xray`) o declararse ausente, nunca mock silencioso.

## (1) Trampas

### IDW en polos y antimeridiano

1. La interpolación por estaciones (IDW/grilla) debe medir distancias con `greatCircleKm` (coseno de diferencia de longitud): con distancia euclídea lat/lon, dos estaciones a ±179° parecen opuestas en vez de vecinas, y cerca de los polos todas las longitudes colapsan al mismo punto. Peso `1/d^p` con `d=0` (reflexión sobre estación) → infinito: caso exacto al valor de la estación, nunca división por cero.
2. Sin estaciones dentro de un radio declarado, el IDW extrapola campo inventado. Desktop usa grids con **mediana global declarada y contada** (`hopsModel`) o `muf=0`; Android debe elegir y rotular: salto sin cobertura → estado `sin dato` por salto (visible en matriz), no un color de banda calculado sobre aire. El color por salto actual ya degrada a rojo con `muf=0`; la matriz F9 no debe convertir ese rojo silencioso en «cerrado» sin más: cerrado ≠ sin dato.

### Estaciones stale y frescura

3. Excluir del muestreo toda estación `stale` o con `foF2/hmF2` nulos/no positivos (mismo criterio que hoy filtra extremos en `GlobeScreen.kt:337`), y propagar el filtrado a **cada salto**, no solo a TX/RX. Una estación que envejece durante la sesión sale del IDW en el siguiente refresco; mientras tanto el bucle HF solo reacciona a cambios de `displayData`, así que una ruta puede seguir dibujada con estaciones ya vencidas hasta el próximo payload — declarar el envejecimiento o forzar re-evaluación también por tick de edad.
4. `sampledAt` por historia (replay): `foF2` muestreado a época de escena puede resucitar valores históricos en modo replay; la matriz debe declarar si usa instante vivo o época de escena, como ya pasa con estaciones.

### Umbrales LUF/FOT/MUF

5. **Inversión `luf>fot` posible:** `luf=max` y `fot=0,85·min(muf)` son independientes; con flare, la LUF no tiene cap y puede superar a FOT. Comportamiento correcto según `bandStateWithEs`: banda abierta vacía (todo `<luf` cerrado; entre FOT y LUF también cerrado por el primer corte). No «corregir» con `min(luf,fot)` silencioso: ocultaría el desacuerdo de datos.
6. **Señuelo de bandas abiertas sin dato:** con `muf=0,luf=0,fot=0`, `bandStateWithEs(f=7)` da CLOSED (bien), pero `bandState` clásico daría… también CLOSED solo porque `f>fot`; el riesgo real está en el camino con fallback: si el IDW/mediana rellena `foF2` inventado, la matriz mostrará OPEN verde sin una sola estación cerca del salto. La matriz debe llevar marca por salto (dato/modelo/sin dato) heredada del paso de muestreo.
7. Bordes inclusivos exactos según desktop: `f==luf` no es cerrado por LUF (es `<`), `f==fot` es OPEN, `f==muf` es MARGINAL, `f==0,85·muf` es OPEN por salto. Y en `bandState` clásico el intervalo marginal empieza en `0,85·luf` — no confundir ambas semánticas en los tests (§2).
8. Frecuencia: hoy fija 14 MHz. La matriz F9 necesita eje de frecuencias; si el selector se clampea a `[0,5,60]` (rango ya en geometría) hay que declararlo, porque bandas reales de radioaficionado discreto fuera de ese rango quedarían fuera sin aviso.

### Estado GL (heredado de F6a, re-verificar tras F9)

9. El renderer HF ya captura/restaura estado (`captureState`/`restoreState` tras `435a22c`): cualquier cambio F9 en `HfTraceRenderer` (p.ej. arrays por salto en `finite()`, ya en curso) debe mantener guards `program/vao/vertexBuffer`, `count` par y finitud de buffers. El corte concurrente cambió `finite()` para exigir arrays no vacíos y finitos — eso **rechaza el circuito entero** si un salto viene sin dato, en vez de degradar ese salto a rojo: decidir si es lo deseado (fail-closed global) o volver al degradado por salto de `buildTrace`.

## (2) Invariantes sin GPU

1. **Monotonía con frecuencia (por salto y circuito):** por encima de LUF, la calidad es no-creciente en `f`: OPEN→MARGINAL→CLOSED. Por debajo de LUF todo es CLOSED (con gate): la función completa no es monótona en `f` desde 0 (CLOSED→OPEN al cruzar LUF), y debe testearse tal cual.
2. **FOT = 0,85·MUF exacto** (definición operacional ITU, `deriveFOT`): con `muf=14` → `fot=11,9`; `muf<=0` → `fot=0`.
3. **Orden nominal LUF≤FOT≤MUF con dato en calma:** con el cap `0,9·foF2` y sin flare, `luf<=max(2,0,9·foF2)` y típicamente `< fot`; **no es invariante universal** (flare la rompe, §1.5). La matriz debe tener resultado definido en inversión: OPEN vacío, MARGINAL solo en `[max(luf,fot), muf]` si `luf<=muf`.
4. **Matriz coherente de referencia** (`luf=3, fot=11,9, muf=14`, calculada): `1,0→CLOSED`, `2,54→CLOSED`, `2,55→MARGINAL` (solo `bandState` clásico), `2,9→MARGINAL/CLOSED-conEs`, `3,0→OPEN`, `7,0→OPEN`, `11,9→OPEN`, `11,95→MARGINAL`, `14,0→MARGINAL`, `14,05→CLOSED`. Con Es=16: `12,5/15,0/16,0→MARGINAL(Es)`, `16,1→CLOSED`. Sin dato (`muf=luf=fot=0`): todo CLOSED, nunca OPEN.
5. **Por salto:** `hopViable(f=0,85·muf)=1`, `f=muf→0,5`, `f>muf→0`; con `luf>0 && f<luf→0` aunque `f<=0,85·muf`.
6. **LUF derivada (fixture desktop):** calma ≈4,59 MHz y flare ≈9,159 MHz para `muf=10, foF2=8` en las condiciones del test; `c=299792458`, `AU=1,496e8` pineados si se porta la fórmula.
7. **Muestreo:** reflexión `(k+0,5)/n`, LUF en 1/4 y 3/4 promediada; IDW finito en polos/antimeridiano y exacto sobre estación; salto sin cobertura → estado sin-dato (no valor).

## (3) Checklist exacto de aceptación F9

### Pure (JVM, sin GPU)

1. [ ] Muestreo por salto: arrays `hopFoF2/hopHmF2` por reflexión con IDW de distancia geodésica (antimeridiano y polos), `d=0` exacto, exclusión de stale/nulos, y estado por salto {dato, modelo, sin dato} propagado.
2. [ ] Agregados de circuito: `muf=min`, `fot=0,85·muf`, `luf=max`, `esLimit=max` (si Es entra), con inversión `luf>fot` definida y testeada (sin clamp silencioso).
3. [ ] Matriz `bandStateWithEs` §2.4 completa incluidos bordes (`luf`, `fot`, `0,85·luf` solo si se usa la clásica: declarar cuál), Es si aplica, y `muf=0` sin dato → nunca OPEN.
4. [ ] LUF real derivada (fórmula pineada con fixture calma/flare §2.6) desde datos presentes (foF2 + flujo X-ray), o ausencia declarada; prohibido mock sin marca.
5. [ ] Color por salto y matriz coherentes entre sí para la misma frecuencia (mismo veredicto de banda en ambos o diferencia declarada).

### Cableado Android

6. [ ] `GlobeScreen`: alimenta arrays por salto y LUF por salto/sistema en el bucle HF (no la media única), con reset a NaN también en la salida `rx==null`; frecuencia seleccionable declarada con su clamp.
7. [ ] `HudPanel`: matriz de bandas legible sin hover (texto + color), marcas MUF/FOT/LUF numéricas, estado por salto (dato/sin dato) visible; el toggle sigue OFF por defecto.
8. [ ] Frescura: al vencer el TTL de ionosondas/X-ray la matriz degrada a sin-dato o marca stale en UI; ningún OPEN sobrevive a la caducidad sin marca.

### Renderer GL

9. [ ] `HfTraceRenderer` mantiene captura/restauración de estado y guards; la degradación por salto sin dato es la declarada (rojo por salto vs rechazo global) y está testeada a nivel de geometría.
10. [ ] Sin TX/RX o sin cobertura: no se toca GL y la matriz muestra «sin dato», no bandas.

### Build y evidencia

11. [ ] `assembleDebug` en snapshot estable (hoy rojo por el corte concurrente) + tests JVM F9 citados con conteos.
12. [ ] Captura en dispositivo con matriz y arco coincidentes para una frecuencia elegida; sin `PASS` sin ella.

## HIPOTESIS

- El IDW geodésico con las ~5–15 estaciones vivas típicas dará campos útiles en rutas intercontinentales, pero en océanos/polar la cobertura será «sin dato» en muchos saltos: la matriz F9 mostrará lagunas reales, no un continuo verde.
- Portar `deriveLUF` literal basta con foF2 del salto y flujo X-ray ya presente en `SpaceWeatherData`; el término diurno usa lat/lon del punto de entrada/salida del salto.

## NO VERIFICADO

- Todo F9 en runtime: el corte concurrente no compila, no hay matriz en UI ni LUF real cableada en este snapshot.
- Calidad del muestreo frente a los grids 72×72 desktop (fuentes distintas: estaciones vs grids GIRO/IRTAM).
- Comportamiento Es (`foEs`) en Android: `IonosondeData` trae `foE` por estación, no `foEs` dedicado; su uso queda por decidir.

## NO MEDIBLE

- Exactitud física de la matriz frente a propagación real (modelo de bandas con datos escasos: decenas de estaciones, no grid denso).
- Coste de recomputar IDW por salto en cada refresco de ionosondas en dispositivo.

## Build evidence

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'; $env:ANDROID_HOME='C:\Users\unknown\AppData\Local\Android\Sdk'; .\gradlew.bat assembleDebug --console=plain
```

- Resultado: **BUILD FAILED** en ambas corridas. Primera: `HfTraceRenderer.kt:171` referencias a `foF2MHz/hmF2Km` ya retirados de `TraceParams`. Segunda (ya con arrays en el renderer): `GlobeRenderer.kt:739-742,1289-1290` aún usa `foF2MHz/hmF2Km`/`hfTraceFoF2MHz` inexistentes. Es el corte F9 concurrente a mitad de camino, no un fallo de esta verificación: re-ejecutar al aterrizar.
- El árbol commiteado previo (`973729e`) compilaba (verificado en la tarea de comparación de datos).

**Recomendación:** no dar F9 por verificado. Cerrar primero el corte concurrente con las decisiones de §1.5 (inversión), §1.6 (sin-dato visible) y §1.9 (degradado por salto vs rechazo global) escritas en código y tests, después build + captura de matriz/arco coincidentes.
