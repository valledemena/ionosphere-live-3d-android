# Comparación de render GL y UI: Desktop (C++) vs Android (Kotlin/Compose) — 2026-12-13

Revisor: OpenCode (GLM 5.3 FLASH) · **SOLO LECTURA** (no modifiqué código). 
- Desktop referencia: `C:\Users\unknown\Desktop\ionosphere-live-3d` (origin/master).
- Android: `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt` (rama `feat/parity-desktop`).
- Evidencia declarada por categoría: CONFIRMADO / HIPOTESIS / NO VERIFICADO / NO MEDIBLE. Sin PASS global.

Clasificación: PARIDAD / DIVERGENCIA DECLARADA / DIVERGENCIA NO DECLARADA / HUECO / SOLO-ANDROID.

---

## 1) Tabla de capas 3D y paneles

### 1.1 Capas 3D

| Capa | Desktop (C++) | Android (Kotlin) | Clasificación | Flags / default |
|---|---|---|---|---|
| Fondo estelar | `shaders/star.frag` / `showStars` | `gl/StarfieldRenderer.kt` | PARIDAD | desktop `showStars`; Android `stars` siempre dibujada (sin flag) |
| Luna | (visual vía escena; flag `moonCrossingEnabled`) | `gl/MoonRenderer.kt` | DIVERGENCIA DECLARADA | Android orbita modelo 60 R_E declarada (`MoonRenderer.kt:153-155`) |
| Puntos ionosonda | `IonosondeLayer.cpp` (`giroStationsVisible`) | `gl/StationPointsRenderer.kt` | PARIDAD (aprox.) | Android `stationsEnabled` |
| Aurora (óvalo) | `AuroraCurtains.cpp` (`auroraCurtainsEnabled`/`auroraVisible`) | `gl/AuroraRenderer.kt` | PARIDAD | Android `aurora3dEnabled=false` |
| Magnetosfera | `MagnetosphereLayer.cpp` (`magnetosphereVisible`) | `gl/MagnetosphereRenderer.kt` | PARIDAD | `magnetosphere3dEnabled=false` |
| Viento solar (river + flechas) | `SolarWindRiver.cpp` + `SolarWindLayer.cpp` (`swRiverVisible`/`swArrowsVisible`) | `gl/SolarWindRenderer.kt` (flechas+espiral) | DIVERGENCIA DECLARADA | `solarWind3dEnabled=false`; Android no separa river/flechas/HCS |
| Ruta HF | `HFTraceLayer.cpp` (`hfTraceVisible`) | `gl/HfTraceRenderer.kt` | PARIDAD | `hfTrace3dEnabled=false` |
| Arcos WSPR | `WsprArcs.cpp` | `gl/WsprArcsRenderer.kt` | PARIDAD | `wsprArcs3dEnabled=false` |
| Satélites | `SatellitesLayer.cpp` (`satellitesVisible`) | `gl/SatellitesRenderer.kt` | PARIDAD | `satellites3dEnabled=false` |
| Cortina Ne(h) (slice) | `SliceLayer.cpp` | `gl/SliceLayerRenderer.kt` | PARIDAD | `SLICE_VISIBLE_DEFAULT=false` |
| Volumen Ne(h) | `VolumeRenderer.cpp` (`volumeVisible`) | `gl/VolumeLayerRenderer.kt` | PARIDAD | `VOLUME_VISIBLE_DEFAULT=false` |
| **Van Allen belts** | `VanAllenBelts.cpp` (`vanAllenVisible`) | — | **HUECO** | — |
| **West Ford ring** | `WestFordRing.cpp` | — | **HUECO** | — |
| **CME** | `CmeLayer.cpp` (`cmeLayerVisible`) | — | **HUECO** | — |
| **Whistler** | `WhistlerLayer.cpp` | — | **HUECO** | — |
| **RefShells** | `RefShells.cpp` (`refShellsVisible`) | — | **HUECO** | — |
| **Heliosphere 3D** | `HeliosphereView.cpp` + `HeliosphereProbes.cpp` (`probeMarkersEnabled`) | — (solo panel 2D Parker) | **HUECO** | — |
| **Faraday** | `FaradayLayer.cpp` (`faradayVisible`) | — | **HUECO** | — |
| **GridLayer / ionosonde 3D** | `GridLayer.cpp` | — | **HUECO** | — |
| **Lower/Mid iono (Es/D)** | `LowerIonoLayers.cpp` / `MidIonoLayers.cpp` (`es3dEnabled`, `dLayerEnabled`) | — | **HUECO** | — |
| **GeospaceOverlays** (greyline/electrojet/dstRing) | `GeospaceOverlays.cpp` (`greylineVisible`, `electrojetVisible`, `dstRingVisible`) | — | **HUECO** | — |

### 1.2 Paneles / UI

| Panel | Desktop (C++) | Android | Clasificación |
|---|---|---|---|
| HUD Kp/Dst/foF2 | `AppRender` (ImGui) / `SidePanel.cpp` | `ui/hud/HudPanel.kt` + `HudDst/HudKp/HudFoF2` | PARIDAD |
| Menú lateral | `SidePanel.cpp` (`((F8))`) | `ui/hud/HudPanel.kt` (drawer colapsable) | PARIDAD |
| Cortina/volumen readout | `HudSlice`/`HudVolume` (ImGui readout) | `ui/hud/HudSlice.kt`/`HudVolume.kt` | PARIDAD |
| Popup estación | — | `ui/hud/StationPopup.kt` | **SOLO-ANDROID** (o equivalente desktop `StationPanel.cpp`) → PARIDAD con `StationPanel.cpp` |
| Parker 2D | `UI/ParkerPanel.cpp` | `ui/hud/ParkerPanel.kt` | PARIDAD |
| Voyager | `UI/VoyagerPanel.cpp` | `ui/hud/VoyagerPanel.kt` | PARIDAD |
| Geospace resumen | `UI/GeospacePanel.cpp` | `ui/hud/GeospacePanel.kt` | PARIDAD |
| Solar images | `UI/SolarImagesPanel.cpp` | `ui/hud/SolarImagePanel.kt` | PARIDAD |
| Sun / Timeline | `UI/SunPanel.cpp` / `TimelineBar.cpp` | `ui/hud/TimeBar.kt` | PARIDAD (TimeBar); SunPanel → no visto en Android → **HUECO** |
| Debug panel | — (desktop ImGui `ShowDemo/Debug`) | `src/debug/.../DebugDataPanel.kt` | **SOLO-ANDROID** (no hay equivalente desktop debug análogo en la lista) |

---

## 2) Atmosfera y post-process

### 2.1 Atmosfera
- **Desktop**: `shaders/atmosphere.frag` — single scattering Rayleigh/Mie con sombra dura del terminador, unidades R_E=1, `u_lutMode` (0 = High, 1 = LUT, 2 = physical sky DW.42).
- **Android**: `render/AtmoShaderSource.kt` — single scattering Rayleigh/Mie, `ATM_R ~162 km`, misma física "plan 9.1". **No** implementa los modos LUT (1) ni physical sky (2) del desktop.
- Clasificación: **DIVERGENCIA DECLARADA (subset)** — el modo High coincide, faltan LUT y physical sky.

### 2.2 Post-process (bloom / ACES / god rays / grade)
- **Desktop** `shaders/composite.frag` hace TODO en un solo pase: `scene + bloom(additivo) → acesFilm(exposure 1.12) → sRGB pow(1/2.2) → grade (CA/vignette/grain inline) → DOF (u_dofEnabled) → LUT3D (u_lutEnabled)`. Después el composite va a `compFBO` y **god-rays se dibujan tras el composite** (`AppRender.cpp:399`) → default FB.
- **Android** `gl/PostProcessChain.kt`: pases separados `bloom (umbral+H+V) → tone map (ACES+sRGB) → GradePass (vignette/grain/CA) → god-rays → present`, todo con `GL_LINES/quad` y restauración de estado.
- **Orden del grade**: ambos aplican el grade DESPUÉS del tone map (LDR). Desktop inline en composite; Android pase aparte. → **PARIDAD de orden**, divergencia estructural DECLARADA (pase separado vs inline).
- **Fórmulas del grade**: coinciden (`vignette smoothstep(0.35,0.85)`, `grain fract(sin((u+t)*12.9898+(v+t)*78.233)*43758.5453)`, `CA (uv-0.5)*amount`); desktop CA re-muestrea con `gradeAt` (aplica bloom+tonemap dentro del sample), Android CA muestrea el LDR ya gradeado → **DIVERGENCIA NO DECLARADA** (leve, P3).
- **Defaults / gating**: desktop `u_grade` OFF por defecto; Android `gradeEnabled = false` OFF; coexiste una auditoría que pone defaults 0.35/0.05/0.005 al primer ON. Con OFF ambos son idénticos. → PARIDAD.
- **DOF** (`u_dofEnabled`) y **LUT3d** (`u_lutEnabled`): existen en desktop, **no** en Android → **HUECO**.
- **God rays**: ambos post-ACES sobre el LDR gradeado. PARIDAD.
- **Bloom**: tanto desktop como Android hacen H+V (Android umbral+H+V en 3 pases; desktop bloom.frag + bloomDown/Up mip). Android no implementa los mip (`bloomMipEnabled`). → DIVERGENCIA DECLARADA (sin mips, solo H+V).

---

## 3) Hallazgos concretos

### P0 — ninguna.
(No se encontró un incumplimiento que corrompa datos o provoque crash en el camino comparado; ambos compilan/asan el build.)

### P1
- **P1-A — DOF y LUT3D ausentes en Android** (desktop `composite.frag` `u_dofEnabled`/`u_lutEnabled`; Android `PostProcessChain` no los tiene). Diferencia de salida visible si el desktop activa DOF/LUT; en Android no existe ese control. HUECO declarado en el informe pero no documentado como tal en el código Android → **DIVERGENCIA NO DECLARADA / HUECO**. Fichero: `gl/PostProcessChain.kt` (no hay pase DOF/LUT).

### P2
- **P2-A — Modos de atmósfera LUT / physical sky sin Android**. Desktop `atmosphere.frag` `u_lutMode=1/2`; Android `AtmoShaderSource` solo el modo High. → **DIVERGENCIA NO DECLARADA** (el modo High es paridad, faltan los otros dos). `render/AtmoShaderSource.kt`.
- **P2-B — Van Allen / West Ford / CME / Whistler / RefShells / Heliosphere 3D / Grid / Faraday / Lower/Mid iono / GeospaceOverlays sin capa Android**. → **HUECO**. En desktop están gated (flags) y físicamente visibles; Android no tiene equivalente. Impacto: menor paridad visual, no bug.
- **P2-C — Separación viento solar river/flechas/HCS**. Desktop `SolarWindRiver` + `SolarWindLayer` (swRiverVisible/swArrowsVisible); Android un único `SolarWindRenderer` que dibuja flechas+espiral. → **DIVERGENCIA DECLARADA** (Android combina; el panel/geometría lo declara). `gl/SolarWindRenderer.kt`.

### P3
- **P3-A — CA del grade Android muestra LDR ya gradeado; desktop re-muestrea con `gradeAt` (incluye bloom+tonemap)**. Diferencia numérica sutil en bordes. → **DIVERGENCIA NO DECLARADA**. `gl/GradePass.kt` vs `shaders/composite.frag` (líneas 61-67).
- **P3-B — Bloom sin mips en Android**. Desktop `bloomMipEnabled` (down/up); Android solo H+V. → DIVERGENCIA DECLARADA (documentada en `PostProcessChain`), impacto de calidad menor.
- **P3-C — `SunPanel` desktop sin equivalente Android** (más allá del TimeBar) y `StationPanel` desktop mapeado a `StationPopup` Android (paridad funcional). → HUECO/menor.

---

## 4) Evidencia / límites
- CONFIRMADO: tablas de capas/paneles y orden de pases (desktop `AppRender.cpp` composite→godrays; Android `PostProcessChain` bloom→tonemap→grade→godrays); fórmulas del grade (desktop `composite.frag`, Android `GradePass`); atmósfera single-scattering en ambos.
- HIPOTESIS: la CA del grade Android es numéricamente distinta al `gradeAt` del desktop (no medido en GPU); el impacto del DOF/LUT ausentes en Android (no se puede A/B en local).
- NO VERIFICADO: paridad visual por píxel (sin emulador/dispositivo); flags exactos on/off por defecto del desktop en `Tour.h` para todas las capas.
- NO MEDIBLE: rendimiento relativo; brillo/color final en pantalla.

**Resumen**: P0=0 · P1=1 · P2=3 · P3=3. Sin PASS global. Los HUECOs principales son Van Allen, West Ford, CME, Whistler, RefShells, Heliosphere 3D, Grid/Faraday/ionosfera 3D, GeospaceOverlays, y los modos LUT/physical-sky de atmósfera + DOF/LUT3D del post-process.