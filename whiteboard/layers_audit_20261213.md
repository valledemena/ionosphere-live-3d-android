# F8 Auditoría de visibilidad de capas Android (2026-12-13)

**Síntomas reportados en móvil:** aurora, viento solar («se ven rayas pero sin animación»), ruta HF, satélites y grade sin efecto visible. **Resultado: 1 ROMPE confirmado (grade tras recrear superficie), 2 ROMPE probables por diseño de datos, resto POCO VISIBLE o NECESITA DATO/RED; sin `PASS`.** Solo lectura de código; sin móvil ni emulador en esta tarea.

Categorías: `CONFIRMADO`, `HIPOTESIS`, `NO VERIFICADO`, `NO MEDIBLE`. Veredictos por capa: **ROME** = bug demostrable en código, **POCO VISIBLE** = parámetros/diseño tenue, **NECESITA DATO/RED** = precondición de datos no cumplida.

## Alcance

- Worktree `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`, rama `feat/parity-desktop`, `HEAD 7da4f23` (fix de revisión: contrato único de viento usable, grade con aspecto/escala desktop, limpieza GL). Árbol con solo whiteboards concurrentes sin trackear al empezar.
- Leído: `gl/GlobeRenderer.kt` (guards `draw*` líneas 667–763 y setters 1119–1364), `gl/{Aurora,Magnetosphere,SolarWind,HfTrace,Satellites,WsprArcs}Renderer.kt`, `gl/GradePass.kt` + `gl/PostProcessChain.kt`, `ui/GlobeScreen.kt` (bucles de datos), `ui/hud/HudStore.kt`, `data/DataTtl.kt`, geometrías puras citadas.
- Único output: este fichero, UTF-8 sin BOM. Build al final (§Build).

## Tabla por capa

| Capa | Precondiciones exactas EN CADENA | Veredicto | Evidencia (fichero:línea) | Fix propuesto |
|---|---|---|---|---|
| Aurora F3 | `aurora3dEnabled` (HudStore→GlobeScreen→`setShowAurora`) **Y** `auroraValues!=null` **Y** celdas `p>8` con aristas entre activas. Datos: bucle 2 s lee `hudStore.aurora()` (`Live/Cached` con celdas); sin eso publica `null`. | **NECESITA DATO/RED** (y POCO VISIBLE con Kp bajo) | `GlobeRenderer.kt:667-671`; `GlobeScreen.kt:381-397`; `AuroraAdapter.kt:17,76` (`MIN_P=8`), `AuroraGeometry.kt:43,112,130` (umbral estricto, 0 segmentos → vacío) | Ninguno de código: en Kp bajo no hay óvalo que dibujar. Para diagnóstico: log/contador de celdas activas y segmentos cuando el toggle está ON. |
| Magnetosfera F4 | `magnetosphere3dEnabled` **Y** `bzNT`+`dpNPa` finitos. Datos: bucle 2 s calcula `dp=1,6726e-6·n·v²` desde `wind` (gate `speed>0, density>=0`) y publica `NaN` si no. | **NECESITA DATO/RED** | `GlobeRenderer.kt:683-688`; `GlobeScreen.kt:360-378` | Ninguno: sin viento válido no hay forma que dibujar sin inventar. |
| Viento solar F5 | `solarWind3dEnabled` **Y** `speed/density/bz` finitos (gate en GlobeScreen además exige `speed>0, density>=0`). Renderer reconstruye flechas+espiral **idénticas cada frame** desde los params: sin uniforme de tiempo. | **POCO VISIBLE (por diseño estático)** — «rayas sin animación» es el comportamiento actual, no un fallo de datos | `GlobeRenderer.kt:698-704`; `GlobeScreen.kt:335-356`; `SolarWindRenderer.kt:79-95` (`buildArrows+buildParkerSpiral` por draw, sin `uTime`) | Animar de verdad (desplazar flechas con tiempo en geometría/shader) o declarar el snapshot estático en UI. Hasta entonces: no es bug de datos. |
| Ruta HF F6a | `hfTrace3dEnabled` **Y** `hfTraceValid` (solo TX/RX finitos) **Y** renderer: `finite(params)`, `distKm>=1`, `nHops>0`, geometría ≥6 floats. Cadena de datos: `displayData` (foF2 Live/Cached muestreado a época) → filtrar **≥2 estaciones** `!stale && foF2>0 && hmF2>0` → TX/RX → promediar fo/hm, freq fija 14 MHz. | **NECESITA DATO/RED** (precondición más larga de todas) | `GlobeRenderer.kt:715-737,1251+`; `GlobeScreen.kt:311-331` (si `<2`, publica NaN); `HfTraceRenderer.kt:86-124` | Diagnóstico: mostrar en HUD por qué no hay ruta (n estaciones utilizables). Código correcto si el dato no llega. |
| Satélites F6b | `satellites3dEnabled` **Y** `satelliteStates` no vacía (vacía → renderer devuelve por `count<1`). Datos: bucle **cada 10 s** propaga TLEs (`Live/Cached`) a `nowMs`; entre ticks las posiciones quedan **congeladas** (renderer no propaga por frame, solo reconstruye si cambia la lista). `GL_POINTS` con `gl_PointSize=4` fijo, sin escala por densidad ni por el slider de estaciones (que solo afecta a estaciones). Tope 512. | **POCO VISIBLE + NECESITA DATO** (no ROMPE: con TLEs y toggle ON dibuja, pero puntos de 4 px y posiciones a saltos de 10 s) | `GlobeRenderer.kt:746-750,233-234`; `GlobeScreen.kt:288-306` (delay 10 000 ms); `SatellitesRenderer.kt:77-115` (`gl_PointSize=uPointSize`, `count<1`); `SatelliteGeometry.kt:217-218` (cap 512) | Propagar por frame (o cada ~1 s) en el renderer con `nowMs`; escalar punto por densidad/tamaño de superficie; subir cap o muestreo por stride declarado. |
| Arcos WSPR F6c | `wsprArcs3dEnabled` **Y** spots no vacíos tras TTL (edad ≤600 s en geometría) **Y** alfa por edad (`0,80·clamp(1-age/TTL,0,12,1)` pre-multiplicado). Datos: bucle 10 s desde `hudStore.wspr()`. | **NECESITA DATO/RED** (no reportada por el usuario; cadena correcta) | `GlobeRenderer.kt:759-763`; `GlobeScreen.kt:269-285`; `WsprArcGeometry.kt:186-217` | Ninguno de visibilidad; diagnóstico de nº de spots como en HF. |
| Grade F7 | `gradeEnabled` **Y** sliders `>0` (vignette/grain/CA por defecto **0** = identidad por diseño) **Y** `postChain` vivo. El estado (enabled+valores) vive **solo dentro** de `PostProcessChain`: `GlobeRenderer` no guarda espejo. Al recrear superficie se crea cadena nueva con `gradeEnabled=false` y valores 0, y el efecto de `GlobeScreen` (claves `view,gradeEnabled,sliders`) **no se re-ejecuta** → grade desaparece en silencio tras rotar/redimensionar aunque el switch siga ON. Además `setGradeTime` no pide frame (`GlobeRenderer.kt:1362-1364`): el grano solo anima si otra cosa pide frames (en `WHEN_DIRTY` queda quieto). | **ROME (tras recrear superficie) + POCO VISIBLE (sliders a 0 por defecto)** | `GlobeRenderer.kt:1350-1364` (solo forward); `GlobeScreen.kt:257-267` (efecto con delay 66 ms sin requestFrame en el setter de tiempo); `PostProcessChain.kt:74` (default false en cada instancia) | Guardar espejo `gradeEnabled`/valores en `GlobeRenderer` y reaplicarlo al crear la cadena en `onSurfaceChanged`; `setGradeTime` debe llamar `requestFrame()`. |

## Lectura por síntoma (CONFIRMADO salvo donde se marca)

### Aurora — NECESITA DATO/RED

La cadena es correcta y exigente: sin outcome aurora utilizable en ≤5 min (TTL `AURORA_MS`), `auroraValues` es `null` y no se toca GL. Incluso con dato, la geometría exige `p>8` en celdas **y** aristas entre activas (`AuroraGeometry.kt:112,130`): con actividad baja no hay segmentos. No hay bug de cableado demostrable: flag, bucle de 2 s, setter con publicación segura y renderer con guards están alineados. `HIPOTESIS` menor: la convención de ejes de `AuroraGeometry.writeVertex` (x=cos·cos) difiere en signo de x de `HfTraceGeometry.emitSegment` (x=-cos·cos); si la textura del globo sigue la segunda, la aurora saldría rotada 180° en longitud — el plan de paridad registra verificación en emulador con dato real (12 586 px verdes), así que se da por `NO VERIFICADO` en esta auditoría sin dispositivo, no por bug.

### Viento solar — POCO VISIBLE (estático por construcción)

«Se ven rayas pero sin animación» es exactamente lo que el código produce: cada frame el renderer reconstruye las mismas flechas + espiral desde los mismos parámetros (`SolarWindRenderer.kt:94-95`), sin tiempo en shader ni desplazamiento. Los parámetros se refrescan cada 2 s, así que solo cambia algo si cambia el viento. Si el usuario esperaba flujo animado (como el río de partículas desktop), es una carencia de feature, no un fallo de datos: con `speed/density/bz` finitos y válidos las rayas aparecen (confirmado por el propio reporte).

### Ruta HF — NECESITA DATO/RED (precondición más frágil)

Es la cadena más larga: hacen falta ≥2 estaciones **frescas y no stale** con `foF2>0` y `hmF2>0` en el payload muestreado a época (`GlobeScreen.kt:313-315`). La ionosonda depende de LGDC/kc2g con TTL 10 min y failover; con red mala, cache vencida o estaciones kc2g sin `hmF2`, `withData<2` y se publican NaN: no se dibuja nada (correcto, sin inventar). Bug menor asociado (ya señalado en F6a): si `rx` resulta `null` con ≥2 estaciones (códigos duplicados), el efecto retorna **sin resetear** los parámetros anteriores — la ruta vieja puede sobrevivir a un cambio de datos. Fix: publicar NaN también en esa salida.

### Satélites — POCO VISIBLE + NECESITA DATO

Con TLE válidos y toggle ON dibuja. Dos factores de visibilidad: tamaño de punto fijo de 4 px device-independent (en un móvil de alta densidad son ~1 mm en pantalla, sobre un globo que ocupa media pantalla: apenas visibles), y posiciones congeladas a refrescos de 10 s (un LEO se mueve ~75 km entre updates: se ve a saltos, si se ve). Sin datos TLE (primer fetch de 6 h, red caída, cache ausente) la lista queda vacía y no se dibuja nada. No hay ROMPE de cableado: el renderer cachea por identidad de lista y el bucle crea lista nueva cada 10 s.

### Grade — ROMPE tras recrear superficie (CONFIRMADO en código)

Cadena rota demostrable: el estado del grade vive solo en la instancia `PostProcessChain`; `GlobeRenderer.setGrade*` solo reenvía (`:1350-1364`, sin campo espejo); `onSurfaceChanged` **releasea y recrea** la cadena (defaults: `gradeEnabled=false`, valores 0); el `LaunchedEffect` de `GlobeScreen` tiene por claves `(view, gradeEnabled, sliders)`, que no cambian al recrear la superficie → nunca re-aplica. Resultado: rotar o redimensionar apaga el grade en silencio con el switch en ON. Aparte, con sliders a 0 el efecto es identidad **por diseño** (correcto pero indistinguible de «roto» para el usuario), y el grano no anima en reposo porque `setGradeTime` no pide frame. Fix: espejo en `GlobeRenderer` + reaplicación al crear la cadena + `requestFrame()` en `setGradeTime`.

### Magnetosfera y WSPR (no reportadas; cadena sana)

Magnetosfera exige `bz/dp` finitos del mismo viento que F5 (bucles paralelos de 2 s con gates casi idénticos): mismo diagnóstico que viento. WSPR exige spots frescos ≤10 min; la geometría descarta caducados y aplica alfa por edad: sin spots, nada (correcto).

## Checklist de comprobación en dispositivo (adb)

> No ejecutado en esta tarea (sin móvil/emulador por reglas). Ejecutar con la app instalada y el HUD abierto; cada paso anota qué confirma.

```powershell
adb devices
adb shell dumpsys window windows | Select-String -Pattern 'mCurrentFocus'
# 1) Logs de capas (tags reales en código) y errores de shader/FBO:
adb logcat -c
adb logcat -s AuroraRenderer MagnetosphereRenderer SolarWindRenderer HfTraceRenderer SatellitesRenderer WsprArcsRenderer GlobeRenderer OffscreenSurface GlobeShader
```

Por capa, en este orden:

1. **Aurora:** activar toggle aurora; esperar ≥10 s (bucle 2 s + fetch). Si no se ve: comprobar en HUD sección foF2 si hay datos (si KP/foF2 están vacíos, es RED/dato, no la capa). Anotar si Kp>0 en pantalla: con Kp bajo es esperable vacío. Repetir con la aurora visible y girar el globo: comprobar que el óvalo queda sobre el terminador correcto (detecta un posible espejo de longitud).
2. **Viento:** toggle viento ON; deben verse flechas a 12–18 `R_E`. Dejar 30 s quieto: **no debe animar** (esperado por código). Si no se ven ni las rayas: revisar `SolarWindRenderer`/errores de log anteriores; sospecha principal = `wind.speed<=0` por dato ausente (SpaceWeather en `Failed`).
3. **HF:** toggle ruta HF ON; exige ver estaciones en el globo (puntos) y sección foF2 con valores. Sin ≥2 estaciones utilizables no hay ruta: es el criterio, no un bug. Si hay estaciones y aun así no hay arco, capturar logcat de `HfTraceRenderer`.
4. **Satélites:** toggle sats ON; esperar al primer fetch TLE (puede tardar; caché 6 h tras la primera). Acercar (pinza) a un LEO: puntos de 4 px pueden requerir zoom. Observar 30 s: deben saltar cada ~10 s (esperado), no fluir.
5. **Grade:** poner sliders a tope (vignette/grain/CA), toggle ON: debe oscurecer bordes. **Rotar el dispositivo** (recrear superficie): si el efecto desaparece con el switch en ON → reproduce el ROMPE confirmado en código. Girar el globo no debe cambiar el grano si está quieto (esperado: sin frames pedidos, grano fijo).
6. **Global:** con todas las capas ON, alternar cada toggle y anotar cambios en logcat (`adb logcat -d | Select-String -Pattern 'fallo|incompleto|error'`). Un `FBO incompleto` en `OffscreenSurface` deja la cadena caída sin post: la escena se vería «directa» (sin bloom/ACES/grade).

## HIPOTESIS

- La aurora invisible del usuario es por dato (Ovation vacío/bajo o fetch fallido en ese momento), no por cableado: la cadena revisada es coherente extremo a extremo.
- Los puntos de satélites existen pero a 4 px se pierden en la densidad real del panel; con zoom deberían aparecer como puntos cian/ámbar/magenta.
- El grade «sin efecto» del usuario combina sliders a 0 (identidad por diseño) con la pérdida tras recrear superficie si rotó el móvil.

## NO VERIFICADO

- Cualquier píxel real en dispositivo (prohibido por la tarea): brillo efectivo de cada capa, espejos de longitud (aurora), tamaño percibido de puntos y grano en reposo.
- Que el fetch de cada fuente respondió bien en el móvil del usuario en ese momento (red, permisos, DNS).
- Comportamiento tras recrear superficie en el dispositivo concreto (el ROMPE de grade es por lectura de código; su reproducción en mano queda en el checklist).

## NO MEDIBLE

- Cuánto contribuye cada factor (x) a la invisibilidad percibida sin captura de pantalla ni logcat del momento del reporte.
- Frame-time con todas las capas ON en el dispositivo del usuario.

## Build evidence

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'; $env:ANDROID_HOME='C:\Users\unknown\AppData\Local\Android\Sdk'; .\gradlew.bat assembleDebug --console=plain
```

- Resultado: **BUILD SUCCESSFUL in 39s** (37 tareas, `UP-TO-DATE`) sobre `HEAD 7da4f23`. El árbol no se modifica aparte de este informe: `git status` muestra solo whiteboards concurrentes preexistentes y este fichero nuevo.

**Resumen de veredictos:** aurora = NECESITA DATO/RED · viento = POCO VISIBLE (estático por diseño) · HF = NECESITA DATO/RED · satélites = POCO VISIBLE + NECESITA DATO · WSPR/magnetosfera = NECESITA DATO/RED · grade = ROMPE tras recrear superficie (+ identidad si sliders a 0). Sin `PASS`.
