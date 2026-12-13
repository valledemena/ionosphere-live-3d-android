# Comparación de capa de datos y honestidad: Android vs Desktop (2026-12-13)

**Sin `PASS` global. P0=0, P1=4.** Comparación de solo lectura: desktop desde `origin/master` (no el árbol sucio), Android en `feat/parity-desktop` `HEAD dbaaeb6`.

Clasificación por fuente: **PARIDAD**, **DIVERGENCIA DECLARADA** (documentada en código), **DIVERGENCIA NO DECLARADA**, **HUECO** (desktop sí, Android no), **SOLO-ANDROID**. Evidencia: `CONFIRMADO` (leído en ambos), `HIPOTESIS`, `NO VERIFICADO`, `NO MEDIBLE`.

## Arquitecturas (CONFIRMADO)

| | Desktop (`origin/master`) | Android |
|---|---|---|
| Orquestación | Worker en `App.cpp` por adapter (hilo propio, `fetchAsync`, gate de un vuelo, cancelación al destruir) | `HudStore` con slots por sección y TTL (`DataTtl` single-source), scope `CoroutineScope(Dispatchers.IO)` desde `MainActivity`; **más** bucles propios en `GlobeScreen` para alimentar capas 3D a 2–10 s |
| Cuota/backoff | `FetchGate` puro (solo CelesTrak): TTL vivo 6 h, fallback máx. 72 h, bloqueo 2 h persistido tras no‑200, backoff 5→60 min en transporte, jitter anclado al vencimiento | No existe puerta equivalente: cada adapter reintenta a su TTL de slot; sin bloqueo, sin backoff persistido, sin respeto a `Retry-After` |
| Cache | Binaria por dominio (`TecCache` frames `TCC1` cap 432/72 h, `Kc2gCache` frames `KCC1`, `IrtamCache` GIF+sidecar con edad del servidor) + texto (`voyager.txt`) + JPG/sidecars | `NetCache` JSON único (`FileNetCache`: envelope con `fetchedAtMs` + payload) para casi todo; SDO guarda JPG+`.utc` propios |
| Honestidad | `simulated_` + badges en `ProviderStatus` (`App.cpp`: wind/aurora/radio/xray con `simulated`); snapshots con `valid/note/fromCache` | **Nunca simula:** ausencias → `0,0` + `source="unavailable"` por bloque, o `Outcome.Failed`. La edad la marca `AgeLabel` en HUD (`live Ns / cache +Nm (stale) / unavailable`), pero las capas 3D no llevan marca stale propia |
| `Outcome` | Snapshot propio por adapter (`valid`, `note`, `timeUtc`, flags) | Sealed común `Live/Cached(stale)/Failed` con `source` y `fetchedAtMs` |

## Tabla por fuente

| Fuente | Desktop | Android: TTL/cache/degradación | Clase | Sev. |
|---|---|---|---|---|
| TEC (mapas GloTec/ESA) | `GloTecAdapter`+backfill, `TecCache` (432 frames/72 h), `EsaAdapter` TEC | Sin mapas TEC por fuente: volumen desde estaciones ionosonda (`buildVolumeFromStations`). TTL slot foF2 10 min | **HUECO** (fuente) con modelo SOLO-ANDROID derivado | P2 |
| GIRO (ionosondas) | `GiroAdapter` FastChar/scaled.php por estación con historia (foF1, foEs, fxI…) + `Kc2gAdapter`+`Kc2gCache` binario | `IonosondeAdapter`: catálogo LGDC DIDBase + getbest foF2 (5 core + 3 anclas con extras), failover kc2g `stations.json` solo si LGDC queda vacío; cache JSON, anti-herd 5 min, `stale` por estación (>6 h en kc2g) | **DIVERGENCIA DECLARADA** (fuente primaria distinta, precedencia live>kc2g>cache declarada en KDoc) | P3 |
| Viento solar | `SolarWindAdapter`: DSCOVR RT‑SW; **sin red → snapshot simulado** (`fillSimulated`, `simulated_=true`) marcado en badges | Dentro de `SpaceWeatherAdapter`: filas ausentes → `0,0` con `source="unavailable"` por bloque; consumidores 3D gatean `speed>0` pero la densidad ausente (`0,0`) pasa el gate `density>=0` (dp=0 para magnetosfera) | **DIVERGENCIA DECLARADA** (Android nunca simula; desktop sí, marcado) con matiz P2 (**A2‑3**) | P2 |
| Aurora | `AuroraAdapter` Ovation con `isSimulated()` en badges (`App.cpp:539`) | `AuroraAdapter` Ovation: cache JSON TTL 5 min, `Cached(stale)` honesto, sin simulado jamás | **PARIDAD** funcional; divergencia menor de simulado (declarada por ausencia en Android) | P3 |
| Índices (Kp/F10.7/Ap/SSN) | `SolarIndicesAdapter`: mock **por campo** si falla red (`simulated` solo si fallan todos) + errores por campo | Kp y F10.7 dentro de `SpaceWeatherData` (0,0+`unavailable` por bloque); **Ap y SSN no existen en el modelo** | PARIDAD Kp/F10.7 · **HUECO** Ap/SSN | P2 |
| X-ray GOES | `XrayAdapter`: mock «B1 quieto» sin red, `isSimulated()` | Flux en `SpaceWeatherData.xray`: sin filas → `now=0,0`, clase `"--"`, sin mock | **DIVERGENCIA DECLARADA** (Android honesto‑vacío vs desktop mock marcado) | P3 |
| TLE / satélites | `TleAdapter` multi-grupo + SatNOGS, `FetchGate` completo (6 h/72 h/bloqueo 2 h/jitter/backoff) | `TleAdapter`: grupo visual CelesTrak, TTL 6 h, cache JSON con **techo 7 días** (corregido tras revisión), sin gate de cuota ni SatNOGS ni grupos | PARIDAD de datos · **DIVERGENCIA NO DECLARADA** en política de red (cap 7 d vs 72 h desktop sin documentar la diferencia) | P2 |
| WSPR | `WsprAdapter`: HTML olddb, TTL spot 10 min, cap 40, futuro ≤5 min fuera | `WsprAdapter`: mismo TTL/cap/filtros; cache JSON de spots | PARIDAD · **P1‑A2** (abajo) | P1 |
| Voyager | `VoyagerAdapter`: **POST** Horizons, cache texto 6 h, banda `(100,200)` AU, Friis/tiempo-luz declarados | `VoyagerAdapter`: **GET** por sonda (declarado en su KDoc: «Horizons acepta los mismos parámetros como query», **no verificado en vivo**), TTL 6 h, cache JSON; en producción se instancia **sin cache** | **DIVERGENCIA NO DECLARADA** (GET vs POST sin evidencia) + wiring | P1 (ver P1‑2) |
| SDO (imagen) | `SdoImageAdapter`: HMIIF + AIA‑304 512 px, decode en worker, gate visible, cache disco 15 min/producto | `SdoImageAdapter` Android: solo AIA‑304 512, JPG+sidecar `.utc`, TTL 15 min, decode en `Dispatchers.IO`, OkHttp directo (bytes no caben en `HttpClient` String) | PARIDAD parcial · **HUECO** HMIIF | P2 |
| (SolImage LASCO/D‑RAP) | `SolImageAdapter`: LASCO C2 1024 + D‑RAP, decode en worker, cache con cabecera/epoch acotada | No existe: el panel Android monta SDO | **HUECO** | P1 (con P1‑3 global) |
| Dst | Kyoto vía `SolarIndicesAdapter`/propio en desktop | `DstAdapter` Kyoto realtime, TTL 15 min, degrada `Cached/Failed`; **cachea también el payload `unavailable`** (HTTP 404/503 → `Live("unavailable")` cacheado) | PARIDAD con matiz P2: la cache de «nada» se sirve como `Cached` fresco hasta el TTL (fuente honesta, pero slot detenido) | P2 |
| Ebro (EB040 SAO/FTP) | `EbroAdapter`: FTP directo SAO4 cada 5 min, invariante MUF verificado | Sin adapter: EB040 llega por LGDC/kc2g genérico si está en catálogo | **HUECO** | P2 |
| DIAS (Ionostream) | `DiasAdapter`: JSON NOA, filtro `station` ignorado por el servidor (se filtra en cliente), complemento europeo | Sin adapter | **HUECO** | P2 |
| ESA (TEC) | `EsaAdapter.fetchTEC` + cache | Sin adapter (ver TEC) | **HUECO** | P2 |
| IRTAM | `IrtamCoeffAdapter`+`IrtamCache` (GIF+meta con edad de servidor)+`IrtamGridEval` (coeficientes IGRF) | Sin adapter ni evaluación | **HUECO** | P2 |
| AE (índice auroral) | `AeAdapter` Kyoto quicklook con walk-back por lag de publicación (~3 semanas) | Sin adapter ni campo AE en modelos | **HUECO** | P3 |
| CME/ENLIL, Storm NWS, Flares/RBE DONKI | `CmeAdapter`, `StormAdapter`, `FlareAdapter`, `RbeAdapter` (panel Geospace completo) | Sin adapters: el panel Android es resumen de slots existentes | **HUECO** | P1 (con P1‑3) |
| HF / radio (LUF/FOT/MUF) | `RadioPropagationAdapter`: deriva LUF/FOT/D‑RAP con **simulados** marcados (`App.cpp:570,583`) | `HfTraceGeometry` secante simplificada + viabilidad; en producción `lufMHz=0` fijo y foF2/hm uniformes promediados del par TX/RX | **DIVERGENCIA DECLARADA** (aproximaciones en KDoc de geometría y GlobeScreen) | P2 |
| TEC histórico/backfill | `GloTecBackfill`, `TecHistoryPlan` | Sin equivalente (volumen instantáneo desde estaciones) | **HUECO** | P3 |
| ProviderStatus badges | `ProviderStatus` con `simulated` por fuente en UI | Sin concepto `simulated`; la honestidad vive en `source`+`AgeLabel` del HUD | **SOLO-ANDROID** (modelo de honestidad distinto, no inferior en texto) | P3 |

## Casos clase A2: dato viejo o simulado presentado como fresco

**P1‑1 — WSPR: la edad se congela en cache (CONFIRMADO).** `WsprAdapter.kt:58` serializa cada spot con su `ageSec` calculado al parsear, y `:80` lo reconstruye tal cual al servir cache sin recalcular la edad respecto al `now` de lectura. Un spot cacheado hace horas vuelve con `ageSec` de minutos → alfa de arco fresco (la geometría no descarta por edad en ese camino, la descarta al parsear). El `Outcome.Cached(stale=true)` lo declara en el slot, pero la **capa 3D dibuja con el alfa congelado** como si el spot fuera reciente. Fix: al cargar cache, recalcular `ageSec = (now - (fetchedAtMs - ageSec*1000))/1000` y descartar `>TTL`, o no persistir `ageSec` (persistir `timeUtc`).

**P1‑2 — Voyager sin cache en producción (CONFIRMADO).** `GlobeScreen.kt:125` instancia `VoyagerAdapter(http = OkHttpHttpClient())` sin pasar `cache`: toda la lógica de TTL/cache 6 h del adapter es inalcanzable en la app; cada apertura del panel (o su fetch periódico) va a red, y sin red es `Failed` aunque ayer hubiera dato. Además el GET frente al POST desktop queda `NO VERIFICADO` en vivo.

**P1‑3 — Capas 3D consumen `Cached` sin marca visual (CONFIRMADO por lectura).** Los bucles de `GlobeScreen` aceptan `Outcome.Cached` **sin mirar `stale`** para viento, magnetosfera, aurora, TLE y WSPR (p.ej. `:339-341`, `:386-388`, `:292-294`): con la red caída, las capas siguen dibujando la última geometría/dato indefinidamente (salvo WSPR por TTL de spot y TLE por techo de 7 días). El HUD sí marca edad en texto (`AgeLabel`), pero el globo no distingue fresco de viejo. En desktop el equivalente existe (snapshot retenido) pero con flags `simulated`/notas en paneles. Fix: tinte/atenuación por edad en capa o corte blando por edad máxima por fuente, declarado.

**P1‑4 — FetchGate ausente en Android para CelesTrak (CONFIRMADO).** Sin bloqueo tras 301/403/404/429/5xx, sin backoff persistido y sin jitter: con el TTL de slot de 6 h el volumen es bajo, pero un 403 repetido se reintenta cada ciclo para siempre y la IP puede acabar bloqueada (la política que motivó `FetchGate` en desktop). La divergencia de techo (7 días Android vs 72 h desktop) tampoco está documentada en el adapter.

**P2‑A2 — Densidad 0,0 que pasa el gate (CONFIRMADO).** En magnetosfera, `density` ausente llega como `0,0` y el gate es `density < 0.0` (pasa): se calcula `dp=0` y la forma Shue se dibuja con presión cero recortada al suelo de la geometría, aunque el bloque `wind.source="unavailable"`. El viento solar sí se auto-protege (`speed<=0` → NaN), la magnetosfera no distingue «densidad medida 0» de «sin dato». Fix: el adapter debería propagar nulidad por subcampo o el gate exigir `density>0` cuando se pide dp.

**P2‑A2 — `Live("unavailable")` cacheado en Dst (CONFIRMADO).** `DstAdapter` guarda también el payload sin datos (rama 404/503 documentada en su KDoc): durante el TTL siguiente el slot lo sirve como `Cached` no-stale y no reintenta. La fuente dice «unavailable» (honesto), pero el slot queda detenido hasta el TTL DST completo sin necesidad.

## Hallazgos P0–P3 (resumen numerado)

- **P0: 0.**
- **P1‑1** WSPR cache congela `ageSec` → spots viejos con alfa fresco. `data/source/WsprAdapter.kt:58,80`.
- **P1‑2** Voyager sin cache en producción + GET no verificado contra el POST desktop. `GlobeScreen.kt:125`, `VoyagerAdapter.kt:33-36`.
- **P1‑3** Capas 3D dibujan `Cached(stale)` sin marca visual ni techo (salvo TLE 7 d y WSPR por spot). `GlobeScreen.kt:292-294,339-341,363-367,386-388`.
- **P1‑4** Sin `FetchGate`: ni bloqueo/backoff/jitter ni techo 72 h para CelesTrak en Android. `data/DataTtl.kt:10` + `TleAdapter.kt:18`.
- **P2** (6 líneas): densidad 0 que pasa el gate de magnetosfera; `unavailable` cacheado en Dst; Ap/SSN/AE ausentes; HMIIF y SolImage (LASCO/D-RAP) ausentes; divergencia de techo TLE 7 d vs 72 h sin documentar; sin backfill TEC ni caches binarios por dominio (sustituidos por JSON único, suficiente hoy, sin barrido histórico).
- **P3**: Ebro/DIAS/ESA/IRTAM/CME/storm/DONKI como huecos completos (sin presencia en Android, no como degradación); badges de simulado desktop sin equivalente (Android no simula: divergencia honesta a su favor en texto, inferior en visibilidad 3D).

## HIPOTESIS

- El GET de Horizons funciona igual que el POST (el adapter lo afirma), pero la paridad real de respuesta (bytes, errores) no se ha probado en esta tarea sin red.
- El volumen TEC derivado de estaciones cubre visualmente lo que GloTec da en desktop para el caso medio; no comparable numéricamente sin una captura de referencia.

## NO VERIFICADO

- Respuestas vivas de cada endpoint (formatos actuales de WSPRnet, Horizons, CelesTrak, NOAA, SDO) en la fecha de la comparación.
- Que el `simulated` desktop se traduzca siempre en marca visible al usuario final en todos los paneles (sí consta en `ProviderStatus`; la cobertura por panel no se ha auditado aquí).
- Disco/cache real en dispositivo (permisos, reciclado de `Bitmap` SDO, crecimiento del `FileNetCache`).

## NO MEDIBLE

- Volumen de red real por ciclo completo en ambas apps (depende de TTLs efectivos en uso, no solo declarados).
- «Exactitud» del TEC derivado de estaciones frente a GloTec/ESA sin verdad de referencia común.

## Build evidence

```powershell
cd C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'; $env:ANDROID_HOME='C:\Users\unknown\AppData\Local\Android\Sdk'; .\gradlew.bat assembleDebug --console=plain
```

- Resultado: **BUILD SUCCESSFUL in 4s** (37 tareas, `UP-TO-DATE`) sobre `HEAD dbaaeb6`. Evidencia de que el árbol Android comparado compila; la comparación desktop se hizo con `git show origin/master:<ruta>` sin tocar el árbol sucio de `C:\Users\unknown\Desktop\ionosphere-live-3d`.

**Veredicto:** núcleo de datos en paridad honesta (nunca simula; degrada marcado en HUD), con cuatro P1 reales: edad congelada en cache WSPR, Voyager sin cache en producción, capas 3D que dibujan stale sin marca, y ausencia de puerta de cuota CelesTrak. El resto son huecos declarables (fuentes enteras que Android aún no tiene) más que errores: TEC/GloTec, Ebro, DIAS, ESA, IRTAM, CME/NWS/DONKI y SolImage/LASCO.
