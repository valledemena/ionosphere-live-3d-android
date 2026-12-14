# F10 Backlog de portes desktop→Android: viabilidad y riesgos (2026-12-14)

**Resultado: de 28 candidatos restantes, 6 PORTABLE DIRECTO + 17 PORTABLE CON CAMBIOS + 1 NO PORTABLE + 2 NO APLICA + huecos de datos asociados; nada bloquea el backlog. Sin `PASS` global.** Análisis de solo lectura; sin cambios de código, emulador ni móvil.

Clasificación: `YA PORTADO` / `PORTABLE DIRECTO` / `PORTABLE CON CAMBIOS` / `NO PORTABLE` / `NO APLICA`. Valor: alto/medio/bajo. Esfuerzo: S (≤1 día), M (2–4 días), L (semana+), `CONFIRMADO` salvo marca contraria.

## Alcance

- Desktop: `origin/master` en `C:\Users\unknown\Desktop\ionosphere-live-3d` (inventario vía `git ls-tree`; lectura por `git show` de lo citado, árbol sucio intacto).
- Android: `feat/parity-desktop` en `HEAD 49e0750` (F9 HF completo ya commiteado), `gl/`, `core/`, `data/source/`, `data/model/`, `ui/hud/`.
- Ya portado (fuera del backlog, `CONFIRMADO` por commits F1–F9): estrellas, Luna, atmósfera, Tierra, slice/cortina, volumen, estaciones, aurora (óvalo), magnetosfera Shue+dipolo, viento (flechas+espiral 3D), HF F6a+F9, satélites, WSPR, bloom+ACES+god-rays, grade, y paneles Parker/Voyager/Geospace-resumen/SDO.

## Barrera técnica transversal (CONFIRMADO)

- **Sin compute en desktop:** `grep glDispatchCompute/local_size` sobre `origin/master` → nada. Nada que portar ahí.
- **Un geometry shader:** `shaders/fieldline.geom` (`layout(lines) in`, `triangle_strip` máx. 4) usado por `MagnetosphereLayer.cpp:258` para el funnel. GLES 3.x de móvil **no tiene geometry shaders** → reescritura a expansión CPU (válida: el dipolo Android ya va como `GL_LINES`).
- **Texturas 3D sí existen en GLES 3.0** (`sampler3D` en `composite.frag:16` LUT y `VolumeRenderer.cpp:24-25` densidad): la LUT 32³ es viable; el volumen Android ya las usa. Límite real: tamaño de textura 3D y memoria en GPUs móviles concretas (`NO VERIFICADO` por modelo).
- Todo shader desktop es `#version 400 core`: portar exige reescritura a `#version 300 es` (sin `layout(location=)` en móvil según driver, `gl_FragColor`→`out`, precisión explícita). Ninguno es «copiar y pegar»: «DIRECTO» abajo significa sin cambios de diseño, no de shader.
- Memoria/rendimiento: desktop asume FBOs extra sin coste (bloom mips, temporal, compFBO). En móvil cada FBO a resolución completa cuesta ancho de banda; los pases extra deben justificarse uno a uno (ver filas).

## Backlog por candidato

### Capas GL (`src/Ionosphere/*` sin equivalente Android)

| # | Candidato | Estado | Valor | Esfuerzo | Dependencias | Evidencia |
|---|---|---|---|---|---|---|
| 1 | AuroraCurtains (cortinas 100–250 km, 3 bandas, eje IGRF g1) | PORTABLE CON CAMBIOS | medio | M | `AuroraAdapter` ✅; eje dipolar: Android ya tiene IGRF‑14 g1 congelado en `MagnetosphereGeometry.kt:20,62` | Desktop `AuroraCurtains.h:6-19`; Android F3 óvalo sin cortinas (`AuroraGeometry.buildOval`) |
| 2 | SolarWindRiver (400 partículas, desvío Shue) | PORTABLE CON CAMBIOS | medio | M | Shue ✅ (`MagnetosphereGeometry`), viento vivo ✅; sim CPU barata (400 pts); cámara debe alejarse (18–28 `R_E`) | Desktop `SolarWindRiver.h:8-15`; Android F5 solo flechas estáticas |
| 3 | VanAllenBelts (2 tori, L por Kp) | PORTABLE DIRECTO | medio | S | Kp ✅ (`SpaceWeatherData.kp`); geometría pura, sin red | Desktop `VanAllenBelts.h:8-18` (ley pura testeada); sin equivalente Android |
| 4 | WestFordRing (4096 muestras LCG) | PORTABLE DIRECTO | bajo | S | Ninguna (estático determinista, semilla 19630509) | Desktop `WestFordRing.h:8-18`; sin equivalente |
| 5 | RefShells (anillos E/F1/F2) | PORTABLE DIRECTO | bajo | S | Ninguna (`hmF2` de estaciones si se quiere seguir la mediana, ya en `IonosondeData`) | Desktop `RefShells.h:6-13`; sin equivalente |
| 6 | LowerIonoLayers (capa D proxy + parches Es) | PORTABLE CON CAMBIOS | medio | M | Flujo X‑ray ✅ (en `SpaceWeatherData.xray`); `foEs` **no** está en `IonosondeStation` (hay `foE`): parches Es necesitan campo nuevo en parser | Desktop `LowerIonoLayers.h:7-17`; Android sin capa |
| 7 | MidIonoLayers (plasmasfera, anomalía ecuatorial, TOI) | PORTABLE CON CAMBIOS | medio | M | Kp ✅; `tecNorm` sin fuente TEC real (fallback declarado o derivado de volumen Android) | Desktop `MidIonoLayers.h:6-15`; sin equivalente |
| 8 | FaradayLayer (vectores rotación Faraday) | PORTABLE CON CAMBIOS | medio | L | TEC local (HUECO §datos), IGRF completo (Android solo g1 dipolar) | Desktop `FaradayLayer.h:8-19` (`stationOmegaRad` compartido con radio) |
| 9 | CmeLayer (frente ENLIL comprimido) | PORTABLE CON CAMBIOS | medio | M | `CmeAdapter` (HUECO, port S: GET DONKI+parseo) + compresión declarada 1,8–19,5 `R_E` | Desktop `CmeLayer.h:8-22`; Android sin adapter (`GeospacePanel` Android es resumen) |
| 10 | WhistlerLayer (sprites NWS + ductos) | PORTABLE CON CAMBIOS | bajo | L | `StormAdapter` (HUECO) + ducto IGRF; GLM NetCDF fuera de alcance también en desktop | Desktop `WhistlerLayer.h:5-22` |
| 11 | GeospaceOverlays (anillo Dst, electrojets AE, grey line) | PORTABLE CON CAMBIOS | medio | M | Dst ✅; AE (HUECO, ver #22); grey line calculable sin datos | Desktop `GeospaceOverlays.h:6-22`; Android sin capa 3D equivalente |
| 12 | GridLayer (rejilla TEC/valores sobre globo) | NO PORTABLE (sin fuente) | medio | L | Requiere GloTec/ESA (HUECO): sin mapa TEC no hay nada que pintar; el volumen por estaciones es otro modelo | Desktop `GridLayer.h:13-22`; Android volumen/slice derivados, no rejilla TEC |
| 13 | HeliosphereView + HeliosphereProbes (vista 3D Parker) | NO APLICA | bajo | — | Duplica en 3D lo que F5 (espiral `R_E`) y F7b (panel 2D) ya cubren con semánticas distintas | Desktop `HeliosphereView.h:6-14`; Android F5+F7b |
| 14 | Fieldline funnel (geometry shader) | PORTABLE CON CAMBIOS | medio | M | Reescribir `fieldline.geom` como expansión CPU a tiras (patrón ya usado en dipolo Android) | Desktop `shaders/fieldline.geom:1-22`, `MagnetosphereLayer.cpp:258`; Android dipolo como `GL_LINES` sin funnel de cinta |
| 15 | DensityVolume/VolumeRenderer | YA PORTADO | — | — | — | `VolumeLayerRenderer.kt` + volumen por estaciones previo a la paridad |
| 16 | SliceLayer, IonosondeLayer (puntos), MagnetosphereLayer (Shue+dipolo), SolarWindLayer (flechas), SatellitesLayer, WsprArcs, HFTraceLayer | YA PORTADO | — | — | F3–F9 según capas | Ver commits F1–F9 |

### Post-proceso y shaders (`shaders/*`)

| # | Candidato | Estado | Valor | Esfuerzo | Dependencias | Evidencia |
|---|---|---|---|---|---|---|
| 17 | LUT 3D en composite (`u_lut3d`, identidad exacta `(c·31+0,5)/32`) | PORTABLE CON CAMBIOS | bajo | S | `sampler3D` GLES3 ✅; asset LUT por decidir (generar identidad es trivial, LUTs «de cine» son contenido) | Desktop `composite.frag:16,98-102`; Android sin LUT (grade F7a no la incluye) |
| 18 | DOF radial aproximado (DW.43, 4 taps, sin depth) | PORTABLE CON CAMBIOS | bajo | S | Solo más taps en grade/composite; sin textura de profundidad | Desktop `composite.frag:85-96` |
| 19 | Temporal accumulation (`temporal.frag`, mix hist/cur) | PORTABLE CON CAMBIOS | bajo | M | 2 FBOs ping‑pong + reset por cámara/dato/resize (ghosting si no) | Desktop `temporal.frag:1-15`, `AppRender.cpp:424-450`; Android sin temporal |
| 20 | Bloom por cadena mip (down/up aditivo) | PORTABLE CON CAMBIOS | medio | M | Más FBOs a mitad/cuarto; ganancia visual sobre el bloom actual de un nivel ya endurecido | Desktop `AppRender.cpp:132-175`; Android `BloomPass` separable 1 nivel |

### Datos (`src/Data/*Adapter` sin equivalente Android)

| # | Candidato | Estado | Valor | Esfuerzo | Dependencias | Evidencia |
|---|---|---|---|---|---|---|
| 21 | DiasAdapter (Ionostream NOA, JSON) | PORTABLE DIRECTO | medio | S | Ninguna nueva (HTTPS JSON; filtrar `ursi_code` en cliente como desktop) | Desktop `DiasAdapter.h:9-20`; Android sin DIAS (`IonosondeAdapter` solo LGDC/kc2g) |
| 22 | AeAdapter (Kyoto quicklook, walk‑back ~3 sem.) | PORTABLE DIRECTO | bajo | S | Ninguna (texto plano; ojo año 2 dígitos y último campo=media horaria) | Desktop `AeAdapter.h:8-20`; Android sin AE |
| 23 | SolarIndices Ap/SSN (completar el existente) | PORTABLE DIRECTO | bajo | S | Mismo endpoint forecast SWPC ya usado por `SpaceWeatherAdapter`; añadir campos al modelo | Desktop `SolarIndicesAdapter.h:12-17`; Android `SpaceWeatherData` sin Ap/SSN |
| 24 | EbroAdapter (FTP SAO4 EB040) | PORTABLE CON CAMBIOS | medio | L | FTP en Android: sin cliente FTP en el stack (OkHttp no lo habla); cleartext FTP + parseo SAO4 por campos fijos de 8 chars | Desktop `EbroAdapter.h:7-20`; Android EB040 solo vía LGDC genérico |
| 25 | EsaAdapter (TEC ESA) | PORTABLE CON CAMBIOS | medio | M | Descarga TEC + cache propia; en Android iría a `FileNetCache`/directorio cache | Desktop `EsaAdapter.h:5-15`; sin equivalente |
| 26 | GloTec + backfill + `TecCache` (432 frames) | NO PORTABLE (este ciclo) | alto | L | Cadena entera: fuente, backfill, cache binario y GridLayer (#12) a la vez; sin ella Faraday/Grid quedan en fallback | Desktop `TecCache.h:4-16`, `GloTecBackfill.*`; Android volumen por estaciones (otro modelo) |
| 27 | IrtamCoeff+Cache+GridEval (IRTAM) | PORTABLE CON CAMBIOS | bajo | L | Coeficientes + GIFs de mapas (decode) + evaluación de grid; `IrtamCache` con edad de servidor vía sidecar | Desktop `IrtamCache.h:4-20`, `IrtamCoeffAdapter.*`; sin equivalente |
| 28 | GiroAdapter completo (FastChar por estación) + `Kc2gCache` binario | PORTABLE CON CAMBIOS | medio | M | Android ya cubre foF2/hmF2 vía LGDC/kc2g JSON; faltan foF1/foEs/fxI por estación e historia densa | Desktop `GiroAdapter.h:8-25`, `Kc2gCache.h:4-20`; Android `IonosondeAdapter` |

## Riesgos transversales (CONFIRMADO salvo marca)

- **Orden de pases:** cada capa nueva entra en la cadena `OffscreenSurface → postChain → grade → god-rays`; capas aditivas entre volumen y atmósfera (patrón F3–F6c) y estado GL capturado (`435a22c`). Las que leen depth (Faraday/Grid) exigen orden explícito frente a volumen/slice.
- **Precisión:** desktop en `double`/`float` mezclados con `#version 400`; en móvil todo va a `highp` en fragmentos y `Float` en geometría derivada: campos con phi grande (Parker) o coordenadas heliocéntricas exigen reducción en `Double` antes de emitir (lección F7b).
- **Presupuesto FBO/memoria:** LUT 3D (32³×4 B ≈ 128 KB) despreciable; temporal y bloom‑mips añaden 2–5 targets a media/completa resolución (varios MB cada uno en RGBA16F a 1080p ≈ 16 MB/target): en gama baja mandan el resize y el `release()` completos.
- **Red:** tres candidatos traen superficie nueva a APIs con cuota (CelesTrak ya portado sin `FetchGate`, DONKI, NOAA): portar adapter sin puerta de cuota repite el problema que `FetchGate` resolvió en desktop.
- **Honestidad:** desktop mezcla datos reales con simulados **marcados** (viento, índices, X‑ray, radio); Android nunca simula. Al portar fuentes nuevas hay que decidir por fuente: ¿mock marcado (patrón desktop) o vacío honesto (patrón Android)? No mezclar sin declarar.

## HIPOTESIS

- `sampler3D` y texturas 3D rendirán bien en la gama objetivo (el volumen Android ya las usa); el tamaño máximo de textura 3D por dispositivo no se ha medido aquí.
- El funnel por expansión CPU será indistinguible del geometry shader a anchos de cinta móviles; no verificado en píxeles.

## NO VERIFICADO

- Rendimiento real (frame‑time) de río de partículas, temporal o bloom mips en ningún dispositivo.
- Que los endpoints de Dias/Ae/ESA/IRAM respondan hoy igual que cuando se pinearon en desktop (sin red en esta tarea).

## Build evidence

```powershell
cd C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'; $env:ANDROID_HOME='C:\Users\unknown\AppData\Local\Android\Sdk'; .\gradlew.bat assembleDebug --console=plain
```

- Resultado: **BUILD SUCCESSFUL in 39s** (37 tareas, `UP-TO-DATE`) sobre `HEAD 49e0750` (F9 ya commiteado). La comparación desktop se hizo con `git ls-tree/show origin/master` sin tocar su árbol de trabajo.

**Resumen:** portables directos y baratos ya: Van Allen, West Ford, RefShells, Dias, AE y Ap/SSN. El grueso del valor restante está en AuroraCurtains, SolarWindRiver, funnel de campo (reescrito sin geometry shader) y las fuentes TEC/IRTAM/Ebro, que dependen de cadena de datos nueva. Nada del backlog exige compute ni geometría en GPU; el único shader no portable tal cual es `fieldline.geom`.
