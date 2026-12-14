# F10 Backlog de portes desktop -> Android (2026-12-14)

- **Desktop**: `C:\Users\unknown\Desktop\ionosphere-live-3d`, referencia `origin/master = 4c6e3cd`. 225 ficheros en `src/`: Data 85, Ionosphere 49, Utils 44, UI 16, Globe 8, Render 8, lib 7, raíz App 7 + `main.cpp`.
- **Android**: `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`, rama `feat/parity-desktop`, **HEAD `49e0750`**. ≈100 ficheros Kotlin en `main` (gl, core, core/iono, data/{model,net,source}, render, ui/hud, ui, debug).
- **Modo**: solo lectura. Sin builds, sin emulador/móvil, sin commits ni push. No se modificó código.
- **Categorías**: `CONFIRMADO` (evidencia de ficheros/código), `HIPOTESIS` (requiere medir), `NO VERIFICADO` (no comprobado), `NO MEDIBLE` (sin GPU/dispositivo).
- **Sin PASS global/físico/visual.** La existencia de un fichero Android se cita como evidencia de porte parcial, no de paridad de comportamiento.

Estados: `YA PORTADO` / `PORTABLE` / `NO PORTABLE` / `NO APLICA`.
Valor: alto/medio/bajo. Esfuerzo: S/M/L.

---

## 1) Backlog priorizado en 3 olas

### Dependencias entre elementos (resumen)

```
FetchGate + cache en disco  ->  todos los adaptadores
TLE GP CSV/OMM              ->  satélites (J2, anillos)
IGRF completo               ->  cortinas de aurora, Van Allen, magnetosfera v2
IonosondeData (foF2/hmF2)   ->  Circuit HF -> HfCircuitMath -> HUD Circuit
Dst/Kp/Sol/AE               ->  overlays Geospace, LUF aproximada
FieldLineModel + Transport  ->  magnetosfera v2/funnel -> cadena cusp/mouth
F4+F5+F6a (marcos)           ->  río de partículas + cúspide
GloTEC + TecCache           ->  capas TEC -> IRTAM
PostProcessChain (FBOs)     ->  mips de bloom, LUT 3D, DOF
```

### OLA 1 - alto valor / bajo esfuerzo (hacer primero)

| ID | Elemento | Estado | Valor | Esf. | Qué falta / por qué importa | Dependencias | Evidencia desktop -> Android | Cat. |
|---|---|---|---|---|---|---|---|---|
| P1-01 | Overlays Geospace (anillo Dst + grayline) | PORTABLE | alto | S | Falta el anillo Dst y la banda del terminador; los datos ya están en `HudStore`. Se ve de inmediato sobre el globo. | `DstAdapter`, `SolarPosition` | `Ionosphere/GeospaceOverlays.{h,cpp}` -> `ui/hud/GeospacePanel.kt` (solo texto) | CONFIRMADO |
| P1-02 | Van Allen belts | PORTABLE | medio | S | Falta la capa de toros (`L=1.5` y `4.2−0.08·Kp`) con eje IGRF; Kp/RBE ya llegan. | `kp()`, eje dipolar | `Ionosphere/VanAllenBelts.{h,cpp}` -> ninguno | CONFIRMADO |
| P1-03 | Solar imagery LASCO C2 + D-RAP | PORTABLE | medio | S-M | Hoy solo SDO. Falta el par LASCO/D-RAP con caché binaria y decode fuera del hilo principal. | `HttpClient`, `NetCache`, `BitmapFactory` | `Data/SolImageAdapter.{h,cpp}` -> `ui/hud/SolarImagePanel.kt` (SDO) | CONFIRMADO |
| P1-04 | FetchGate + caché en disco | PORTABLE | alto | S-M | Hoy `InMemoryCache` y sin backoff/sidecar: se pierde offline al morir el proceso y se puede martillear un 403. Es base de todos los adaptadores. | `NetCache`, `FileNetCache` | `Data/FetchGate.{h,cpp}`, `FetchState.{h,cpp}` -> `data/net/NetCache.kt`, `MainActivity.kt:226` | CONFIRMADO |
| P1-05 | Anillo terminador | PORTABLE | bajo | S | Falta el anillo día/noche; la atmósfera ya tiene `sunDir`. | `sunDir` | `Globe/Terminator.{h,cpp}` -> `GlobeRenderer` (parcial) | CONFIRMADO |
| P1-06 | West Ford ring | PORTABLE | bajo | S | Falta la geometría histórica; no requiere datos externos. | ninguna | `Ionosphere/WestFordRing.{h,cpp}` -> ninguno | CONFIRMADO |
| P1-07 | RBE adapter (DONKI) | PORTABLE | bajo | S | Falta JSON RBE; alimenta el glow del cinturón externo. | `HttpClient` | `Data/RbeAdapter.{h,cpp}` -> ninguno | CONFIRMADO |
| P1-08 | Sun panel (disco SDO + ARs) | PORTABLE | medio | S-M | Hoy solo la imagen SDO; faltan regiones activas y texto de disco solar. | `SdoImageAdapter`, `sunspots` | `UI/SunPanel.cpp` -> `SolarImagePanel.kt` | CONFIRMADO |
| P1-09 | Circuit HUD + muestreo por salto | PORTABLE | alto | S-M | `HfCircuitMath` ya existe; falta cablear `hopSamples` al renderer, la sección Circuit y el término SID X-ray. | `HfCircuitMath`, `IonosondeData`, `HfTraceRenderer` | `Ionosphere/HFTraceLayer.cpp`, `AppRender.cpp:2270` -> `core/HfCircuitMath.kt`, `gl/HfTraceRenderer.kt` | CONFIRMADO |
| P1-10 | Retardo L1->Tierra | PORTABLE | medio | S | Falta el retardo del viento desde L1 para frescura/edad; hoy se usa el timestamp tal cual. | `SpaceWeatherWind.t` | `Utils/SolarWindDelay.h` -> `ui/hud/StalePolicy.kt` (parcial) | CONFIRMADO |
| P1-11 | Export CSV/PNG declarado | PORTABLE | bajo | S-M | Hay captura PNG; falta CSV y un export honesto de rejillas. | `captureFrame` | `Utils/Exporter.{h,cpp}` -> `GlobeRenderer.captureFrame` | CONFIRMADO |
| P1-12 | TLE GP CSV/OMM | PORTABLE | medio | S | Hoy `FORMAT=tle` en desuso; el CSV admite NORAD de 6 dígitos y no se agotó. | `TleAdapter` | `Data/TleAdapter.h:18-24` -> `data/source/TleAdapter.kt:12` | CONFIRMADO |
| P1-13 | Flare adapter + lista | PORTABLE | medio | S-M | Falta DONKI FLR; `DstAdapter` ya trae GST. | `HttpClient` | `Data/FlareAdapter.{h,cpp}` -> `DstAdapter.kt` (solo GST) | CONFIRMADO |
| P1-14 | Deriva J2 en satélites | PORTABLE | bajo | S | La propagación Android no aplica J2; el desktop sí. Mejora posición visual. | `SatelliteGeometry` | `Data/OrbitProp.cpp:209-214` -> `core/SatelliteGeometry.kt` | CONFIRMADO |
| P1-15 | Provider status | PORTABLE | bajo | S | Falta matriz de proveedores; `LayerStatus` cubre capas, no fuentes. | `LayerStatus` | `Data/ProviderStatus.{h,cpp}` -> `core/LayerStatus.kt` (parcial) | CONFIRMADO |

### OLA 2 - valor medio / esfuerzo medio

| ID | Elemento | Estado | Valor | Esf. | Qué falta / por qué importa | Dependencias | Evidencia desktop -> Android | Cat. |
|---|---|---|---|---|---|---|---|---|
| P2-01 | HF ribbon + pulso + LUF con SID | PORTABLE | alto | M | Hoy polilínea; faltan ribbon camera-facing, pulso viajero y LUF con flare X-ray. | P1-09 | `HFTraceLayer.cpp` -> `HfTraceRenderer.kt` | CONFIRMADO |
| P2-02 | Cortinas de aurora | PORTABLE | alto | M | Hoy óvalo `GL_LINES`; faltan quads por celda con bandas de altura y eje de campo. | IGRF, OVATION | `Ionosphere/AuroraCurtains.{h,cpp}` -> `AuroraRenderer.kt` | CONFIRMADO |
| P2-03 | Magnetosfera v2 + funnel + mouth | PORTABLE | medio | M | Faltan `FieldLineV2`, `mouthFunnel` y la cadena `entrySm`/`cuspMouth`. | `FieldLineModel`, `SolarWindTransport` | `Ionosphere/MagnetosphereLayer.cpp:409-518` -> `MagnetosphereGeometry.kt` | CONFIRMADO |
| P2-04 | Capa D / Es 3D (lower iono) | PORTABLE | medio | M | Falta la capa D (~80 km); Es requiere `foEs` ausente en Android. | X-ray; `foEs` (falta) | `Ionosphere/LowerIonoLayers.{h,cpp}` -> ninguno | CONFIRMADO |
| P2-05 | CME layer + adapter | PORTABLE | medio | M | Falta frente ENLIL y su adapter CCMC. | `HttpClient` | `Data/CmeAdapter.cpp`, `Ionosphere/CmeLayer.cpp` -> ninguno | CONFIRMADO |
| P2-06 | Geospace panel completo | PORTABLE | medio | M | Hoy resumen; faltan secciones CME/NWS/flares/RBE y sparkline de sesión. | `HudStore` | `UI/GeospacePanel.cpp` -> `GeospacePanel.kt` | CONFIRMADO |
| P2-07 | AE adapter + electrojet real | PORTABLE | medio | M | Falta AE de Kyoto; el electrojet usa proxy de Kp. | `HttpClient` | `Data/AeAdapter.{h,cpp}` -> `HudDst.kt` (texto) | CONFIRMADO |
| P2-08 | IGRF completo (NMAX=13) | PORTABLE | medio | M | Hoy solo `g1` inline; el eje/cortinas pueden ganar con el modelo completo. | coeficientes IGRF | `Utils/Igrf.{h,cpp}` -> `MagnetosphereGeometry.kt:62-65` | CONFIRMADO |
| P2-09 | Topside NeQuick | PORTABLE | medio | M | Falta el perfil topside en volumen/TEC. | `LayerProfile` | `Utils/TopsideNeQuick.h` -> `core/iono/LayerProfile.kt` (parcial) | CONFIRMADO |
| P2-10 | Tour guiado | PORTABLE | medio | M | Falta el tour/overlay de onboarding. | F8, `HudPanel` | `Utils/Tour.h` -> ninguno | CONFIRMADO |
| P2-11 | Heliosphere probes | PORTABLE | bajo | M | Faltan sondas 3D; la Luna ya existe. | `VoyagerAdapter` | `Ionosphere/HeliosphereProbes.{h,cpp}` -> `MoonRenderer.kt` (parcial) | CONFIRMADO |
| P2-12 | Anillos orbitales de satélites | PORTABLE | bajo | M | Faltan anillos (subconjunto determinista, máx 150). | P1-14 | `Ionosphere/SatellitesLayer.cpp` -> `SatellitesRenderer.kt` | CONFIRMADO |
| P2-13 | Post FX: mips bloom, LUT 3D, DOF | PORTABLE | medio | M | Faltan bloom multi-mip, LUT 3D y DOF; el grade ya está. | `PostProcessChain` | `shaders/composite.frag` -> `PostProcessChain.kt` | CONFIRMADO |
| P2-14 | Temporal accumulation (TAA) | PORTABLE | medio | M | Falta TAA sin reproyección (desktop DW.22); suaviza ruido. | FBOs | `AppRender.cpp` (temporal) -> `PostProcessChain.kt` | CONFIRMADO |
| P2-15 | RefShells | PORTABLE | bajo | S-M | Faltan cáscaras de referencia. | `GridLayer` | `Ionosphere/RefShells.{h,cpp}` -> ninguno | CONFIRMADO |
| P2-16 | Ionosonde layer completo | PORTABLE | bajo | M | Hoy puntos/popup; faltan esferas de capa y Ebro directo. | `IonosondeData` | `Ionosphere/IonosondeLayer.cpp` -> `StationPointsRenderer.kt` | CONFIRMADO |
| P2-17 | Helpers de rejilla compartidos | PORTABLE | bajo | S | Convenciones duplicadas en cada geometría; unificar `GridCoords/GridDistance/StationMerge`. | core | `Utils/Grid*.h`, `StationMerge.h` -> varios `core/*.kt` | CONFIRMADO |

### OLA 3 - alto esfuerzo o bajo valor

| ID | Elemento | Estado | Valor | Esf. | Qué falta / por qué importa | Dependencias | Evidencia desktop -> Android | Cat. |
|---|---|---|---|---|---|---|---|---|
| P3-01 | Río de viento solar + cadena cúspide | PORTABLE | alto | L | Falta la simulación de 400 partículas, captura/cúspide, transporte y visual. Alto valor, pero exige marcos y pre-registro cerrados. | F4+F5+F6a | `Ionosphere/SolarWindRiver.cpp`, `SolarWindRiverSim.h`, `Utils/SolarWindCusp.h`, `SolarWindTransport.h` -> ninguno | CONFIRMADO |
| P3-02 | GloTEC + capas TEC/backfill | PORTABLE | alto | L | Faltan adapter/cache/backfill y capas TEC, peak y col. | `HttpClient`, caché | `Data/GloTecAdapter.cpp`, `TecCache.cpp` -> ninguno | CONFIRMADO |
| P3-03 | Cadena IRTAM | PORTABLE | medio | L | Faltan coeficientes, caché, evaluación y estado. | GloTEC/epoch | `Data/Irtam*.cpp` -> ninguno | CONFIRMADO |
| P3-04 | Mid iono layers | PORTABLE | bajo | L | Plasmasfera/anomalía/TOI; poco valor en móvil. | Kp/TEC | `Ionosphere/MidIonoLayers.{h,cpp}` -> ninguno | CONFIRMADO |
| P3-05 | Whistlers / storm sprites | PORTABLE | bajo | M | Requiere adapter NWS y geometría de sprites. | `StormAdapter` | `Ionosphere/WhistlerLayer.cpp`, `Data/StormAdapter.cpp` -> ninguno | CONFIRMADO |
| P3-06 | Ebro directo FTP | PORTABLE | bajo | M-L | OkHttp no hace FTP; haría falta cliente FTP propio. | FTP | `Data/EbroAdapter.cpp` -> `IonosondeAdapter.kt` (sin Ebro) | HIPOTESIS (esfuerzo) |
| P3-07 | DiasAdapter (absorción D) | PORTABLE | bajo | M | Falta fuente D-Region Absorption. | `HttpClient` | `Data/DiasAdapter.cpp` -> ninguno | CONFIRMADO |
| P3-08 | Faraday layer | PORTABLE | bajo | M | Falta capa FR y su fuente de datos. | dato FR | `Ionosphere/FaradayLayer.cpp` -> ninguno | NO VERIFICADO |
| P3-09 | Líneas gruesas en CPU | PORTABLE | bajo | M | El geometry shader no existe en GLES 3.0; alternativa: expandir el ribbon en CPU. | P2-03 | `fieldGeomSrc` -> `MagnetosphereRenderer.kt` | CONFIRMADO |
| P3-10 | Volume shadow/jitter | PORTABLE | bajo | M | Faltan sombra y jitter del volumen. | `VolumeRenderer` | `Utils/VolumeShadow.h`, `VolumeJitter.h` -> `VolumeLayerRenderer.kt` (parcial) | CONFIRMADO |
| P3-11 | Legend / Altitude / Limb windows | PORTABLE | bajo | S-M | Faltan paneles; convertirlos en secciones del drawer, no ventanas. | F8 | `AppRender.cpp:2108-2132` -> `HudPanel.kt` (parcial) | CONFIRMADO |
| P3-12 | IdwResidual | PORTABLE | bajo | M | Falta el modelo residual IDW. | grids ionosonda | `Utils/IdwResidual.h` -> `ProfileGrid.kt` (parcial) | CONFIRMADO |

---

## 2) Qué falta exactamente (detalle por OLA)

Las columnas de la §1 ya declaran el "qué falta / por qué importa" de cada
elemento. Resumen cualitativo:

- **OLA 1** son capas pequeñas sobre datos que Android ya descarga o efectos
  de robustez de la capa de datos; casi todas reutilizan `HudStore`,
  `HttpClient` y `NetCache` existentes.
- **OLA 2** completa las capas ya empezadas (HF, aurora, magnetosfera) y añade
  adaptadores DONKI/AE/ENLIL; requieren más shader o más datos.
- **OLA 3** son cadenas grandes (río+cúspide, TEC+IRTAM, iono medio) o
  elementos con fuente de datos ausente/poco fiable; no deben empezar sin
  pre-registro y criterio independiente.

---

## 3) Lo que NO conviene portar

| Elemento | Estado | Motivo |
|---|---|---|
| Ventanas ImGui múltiples / docking / geometría persistente de ventanas | NO APLICA | Compose móvil no tiene multi-ventana flotante; convertir en secciones del drawer (F8). |
| Líneas gruesas por **geometry shader** | NO PORTABLE | GLES 3.0 no tiene geometry shaders; usar expansión CPU o billboard (P3-09). |
| Parser de `settings.cfg`, `SettingsSchema`, `Paths` de escritorio | NO APLICA | Android usa `SharedPreferences` y directorios de app. |
| `curl`/`CurlGlobal`, `std::thread`/`PeriodicWait`, filesystem de escritorio | NO APLICA | OkHttp/coroutines/context dirs cubren lo mismo. |
| Catálogo TLE `active` completo (~16k) sin cap ni rendimiento medido | NO PORTABLE tal cual | Memoria/CPU móvil; usar grupo declarado y cap (hoy `visual`). |
| Vista heliosférica a 1 UA a escala real | NO VISIBLE | 1 UA ≈ 23 481 R_E; solo con compresión visual declarada (ya existe la de Parker). |
| Argumentos de línea de comandos / ventana GLFW de escritorio | NO APLICA | Activity + `measure.json` en móvil. |
| Ventanas flotantes Sun/Circuit/Legend/Altitude/Limb | NO APLICA | Secciones del drawer; no ventanas. |
| Uso del correo personal como contacto del proyecto | NO PORTABLE | Sustituir por el canal del proyecto (GitHub); ver informe de privacidad. |

No se declara NO PORTABLE nada que sea solo caro (IRTAM, GloTEC, río): son
PORTABLE L con pre-registro.

---

## 4) Recomendación: los 5 primeros a hacer ahora

1. **P1-04 FetchGate + caché en disco** (S-M): es cimiento de todos los
   adaptadores y del modo offline; reduce riesgos de red y de pérdida de datos.
2. **P1-12 TLE GP CSV/OMM** (S): corrige una fuente que puede agotarse y
   desbloquea NORAD de 6 dígitos; prerequisito de P1-14/P2-12.
3. **P1-01 Overlays Geospace** (S): visible de inmediato con datos ya
   presentes (Dst + Sol); la banda crepuscular es puramente geométrica.
4. **P1-02 Van Allen belts** (S): capa visual con Kp/RBE ya disponibles.
5. **P1-09 Circuit HUD + muestreo por salto** (S-M): `HfCircuitMath` ya está;
   falta cablearlo y la sección Circuit, con alto valor para el usuario HF.

Siguientes en cola: P1-03 LASCO/D-RAP, P1-13 Flare adapter, P1-10 retardo L1,
P2-01 ribbon/pulso HF.

---

## No verificado / límites

- `NO VERIFICADO`: build, suite de tests y conteo real en ambos HEAD; no se
  ejecutó nada (solo lectura).
- `NO MEDIBLE`: resultado visual, FPS y consumo de cada porte sin captura ni
  dispositivo.
- `HIPOTESIS`: valor real de usuario y esfuerzo de cada item; el esfuerzo es
  una estimación de diseño, no medida.
- `NO VERIFICADO`: que todos los HEADs (desktop `origin/master` local,
  Android `49e0750`) sigan siendo los actuales; los árboles cambian durante la
  revisión.
- Sin PASS global/físico/visual.
