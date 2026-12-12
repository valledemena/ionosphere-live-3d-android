# F6b Satélites Android — verificación previa (2026-12-12)

**F6b en curso en Android (corte concurrente sin compilar); `assembleDebug BUILD FAILED` en este snapshot; sin `PASS`.** Verificación de solo lectura; no código; no emulador; no commits/pushes/merges.

Categorías exclusivas: `CONFIRMADO`, `HIPOTESIS`, `NO VERIFICADO`, `NO MEDIBLE`. Ninguna equivale a `PASS`.

## Alcance y snapshot

- Worktree `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`; rama `feat/parity-desktop`; `HEAD 435a22c` (`fix(parity): harden GL state restoration in the four data layers`), sobre F6a `0f5e150`, F5 `d905a7b`, F4 `fcb6f59`, F3 `b45532f`.
- Único output de esta verificación: `whiteboard/satellites_verify_20261212.md`, UTF-8 sin BOM. No PowerShell para reescribir ficheros completos. No tocar código ni outputs concurrentes.
- **Concurrente en curso (no de esta verificación):** durante la verificación aterrizaron sin trackear `data/source/TleAdapter.kt`, `core/SatelliteGeometry.kt`, `gl/SatellitesRenderer.kt` y cambios en `gl/GlobeRenderer.kt` (capa F6b apagada por defecto, `satelliteStates` volátil). El build sigue rojo por errores de compilación en esos ficheros (ver §Build). Repetir todo en snapshot estable.
- Android leído: `data/source/ionosondes/IonosondeAdapter.kt` (patrón proveedor), `data/net/{HttpClient,OkHttpHttpClient,NetCache}.kt`, `data/DataTtl.kt`, `MainActivity.kt` (grafo), `gl/GlobeRenderer.kt`, `gl/MoonRenderer.kt`, `gl/HfTraceRenderer.kt` (patrón GL restaurado en `435a22c`), `core/HfTraceGeometry.kt` (convención terrestre `mvp`/`R_E`).
- Desktop en `C:\Users\unknown\Desktop\ionosphere-live-3d`: `src/Data/TleAdapter.cpp` (+ `FetchGate.h`), `src/Data/OrbitProp.{h,cpp}`, `src/Ionosphere/SatellitesLayer.cpp`, `tests/test_orbit_prop.cpp`, `tests/test_tle_csv.cpp`, `tests/test_tle_merge.cpp`, `tests/test_tle_orchestration.cpp`, `tests/test_tle_group_panel.cpp`. Desktop es referencia de modelo visual, no prueba Android.

## CONFIRMADO

### Estado actual Android: F6b aterrizando (concurrente, sin compilar)

- Al inicio de la verificación no existía nada de satélites; durante la misma aterrizó (sin trackear) el primer corte F6b: `core/SatelliteGeometry.kt` (objeto puro, TLE+J2 secular+Kepler+GMST+Hirvonen, `buildPoints` máx. 512, colores por régimen), `gl/SatellitesRenderer.kt` (`GL_POINTS` pos3+color3, `gl_PointSize`, aditivo con `captureState/restoreState` del patrón `435a22c`, `allFinite` sobre el buffer) y ganchos en `GlobeRenderer` (`satellites3dEnabled=false`, `satelliteStates`, tamaño/opacidad). Sin cableado de producción/HUD localizado en este snapshot.
- Lo único orbital previo y estable es `MoonRenderer`: modelo declarado circular `60 R_E`, `OMEGA=0.02 rad/s`, no efeméride. No reutilizarlo como si propagara TLE.
- `GlobeRenderer` orden actual: stars, Earth, Moon, stations, slice, volume, F3 aurora, F4 magnetosphere, F5 solarWind, F6a HF, atmósfera, PostProcessChain. F6b encajaría tras F6a y antes de atmósfera, apagado por defecto (patrón de las capas F3–F6a).
- `MainActivity.buildHudStore()`: `OkHttpHttpClient()` + `FileNetCache` + adapters + `HudStore.withAdapters(..., scope = CoroutineScope(Dispatchers.IO))`. Todo adapter nuevo debe colgar de ese grafo/scope o de un scope IO equivalente; nunca del hilo GL ni de composición.
- `DataTtl` actual: KP 90 s, aurora 5 min, DST 15 min, ionosondes datos 10 min / catálogo 24 h / extras 1 h / anti-herd 5 min. **No hay TTL de satélites**; el stub concurrente declara 6 h (ver trampas).

### Red, cache y threading (`data/net/*` + patrón `IonosondeAdapter`)

- `HttpClient`: `suspend fun get(url, timeoutMs=25_000): HttpResult`; `ok = code in 200..299`. Toda red pasa por esta interfaz (doble en tests JVM).
- `OkHttpHttpClient.get`: `withContext(Dispatchers.IO)` + `execute()` bloqueante dentro de IO, timeouts 25 s (connect/read/call) y UA del contrato. Correcto **solo si el llamante no añade trabajo bloqueante fuera**: el `withContext(IO)` protege la llamada HTTP real.
- `NetCache`: `Outcome.Live(value,source,fetchedAtMs)`, `Cached(value,source,fetchedAtMs,stale,reason?)`, `Failed(error,lastKnown?)`. `FileNetCache.load/store` hacen **E/S de fichero síncrona sin cambio de dispatcher**: `store()` escribe el fichero en el hilo del llamante y `load()` lo lee igual. Si el adapter se llama desde main/GL, hay jank/ANR potencial aunque el HTTP vaya a IO. Con scope IO del `HudStore` no hay problema; sin él, sí.
- `IonosondeAdapter.fetch()` (patrón a espejar): `suspend`, cache primero (`!stale` responde sin red), degrada a `Cached(stale=true)` o `Failed`, solo `store()` cuando hay datos válidos no vacíos, `source` honesta en el payload, anti-herd con delays. Es el contrato esperado para un `TleAdapter`.
- **Stub concurrente `TleAdapter.kt` (CONFIRMADO por lectura, no compila):**
  - `fetch(): Outcome<List<Tle>>` a `https://celestrak.org/NORAD/elements/gp.php?GROUP=visual&FORMAT=tle`, TTL declarado 6 h, clave `satellites.tle`, `source="CelesTrak visual TLE"`.
  - Delegaría parseo/checksum a un `SatelliteGeometry.parseTle/checksumOk` que **no existe** aún → build roto (§Build).
  - `loadCached()` es `fun` no `suspend` pero llama a `cache.load()` suspend → error de compilación adicional ya observado.
  - `parseTles()` consume triples nombre/L1/L2 con un `i += 2` y luego el `i += 1` del bucle: se salta la línea siguiente a cada par, con lo que puede perder el nombre del satélite siguiente (`pendingName=null`). Además, si L2 no empieza por `"2 "`, consume igualmente la línea siguiente.
  - Cache: guarda solo si `parsed.isNotEmpty()` (bien, no envenena) y revalida con `parseTle` al cargar (bien), pero sirve `Cached(stale=true)` **sin techo de edad** (ver TLE caducado).
  - Serializa como JSON `List<TleCacheRow(name,line1,line2)>` vía `ListSerializer` (con un shim local `ListSerializer()` redundante). `FileNetCache` lo envuelve en su envelope con `fetchedAtMs` propio.

### Modelo desktop de referencia (`OrbitProp` + `TleAdapter` + `SatellitesLayer`)

- **No hay SGP4/SDP4.** Modelo declarado *visual-grade*: elementos medios TLE + deriva secular J2 de RAAN/argp/M + Kepler Newton. Sin arrastre, sin términos periódicos cortos, sin resonancia. Error esperado: decenas de km con TLE joven en LEO, cientos con TLE viejo. Nunca etiquetar como tracking/preciso.
- Constantes desktop: `mu=398600.4418 km³/s²`, `Re WGS84=6378.137 km` para TLE/altitud, `J2=1.08262668e-3`, radio del motor `6371 km` (1 unidad = 1 `R_E`) para la escena. Mezclarlos sin declarar es una trampa menor pero real (~0,1 % en escala).
- Parseo TLE estricto (`parseTle`): 69 columnas exactas, prefijos `"1 "`/`"2 "`, mismo NORAD en ambas líneas, checksum módulo 10 (dígitos y `-` suman 1), época `YYDDD.DDDDDDDD` partida (pivote 57–99→19YY, 00–56→20YY; el campo entero **no** se lee como un número), excentricidad decimal implícita ×1e-7, rangos `inc∈[0,180]`, `e∈[0,1)`, `mm∈(0,20] rev/día`, `doy∈(0,367)`. Si algo falla devuelve `false` y **no escribe `out`**.
- Propagación: `n = mm·2π/86400 rad/s`; `a = cubert(mu/n²)`; `p=a(1-e²)`; J2 secular con `k=1.5·J2·(Re/p)²·n`; `Mdot = n + k·sqrt(1-e²)·(1-1.5·sin²i)`; Kepler Newton con semilla `E=M+e·sinM`, guarda `|fp|>1e-12` y residuo `<1e-9` tras 40 iteraciones; `r=a(1-e·cosE)`; `nu=atan2(sqrt(1-e²)·sinE, cosE-e)`; rotación perifocal→TEME estándar. Salida comprobada finita o `false`.
- `temeToEcef`: rotación sobre z por GMST del **mismo instante** de propagación: `xe = c·x + s·y`, `ye = -s·x + c·y`, `ze=z`. GMST Vallado 3‑45 (`JD`, `T`, polinomio en segundos, `fmod(·2π)`, normalizado a `[0,2π)`), con `utc` no finito → `0.0`.
- `ecefToGeodetic`: Hirvonen WGS84, 5 iteraciones, guarda exacta de polo `p=0` (lat ±90, lon 0). Sin guarda, `p/cos(lat)` explota cerca de polos.
- Escena: `latLonAltToScene` con convención del motor `phi=π/2-lat`, `theta=π-lon`, `r=1+alt/6371`. En Android terrestre la convención equivalente ya la usa `HfTraceGeometry.emitSegment` (`x=-cos(lat)cos(lon)·r`, `y=sin(lat)·r`, `z=cos(lat)sin(lon)·r`) con `mvp`.
- `SatellitesLayer` desktop: puntos billboard `GL_TRIANGLES` (6 vértices/sat, pos3+RGBA4+corner2, stride 36, tamaño en NDC desde viewport) + anillos `GL_LINES` (64 segmentos, máx 150 anillos por stride determinista). Puntos reconstruidos como mucho a 20 Hz (`0.05 s`), anillos cada 10 min. Los anillos se guardan **inerciales (TEME)** y el shader los rota por `u_gmst` del frame y mapea `p=(-xe, ze, ye)`; los puntos van ya a escena ECEF en CPU. Colores por régimen (LEO ciano <2000 km, GEO magenta ~35786±2000 y `e<0.05`, MEO amarillo <30000, HEO naranja), alfa punto 0.45, anillo 0.18.
- Red/cache desktop (`FetchGate`): TTL vivo 6 h sin tocar red, fallback de cache hasta 72 h, bloqueo 2 h tras fallo con backoff, jitter ≤20 min anclado al vencimiento del TTL. CSV de CelesTrak se parsea **por cabecera** y rechaza epochs de objeto activo fuera de `[now-365d, now+7d]`. Merge multi-grupo: dedup por NORAD ganando el epoch más nuevo (empate: el primero).

## (1) Trampas concretas

### Red en main thread / hilo GL

1. `OkHttpHttpClient` protege el HTTP con `withContext(IO)`, pero `FileNetCache` no: un `TleAdapter` llamado desde main o desde `onDrawFrame` bloquea ese hilo en E/S de disco y en parseo de un catálogo visual grande (miles de triples). Cablear solo vía `HudStore`/scope `Dispatchers.IO` (patrón `MainActivity`) o `withContext(IO/Default)` explícito dentro del adapter.
2. Nunca propagar en el hilo GL por frame para todo el catálogo: desktop limita puntos a 20 Hz y anillos a 10 min. En Android, propagar fuera del GL (IO/Default), publicar un `FloatArray` inmutable y subirlo con `glBufferData` en el hilo GL solo cuando cambia la firma (snapshot+instante). El coste por frame debe ser O(1) si no hay cambio.
3. `HttpResult.body` es `String?` completo en memoria: un grupo visual entero ocupa MBs; parsear en IO/Default, no en main, y no retener el body tras parsear.

### TLE caducado: dos edades distintas

4. **Edad de cache ≠ edad del elemento.** `fetchedAtMs` (adapter/cache) puede ser fresco y aun así el `epochUtc` del TLE, viejo; y al revés: cache stale con elementos recién emitidos. Hay que evaluar ambas: TTL de snapshot (desktop 6 h vivo) y antigüedad del epoch por satélite. El stub sirve `Cached(stale=true)` sin techo: sin un máximo de fallback (desktop 72 h) puede dibujar posiciones con error de cientos de km dando apariencia de normalidad.
5. Rechazar o marcar stale epochs imposibles: futuro lejano (`>now+7d` desktop CSV) y ancestrales (`<now-365d`). Un reloj de dispositivo adelantado/atrasado rompe ambas edades: usar reloj del sistema de forma consistente y clamp de edades negativas a 0 (desktop `celestrakCacheAge` nunca negativa).
6. El error del modelo visual crece con `|utc-epoch|`: sin arrastre ni SGP4, un TLE de días en LEO ya desvía decenas de km. La UI debe decir «posición visual aproximada», nunca tracking.

### TEME→ECEF sin rotación sideral (la trampa central)

7. Propagar TEME y dibujarlo como si fuera ECEF (o al revés) deja cada satélite en la longitud equivocada, con error que gira a 360,9856°/día sideral. La rotación GMST debe aplicarse **en el instante de cada posición** (puntos) o **por frame en shader** (anillos inerciales), con un solo signo: `xe=c·x+s·y`, `ye=-s·x+c·y`. El signo contrario espeja longitudes (bug histórico ya documentado en `SolarPosition.cpp` del desktop).
8. **Doble rotación:** si la CPU ya convierte a ECEF/escena y además se pasa `mvp` (que incluye `model` terrestre con inclinación axial Android) **y** un `u_gmst` en shader, se rota dos veces. Elegir un camino y declararlo: (a) CPU ECEF→escena + `mvp` (como estaciones/HF, rota con el globo), o (b) TEME + GMST en shader + `viewProjection` (como Luna/F4/F5 solares). No mezclar `mvp` con marco inercial sin rotación explícita.
9. GPS/GEO caso borde: un GEO con `mm≈1.0027` mal rotado se ve derivar ~360°/día sobre el globo estático; es el test visual más barato de esta trampa (invariante §2).

### Singularidades e≈0 / i≈0 / polos / Kepler

10. `e≈0`: `argp` y `M` degeneran por separado, pero la formulación desktop (perifocal con `nu` desde `E`) es regular en `e=0`. No dividir por `e` ni por `sin(e)` en el puerto Kotlin. Con `e→1`, `fp=1-e·cosE→0` y Newton diverge: guardar `|fp|>1e-12`, residuo final y `e∈[0,1)`; fuera → no dibujar ese satélite.
11. `i≈0`: RAAN degenera, pero la matriz de rotación desktop sigue siendo finita (`sin i=0`, `cos i=1`): no dividir por `sin i`. `i≈180` (retrógrado) tampoco divide. Los ángulos se normalizan con `fmod` a `[0,360)` sin asumir `i<90`.
12. Polo en `ecefToGeodetic`: `p=√(x²+y²)=0` exacto o `cos(lat)≈0` disparan la altitud de Hirvonen. Replicar la guarda de polo y rechazar lat/lon/alt no finitos antes de emitir vértices.
13. Unidades de movimiento medio: TLE da rev/día; `n` en rad/s exige ×2π/86400. Confundir rev/día con rev/min o rad/min desploma `a` por factores 24/60: el rango ISS-like (§2) lo detecta al instante.

### Estado GL y formato

14. Seguir el patrón endurecido en `435a22c` (`HfTraceRenderer.captureState/restoreState`): capturar y restaurar `BLEND`(+factores/ecuación), `DEPTH_TEST`, `DEPTH_MASK`, `DEPTH_FUNC`, `PROGRAM`, `VAO`, `ARRAY_BUFFER`; **no** el reset ciego anterior (`depthMask(true)`, `disable(BLEND)`, `useProgram(0)`). Incluir `glBlendEquation(GL_FUNC_ADD)` si se usa aditivo `ONE,ONE`.
15. `DEPTH_TEST=ON`, `DEPTH_MASK=OFF`: LEO a ~1.06 `R_E` debe ocultarse tras el globo (depth del Earth ya escrito); F3–F6a no escriben depth, así que F6b tampoco contendrá/ocultará por depth a nadie: el orden de dibujo manda. Punto billboard en espacio de recorte (desktop) vs `gl_PointSize`: preferir billboard; si se usa `GL_POINTS`, verificar tamaño real en el GLES del dispositivo (no medido aquí).
16. No repetir huecos de F3–F6a: checks `program==0`/`vao==0`/`vertexBuffer==0`, locations `-1` de atributos/uniforms, `count%2` en `GL_LINES`, finitud de `mvp`/`opacity`. Sin datos válidos: no tocar GL (ni `glBufferData` con vacío).
17. Lifecycle: `release()` en recreación de superficie (patrón `onSurfaceCreated`: release + init) y `dispose` al desmontar; handles de contexto perdido no se reutilizan. Snapshot vacío/inválido → cero vértices, nunca la malla anterior.

### Parseo y merge

18. Formato estricto o descarte silencioso por satélite: 69 columnas, checksum, NORAD coincidente, campos de ancho fijo, época partida `YY+DDD.frac`, excentricidad implícita. Un parseo fallido no debe contaminar `out` ni el cache (desktop test 19–21). Ojo al bug del stub concurrente al avanzar de índice entre triples.
19. Dedup por NORAD ganando epoch más nuevo (empate: primero), orden determinista; una línea corrupta no invalida el catálogo (desktop CSV/catalogo). Si se usa CSV en vez de TLE 3-line en Android, parsear **por cabecera**, nunca por posición.

## (2) Invariantes sin GPU (valores calculados, TLE ISS real del test desktop)

Fuente del caso: TLE ISS `25544`, `i=51.6336°`, `e=0.0006932`, `mm=15.49065369 rev/día` (`test_orbit_prop.cpp`). Cifras recalculadas con las fórmulas desktop (`mu`, `a=cubert(mu/n²)`, Kepler); deben reproducirse en el puerto Kotlin/JVM, no copiarse.

1. **Semieje y radio ISS-like:** `a = 6797.60 km`; altitud media sobre WGS84 `419.46 km`; `|r|` en una revolución ∈ `[6792.88, 6802.31] km` = `[1.0662, 1.0677] R_E(6371)`. Invariante de aceptación: todo LEO tipo ISS cae en `r ∈ [6600, 7200] km`; fuera de ahí hay un error de unidades o de parseo.
2. **Periodo desde mean motion:** `T = 1440/mm = 92.959 min`. Con corrección J2 de `Mdot`, el periodo efectivo es `92.949 min` (Δ≈0,01 %): el test desktop compara `|r|` a 0 s y a 1 periodo de mean-motion con tolerancia 1 %, no igualdad exacta.
3. **Simetría temporal del radio:** `|r(t+T_Mdot)| = |r(t)|` para todo `t` (el radio depende solo de `M,e,a`); barrido de Kepler sobre `M∈[0,2π)` finito en el 100 % de muestras y `rmin/rmax` como en (1).
4. **Rotación GMST ortogonal:** `|rECEF| = |rTEME|` siempre (rotación pura sobre z). Además: `gmst=0` → identidad; `gmst=π/2` → `(1,0,0)→(0,-1,0)`. GMST en J2000 (`utc=946728000`) = `280.46061837° ±1e-3`.
5. **Simetría/reversibilidad de marco:** `ecefToGeodetic` ∘ escena debe dar `lat∈[-90,90]`, `lon∈[-180,180)` y altitud finita para toda la órbita ISS; polo exacto → lat ±90 sin NaN. Determinismo: mismo `(el,utc)` → mismo `rKm` bit a bit entre llamadas (sin estado oculto ni reloj interno en el propagador puro).
6. **Finitud total:** para `e∈[0,0.7]` (incl. `e=0.7,M=1` convergente con residuo `<1e-9`), `i∈{0, 51.6336, 90, 180}`, `mm∈(0,20]`, todo `rKm/lat/lon/alt` y todo vértice emitido son finitos; `e≥1`, `mm≤0`, `utc` no finito, checksum roto o longitud ≠69 → rechazo sin emitir nada.
7. **GEO-like de control:** `mm=1.0027` → `a=42165.23 km`, altitud media `35787 km`, `T=1436.12 min`. Es el detector visual de la trampa GMST: sin rotación sideral correcta, el punto GEO no queda fijo sobre el globo.

## (3) Checklist exacto de aceptación F6b

### Pure (JVM, sin GL, sin red)

1. [ ] `parseTle`: ISS real parsea (época, `i`, `mm`, `e` implícita a 1e-9/1e-6); corrupto → `false` sin tocar `out`; checksum roto → descarte; longitud/prefijo/NORAD cruzado incorrectos → descarte.
2. [ ] `semiMajorAxisKm`/`orbitalPeriodMin`/`meanAltitudeKm` contra §2 (ISS y GEO-like) con tolerancias declaradas.
3. [ ] `propagateTeme`: `|r|` en rango ISS `[6600,7200]` km durante una revolución completa; `|r(t+T)|` vs `|r(t)|` <1 % con `T=1440/mm`.
4. [ ] `gmstRad`: J2000 = `280.46061837°±1e-3`; finita y en `[0,2π)` para utc válido; no finita → 0 declarado sin NaN.
5. [ ] `temeToEcef`: identidad a `gmst=0`; `(1,0,0)→(0,-1,0)` a `π/2`; `|r|` invariante; signo verificado contra un caso con lon conocida.
6. [ ] `solveKepler`: `e=0.7,M=1` residual `<1e-9`; `e=0` exacto; `e≥1`/`M` no finita → `false`.
7. [ ] Singularidades: `e=0`, `i=0`, `i=180`, polo ECEF y `mm` en bordes `(0,20]` sin NaN/Inf; finitud total en barrido.
8. [ ] Caducidad: epoch futuro y ancestral rechazados/marcados; edad de cache y edad de elemento evaluadas por separado; fallback con techo (no `Cached(stale)` infinito).
9. [ ] Cache: nunca se guarda vacío; lo guardado se revalida al cargar; corrupto → `null` sin crash.

### Adapter / red / threading

10. [ ] Solo IO: HTTP tras `withContext(IO)` y cache/parseo fuera de main y del hilo GL; medido o al menos por diseño (`HudStore` scope IO o `withContext` interno).
11. [ ] Degradación honesta: sin datos → `Cached(stale)` acotada o `Failed`, nunca satélites inventados; `source` y `fetchedAtMs` propagados a UI.
12. [ ] Parseo de triples sin perder nombres ni consumir líneas ajenas (test con catálogo de 3 satélites, 1 corrupto → 2 válidos).

### Renderer GLES reproducible

13. [ ] Un solo camino de marco declarado: ECEF-CPU+`mvp` **o** TEME+GMST shader+`viewProjection`; test visual GEO fijo sobre el globo.
14. [ ] Formato declarado (billboards `GL_TRIANGLES` o `GL_POINTS`/`GL_LINES` anillos), stride/offsets verificados; `program/vao/vertexBuffer/locations` chequeados; sin datos no se toca GL.
15. [ ] Estado restaurado con captura previa (patrón `435a22c`): blend+ecuación, depth test/mask/func, `PROGRAM`, `VAO`, `ARRAY_BUFFER` idénticos a la salida.
16. [ ] `DEPTH_TEST=ON`/`DEPTH_MASK=OFF`; LEO oculto tras el globo; orden tras F6a y antes de atmósfera; GEO a ~6,6 `R_E` visible sin tapar por el globo.
17. [ ] Lifecycle: recreación de superficie libera y reinicializa handles; snapshot inválido → cero vértices.

### Build y evidencia

18. [ ] `.\gradlew.bat assembleDebug` con `JAVA_HOME`/`ANDROID_HOME` en snapshot **estable** (sin el `TleAdapter` concurrente a medias), `BUILD SUCCESSFUL`.
19. [ ] Tests JVM del puerto ejecutados y citados con `tests/failures/errors`; sin `PASS` de render/físico sin captura GPU reproducible.

## HIPOTESIS

- Si el puerto Kotlin replica `OrbitProp` línea a línea, los invariantes §2 se cumplirán igual que en desktop; no verificado aún porque `SatelliteGeometry` no existe en este snapshot.
- El coste de propagar el grupo visual completo a 20 Hz en IO/Default será aceptable; no medido (NO MEDIBLE abajo).
- `HudStore` como sede natural del nuevo adapter encaja con el patrón F3–F6a; el stub concurrente quedó fuera de ese grafo al momento de la lectura.

## NO VERIFICADO

- Todo renderer Android F6b en runtime: el corte concurrente (`SatelliteGeometry`/`SatellitesRenderer`/ganchos en `GlobeRenderer`) no compila todavía (§Build) y no se ha localizado wiring de producción/HUD en este snapshot; sin verificación GPU posible.
- `assembleDebug` en limpio con F6b completo; cualquier test JVM F6b; render, screenshots, `glGetError`, restauración runtime y regresión F3–F6a con la capa encendida.
- Contenido real de red (CelesTrak) y comportamiento con reloj de dispositivo desplazado.

## NO MEDIBLE

- Precisión física frente a SGP4 real (el modelo desktop es visual-grade por declaración): no hay verdad de referencia medida en esta verificación.
- Frame-time, coste de propagación por frame, memoria de buffers para el catálogo completo y consumo de red: sin ejecutar.

## Build evidence (snapshot 435a22c + stub concurrente)

Comando (worktree F6b; `JAVA_HOME` + `ANDROID_HOME`):

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'; $env:ANDROID_HOME='C:\Users\unknown\AppData\Local\Android\Sdk'; .\gradlew.bat assembleDebug --console=plain
```

- Resultado observado (dos corridas en este snapshot móvil): **`BUILD FAILED`** en `:app:compileDebugKotlin`. Primera: `TleAdapter.kt` concurrente referenciando `SatelliteGeometry` aún inexistente. Segunda, ya aterrizados `SatelliteGeometry.kt`/`SatellitesRenderer.kt`: errores propios del corte — `fmod` no existe en `kotlin.math` (usar `%`), `compareTo` sin modificador `operator` en `SatelliteGeometry.kt:359,363`, y en `TleAdapter.kt` `ListSerializer` no resuelto más `loadCached` no suspend llamando al `cache.load()` suspend. No es un fallo de esta verificación: es el estado a medias de la sesión que implementa F6b. Re-ejecutar cuando el corte compile.
- Desktop (binarios ya construidos, no recompilados aquí): `test_orbit_prop` es la fuente de los invariantes ISS/GEO citados; `test_tle_csv/merge/orchestration/group_panel` cubren parseo por cabecera, dedup por NORAD y gate de red/cache.

**Recomendación:** no dar F6b por verificado. Primero que aterrice `SatelliteGeometry` + renderer siguiendo el patrón restaurado de `435a22c`, con el checklist de arriba; repetir build y tests en snapshot limpio.
