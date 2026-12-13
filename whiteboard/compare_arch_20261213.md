# Comparación arquitectónica Android vs Desktop C++ (2026-12-13)

- **Desktop**: `C:\Users\unknown\Desktop\ionosphere-live-3d`, referencia **`origin/master = 4c6e3cdbda33fdedef19c1929fcecc9a57a99cd8`** (sin fetch en esta revisión; el árbol de trabajo está en ese HEAD salvo handoff/GLM). C++17, CMake, GLFW, GLAD, ImGui, curl.
- **Android**: `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`, rama `feat/parity-desktop`, **HEAD `dbaaeb6`** (`fix(parity): aurora brightness gamma and device-probe extras`), árbol limpio. Kotlin/JVM 17, Gradle, Compose, OkHttp, kotlinx.serialization, coroutines; `minSdk 26`, `targetSdk 36` (`app/build.gradle.kts`).
- **Modo**: SOLO LECTURA. Sin build, sin emulador, sin capturas, sin commits. No se modificó código.
- **Evidencia**: `CONFIRMADO` (código/ficheros), `HIPOTESIS`, `NO VERIFICADO`, `NO MEDIBLE` (sin GPU/dispositivo o sin captura reproducible). **Sin PASS global/físico/visual.**

## Inventario de tamaño

| App | Ficheros fuente | Notas |
|---|---|---|
| Desktop | **225** en `src/` (`origin/master`): Data 85, Ionosphere 49, Utils 44, UI 16, Globe 8, Render 8, lib 7, raíz App 7 + `main.cpp` | `CMakeLists.txt` compila ~40 `.cpp` de app + ImGui/GLAD vendorizados. |
| Android | **97** Kotlin en `main` + **70** tests Kotlin | Paquetes `main`: `gl` 19, `core` 19 (+ `core/iono` 5), `render` 12, `ui/hud` 15, `ui` 2, `data/model` 8, `data/source` 7 (+`ionosondes`), `data/net` 3, `debug` 2. |

El desktop es ~2,3× más grande en ficheros fuente; Android compensa con frameworks (Compose, OkHttp, coroutines, serialization).

## Corrección a la revisión previa

En `parity_review_arch_20261212.md` (B5) dije que los flags del HUD no se persistían. **Es incorrecto**: `MainActivity.kt:76,86,149-180` los persiste en `SharedPreferences` (`"r34-settings"`, `MainActivity.kt:239`), con comentarios que citan `F7 P2 (B5)`. La revisión anterior solo buscó en `HudStore`/`GlobeScreen`/`GlobeRenderer`/`GlobeSurfaceView`, no en `MainActivity`. Se corrige aquí; el fichero previo no se edita. Lo que sí queda es la **divergencia estructural** `settings.cfg` vs `SharedPreferences`.

---

## 1) Mapa módulo a módulo (desktop -> Android)

Clasificación: **PARIDAD** / **DIVERGENCIA DECLARADA** / **DIVERGENCIA NO DECLARADA** / **HUECO** / **SOLO-ANDROID**.

### 1.1 Data

| Desktop (`origin/master`) | Android (`dbaaeb6`) | Clase | Evidencia | Sev | Cat |
|---|---|---|---|---|---|
| `Data/SpaceWeatherAdapter` | `data/source/SpaceWeatherAdapter.kt` | **PARIDAD** | ambos consumen NOAA SWPC | P3 | CONFIRMADO |
| `Data/AuroraAdapter` | `data/source/AuroraAdapter.kt` | **PARIDAD** | OVATION JSON | P3 | CONFIRMADO |
| `Data/DstAdapter` | `data/source/DstAdapter.kt` | **PARIDAD** | Kyoto + DONKI GST en ambos | P3 | CONFIRMADO |
| `Data/GiroAdapter` + `EbroAdapter` | `data/source/ionosondes/IonosondeAdapter.kt` | **DIVERGENCIA DECLARADA** | Android LGDC+kc2g, sin Ebro FTP directo (`IonosondeAdapter.kt:26-34,58-68`) | P3 | CONFIRMADO |
| `Data/TleAdapter` (GP CSV/OMM, grupos) | `data/source/TleAdapter.kt` (`GROUP=visual&FORMAT=tle`, `:12`) | **DIVERGENCIA NO DECLARADA** | Desktop `TleAdapter.h:18-24` exige CSV explícito; Android pide TLE clásico | **P2** | CONFIRMADO; rotura HIPOTESIS |
| `Data/WsprAdapter` | `data/source/WsprAdapter.kt` | **PARIDAD** | HTML olddb, TTL 10 min | P3 | CONFIRMADO |
| `Data/VoyagerAdapter` (POST Horizons) | `data/source/VoyagerAdapter.kt` (GET, `:27-29,101-110`) | **DIVERGENCIA DECLARADA** | Declarada en el header Android | P3 | CONFIRMADO |
| `Data/SdoImageAdapter` | `data/source/SdoImageAdapter.kt` | **PARIDAD** | SDO A304 JPEG | P3 | CONFIRMADO |
| `Data/SolImageAdapter` (LASCO C2 + D-RAP) | — (`SolarImagePanel.kt:28-45` usa solo SDO) | **HUECO** | Desktop `SolImageAdapter.h:5-38`; Android no tiene LASCO/D-RAP | P3 | CONFIRMADO |
| `Data/CmeAdapter`, `StormAdapter`, `FlareAdapter`, `RbeAdapter`, `AeAdapter`, `DiasAdapter` | parcialmente vía `DstAdapter`/`SpaceWeatherAdapter`, no capas propias | **HUECO** | sin ficheros equivalentes en `data/source` | P2-P3 | CONFIRMADO |
| `Data/FetchGate`, `FetchState` (sidecar, backoff) | `data/net` solo `HttpClient`, `NetCache`, `OkHttpHttpClient` | **HUECO** | Desktop `src/Data/FetchGate.*`; Android sin sidecar/backoff | **P2** | CONFIRMADO |
| Cachés de disco por adaptador | `MainActivity.kt:226` `InMemoryCache()` en producción; `FileNetCache` existe pero no se cablea | **DIVERGENCIA NO DECLARADA** | Tras morir el proceso se pierde la caché; desktop la persiste | **P2** | CONFIRMADO |
| `Utils/Paths` + `cacheDir` en `settings.cfg` | directorios de app + `SharedPreferences` | **DIVERGENCIA NO DECLARADA** | Plataforma; no hay raíz de caché configurable | P3 | CONFIRMADO |
| curl + hilos C++ | OkHttp + coroutines + `NetCache`/`Outcome` | **SOLO-ANDROID** / **DIVERGENCIA** | `HttpClient.kt:1-15`, `NetCache.kt:1-50`; desktop usa curl | P3 | CONFIRMADO |

### 1.2 Ionosphere

| Desktop | Android | Clase | Evidencia | Sev | Cat |
|---|---|---|---|---|---|
| `Globe/Earth`, `Atmosphere`, `Terminator`, `Stars` | `GlobeRenderer` + `StarfieldRenderer` (sin terminador propio) | **PARIDAD PARCIAL** | atmósfera W11 sellada; terminador integrado en shader | P3 | CONFIRMADO |
| `Ionosphere/GridLayer`, `SliceLayer`, `VolumeRenderer`, `RefShells` | `SliceLayerRenderer`, `VolumeLayerRenderer`, `GlobeRenderer` | **PARIDAD PARCIAL** | cortina/volumen presentes; `RefShells` no | P2 | CONFIRMADO |
| `IonosondeLayer` | `StationPointsRenderer` + `StationPopup` | **PARIDAD** | puntos + popup | P3 | CONFIRMADO |
| `AuroraCurtains` (curtains con altura y eje) | `AuroraRenderer` + `AuroraGeometry.buildOval` (óvalo `GL_LINES`) | **DIVERGENCIA DECLARADA PARCIAL** | `AuroraRenderer.kt:11-27` dice “paridad F3”; `AuroraGeometry.kt:9,87-101` es óvalo, no cortina | **P2** | CONFIRMADO; visual NO MEDIBLE |
| `MagnetosphereLayer` (Shue + dipolo + v2 + funnel) | `MagnetosphereRenderer` + `MagnetosphereGeometry` (Shue + dipolo) | **DIVERGENCIA DECLARADA PARCIAL** | sin `fieldLineV2`/`mouthFunnel`/`entrySm` (grep 0); header describe solo lo implementado | **P2** | CONFIRMADO |
| `SolarWindRiver` (400 partículas, cusp P1-P4) | — | **HUECO** | grep 0 de `river/obstaclePush/kExaggeration/Mulberry` en Android | **P1** | CONFIRMADO |
| `HeliosphereView` (Parker 3D) | `SolarWindGeometry.buildParkerSpiral` (en capa de viento) | **DIVERGENCIA** | distinta escala/compresión; no hay vista heliosférica separada | P2 | CONFIRMADO |
| `SatellitesLayer` (puntos + anillos) | `SatellitesRenderer` (puntos) | **DIVERGENCIA DECLARADA PARCIAL** | anillos ausentes no declarados | P3 | CONFIRMADO |
| `WsprArcs` | `WsprArcsRenderer` | **PARIDAD** | arcos de gran círculo |
| `HFTraceLayer` (ribbon por salto, pulso) | `HfTraceRenderer` (polilínea, foF2/hmF2 único) | **DIVERGENCIA DECLARADA** | `HfTraceRenderer.kt:26-27,90-99` | P2 | CONFIRMADO |
| `VanAllenBelts`, `WestFordRing`, `CmeLayer`, `WhistlerLayer`, `GeospaceOverlays`, `LowerIonoLayers`, `MidIonoLayers`, `HeliosphereProbes` | — | **HUECO** | sin ficheros equivalentes en `gl/` | P2-P3 | CONFIRMADO |

### 1.3 Utils

| Desktop | Android | Clase | Evidencia | Sev | Cat |
|---|---|---|---|---|---|
| `Utils/IgrfDipole.h` (módulo único) | constantes IGRF g1 inline en `core/MagnetosphereGeometry.kt:62-65` | **DIVERGENCIA** | no hay módulo compartido; `Aurora`/`Satellites` no lo usan | P3 | CONFIRMADO |
| `Utils/SolarWindCusp.h`, `SolarWindTransport.h` | — | **HUECO** | grep 0 en Android | **P2** | CONFIRMADO |
| `Utils/HfMath.h`, `HfP533.h` | `core/HfTraceGeometry.kt` (P.533 simplificada) | **PARIDAD FUNCIONAL** | fórmulas portadas | P2 | CONFIRMADO |
| `Data/ParkerMath` | `core/ParkerGeometry.kt` | **DIVERGENCIA** | Android 4 brazos normalizados vs desktop 1 brazo en AU; mezcla de unidades en `SolarWindGeometry.kt:56-65,199-216` | P2 | CONFIRMADO |
| `Utils/FieldLineModel.h` | — (solo dipolo en `MagnetosphereGeometry`) | **HUECO** | no hay trazador B_eff | P2 | CONFIRMADO |
| `Utils/SettingsSchema.h`, `Tour.h`, `Paths.h`, `AtomicWrite.h`, `CurlGlobal.h` | `SharedPreferences`, Compose, OkHttp, `FileNetCache` | **DIVERGENCIA / SOLO-ANDROID** | infraestructura distinta por plataforma | P3 | CONFIRMADO |
| Convención de coordenadas del motor | replicada en `AuroraGeometry`, `MagnetosphereGeometry`, `HfTraceGeometry`, `WsprArcGeometry` | **PARIDAD** (duplicada) | misma convención `phi=π/2−lat`, `theta=π−lon` | P3 | CONFIRMADO |

### 1.4 UI

| Desktop | Android | Clase | Evidencia | Sev | Cat |
|---|---|---|---|---|---|
| ImGui monolito + `AppRender.cpp` menú | Compose `HudPanel`/`GlobeScreen`/paneles | **DIVERGENCIA DECLARADA** | elección de plataforma documentada en cabeceras Android | P3 | CONFIRMADO |
| `UI/SidePanel` (stub vacío `SidePanel.h:1-7`) | drawer F8 (`HudPanel.kt:127-190`, `HudStore.kt:235`) | **SOLO-ANDROID** | desktop no tiene drawer real | P3 | CONFIRMADO |
| Paneles `Parker`, `Voyager`, `Geospace`, `Solar imagery` | `ParkerPanel`, `VoyagerPanel`, `GeospacePanel`, `SolarImagePanel` | **PARIDAD PARCIAL** | Solar imagery Android = SDO; desktop = LASCO + D-RAP | P2 | CONFIRMADO |
| Ventanas `Sun`, `Circuit`, `Legend`, `Altitude`, `Limb x3`, `Timeline` | parcial (TimeBar; resto no) | **HUECO** | menú desktop `AppRender.cpp:2108-2132` | P2 | CONFIRMADO |
| HUD Kp/Dst/foF2 | `HudPanel` secciones | **PARIDAD** | mismas fuentes | P3 | CONFIRMADO |
| Diagnóstico de datos (debug) | `DebugDataPanel` + chip F8 | **SOLO-ANDROID** | no hay equivalente desktop exacto | P3 | CONFIRMADO |
| `settings.cfg` | `SharedPreferences` `"r34-settings"` (`MainActivity.kt:150-220,239`) + flags espejo en `HudStore` | **DIVERGENCIA DECLARADA PARCIAL** | comentarios `B5` en `MainActivity.kt:76,86`; la división de estado no se documenta | P2 | CONFIRMADO |

### 1.5 Render

| Desktop | Android | Clase | Evidencia | Sev | Cat |
|---|---|---|---|---|---|
| `Render/Shader`, `Framebuffer`, `Camera`, `Renderer` | `gl/ShaderProgram`, `OffscreenSurface`, `PostProcessChain`, `core/OrbitCamera`, `SphereMesh` | **PARIDAD FUNCIONAL** | mismo papel | P3 | CONFIRMADO |
| `shaders/composite.frag` (bloom + ACES Narkowicz + grade + DOF + LUT) | `PostProcessChain` + `ToneMapPass` (ACES matrices) + `GradePass` | **DIVERGENCIA NO DECLARADA** | curva ACES distinta, sin mips/LUT/DOF, orden god rays distinto | **P2** | CONFIRMADO; visual NO MEDIBLE |
| `shaders/` GLSL 400 | shaders inline Kotlin ES 300 | **DIVERGENCIA** | plataforma GLES | P3 | CONFIRMADO |

### 1.6 App / Globe

| Desktop | Android | Clase | Evidencia | Sev | Cat |
|---|---|---|---|---|---|
| `App.cpp` + `AppImpl.h` + `AppLifecycle.cpp` + `AppLoop.cpp` + `AppRender.cpp` + `AppSettings.cpp` (modular) | `GlobeRenderer` **1529 l**, `GlobeSurfaceView` 385 l, `GlobeScreen` 763 l, `MainActivity` | **DIVERGENCIA NO DECLARADA** | desktop separa init/loop/render/settings; Android concentra 13 subsistemas en un renderer | **P1** | CONFIRMADO |
| Bucle GLFW | `GLSurfaceView` + `Choreographer` + `RENDERMODE_WHEN_DIRTY` | **SOLO-ANDROID** | plataforma móvil; declarado en `GlobeSurfaceView` | P3 | CONFIRMADO |
| `std::thread` workers + mutex | coroutines + hilo GL + `@Volatile`/`AtomicReference` | **DIVERGENCIA** | plataforma; algunos campos de render no volátiles (ver review previa A2) | **P1** | CONFIRMADO código; carrera HIPOTESIS |
| `main.cpp` sin args | Activity extras + `measure.json` (`MeasureConfig`) | **SOLO-ANDROID** | instrumentación de medición móvil | P3 | CONFIRMADO |
| `settings.cfg` (texto, todas las claves) | `SharedPreferences` + estado en memoria | **DIVERGENCIA DECLARADA PARCIAL** | ver 1.4 | P2 | CONFIRMADO |
| CMake/ctest | Gradle/JUnit + `tests-summary.gradle.kts` | **DIVERGENCIA** | plataforma | P3 | CONFIRMADO |

---

## 2) Decisiones estructurales distintas y si están declaradas

| Decisión | Desktop | Android | ¿Declarada? | Valoración |
|---|---|---|---|---|
| Framework UI | ImGui monolítico en `AppRender.cpp` (menú + ventanas) | Compose (`HudPanel`, `GlobeScreen`, paneles) | **Sí** por plataforma (cabeceras Android); pero la división de estado no | DIVERGENCIA razonable; la arquitectura de estado es deuda |
| Datos | adaptadores C++ con estado, mutex, hilo worker y snapshot | `Outcome<T>` + `HudStore` (slots TTL) + coroutines | **Sí** (`HudStore.kt:42-49`), salvo flags de UI dentro del store | DIVERGENCIA razonable; `HudStore` mezcla datos y UI |
| Persistencia | `settings.cfg` único (`AppSettings.cpp:169-171,425-474`) | `SharedPreferences "r34-settings"` (`MainActivity.kt:150-220`) + espejo en `HudStore` | **Parcial** (`MainActivity.kt:76,86` citan B5) | DIVERGENCIA de plataforma; falta doc de qué vive dónde |
| Organización de App | varios `.cpp` por responsabilidad | `GlobeRenderer` god object | **No** | DEUDA P1 |
| Estado de capas | structs de `App::Impl` + setters | `HudStore` + `@Volatile` en `GlobeRenderer` + `remember` en `GlobeScreen` | **No** (múltiples fuentes) | DEUDA P1 |
| Contrato GL | capas con `render/destroy` | `GlLayer` informal: `init/draw/release` o `dispose`; guard de estado solo en 6 | **Parcial** | DEUDA P2 |
| Cache de red | disco por adaptador | `InMemoryCache` en producción; `FileNetCache` disponible | **No** | DEUDA P2 |

---

## 3) Top 5 huecos por impacto

1. **[P1] Río de viento solar + cadena cúspide/transporte** (`SolarWindRiver`, `SolarWindCusp`, `SolarWindTransport`): fenómeno central del plan de paridad ausente; Android solo tiene flechas y Parker.
2. **[P1-P2] Circuito HF completo** (`HFTraceLayer`): Android tiene una polilínea con foF2/hmF2 único; falta muestreo por salto, LUF real, matriz de bandas, ribbon/pulso. Está declarado como aproximación.
3. **[P2] Aurora de cortinas** (`AuroraCurtains`): Android dibuja óvalo de líneas; no hay cortinas con bandas de altura ni acoplamiento al ovalo OVATION.
4. **[P2] Magnetosfera completa** (`MagnetosphereLayer`): faltan `fieldLineV2`, `mouthFunnel` y la cadena `entrySm`/`cuspMouth` de DW.74.
5. **[P2-P3] Post-proceso de paridad** (`composite.frag`): faltan bloom por mips, LUT 3D, DOF y la curva ACES del desktop; hay `GradePass` propio.

Huecos adicionales: `VanAllenBelts`, `WestFordRing`, `CmeLayer`, `WhistlerLayer`, `GeospaceOverlays`, `Lower/MidIonoLayers`, `RefShells`, ventanas `Sun/Circuit/Legend/Altitude/Limb/Timeline`, LASCO/D-RAP y Ebro FTP.

## 3b) Top 5 divergencias a declarar o corregir

1. **TLE**: Android pide `FORMAT=tle` (`TleAdapter.kt:12`) cuando el desktop exige CSV/OMM (`TleAdapter.h:18-24`). Corregir; el formato clásico está en desuso y no admite NORAD de 6 dígitos. **P2**
2. **Curva ACES / orden de post / blend**: `ToneMapPass` (matrices) vs `composite.frag` (Narkowicz); god rays antes vs después; `ONE/ONE` vs `SRC_ALPHA/ONE`. Declarar “aproximación Android” o alinear. **P2**
3. **Caché en memoria en producción**: `MainActivity.kt:226`; el modo offline pierde datos al morir el proceso frente al disco del desktop. Persistir o declarar. **P2**
4. **“Paridad” de aurora**: `AuroraRenderer` óvalo vs cortinas desktop; renombrar/declarar alcance. **P2**
5. **Parker**: panel Android de 4 brazos normalizados vs 1 brazo en AU del desktop; y mezcla de unidades `AU/rad` sumada a `R_E` en `SolarWindGeometry.kt:199-216`. Declarar y corregir la escala. **P2**

También: propagación de satélites sin J2 (declarada), `HudStore` con flags de UI, `GlobeRenderer` god object y carrera de `auroraW/H` no volátiles.

---

## 4) Recomendaciones priorizadas

**P1 (arquitectura y honestidad de paridad):**
1. Publicar una tabla de estado de paridad por módulo (esta clasificación) en el repo y dejar de usar “paridad” global sin alcance.
2. Descomponer `GlobeRenderer` (`GlLayer` + `SceneComposer` + controladores por capa) y compartir `GlStateGuard`/`GlBuffer`; cerrar la carrera de estado de render con snapshots inmutables.
3. Unificar estado de UI y persistencia: `UiSettings` único (SharedPreferences) del que Compose y el renderer lean; eliminar los espejos `remember`/`HudStore` duplicados.
4. Persistir caché de red en disco (usar `FileNetCache`) y añadir puerta/backoff tipo `FetchGate` si se mantiene la operación offline.
5. Decidir el alcance de paridad de F5/F6a/F3/F4: o se completan (río, HF por salto, cortinas, cadena cúspide) con pre-registro, o se declaran fuera de alcance.

**P2 (correcciones concretas):**
6. TLE a GP CSV/OMM con parser por cabecera y caché de cuerpo crudo.
7. Declarar/alinear ACES, orden god rays y blend; unificar `SRC_ALPHA,ONE`.
8. Renombrar la aurora a óvalo o implementar cortinas; declarar magnetosfera parcial.
9. Tests JVM para adaptadores nuevos y planes; tests de contrato de estado GL donde sea posible sin GPU.
10. Doc de divergencias por plataforma (ImGui/Compose, curl/OkHttp, settings.cfg/SharedPreferences).

**P3 (higiene):**
11. Nombres y contratos (`release` vs `dispose`, `geoPanel` vs `geospace`), campos sin setter, comentarios obsoletos.
12. Slices futuros para ventanas y capas ausentes (Sun, CME, Van Allen, West Ford, whistlers, Geospace overlays) sin prometer PASS.

---

## Cosas verificadas OK

- Android `feat/parity-desktop` @ `dbaaeb6`, árbol limpio; `INTERNET`/`ACCESS_NETWORK_STATE` declarados; cleartext WSPR acotado por `network_security_config.xml:2-10`.
- Geometrías puras con tests JVM para F3-F6c y paneles; `HudStore` con TTL y `Outcome` honesto; flags F7-F8 persistidos en `SharedPreferences`.
- El desktop usa un único `settings.cfg` y módulos App separados; el `SidePanel` desktop es un stub vacío (`SidePanel.h:1-7`), no una referencia funcional.
- No hay PASS global/físico/visual en ninguno de los dos lados.

## No verificado / bloqueos

- **NO VERIFICADO**: build, ctest/testDebugUnitTest, conteo de tests y CI en ambos HEAD; no se ejecutó nada.
- **NO MEDIBLE**: comparación visual/pixel entre Android y desktop, FPS/consumo, precisión TLE/SGP4/J2; sin captura ni dispositivo.
- **HIPÓTESIS**: impacto runtime de la carrera de estado A2, de la mezcla de unidades Parker y de la rotura del formato TLE.
- **NO VERIFICADO**: que `origin/master` local sea el remoto actual (sin fetch en esta revisión); se usa el SHA local indicado.
- El emulador no se arrancó; el móvil no se usó.
