# Review de arquitectura — paridad Android F1-F7c (2026-12-12)

- **Worktree**: `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`
- **Rama / HEAD**: `feat/parity-desktop` @ `e17bb93` (`F7c-3 Solar imagery panel mount`), árbol limpio (`git status --short` sin cambios tracked).
- **Modo**: SOLO LECTURA. Sin build, sin emulador, sin capturas, sin commits/push. No se modificó código.
- **Categorías**: `CONFIRMADO` (evidencia de código/fichero), `HIPOTESIS` (requiere medición), `NO VERIFICADO` (no se pudo comprobar), `NO MEDIBLE` (sin GPU/dispositivo o sin captura reproducible).
- **Sin PASS global/físico/visual.** Los `*_verify_20261212.md` y los resultados de emulador citados en `PARITY-DESKTOP-PLAN-20261211.md` son **reportados por otras sesiones**, no re-verificados aquí.

## Alcance leído

`gl/GlobeRenderer.kt` (1483 l), `gl/GlobeSurfaceView.kt` (385 l), `gl/PostProcessChain.kt`
(365 l), `gl/GradePass.kt`, `gl/ShaderProgram.kt`, los renderers de capa
(`AuroraRenderer`, `MagnetosphereRenderer`, `SolarWindRenderer`, `HfTraceRenderer`,
`SatellitesRenderer`, `WsprArcsRenderer`, `MoonRenderer`, `StarfieldRenderer`,
`StationPointsRenderer`, `SliceLayerRenderer`, `VolumeLayerRenderer`, `OffscreenSurface`),
`ui/GlobeScreen.kt` (730 l), `ui/hud/HudStore.kt` (313 l), `ui/hud/HudPanel.kt`
(749 l), `ui/hud/{ParkerPanel,GeospacePanel,VoyagerPanel,SolarImagePanel}.kt`,
`data/source/*` y `data/source/ionosondes/*`, `data/net/*`, `data/DataTtl.kt`,
`core/*Geometry.kt`, `AndroidManifest.xml`, `res/xml/network_security_config.xml`,
`whiteboard/PARITY-DESKTOP-PLAN-20261211.md` y los planes de diseño de esta ronda.

## Resumen de hallazgos

| ID | Sev | Categoría | Hallazgo |
|---|---|---|---|
| A1 | P1 | CONFIRMADO | `GlobeRenderer` es un god object (1483 l, 13 subsistemas, 46 funciones públicas). |
| A2 | P1 | CONFIRMADO (efecto HIPOTESIS) | `setAurora` publica `auroraValues` volátil antes de escribir `auroraW/H/altitudeRe` no volátiles; carrera JMM con hilo GL. |
| A3 | P1 | CONFIRMADO | `HudStore` mezcla datos (6 slots) y estado de UI (9+ flags, grade, paneles) y crece por feature. |
| A4 | P1 | CONFIRMADO | `HudPanel` tiene 41 parámetros y 15 secciones (749 l): explosión de parámetros. |
| A5 | P1 | CONFIRMADO | `GlobeScreen` duplica el estado de `HudStore` en `remember` y repite un bucle `LaunchedEffect` por capa (730 l). |
| A6 | P1 | CONFIRMADO (rotura HIPOTESIS) | `TleAdapter` pide `FORMAT=tle` en desuso; el desktop exige CSV/OMM explícito por NORAD de 6 dígitos. |
| A7 | P1 | CONFIRMADO (efecto NO MEDIBLE) | `ParkerGeometry` mezcla unidades: calcula `k` en AU/rad y lo suma a `R_E`; el comentario dice R_E/rad. |
| B1 | P2 | CONFIRMADO | `SavedState/captureState/restoreState` duplicado en 6 renderers (~200 l). |
| B2 | P2 | CONFIRMADO | Subida de VBO y `toFloatBuffer()` duplicadas en 12-15 ficheros. |
| B3 | P2 | CONFIRMADO | Contrato de capa GL inconsistente: `release` vs `dispose`, y solo 6/13 con guard de estado. |
| B4 | P2 | CONFIRMADO | Sin tests para adaptadores nuevos (TLE/WSPR/Voyager/SDO), paneles ni renderers. |
| B5 | P2 | CONFIRMADO | Flags de UI en memoria: no se persisten (desktop usa `settings.cfg`). |
| B6 | P2 | CONFIRMADO | F3 "paridad aurora" dibuja ovalo `GL_LINES`, no cortinas; sobre-claim parcial. |
| B7 | P2 | CONFIRMADO (declarado) | F6a usa un solo foF2/hmF2 para todos los saltos; desktop muestrea la rejilla por salto. |
| B8 | P2 | CONFIRMADO (visual NO MEDIBLE) | Divergencias no declaradas: curva ACES distinta, blend `ONE/ONE` vs `SRC_ALPHA/ONE`, orden de god rays. |
| B9 | P2 | CONFIRMADO (declarado) | Propagación de satélites sin J2; desktop aplica J2 secular. |
| C1 | P3 | CONFIRMADO | Campos de render fijos sin setter (opacidades, tamaño de punto) aparentan configurabilidad inexistente. |
| C2 | P3 | CONFIRMADO | Nombres inconsistentes (`geoPanelEnabled` vs `GeospacePanel`, `release` vs `dispose`). |
| C3 | P3 | CONFIRMADO | Drift plan/código: el plan F5/F4 lista río y funnel/v2 que no existen en Android. |
| C4 | P3 | CONFIRMADO (declarado) | Voyager Android usa GET; desktop usa POST a Horizons. |
| C5 | P3 | CONFIRMADO | `PostProcessChain` no restaura su estado GL; depende de que el host lo repare. |

---

## P1

### A1 — `GlobeRenderer` god object

- **Evidencia**: `gl/GlobeRenderer.kt:56-61` (clase), campos `:107-270`, `onDrawFrame` `:423-611`, API pública `:1001-1352`. Medido: **1483 líneas**, **46** funciones `fun`/`override fun`, **13 subsistemas**: Tierra+atmósfera, estrellas, Luna, estaciones, aurora, magnetosfera, viento solar, ruta HF, satélites, WSPR, cortina, volumen, post-proceso (además de texturas, picking y ciclo de vida).
- **Impacto**: un solo fichero concentra ciclo de vida GL, estado de escena, datos, post y picking. Alto riesgo de regresión cruzada, conflictos de merge con cada F, imposibilidad de testear capas por separado.
- **Recomendación**: extraer un contrato `GlLayer { init(); draw(...); release() }` y un `SceneComposer` que orqueste; mover setters de cada F a su controlador; dejar `GlobeRenderer` con cámara, FBO/post y orden de escena. Slice R1/R3 con pre-registro y gate visual.

### A2 — Publicación cruzada de estado no volátil

- **Evidencia**: `gl/GlobeRenderer.kt:183-186` (`auroraValues` `@Volatile`, pero `auroraW`, `auroraH`, `auroraAltitudeRe` planos); escritura `:1149-1152` en `setAurora` (primero el volátil, después los planos); lectura en hilo GL `:671`. `GlobeSurfaceView.kt:193-195` llama `renderer.setAurora` directamente desde el hilo de UI, sin `queueEvent`.
- **Impacto**: el hilo GL puede ver la nueva `FloatArray` con `w/h/altitude` viejos (o valores no visibles por JMM). `CONFIRMADO` por orden de escritura; el efecto en runtime es `HIPOTESIS` hasta un test con barrera.
- **Recomendación**: un único snapshot inmutable `AuroraState(values, w, h, altitudeRe)` publicado por `@Volatile`/`AtomicReference` (una sola referencia), o `queueEvent` para todos los setters. Revisar el mismo patrón en el resto de setters de `GlobeSurfaceView`.

### A3 — `HudStore` mezcla datos y estado de UI

- **Evidencia**: `ui/hud/HudStore.kt:25` (`HudSection` crece), `:51-60` constructor con 6 fuentes + reloj/scope, `:104-109` 6 slots, `:111-233` flags F3-F7c (`aurora3dEnabled`, `magnetosphere3dEnabled`, `solarWind3dEnabled`, `hfTrace3dEnabled`, `satellites3dEnabled`, `wsprArcs3dEnabled`, `gradeEnabled/Vignette/Grain/Ca`, `parkerPanelEnabled`, `voyagerPanelEnabled`, `geoPanelEnabled`, `solarImagePanelEnabled`), `:291-312` `withAdapters` con 9 parámetros.
- **Impacto**: el "store de datos" se convierte en contenedor de toggles y parámetros visuales; cada F añade slot + flag + parámetros al constructor. Difícil de testear y de persistir.
- **Recomendación**: separar `HudDataStore` (slots/TTL/outcomes) de `UiSettings`/`ViewSettings` (flags y parámetros visuales, persistibles). `HudSection` no debería crecer por cada capa visual.

### A4 — Explosión de parámetros en `HudPanel`

- **Evidencia**: `ui/hud/HudPanel.kt:56-97` con **41 parámetros** (medido por regex), cuerpo `:113-186` con 15 secciones, 749 líneas.
- **Impacto**: cada F añade un booleano + callback; el call site `GlobeScreen.kt:526-620` se vuelve largo y propenso a errores de orden/nombre.
- **Recomendación**: agrupar en `HudUiState` (toggles/valores) + `HudCallbacks` (eventos) o pasar directamente el `UiSettings` observable; dividir secciones en ficheros por dominio (aurora, magnetosfera, HF, satélites, paneles).

### A5 — `GlobeScreen` duplica el estado y repite efectos por capa

- **Evidencia**: `ui/GlobeScreen.kt:86-129` un `remember { mutableStateOf(hudStore?.is... ?: false) }` por capa; bucles `LaunchedEffect` separados `:208-240` (aurora, magnetosfera, viento, HF, satélites, WSPR, grade), `:243-257` (WSPR), `:260-279` (TLE), `:284-304` (HF), `:308-351` (viento/Dp), `:526-620` (HudPanel), `:652-682` (paneles F7b/F7c).
- **Impacto**: dos fuentes de verdad (HudStore y `mutableStateOf` local); sincronización manual; muchos bucles `while(true)` y `delay` con ciclos distintos. Fácil desincronizar toggle y renderer.
- **Recomendación**: una sola fuente (`UiSettings`/`HudStore` expuesto como `StateFlow`), `collectAsState`, y un único efecto que propague el estado a `GlobeSurfaceView`. Evitar `remember` espejo.

### A6 — TLE en formato clásico en desuso

- **Evidencia**: `data/source/TleAdapter.kt:11-12` `GROUP=visual&FORMAT=tle`; `:20-34` header declara TLE visual, TTL 6 h y caché. Desktop `src/Data/TleAdapter.h:18-24`: `FORMAT=csv` explícito porque el TLE de 5 dígitos se agotó el 2026-07-11 y no admite NORAD de 6 dígitos; `:26-34` caché de cuerpo crudo.
- **Impacto**: si CelesTrak deja de servir `FORMAT=tle`, la capa queda sin datos. Además no puede representar satélites con NORAD de 6 dígitos. `CONFIRMADO` el formato pedido; la rotura es `HIPOTESIS`/`NO VERIFICADO` (no se probó la URL en esta revisión).
- **Recomendación**: pedir GP CSV/OMM explícito y parsear por cabecera; cachear el cuerpo crudo; un parser compartido con tests de comillas/comas y NORAD de 6 dígitos.

### A7 — Mezcla de unidades en el paso de la espiral de Parker

- **Evidencia**: `core/SolarWindGeometry.kt:56-65` (`PARKER_COMPRESSION=0.129`, fallback comentado `~0.1204 R_E/rad`), `:199-205` calcula `k=(400/omega/AU_KM)*0.129` (AU/rad), `:216` hace `r = PARKER_R0_RE + k*phi` con `r0=8 R_E`.
- **Impacto**: `k` se interpreta como `R_E/rad` pero se calculó como `AU/rad` (0.1204 vs ~2827 R_E/rad si se convirtiera). La geometría visible es muy distinta de la que sugiere la fórmula física. `CONFIRMADO` por código; el efecto visual exacto es `NO MEDIBLE` sin captura.
- **Recomendación**: declarar `kRe` en `R_E/rad`, re-derivar la compresión con criterio de encuadre (`rMax` a `2π` acotado), test de `rMax` y de monotonía; no copiar `0.129` sin conversión.

---

## P2

### B1 — Duplicación del guard de estado GL

- **Evidencia**: clases `SavedState` + `captureState()` + `restoreState()` repetidas en `AuroraRenderer.kt:93-178`, `HfTraceRenderer.kt:121-200`, `MagnetosphereRenderer.kt:109-190`, `SatellitesRenderer.kt:97-215`, `SolarWindRenderer.kt:109-190`, `WsprArcsRenderer.kt:92-210`.
- **Impacto**: ~200 líneas casi idénticas; un fix de estado (p. ej. olvidar `GL_BLEND_EQUATION`) debe aplicarse 6 veces. `CONFIRMADO`.
- **Recomendación**: utilidad `GlStateGuard` compartida (capture/restore de blend RGB/alpha, ecuación, depth test/mask, programa, VAO, buffer) con tests JVM de su contrato de datos y un smoke GL opcional.

### B2 — Duplicación de subida de buffers y conversión

- **Evidencia**: `toFloatBuffer()` en 12 ficheros (`MoonRenderer`, `WsprArcsRenderer`, `MagnetosphereRenderer`, `VolumeLayerRenderer`, `StationPointsRenderer`, `SolarWindRenderer`, `SatellitesRenderer`, `GlobeRenderer`, `SliceLayerRenderer`, `PostProcessChain`, `AuroraRenderer`, `HfTraceRenderer`); `glGenBuffers` en 14; `glBufferData` en 15; `glVertexAttribPointer` en 14 (medido con `rg -c`).
- **Impacto**: repetición de `ByteBuffer.allocateDirect(...).order(nativeOrder())...` y del patrón VAO/VBO/attrib; riesgo de errores distintos en cada copia.
- **Recomendación**: `GlBuffer`/`GlVertexLayout` helper (upload FloatArray, atributo, unbind) + tests de offsets/stride puros.

### B3 — Contrato de ciclo de vida GL inconsistente

- **Evidencia**: `release()` en Aurora:179, HfTrace:204, Magnetosphere:193, Satellites:121, SolarWind:193, Wspr:115, Moon:95, Starfield:103, PostProcess:311, Offscreen:225; `dispose()` en SliceLayer:189 y VolumeLayer:264. Guard de estado solo en los 6 renderers de B1; **no** en `PostProcessChain.kt:159-238`, `MoonRenderer`, `SliceLayerRenderer`, `VolumeLayerRenderer`, `StarfieldRenderer`, `StationPointsRenderer`.
- **Impacto**: contratos distintos para lo mismo; el estado GL que una capa no restaura lo hereda la siguiente. `CONFIRMADO` por grep.
- **Recomendación**: interfaz común `GlLayer { init(); draw(); release() }`, nombres únicos (`release`), y guard obligatorio en todas las capas; `PostProcessChain` incluido.

### B4 — Cobertura de tests desigual

- **Evidencia**: hay tests de geometría pura (`AuroraGeometryTest`, `MagnetosphereGeometryTest`, `SolarWindGeometryTest`, `HfTraceGeometryTest`, `SatelliteGeometryTest`, `WsprArcGeometryTest`, `ParkerGeometryTest`) y de algunos adaptadores (`AuroraAdapterTest/Cache`, `DstAdapterDegradation`, `SpaceWeatherAdapterSmoke`, `IonosondeAdapterSmoke`, `Kc2gFailover`). **No hay** tests de `TleAdapter`, `WsprAdapter`, `VoyagerAdapter`, `SdoImageAdapter`, de `HudPanel`/`GlobeScreen`, ni de renderers salvo `OffscreenSurfaceSmokeTest`, `StarfieldTest` y `VolumeAttributeBindingTest`.
- **Impacto**: las capas F6b/F6c/F7c y el cableado de UI no tienen red de seguridad; los fallos se detectarían solo en dispositivo. `CONFIRMADO` por listado; el riesgo real es `HIPOTESIS`.
- **Recomendación**: tests JVM de parseo/caché/TTL con `HttpClient` fake para cada adaptador nuevo; tests de planes/geometría; smoke GL opcional con `SKIP`.

### B5 — Flags de UI sin persistencia

- **Evidencia**: `HudStore.kt:111-233` flags en memoria; no hay `save/load`, `SharedPreferences` ni `DataStore` en `HudStore`, `GlobeScreen`, `GlobeRenderer` ni `GlobeSurfaceView` (grep sin resultados). Desktop persiste en `settings.cfg` (`AppSettings.cpp`).
- **Impacto**: al reiniciar se pierden toggles; distinto comportamiento frente al desktop. `CONFIRMADO`.
- **Recomendación**: `UiSettings` serializable con defaults OFF y persistencia explícita; no meterlo en `HudStore` de datos.

### B6 — F3 "paridad aurora": ovalo, no cortinas

- **Evidencia**: `gl/AuroraRenderer.kt:11-27` se declara "paridad F3 con desktop" y consume `AuroraGeometry.buildOval`; `core/AuroraGeometry.kt:9,87-101` describe una polilínea de ovalo. Desktop `src/Ionosphere/AuroraCurtains.cpp:20-58` dibuja quads por celda con bandas de altitud y eje de campo (`:132-139`).
- **Impacto**: la geometría, altura y orientación no son las del desktop; el nombre "paridad" sobre-claima. `CONFIRMADO` por código; la diferencia visual es `NO MEDIBLE` sin captura.
- **Recomendación**: renombrar la capa a `AuroraOvalRenderer` y declarar alcance, o implementar cortinas como slice aparte con pre-registro.

### B7 — F6a con un único foF2/hmF2 por ruta

- **Evidencia**: `gl/HfTraceRenderer.kt:90-99` rellena `hopFoF2/hopHmF2` con el valor único; desktop `src/Ionosphere/HFTraceLayer.cpp:204-245` muestrea las rejillas en cada punto de reflexión y calcula MUF por salto. Declarado en `HfTraceRenderer.kt:26-27` y `GlobeRenderer.kt:678-679`.
- **Impacto**: el color por salto no refleja la ionosfera del salto; es una aproximación, no paridad. `CONFIRMADO` y **declarado**.
- **Recomendación**: pasar arrays por salto (o rejilla 72×72 + muestreo bilineal) desde un `HfCircuit` puro; mantener la etiqueta de aproximación mientras no exista.

### B8 — Divergencias de color/blend/orden no declaradas

- **Evidencia**:
  - `ToneMapPass.kt:31-44` usa ACES por matrices; desktop `shaders/composite.frag:21-25` usa Narkowicz. Ambas "ACES", distinto resultado.
  - `MagnetosphereRenderer.kt:106-107` y `AuroraRenderer` usan `ONE/ONE`; desktop declara blend aditivo `SRC_ALPHA/ONE` del llamante (`MagnetosphereLayer.h:53-54`, `MagnetosphereLayer.cpp:14`).
  - `PostProcessChain.kt:194-226` tone map y luego god rays; desktop hace composite (grade/DOF/LUT) `AppRender.cpp:340-391` y god rays después `:393-419`.
- **Impacto**: la imagen Android no es comparable pixel a pixel con desktop; no hay declaración de equivalencia. `CONFIRMADO` código; comparación visual `NO MEDIBLE`.
- **Recomendación**: decidir y documentar una de dos: portar la curva/pases exactos del desktop, o declarar "aproximación Android" en la cabecera y en la UI. No afirmar paridad sin captura.

### B9 — Satélites sin J2 (declarado)

- **Evidencia**: `core/SatelliteGeometry.kt:21-24` declara Kepler de 2 cuerpos sin J2/SGP4; desktop `src/Data/OrbitProp.cpp:209-214` aplica deriva secular J2.
- **Impacto**: las posiciones Android divergen del desktop con el tiempo, sobre todo en LEO/MEO de muchas órbitas. `CONFIRMADO`; magnitud `NO MEDIBLE` sin propagación comparada.
- **Recomendación**: implementar J2 secular para paridad (coste pequeño) o renombrar la capa "Kepler visual, no paridad desktop" y mostrar edad del TLE.

---

## P3

### C1 — Campos fijos que aparentan configurabilidad

- **Evidencia**: `GlobeRenderer.kt:187,197,208,227,235-236,244` (`auroraOpacity`, `magnetosphereOpacity`, `solarWindOpacity`, `hfTraceOpacity`, `satellitePointSize`, `satelliteOpacity`, `wsprArcsOpacity`) solo se leen; no hay setter que los escriba (grep de las variables: solo defaults y lecturas). `CONFIRMADO`.
- **Recomendación**: eliminarlos o exponerlos con propósito; hoy son constantes disfrazadas de estado.

### C2 — Nombres inconsistentes

- **Evidencia**: `HudStore.kt:218` `geoPanelEnabled`/`isGeoPanelEnabled` frente a `GeospacePanel` (UI); `release()` vs `dispose()` (B3). `CONFIRMADO`.
- **Recomendación**: una convención (`geospace...`, `release`) y aplicarla.

### C3 — Drift plan/código

- **Evidencia**: `whiteboard/PARITY-DESKTOP-PLAN-20261211.md:41-44` promete F5 "flechas, río y Parker" y F4 "Shue + líneas de campo + funnel"; en Android no existen `river/obstaclePush/kExaggeration/Mulberry` ni `funnel/fieldLineV2/mouthFunnel/entrySm` (grep sin resultados). `CONFIRMADO`.
- **Recomendación**: actualizar el plan marcando entregas parciales y deudas; no usar el plan como estado vigente sin verificar el árbol.

### C4 — Voyager por GET en Android, POST en desktop

- **Evidencia**: `data/source/VoyagerAdapter.kt:27-29,101-110` construye URL GET; desktop `src/Data/VoyagerAdapter.cpp:244-288` hace POST form-urlencoded. Declarado en el header Android `:27-29`. `CONFIRMADO` y declarado.
- **Recomendación**: mantener GET si se verifica que Horizons lo acepta estable; añadir test del body/URL y considerar POST si hay límites de longitud o encoding.

### C5 — `PostProcessChain` no restaura estado GL

- **Evidencia**: `gl/PostProcessChain.kt:159-238` desactiva depth/blend, cambia viewport y deja programa/VAO a 0; el host repara después (`GlobeRenderer.kt:573-575` y cierre de `onDrawFrame`). `CONFIRMADO`.
- **Recomendación**: guard de estado propio (como los renderers de B1) para no depender del orden del host.

---

## Divergencias Android vs desktop y si están declaradas

| Divergencia | Android | Desktop | ¿Declarada? |
|---|---|---|---|
| Propagación satélites | Kepler 2 cuerpos, sin J2 (`SatelliteGeometry.kt:21-24`) | Kepler + J2 secular (`OrbitProp.cpp:209-214`) | **Sí** (header), pero plan dice "paridad" |
| Fuente TLE | `visual`, `FORMAT=tle` (`TleAdapter.kt:12`) | GP CSV/OMM por grupos (`TleAdapter.h:18-34`) | **Parcial** (dice TLE visual; no la deprecación) |
| Aurora | Ovalo `GL_LINES` (`AuroraGeometry.buildOval`) | Cortinas con altura/eje (`AuroraCurtains.cpp:20-58,132-139`) | **Parcial** ("ovalo" en geometría; "paridad" en renderer) |
| Magnetosfera | Magnetopausa + dipolo | + v2 + funnel (`MagnetosphereLayer.cpp:409-518`) | **Parcial** (header describe solo lo implementado) |
| Viento solar | Flechas + Parker | + río de partículas (`SolarWindRiver.cpp`) | **Parcial** (plan lo lista; header no lo declara ausente) |
| Ruta HF | Polilínea con foF2/hmF2 único (`HfTraceRenderer.kt:90-99`) | Ribbon por salto con rejilla (`HFTraceLayer.cpp:204-245`) | **Sí** (`HfTraceRenderer.kt:26-27`, `GlobeRenderer.kt:678-679`) |
| Post-proceso | Bloom 1 nivel + ACES matrices + god rays | Bloom mips + Narkowicz + grade/DOF/LUT + god rays | **Parcial** (plan hueco 9; no la curva ACES) |
| Blend aditivo | `ONE/ONE` en varias capas | `SRC_ALPHA/ONE` (material transparente) | **No** como divergencia |
| Persistencia de flags | En memoria (`HudStore`) | `settings.cfg` | **No** |
| Panel Parker | 4 brazos normalizados (`ParkerPanel.kt:90-123`) | 1 brazo, encuadre AU (`ParkerPanel.cpp:139-199`) | **Parcial** (esquemático) |
| Voyager transporte | GET (`VoyagerAdapter.kt:101-110`) | POST (`VoyagerAdapter.cpp:244-288`) | **Sí** (`VoyagerAdapter.kt:27-29`) |
| WSPR cleartext | HTTP acotado por `network_security_config.xml:2-10` | HTTP curl | **Sí** (config + F6c) |

---

## Riesgo técnico por capa

| Capa | Riesgo | Motivo |
|---|---|---|
| `GlobeRenderer`/escena | **Alto** | A1, A2, B3; god object + estado cruzado. |
| `HudStore`/`HudPanel`/`GlobeScreen` | **Alto** | A3-A5, B5; estado duplicado y contrato creciente. |
| F1 estrellas | Bajo | `StarfieldTest` JVM; capa simple. |
| F2 Luna | Bajo-Medio | Ciclo de vida `release`; sin guard de estado. |
| F3 aurora | Medio | B6 + A2; paridad sobre-claimada. |
| F4 magnetosfera | Medio | Subconjunto (sin v2/funnel), blend distinto (B8). |
| F5 viento solar | Medio | A7 (unidades), falta río (C3). |
| F6a HF | Medio | B7; aproximación declarada. |
| F6b satélites | Medio | A6 (fuente TLE), B9 (J2). |
| F6c WSPR | Medio | HTML de terceros, cleartext acotado; parser/tests. |
| F7 post/grade | Medio | B8, C5; orden y curva distintos. |
| F7b/F7c paneles | Medio | Fuentes/caché nuevas; B4 sin tests. |
| Tests | Medio | B4: cobertura desigual. |

---

## Recomendaciones priorizadas (no implementadas)

**P1 (primero):**
1. Publicar todo parámetro de render como snapshot inmutable (A2) y usar `queueEvent` para mutaciones GL.
2. Definir `GlLayer` + `GlStateGuard` + `GlBuffer` compartidos y migrar las 6-13 capas (B1-B3, C5).
3. Separar `HudDataStore` (datos/TTL) de `UiSettings` (flags/grade/paneles), persistir con defaults OFF, y derivar el estado Compose de una única fuente (A3-A5, B5).
4. Cambiar la fuente TLE a GP CSV/OMM explícito (A6) y corregir las unidades de Parker (A7).

**P2:**
5. Declarar o alinear las divergencias de B6-B9 en cabeceras y en `PARITY-DESKTOP-PLAN`; no usar "paridad" sin alcance.
6. Añadir tests JVM puros para adaptadores nuevos con `HttpClient` fake y para planes/geometrías (B4).
7. Decidir la curva ACES y el orden de post (B8) antes de afirmar comparabilidad.

**P3:**
8. Limpiar nombres, campos muertos y drift documental (C1-C4).

---

## Verificado OK

- `feat/parity-desktop` @ `e17bb93`, árbol limpio.
- Cada renderer nuevo (`Aurora`, `Magnetosphere`, `SolarWind`, `HfTrace`, `Satellites`, `Wspr`) consume geometría pura en `core/` y tiene su `release()`; varios ya comparten el patrón `captureState/restoreState`.
- `WsprAdapter` cleartext está acotado por `network_security_config.xml:2-10` (solo wsprnet.org), no es cleartext global.
- `INTERNET`/`ACCESS_NETWORK_STATE` declarados (`AndroidManifest.xml:4-6`); no hay permisos de almacenamiento para caché interna.
- Adaptadores con caché/TTL y `Outcome` honesto (Live/Cached/Failed); no se inventan datos en los leídos.
- Geometrías puras con tests JVM para F3-F6c (`AuroraGeometryTest`, `MagnetosphereGeometryTest`, `SolarWindGeometryTest`, `HfTraceGeometryTest`, `SatelliteGeometryTest`, `WsprArcGeometryTest`, `ParkerGeometryTest`).

## No verificado / bloqueos

- **NO VERIFICADO**: build, `ctest`/`testDebugUnitTest` y conteo de tests en este HEAD; no se ejecutó nada (modo solo lectura).
- **NO MEDIBLE**: resultado visual real, comparación pixel a pixel con desktop, FPS/consumo, y si las capas se ven correctamente; sin captura reproducible ni dispositivo en esta revisión.
- **NO VERIFICADO**: que CelesTrak siga sirviendo `FORMAT=tle`; que Horizons acepte GET de forma estable; precisión frente a SGP4/J2.
- **HIPOTESIS**: impacto en runtime de la carrera A2 y de las divergencias de unidades A7.
- Los veredictos `*_verify_20261212.md` y la verificación en emulador citada en el plan son de otras sesiones; no se reutilizan como PASS.

**Sin PASS global/físico/visual.**
