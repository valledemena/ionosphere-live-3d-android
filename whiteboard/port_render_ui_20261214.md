# Backlog de portes render + UI: Desktop (C++) → Android (Kotlin/Compose) — 2026-12-14

Revisor: OpenCode (GLM 5.3 FLASH) · **SOLO LECTURA** (no modifiqué código). 
- Desktop: `C:\Users\unknown\Desktop\ionosphere-live-3d` (origin/master). 21 shaders (10 pares vert/frag).
- Android: `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt` (rama `feat/parity-desktop`).
- Estados: YA PORTADO / PORTABLE / NO PORTABLE / NO APLICA. Valor usuario (Alto/Medio/Bajo), esfuerzo (S/M/L).
- Evidencia: CONFIRMADO / HIPOTESIS / NO VERIFICADO. Sin PASS global.

---

## 1) Capas 3D del desktop que faltan en Android

| Capa | Estado | Valor | Esfuerzo | Dependencias | Evidencia desktop | Evidencia Android |
|---|---|---|---|---|---|---|
| Van Allen belts | PORTABLE | Alto | S | solo geometría declarada (2 anillos) | `src/Ionosphere/VanAllenBelts.cpp`, flag `vanAllenVisible` (`SettingsSchema.h`) | — (no existe) |
| West Ford ring | PORTABLE | Medio | S | geometría de anillo declarada | `src/Ionosphere/WestFordRing.cpp`, flag `westFordVisible` | — |
| CME front | PORTABLE | Alto | M | geometría esférica + color; Dst/progress del feed | `src/Ionosphere/CmeLayer.cpp`, flag `cmeLayerVisible` | — |
| Whistler sprites | PORTABLE | Bajo | M | billboards/partículas 2D | `src/Ionosphere/WhistlerLayer.cpp`, flag `whistlerVisible` | — |
| RefSheles (centro / arista) | PORTABLE | Medio | S | esferas de radio fijo | `src/Ionosphere/RefShells.cpp`, flag `refShellsVisible` | — |
| Heliosfera 3D + sondas | PORTABLE | Alto | L | `HeliosphereView.cpp` + `HeliosphereProbes.cpp`, flags `heliosphereView`/`probeMarkersEnabled`; requiere el render 3D no solo el panel 2D Parker | Android solo tiene `ParkerPanel` 2D | — |
| Geospace overlays (greyline/electrojet/dstRing) | PORTABLE | Medio | M | overlays geométricos declarados | `src/Ionosphere/GeospaceOverlays.cpp`, flags `greylineVisible`/`electrojetVisible`/`dstRingVisible` | — |
| Faraday rotación/polarización | PORTABLE | Bajo | M | overlay declarado | `src/Ionosphere/FaradayLayer.cpp`, flags `faradayVisible`/`faradayMode`/`faradayScale` | — |
| GridLayer / ionosonda 3D | PORTABLE | Bajo | L | grilla/etiquetas | `src/Ionosphere/GridLayer.cpp` | `StationPointsRenderer.kt` (parcial: solo puntos) |
| Lower/Mid iono (Es/D layers) | PORTABLE | Bajo | L | capas multi | `LowerIonoLayers.cpp`/`MidIonoLayers.cpp`, flags `es3dEnabled`/`dLayerEnabled` | — |

Ya portadas (PARIDAD): Aurora (`AuroraRenderer.kt`), Magnetosfera (`MagnetosphereRenderer.kt`), Viento solar declarado (`SolarWindRenderer.kt`), Ruta HF (`HfTraceRenderer.kt`), Arcos WSPR (`WsprArcsRenderer.kt`), Satélites (`SatellitesRenderer.kt`), Slice (`SliceLayerRenderer.kt`), Volumen (`VolumeLayerRenderer.kt`), starfield (`StarfieldRenderer.kt`), luna (`MoonRenderer.kt`), puntos ionosonda (`StationPointsRenderer.kt`).

---

## 2) Post-process que falta en Android

| Item | Estado | Valor | Esfuerzo | Evidencia desktop | Evidencia Android |
|---|---|---|---|---|---|
| Bloom por mips (down/up) | PORTABLE | Alto | M | `AppRender.cpp:132-139` `bloomMipEnabled`/`bloomDownShader`/`bloomUpShader` | `PostProcessChain.kt` solo H+V (threshold/horizontal/vertical), sin mips |
| DOF radial declarado | PORTABLE | Bajo | S | `shaders/composite.frag:17,81-96` `u_dofEnabled` | `GradePass.kt`/`PostProcessChain.kt` sin DOF |
| LUT 3D (color grade) | PORTABLE | Bajo | M | `shaders/composite.frag:15,100-102` `u_lutEnabled` + sampler3D | sin LUT |
| Modo atmósfera LUT (od de punto→sol) | PORTABLE | Medio | M | `shaders/atmosphere.frag:15-16,21,53-?` `u_lutMode=1`/`u_lutTex` (RG32F) + `Atmosphere.cpp` bake | `render/AtmoShaderSource.kt` solo modo High |
| Modo atmósfera physical sky (DW.42) | PORTABLE | Medio | L | `shaders/atmosphere.frag:15` `u_lutMode=2` | — |
| Modo atmósfera High (sustitución) | YA PORTADO | — | — | `atmosphere.frag` single-scattering | `AtmoShaderSource.kt` (CONFIRMADO, misma física plan 9.1, `ATM_R ~162 km`) |
| God rays post-ACES | YA PORTADO | — | — | `AppRender.cpp:399` | `PostProcessChain.kt` `godRaysProgram` |
| Grade (vignette/grano/CA) | YA PORTADO | — | — | `shaders/composite.frag` inline `u_grade` | `GradePass.kt` pase separado (fórmulas equivalentes) |

NOTA: el desktop hace bloom→ACES→grade→DOF→LUT en un solo `composite.frag`; Android lo reparte en passes separados (bloom→tonemap→grade→god-rays). El orden del grade tras tonemap coincide (CONFIRMADO). DOF y LUT3D son los dos huecos claros de post-processing.

---

## 3) Paneles / ventanas del desktop vs HUD móvil

| Panel desktop | Android | ¿Tiene sentido en móvil? | Estado |
|---|---|---|---|
| `SidePanel.cpp` (menú lateral) | `HudPanel.kt` drawer F8 | Sí | YA PORTADO (CONFIRMADO) |
| `GeospacePanel.cpp` | `GeospacePanel.kt` | Sí (resumen compacto) | YA PORTADO |
| `ParkerPanel.cpp` | `ParkerPanel.kt` (2D) | Sí | YA PORTADO |
| `VoyagerPanel.cpp` | `VoyagerPanel.kt` | Sí | YA PORTADO |
| `SolarImagesPanel.cpp` | `SolarImagePanel.kt` | Parcial (una imagen SDO; desktop muestra A304+HMIIF) | PORTABLE (añadir 2ª imagen HMIIF) |
| `StationPanel.cpp` | `StationPopup.kt` | Sí | YA PORTADO |
| `TimelineBar.cpp` | `TimeBar.kt` | Sí | YA PORTADO |
| `SunPanel.cpp` (detalles solar, regiones, X-ray, flares) | — | Parcial (en móvil: un readout compacto) | PORTABLE (Bajo valor / M esfuerzo) |
| Paneles de capas del desktop (por capa) | drawer con LayerStatus F8 | Sí | YA PORTADO (estructura) |
| Debug panel desktop (ImGui) | `DebugDataPanel.kt` (chip DBG) | Sí | SOLO-ANDROID (no hay equivalente desktop análogo) |

---

## 4) Top-5 de render/UI a portar primero

1. **Bloom por mips** (valor Alto, esfuerzo M) — mejora visual inmediata del halo/bloom; evidencia `AppRender.cpp:132` vs `PostProcessChain.kt` actual (solo H+V). Portal: 2-3 down/up passes reutilizando el quad/program pattern.
2. **Van Allen belts** (valor Alto, esfuerzo S) — dos anillos declarados, similar a `MagnetosphereRenderer`; gran impacto científico-visual con poco coste.
3. **CME front** (valor Alto, esfuerzo M) — frente esférico simple con el progreso Dst; añade dinámica de eyección al mapa en vivo.
4. **Modo atmósfera LUT** (`u_lutMode=1`) (valor Medio, esfuerzo M) — sustituye el single-scattering High por el lookup; paridad de calidad con desktop.
5. **DOF radial** (valor Bajo, esfuerzo S) — rápido de portar desde `composite.frag:85-96`; mejora en modo tour/cine, off por defecto.

Añadidos de UI de bajo coste a considerar tras el top-5: `SolarImagesPanel` HMIIF (2ª imagen), `dstRing`/`greyline` overlays (S-M), y `Whistler`/`RefShells` (S).

---

## Evidencia y límites
- CONFIRMADO: listas de capas/paneles y orden de post-process (bloom→ACES→grade→god-rays→DOF→LUT en desktop; bloom→tonemap→grade→god-rays en Android); desktop `composite.frag`/`AppRender.cpp`/`atmosphere.frag`; Android `PostProcessChain.kt`/`GradePass.kt`/`AtmoShaderSource.kt`.
- HIPOTESIS: esfuerzo relativo de cada porte (no medido en GPU Android); valor para el usuario estimado.
- NO VERIFICADO: paridad visual por píxel; rendimiento Android de los portes (sin emulador/dispositivo).

**Resumen**: 11 capas desktop sin portar (Van Allen, West Ford, CME, Whistler, RefShells, Heliosfera 3D, Geospace overlays, Faraday, Grid, Es/D); 5 huecos de post-process (bloom mips, DOF, LUT3D, atmósfera LUT/physical-sky); 1 panel parcial (Solar images HMIIF) + SunPanel opcional. Top-5: bloom mips, Van Allen, CME, atmósfera LUT, DOF.