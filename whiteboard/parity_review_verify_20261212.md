# Revisión de paridad Android F1–F7c (2026-12-12)

**Veredicto global: sin `PASS` global. Build y tests en verde; 0 hallazgos P0 (bloqueantes), 6 hallazgos P1.** Revisión de solo lectura sobre `feat/parity-desktop` en `HEAD e17bb93`; sin commits/push/emulador.

Categorías: `CONFIRMADO`, `HIPOTESIS`, `NO VERIFICADO`, `NO MEDIBLE`. Severidades: **P0** bloqueante, **P1** importante, **P2** menor.

## Evidencia ejecutada (CONFIRMADO)

```powershell
cd C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'; $env:ANDROID_HOME='C:\Users\unknown\AppData\Local\Android\Sdk'
.\gradlew.bat assembleDebug testDebugUnitTest --console=plain
.\gradlew.bat testDebugUnitTest --rerun-tasks --no-build-cache --console=plain
```

- `assembleDebug`: **BUILD SUCCESSFUL** (37 tareas).
- `testDebugUnitTest` (segunda corrida, sin caché): **BUILD SUCCESSFUL in 3m 46s — 64 ficheros, 403 tests, 0 fallos, 0 errores, 0 omitidos** (`RESUMEN-TESTS … tests=403`). La primera corrida salió `UP-TO-DATE` y no se aceptó como evidencia: se re-ejecutó todo.
- Commits de la rama sobre `origin/main`: `cdd29f9` F1/F2 base, `290c535` test estrellas, `b45532f` F3, `fcb6f59` F4, `d905a7b` F5, `0f5e150` F6a, `435a22c` endurecimiento GL, `540da01` F6b, `12b6ea2` F6c, `648fd87` F7a, `60a9fe7` F7b, `0d387c3` F7c‑1/2, `e17bb93` F7c‑3. Plan: `whiteboard/PARITY-DESKTOP-PLAN-20261211.md` (redactado antes de F4; su «Estado» solo llega a F3).
- Documentos de verificación previos leídos como contexto (no como evidencia nueva): `aurora3d/magnetosphere/solarwind/hftrace/satellites/wspr/postfx/parkerpanel/panels_verify_20261212.md`. Sus veredictos parciales (sin `PASS` visual/físico) siguen aplicando salvo donde `435a22c` cambió el código (restauración GL), re-verificado abajo.

## Comprobaciones transversales

### Flags OFF por defecto — CONFIRMADO

- `GlobeRenderer`: `aurora3dEnabled/magnetosphere3dEnabled/solarWind3dEnabled/hfTrace3dEnabled/satellites3dEnabled/wsprArcs3dEnabled = false` (líneas 182–242). `PostProcessChain.gradeEnabled = false` (`gl/PostProcessChain.kt:74`).
- `HudStore`: los 11 toggles en `false` (aurora…solarImagePanel, `ui/hud/HudStore.kt:114–233`). `GlobeScreen`: los 14 estados `remember { mutableStateOf(hudStore?.is…Enabled() ?: false) }` (líneas 95–129), grade a 0 por defecto.
- Excepciones preexistentes (no de la paridad): `bloomEnabled = measure?.bloom ?: true` (`GlobeRenderer.kt:87`) y god-rays por gate de sol; son comportamiento base, no capas F1–F7c.

### Sin datos no se dibuja — CONFIRMADO por lectura

- Capas F3–F6c: guards de programa/VAO/VBO a cero, geometría vacía, `count<2 || count%2!=0` y finitud de buffer/params en cada renderer (p.ej. `AuroraRenderer.kt:76,82,97`; `HfTraceRenderer.kt:86,111,124`; `SatellitesRenderer.kt:77,86,100`; `WsprArcsRenderer` con `captureState`). Host: `drawAurora` exige `auroraValues != null`; magnetosfera/viento exigen parámetros finitos presentes; HF exige `hfTraceValid` + extremos finitos; WSPR/sats reciben listas vacías al apagar.
- Datos: los adapters F6/F7 (`TleAdapter`, `WsprAdapter`, `VoyagerAdapter`) solo almacenan en cache con datos válidos no vacíos y degradan a `Cached(stale)`/`Failed` sin inventar. Excepción de diseño declarada: sanitizaciones de geometría (defaults/clamps en `SolarWindGeometry`, `ParkerGeometry`, `HfTraceGeometry`) que convierten entrada inválida en geometría declarada, no en ausencia — ver hallazgos por fase.

### Restauración de estado GL: declarado vs real — CONFIRMADO con brecha

- **CONFIRMADO (post `435a22c`):** `AuroraRenderer`, `MagnetosphereRenderer`, `SolarWindRenderer`, `HfTraceRenderer`, `SatellitesRenderer`, `WsprArcsRenderer` capturan y restauran vía `captureState()/restoreState()` (blend+ecuación, depth test/mask, programa, VAO, array buffer). Esto corrige lo señalado en las verificaciones F3–F6a previas.
- **P1‑1 — `PostProcessChain` no restaura pese a su KDoc.** `gl/PostProcessChain.kt:16` afirma «Todo el estado GL que toca se restaura», pero `render()` deshabilita depth test y blend (`:214-215`) sin capturar el estado previo, deja la unidad de textura activa y delega en el host (`GlobeRenderer.kt:584,593-595`) para viewport/depth/blend. Funciona dentro de este host; el contrato escrito es falso y la cadena no es reutilizable fuera de él.
- **P2‑1 — Sin `captureState`:** `StarfieldRenderer`, `SliceLayerRenderer`, `VolumeLayerRenderer`, `StationPointsRenderer` (resets ciegos `glDepthMask(true)`/`glDisable(GL_BLEND)`/`glUseProgram(0)`); `MoonRenderer` no toca blend/depth pero deja el programa ligado y solo desbinda VAO/textura (`gl/MoonRenderer.kt:87-92`). Son capas base anteriores a la paridad; el riesgo es el mismo: contaminación silenciosa si el llamante no repone.

### Consistencia HudStore ↔ GlobeScreen — CONFIRMADO con brecha F7c

- F1–F7a: patrón uniforme en las tres capas (estado `@Volatile` en `HudStore` + `remember` inicializado desde el store en `GlobeScreen` + setter en ambos sentidos + `setShow*` en `GlobeSurfaceView`/`GlobeRenderer`). Los 11 toggles tienen el par completo verificado por grep.
- **P1‑2 — F7c fuera del grafo:** `GlobeScreen.kt:125` crea `VoyagerAdapter(http = OkHttpHttpClient())` **sin cache** (`cache=null` por defecto del constructor) pese a que el adapter implementa TTL/cache de 6 h: la lógica de cache es código muerto en producción. `GlobeScreen.kt:131-132` crea `SdoImageAdapter(cacheDir=…)` con cliente propio e disco propio. Ninguno cuelga del `HudStore` (sin slot, sin TTL central, sin `start/stop` foreground): el ciclo de vida queda ligado a la composición (`remember`), no al del resto de datos.
- **P1‑3 — Alcance F7c distinto del desktop (declarado en comentarios, no en UI):** F7c‑2 Geospace es «resumen de datos existentes» (sin adapters CME/storm/DONKI en Android); F7c‑3 monta solo SDO, mientras el panel desktop `SolarImagesPanel` muestra LASCO C2 + D‑RAP (otro adapter). No es un defecto oculto — los comentarios lo dicen — pero la paridad nominal F7c vs desktop es parcial.

### Los tests JVM cubren lo que dicen — CONFIRMADO con huecos

- Cobertura real ejecutada (conteo por clase en la corrida sin caché): geometrías puras con tests conductuales buenos (`HfTraceGeometryTest` 7: distancias conocidas/simetría de layout/extremos/finitud; `SatelliteGeometryTest` 6: parseo ISS real, checksum, propagación periódica, cotas; `ParkerGeometryTest` 4; `WsprArcGeometryTest` 5; `HorizonsParseTest` 5; `ToneMapPassTest` 5; `PostGradeTest` 6; `SolarWindGeometryTest` 5; `MagnetosphereGeometryTest` 6; `StarfieldTest` 3; `OffscreenSurfaceTest` 5: tamaños, clamp de muestras, guarda half-float).
- **Huecos (P2‑2):** cero tests de renderers GL (ningún `*RendererTest`); sin test de `MoonRenderer`, `VoyagerAdapter` (solo su parser), paneles F7b/F7c como UI, ni de la cadena `PostProcessChain` (tone sí tiene espejo `toneCurve`, grade sí tiene `PostGradeTest`, pero ping-pong/resize/blit no). Todo lo visual/físico queda `NO VERIFICADO` en esta revisión.

## Resultado por fase

| Fase | Veredicto | Evidencia / hallazgos |
|---|---|---|
| F1 Estrellas | CON HALLAZGOS | `StarfieldTest` 3/3 (determinismo, unitariedad). P2‑1: renderer sin captura de estado. Sin captura visual re-verificada aquí. |
| F2 Luna | CON HALLAZGOS | Modelo declarado 60 `R_E` en `MoonRenderer.kt:152-156`, textura `srgb=true`. P2‑1: deja programa ligado; sin test propio. |
| F3 Aurora | OK | Geometría+renderer con captura de estado post‑`435a22c`, guards de vacío/finitud, adapter con cache testeado (2+2). La verificación en emulador citada en el plan (12 586 px) es histórica, no re-ejecutada: visual = `NO VERIFICADO` aquí. |
| F4 Magnetosfera | CON HALLAZGOS | `MagnetosphereGeometryTest` 6/6 (subsolar, finitud, clamp de presión floor, Bz). Alcance: magnetopausa+dipolo; sin funnel si el desktop lo incluía separado — `NO VERIFICADO` contra `App.cpp` en esta revisión. |
| F5 Viento solar | CON HALLAZGOS | `SolarWindGeometryTest` 5/5. P2‑3: sanitización a defaults (400/5/0) en geometría frente al gate estricto del panel F7b: dos semánticas de «sin dato» conviven declaradas. |
| F6a HF | CON HALLAZGOS | `HfTraceGeometryTest` 7/7 con distancias conocidas. Aproximación declarada: `foF2/hm` uniformes por salto (sin grids reales) — honesto en código, limitado como paridad física. |
| F6b Satélites | CON HALLAZGOS | `SatelliteGeometryTest` 6/6 (ISS real, periodo, cotas). **P1‑4:** `TleAdapter.kt:68` sirve `Cached(stale=true)` sin techo de edad (fallback infinito; desktop acota a 72 h). |
| F6c WSPR | OK | `WsprArcGeometryTest` 5/5; la geometría descarta `age>TTL` (`WsprArcGeometry.kt:205`), mejor que el suelo de alfa desktop. Color/cap/simetría testeados. |
| F7a Grade | CON HALLAZGOS | `PostGradeTest` 6/6 puras. **P1‑1** (arriba). P2‑4: `toneCurve` con entrada negativa devuelve blanco (replicado en verificación F7; contrato puro sin clamp de entrada). P2‑5: con `bloomStrength=0` se siguen ejecutando umbral+H+V (`GlobeRenderer.kt:578` solo pone la ganancia a 0). |
| F7b Parker | CON HALLAZGOS | `ParkerGeometryTest` 4/4 y gate `hasWind` correcto en el panel (`ParkerPanel.kt:86-88`). **P1‑5:** sin polaridad de Bx ni aviso de cruce reciente (presentes en el panel desktop). P2‑6: `ParkerGeometry` clampea velocidad a [200,1200] y NaN→400 internamente (declarado en su test), divergiendo del modelo pineado sin clamp. |
| F7c‑1 Voyager | CON HALLAZGOS | `HorizonsParseTest` 5/5. **P1‑2:** cache muerta en producción (`GlobeScreen.kt:125`); petición GET frente al POST desktop, sin verificar en vivo. **P1‑3** (parcial). |
| F7c‑2 Geospace | CON HALLAZGOS | **P1‑3:** solo resumen de datos existentes; sin adapters CME/storm/DONKI (no existen en `data/source/`). Sin tests propios localizados. |
| F7c‑3 SolarImages | CON HALLAZGOS | **P1‑3:** monta SDO (`SdoImageAdapter`), no LASCO C2/D‑RAP del panel desktop. Decode fuera del hilo GL por diseño del adapter; sin test de adapter localizado. |

Totales: **P0 = 0 · P1 = 6 · P2 = 6 líneas** (P2‑1…P2‑6 arriba; P2‑2 es el hueco global de tests de renderer/UI).

## HIPOTESIS

- El corte actual compila y pasa tests en un dispositivo real igual que en JVM; no ejecutado aquí en emulador por reglas de la tarea.
- Las reducciones de alcance F7c fueron decisiones conscientes del implementador (comentarios en `GlobeScreen.kt:123-129`); la revisión las constata, no las juzga como ocultación.

## NO VERIFICADO

- Nada visual: sin captura GPU/emulador en esta revisión, ningún `PASS` visual de F1–F7c (la cita del plan para F3 es histórica).
- Respuestas reales de red (Horizons GET vs POST, WSPRnet, SDO/Sol, ENLIL) y tamaños/formatos en dispositivo.
- Paridad píxel a píxel con desktop/web (curvas ACES y gamma difieren por diseño, ya documentado en F7).

## NO MEDIBLE

- Frame-time/memoria de la cadena completa con todas las capas encendidas; coste del resize con recreación de FBOs y programas.
- Exactitud física de cada capa frente a su fuente (modelos declarados visuales en F3–F7).

**Veredicto:** implementación sólida y honesta en datos (flags OFF, sin inventar, tests puros reales: 403/403), con deuda concentrada en tres frentes: contrato de restauración del post-proceso (P1‑1), wiring/ciclo de vida F7c fuera del grafo común (P1‑2/P1‑3) y alcance F7b/F7c reducido frente al panel desktop (P1‑3/P1‑5). Ningún bloqueante de build ni de regresión detectado.
