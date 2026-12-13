# Comparación matemático-física: módulos puros Android vs Desktop — 2026-12-13

Revisor: WORKER. Solo lectura, sin cambios de código, sin commits, sin emulador.

## Bases y método

- **Desktop (referencia)**: `origin/master` = `61ffacc`, leído con `git show origin/master:<ruta>` desde `C:\Users\unknown\Desktop\ionosphere-live-3d` (el working tree local está en `eb6a7d6`; NO se usa). Ficheros leídos: `src/Data/ShueMath.h`, `src/Utils/Igrf.cpp`, `src/Utils/IgrfDipole.h`, `src/Data/ParkerMath.h`, `src/Utils/SolarWindTransport.h`, `src/Utils/FieldLineModel.h`, `src/Utils/TopsideProfile.h`, `src/Utils/IdwInterp.h`, `src/Utils/GridDistance.h`, `src/Utils/GridCoords.h`, más los pares de los otros módulos Android: `src/Ionosphere/HFTraceLayer.h`, `src/Utils/HfMath.h`, `src/Utils/HfP533.h`, `src/Ionosphere/WsprArcs.cpp`, `src/Data/OrbitProp.cpp`, `shaders/composite.frag`, `src/Data/VoyagerAdapter.cpp`, `src/Ionosphere/AuroraCurtains.cpp`, `src/Ionosphere/SolarWindLayer.cpp`, `src/Data/SolarWindRamp.h`, `src/Ionosphere/HeliosphereView.cpp`.
- **Android**: `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt` (rama `feat/parity-desktop`; HEAD observado `e17bb93` al leer). Ficheros: `core/MagnetosphereGeometry.kt`, `ParkerGeometry.kt`, `SolarWindGeometry.kt`, `HfTraceGeometry.kt`, `WsprArcGeometry.kt`, `SatelliteGeometry.kt`, `PostGrade.kt`, `HorizonsParse.kt`, `AuroraGeometry.kt`, `core/iono/ProfileGrid.kt`, `SliceGeometry.kt`, `ui/GlobeScreen.kt` (Dp), `gl/MagnetosphereRenderer.kt`.
- No se re-ejecutó ningún test. Categorías: CONFIRMADO (lectura/aritmética), HIPÓTESIS (razonamiento), NO VERIFICADO, NO MEDIBLE.

**Leyenda**: PARIDAD / DIVERGENCIA DECLARADA (documentada en el código) / DIVERGENCIA NO DECLARADA / HUECO (existe en desktop y no en Android) / SOLO-ANDROID. **Sin PASS global.**

## Resumen por módulo

| Desktop | Android | Clasificación | Sev. |
|---|---|---|---|
| `ShueMath.h` | `MagnetosphereGeometry.kt` (Shue) | PARIDAD (coeficientes, epsilon, clamp Dp); `dynamicPressure` fuera del core | P3 |
| `Igrf.cpp` + `IgrfDipole.h` | `MagnetosphereGeometry.kt` (solo eje g1) | HUECO parcial: solo grado 1; IGRF completo ausente | P2 |
| `ParkerMath.h/.cpp` | `ParkerGeometry.kt` | DISTINTO / HUECO parcial: Android porta `HeliosphereView`, no `spiralLagDeg`/sector/cruces | P3 |
| `SolarWindTransport.h` | — | HUECO (transporte campo-alineado, SM/GSE/GSM, hemisferio) | P2 |
| `FieldLineModel.h` | — | HUECO (traza dipolo + B_eff) | P2 |
| `TopsideProfile.h` | — | HUECO (NeQuick-2 topside + TEC) | P2 |
| `IdwInterp.h` | `ProfileGrid.kt` | DIVERGENCIA NO DECLARADA (esquinas vs centros) + HUECO (`radioInterpGrid`/kpProxy) + guardas `isfinite` ausentes | P2 |
| `GridDistance.h` | `ProfileGrid.havDeg` | PARIDAD (haversine en grados) | — |
| `HfMath.h` + `HfP533.h` | `HfTraceGeometry.kt` | PARIDAD con matices (clamps declarados, `apexOffsetKm` ausente) | P3 |
| `WsprArcs.cpp` | `WsprArcGeometry.kt` | PARIDAD de tabla/forma; matiz de radio base; mapeo por frecuencia SOLO-ANDROID | P3 |
| `OrbitProp.cpp` | `SatelliteGeometry.kt` | DIVERGENCIA DECLARADA (J2 omitido: 2 cuerpos); P3 no declarada en color GEO | P3 |
| `composite.frag` (grade) | `PostGrade.kt` | EQUIVALENTE CON MATIZ (sin resolución/aspecto; declarado) | P3 |
| `VoyagerAdapter.cpp` (parseo) | `HorizonsParse.kt` | EQUIVALENTE CON MATIZ (sin banda 100-200 AU; última fila vs fila pasada) | P3 |
| `AuroraCurtains.cpp` | `AuroraGeometry.kt` | DIVERGENCIA DECLARADA de primitiva; color y eje de campo distintos | P3 |
| — | `MenuModel.kt`, `LayerStatus.kt`, `cellsToGrid` | SOLO-ANDROID | — |

## Detalle por pareja

### 1. ShueMath ↔ MagnetosphereGeometry
- Constantes `10.22 / 1.29 / 0.184 / 8.14 / 6.6`, `0.58 / -0.007 / 0.024`: **IDÉNTICO** (`ShueMath.h:26-33` vs `MagnetosphereGeometry.kt:45-52`).
- Suelo Dp `0.05` en `r0` y `alpha`: **IDÉNTICO** (`ShueMath.h:51,60` vs `MagnetosphereGeometry.kt:102,266`).
- Epsilon de cola: **IDÉNTICO 1e-6** (`ShueMath.h:73` `!(denom > 1e-6f)` vs `MagnetosphereGeometry.kt:118`). El único `1e-4` del tree Android está en `SliceGeometry.kt:107` y su oráculo es `SliceLayer.cpp:75` (slerp, no Shue) → **PARIDAD** de ese epsilon también.
- `radius` theta→π: ambos devuelven +Inf; no finitos → NaN en ambos. **IDÉNTICO**.
- `dynamicPressure(n, v)`: **HUECO en core**. Android lo calcula en UI: `GlobeScreen.kt:395` `1.6726e-6 * density * speed²`; el desktop además hace `max(density, 0)` (`ShueMath.h:44`). Sin el clamp, densidad negativa da Dp negativa (el shape no cambia porque r0/alpha la elevan a 0.05). P3.
- Tests: desktop `tests/test_solar_wind_river.cpp` (pina números Shue); Android `MagnetosphereGeometryTest.kt` (invariantes, sin oro numérico de r0). **Tests en ambos lados; sin oro cruzado.**

### 2. Igrf.cpp / IgrfDipole.h ↔ MagnetosphereGeometry (eje dipolar)
- Eje: desktop `normalize(g11, -g10, -h11)` = `normalize(-1410.30, +29350.0, -4545.50)` (`IgrfDipole.h:11-19`); Android usa los mismos tres literales con el mismo signo (`MagnetosphereGeometry.kt:63-65,194-201`). **IDÉNTICO** (signo dipolar: +Y dominante, norte).
- `Igrf.cpp` (Schmidt, NED, NMAX=13) **no existe en Android** → HUGO [HUECO]. Solo hay degree-1 en la magnetosfera.
- Nota histórica: en `origin/master` `AuroraCurtains.cpp` ya usa `igrfdip::dipoleAxisEngine2025()` (cambio A-F4), no el IGRF completo.
- Tests: desktop `test_igrf`, `test_igrf_full`; Android sin equivalente de IGRF.

### 3. ParkerMath ↔ ParkerGeometry / SolarWindGeometry
- `ParkerGeometry.kRadiusPerRad` = fórmula de `HeliosphereView::parkerPitchRe` (`HeliosphereView.cpp:16-21`): `((v/omega)/AU_KM)*0.129`, `omega = 2π/(25.38 d)`, `AU_KM = 1.496e8`. Constantes **IDÉNTICAS** (`ParkerGeometry.kt:30-36`). Con v=400 → k=0.120377 (CONFIRMADO aritmética).
- `ParkerMath` en cambio define `spiralLagDeg(v, rAu) = (rAu*AU_KM/v/86400/25.38)*360` y una espiral en AU (`ParkerMath.cpp:22-48`). `ParkerGeometry.spiralRadius = r0 + k·phi` con `r0 = 8` es **DISTINTO**: Android porta la variante visual de `HeliosphereView`, no la de `ParkerMath`.
- **HUECO**: `sectorPolarity`, `findCrossings` y la espiral en AU de ParkerMath no están en Android.
- `SolarWindGeometry.buildParkerSpiral` duplica la misma espiral de HeliosphereView en R_E (12×64) (`SolarWindGeometry.kt:174-195`): **SOLO-ANDROID** la duplicación (dos implementaciones de la misma fórmula en el mismo paquete).
- Unidades: desktop `phi` en grados y pasa a rad para x/y; Android trabaja en radianes directamente. **EQUIVALENTE CON MATIZ** (dominio de unidades distinto, fórmula idéntica).
- Tests: desktop `test_parker`; Android `ParkerGeometryTest.kt`.

### 4. SolarWindTransport ↔ (nada)
- Desktop `SolarWindTransport.h` (DW.69-P2): rotaciones Rx/Ry/Rz, GMST, GSE→GSM about X (`gsmAlphaX = atan2(y, z)`), GSM→SM about Y (`gsmToSmPsiY = atan2(-x, z)`, signo corregido), `smFrameTierra`, `transportToFoot` (L=1/cos²λ, pie 100-300 km, `copysign(λF, λE)` para **hemisferio**), `sampleDipoleFieldLine`.
- Android: **ninguna** de estas funciones existe en `core` (`rg "transportToFoot|smFrameTierra|gsmToSm|bEff" app/src/main/java` sin resultados). **HUECO**. Severidad P2 (cadena DW.74/DW.87 sin paridad).
- Kp/hemisferio: aquí vive la preservación de hemisferio (`lambdaF = copysign(lambdaFmag, lambdaE)`); sin port Android.

### 5. FieldLineModel ↔ (nada)
- Desktop: dipolo SM con momento **-z** (`kB0nT = -29350`, `dipoleFieldSm = (B0/r^5)(3xz, 3yz, 2z²-x²-y²)`), `B_eff` uniforme con `C = ±1` (norte/sur) independiente del signo de g10 (`FieldLineModel.h:44-56`), traza RK2 con `TraceOpts` y parada por rMin/rMax/xTail/neutro.
- Android: no existe (`MagnetosphereGeometry` solo dibuja líneas dipolares estáticas L=1.5..6, sin `B_eff` ni integración). **HUECO**, P2.
- Signo dipolar: el desktop declara momento -z (g10<0); Android no modela campo, solo geometría de líneas con eje `+Y` dominante. No hay contradicción, pero tampoco paridad de campo.

### 6. TopsideProfile ↔ (nada)
- Desktop: `H(z)=H0(1+kR kG z/(kR H0+kG z))`, `Ne=NmF2·4e/(1+e)²`, `e=exp(-z/H)`, `kG=0.125`, `kR=100`, `kH0=70`, `kNmCoef=1.24e10`, `kTecu=1e16`, `kTopKm=20000`, TEC trapezoidal con resto parcial.
- Android: no existe función topside (`rg "topside|scaleHeight|nequick"` en main sin resultados; `DensityVolume.kt` solo tiene `volumeIndex/volumeAltKm/densityDir/applyDayNight`). **HUECO**, P2.
- Tests: desktop `test_topside_nequick`; Android sin equivalente.

### 7. IdwInterp ↔ ProfileGrid (IDW de ionosondas)
- Distancia de gran círculo en grados: desktop `geo::gridDistanceDeg` (`GridDistance.h:10-18`); Android `havDeg` (`ProfileGrid.kt:59-66`). Fórmula **IDÉNTICA** (`2·asin(min(1,√a))/d2r`). Ambos permiten NaN con |lat|>90 y `a<0` (mismo comportamiento). **PARIDAD**.
- Radio de influencia 50°, peso de fondo `0.004`, IDW `1/(d²+0.5)`, mezcla `smoothstep(55,25,nearDeg)`, `cosChi` con `densityDir`, mezcla medición↔modelo solo foF2/hmF2: **IDÉNTICO** (`IdwInterp.h:...` vs `ProfileGrid.kt:112-256`).
- **DIVERGENCIA NO DECLARADA (P2)**: la posición de celda. Desktop usa CENTROS `gridcoords::gridLat = -90 + 180·(i+0.5)/n` (`GridCoords.h:10-16`, comentario DW.57-S5 que corrigió justo ese desfase). Android usa ESQUINAS `latG = -90 + cellLat·latIdx` (`ProfileGrid.kt:176-178`), desplazando la rejilla 1.25° en lat y 2.5° en lon. El KDoc lo declara como fidelidad al pin web, pero **no** como divergencia respecto al desktop. Evidencia: `GridCoords.h:10-16` vs `ProfileGrid.kt:176-178`.
- **DIVERGENCIA NO DECLARADA (P3)**: `medOf` Android filtra solo `> 0` (`ProfileGrid.kt:113-117`); el desktop filtra `isfinite && > 0` (`IdwInterp.h` `medOf`). Un `+Inf` en la lista pasaría el filtro Android y envenenaría el fondo de mediana. También las guardas por campo: desktop usa `usableFo` (finita y > 0) y comprueba `p.hmF2 > 0` etc.; Android usa `p.foE > 0` (Inf pasa → `w·Inf` → NaN).
- **HUECO**: `radioInterpGrid` (LUF/FOT/Spread-F/MUF con `kpProxy` y `xrayFlux`) no está portado. Aquí vive la dependencia **Kp** del desktop.
- Tests: desktop `test_hdr_idwinterp`, `test_radio_grid_distance`, `test_idw_*`; Android `ProfileGridTest.kt` (haversine y volumen; no pina la convención esquinas/centros).

### 8. GridDistance ↔ havDeg
- **PARIDAD** exacta (fórmula y `min(1, √a)`). Tests: desktop `test_radio_grid_distance`; Android `ProfileGridTest` (`havDeg mide en grados`, 90/180°).

### 9. HfMath/HfP533 ↔ HfTraceGeometry
- `greatCircleKm`: **IDÉNTICO** (`HfTraceLayer.h:102-110` vs `HfTraceGeometry.kt:76-85`), incluida la ausencia de clamp de lat (puede dar NaN con |lat|>90 en ambos lados; HIPÓTESIS de punto flotante).
- `hopCountForDistance` (3000/4000/6), bisección [1,88] 60 it: **IDÉNTICO**.
- `mFactor`/`secantMuf`: **IDÉNTICO** salvo clamps declarados de hmF2 [100,600] y hop [1,20000] en Android (`HfTraceGeometry.kt:154-155`), que el desktop no aplica.
- `arcPoint`: **IDÉNTICO** con guarda adicional `so > 1e-15` (mejor comportamiento antipodal).
- `buildTrace`: misma polilínea por salto (LEGS=14) y misma regla de viabilidad 0.85·MUF + gate LUF; Android usa `apexExag` sin `apexOffsetKm` (M9fix del desktop) → matiz de alcance.
- Tests: desktop `test_hf_circuit`, `test_hf_luf`, `test_hf_p533`; Android `HfTraceGeometryTest.kt`.

### 10. WsprArcs ↔ WsprArcGeometry
- Tabla de colores 11 bandas: **IDÉNTICA** valor a valor (`WsprArcs.cpp:75-89` vs `WsprArcGeometry.kt:62-76`).
- Mapeo banda: desktop por nombre de banda; Android por rangos de frecuencia → **SOLO-ANDROID** (declarado en KDoc).
- Geometría del arco: slerp, `bulge = min(1, ang/2)`, `sin(πt)` → **IDÉNTICO**. Radio base: desktop `1.03` exacto = 191.13 km; Android `1 + 190/6371 = 1.02982` → **EQUIVALENTE CON MATIZ** (1.13 km, declarado como ~190 km).
- Alpha: mismo `0.80·clamp(1-age/600,0.12,1)`; Android descarta edad > TTL y parametriza TTL → matiz declarado. Desktop puede dar NaN en antipodal exacto (`normalize(mix)=0`); Android lo guarda → **EQUIVALENTE MEJORADO**.
- Formato: desktop pos+rgbA (7 floats); Android pos+rgb (6) premultiplicado → **DIVERGENCIA DECLARADA** de contrato.
- Tests: desktop sin test unitario específico de WsprArcs (hay `test_aurora_parse`, no WSPR); Android `WsprArcGeometryTest.kt`. **Test solo en Android.**

### 11. OrbitProp ↔ SatelliteGeometry
- Checksum, columnas 8/17/26/34/43/52, eccentricidad ×1e-7, rangos (inc 0..180, ecc<1, mm≤20), época YY+DDD y pivote 57: **IDÉNTICO** (`OrbitProp.cpp:59-133` vs `SatelliteGeometry.kt:78-137,259-289`).
- GMST Vallado: **IDÉNTICO** (`OrbitProp.cpp:135-144` vs `SatelliteGeometry.kt:329-338`).
- Geodésica WGS84 Hirvonen 5 iteraciones y guarda de polo: **IDÉNTICO** (`OrbitProp.cpp:255-283` vs `SatelliteGeometry.kt:367-387`).
- Propagación: desktop añade **J2 secular** (RAAN/argp/M); Android es **Kepler 2 cuerpos** (declarado en la tarea y el KDoc) → **DIVERGENCIA DECLARADA**.
- **DIVERGENCIA NO DECLARADA (P3)**: color GEO. Desktop exige `|alt-35786| ≤ 2000 && ecc < 0.05` (`SatellitesLayer.cpp:152-163`); Android no aplica el gate de excentricidad y `GEO_MAX_ECC = 0.05` queda declarada sin uso (`SatelliteGeometry.kt:71,390-397`).
- Tests: desktop `test_orbit_prop`; Android `SatelliteGeometryTest.kt`.

### 12. composite.frag ↔ PostGrade
- Vignette: misma fórmula `1 - amount·smoothstep(0.35,0.85,d)`, **sin** el factor de aspecto (`vec2(aspect,1)`) porque la interfaz no recibe resolución → **DIVERGENCIA DECLARADA** (KDoc).
- Grano: mismo hash `sin(dot)·43758.5453` con `u_time`; Android usa resolución 1 → **DIVERGENCIA DECLARADA**.
- CA: `(uv-0.5)·amount` **IDÉNTICO** (`composite.frag:61-66` vs `PostGrade.kt:85-89`).
- Clamps 0..1: Android los añade (`sanitize`); el shader no los aplica al uniform (el slider los limita en la UI) → equivalente.
- Tests: desktop sin test del grade del shader; Android `PostGradeTest.kt` (propiedades; sin oro GLSL).

### 13. VoyagerAdapter (parseo Horizons) ↔ HorizonsParse
- Forma de fila `YYYY-Mon-DD HH:MM  <au>`: **IDÉNTICO** (`VoyagerAdapter.cpp:96-154` vs `HorizonsParse.kt:81-130`), incluidos rangos año 1900-2200, día 1-31, hora ≤23, min ≤59.
- Banda geocéntrica Voyager (100,200) AU: **omitida** en Android (declarada; probe genérico) → matiz.
- Selección: desktop `pickCurrentRow` = fila pasada más cercana (o la más temprana si todas futuras) (`VoyagerAdapter.cpp:311-328`); Android = última fila válida. Para tablas ascendentes es equivalente; no para descendentes → matiz declarado.
- Época: desktop guarda epoch double + fecha; Android solo la cadena `timeUtc` → **HUECO parcial** (no hay epoch numérico).
- Tope `kMaxRows = 512`: Android no lo aplica (sin tope) → matiz.
- Tests: desktop `test_voyager`; Android `HorizonsParseTest.kt`.

### 14. AuroraCurtains ↔ AuroraGeometry
- Umbral estricto `> 8` y norma 40: **IDÉNTICO** (`AuroraCurtains.cpp:12,126` vs `AuroraGeometry.kt:43-46,112`).
- Mapeo celda: centros `-90+(lat+0.5)·180/h`, `-180+(lon+0.5)·360/w`: **IDÉNTICO** (factores 180/360 bien).
- Primitiva: desktop = quads de cortina con altura 100-250 km y desplazamiento por eje IGRF; Android = aristas entre centros activos a una altitud → **DIVERGENCIA DECLARADA** (KDoc).
- Color: desktop verde→rojo por ALTURA + N2+ abajo (`AuroraCurtains.cpp:48-56`); Android verde→rojo por INTENSIDAD (`AuroraGeometry.kt:175-181`) → DIVERGENCIA parcialmente declarada ("grado visual").
- Eje de campo IGRF (grado 1) usado por el desktop para desplazar cortinas: **HUECO** en Android.
- `cellsToGrid` (rasterizar celdas Ovation a 72×72): **SOLO-ANDROID**. P3 latente: hardcodea 5°/2.5° ignorando `w/h` (`AuroraGeometry.kt:203-204`).
- Tests: desktop `test_aurora_parse`, `test_aurora_cusp_marker`; Android `AuroraGeometryTest.kt`, `AuroraAdapterTest.kt`.

### 15. SolarWindLayer / HeliosphereView / SolarWindRamp ↔ SolarWindGeometry
- Rampa `webColor` (5 stops, `t = 0.28+0.55·speedN-0.16·southN+0.13·seed`, `bright`): **IDÉNTICO** (`SolarWindRamp.h:38-51` vs `SolarWindGeometry.kt:140-151`).
- Espiral: **IDÉNTICO** a HeliosphereView salvo color premultiplicado (declarado) (`HeliosphereView.cpp:61-80` vs `SolarWindGeometry.kt:174-227`).
- Flechas: rejilla distinta (9×18 en 1.015 R_E vs 24 Fibonacci en 12-18 R_E), longitud distinta (`(0.02+0.00006·v)` vs `2·speedN·(0.4+0.6·flow)`), tangente sobre P unitario vs P no unitario del desktop (`SolarWindLayer.cpp:90`) → **DIVERGENCIA DECLARADA** en posición/longitud; la tangente es **DIVERGENCIA NO DECLARADA** (P3, diferencia O(r²-1)).
- Tests: desktop `test_solar_wind_river` (Shue/color del río); Android `SolarWindGeometryTest.kt`.

## Lista de vigilancia especial
| Elemento | Resultado | Evidencia |
|---|---|---|
| Signo dipolar | **PARIDAD** en el eje grado-1 (`normalize(g11,-g10,-h11)`, +Y norte) | `IgrfDipole.h:17-19` vs `MagnetosphereGeometry.kt:194-201` |
| Epsilon cola Shue | **PARIDAD 1e-6** en ambos; el `1e-4` del tree Android es de `SliceGeometry` (slerp) y su oráculo `SliceLayer.cpp:75` también 1e-4 | `ShueMath.h:73`, `MagnetosphereGeometry.kt:118`, `SliceGeometry.kt:107`, `SliceLayer.cpp:75` |
| Clamp de Dp | **PARIDAD** suelo 0.05 en r0/alpha; `dynamicPressure` fuera del core Android y sin `max(n,0)` | `ShueMath.h:44,51,60`; `GlobeScreen.kt:395` |
| Kp / hemisferio | **HUECO**: `radioInterpGrid` (kpProxy) y `copysign` de hemisferio de `transportToFoot` no portados | `IdwInterp.h` radioInterpGrid; `SolarWindTransport.h` transportToFoot |
| Factores 360/180 | Aurora: **PARIDAD**; ProfileGrid: **DISTINTO** (esquinas vs centros, 1.25°/2.5°); ParkerMath grados vs ParkerGeometry radianes: matiz; colatitud IGRF: **HUECO** | `GridCoords.h:10-16` vs `ProfileGrid.kt:176-178` |

## Hallazgos consolidados
- **P0**: ninguno.
- **P1**: ninguno confirmado.
- **P2**:
  1. `ProfileGrid.kt:176-178` usa esquinas donde `origin/master` usa centros (`GridCoords.h:10-16`): desfase de media celda 1.25°/2.5°. DIVERGENCIA NO DECLARADA respecto al desktop (sí declarada respecto al pin web). CONFIRMADO.
  2. HUECOS de módulos completos del desktop: `SolarWindTransport.h`, `FieldLineModel.h`, `TopsideProfile.h` (P2 cada uno por la cadena DW.74/DW.87 y el TEC modelo).
  3. `Igrf.cpp` completo ausente (solo grado 1). HUECO.
- **P3**:
  4. `ProfileGrid.medOf` y guardas por campo sin `isfinite` (`ProfileGrid.kt:113,197-221`) vs `IdwInterp.h`.
  5. `SatelliteGeometry` color GEO sin gate de excentricidad; `GEO_MAX_ECC` sin uso (`:71,390-397`).
  6. `SolarWindGeometry` tangente sobre P unitario vs P no unitario del desktop (`SolarWindLayer.cpp:90`).
  7. `WsprArcGeometry` radio base 190 km vs 191.13 km implícitos del desktop (`WsprArcs.cpp:37`).
  8. `HfTraceGeometry` sin `apexOffsetKm` (M9fix del desktop).
  9. `HorizonsParse` sin epoch numérico ni tope de filas; sin banda Voyager (declarado).
  10. `ParkerMath` (lag/sector/cruces) no portado; dos implementaciones duplicadas de la espiral en Android.
  11. `AuroraGeometry` color por intensidad vs altura del desktop; sin eje de campo IGRF.
  12. `cellsToGrid` hardcodea 5°/2.5° ignorando `w/h` (`AuroraGeometry.kt:203-204`).
  13. `PostGrade` sin resolución/aspecto (declarado) y `SatelliteGeometry.buildPoints`/`ParkerGeometry` con asignaciones por punto (coste NO MEDIDO).

## Tests por lado
- Desktop: `test_solar_wind_river`, `test_igrf`, `test_igrf_full`, `test_parker`, `test_solar_wind_transport`, `test_fieldline_model_df`, `test_dipole_fieldline`, `test_topside_nequick`, `test_hdr_idwinterp`, `test_radio_grid_distance`, `test_grid_coords`, `test_grid_wrap`, `test_orbit_prop`, `test_voyager`, `test_hf_circuit/luf/p533`, `test_aurora_parse`, `test_aurora_cusp_marker`.
- Android: `ProfileGridTest`, `AuroraGeometryTest`, `HfTraceGeometryTest`, `HorizonsParseTest`, `MagnetosphereGeometryTest`, `ParkerGeometryTest`, `PostGradeTest`, `SatelliteGeometryTest`, `SolarWindGeometryTest`, `WsprArcGeometryTest`, `MenuModelTest`, `LayerStatusTest`, `GradePassTest`, `SliceGeometryTest`.
- Conclusión: ambos lados tienen tests para casi todo lo portado, pero **no hay oro cruzado** (mismos números desktop↔Android) salvo donde el ALGORITMO es idéntico por lectura; ningún test Android pina p. ej. `r0(-5,2)` o `k(400)`.

## No verificado / NO MEDIBLE
- No se ejecutó ningún test ni la app en ninguno de los dos lados: impacto numérico de las divergencias (color GEO, tangente, medio paso de rejilla) **NO MEDIDO**.
- No se revisó `Igrf.cpp` completo línea a línea: solo su convención de colatitud/signos (180/π) por extractos.
- Los HUECOS se determinaron por búsqueda de símbolos y contenido en `app/src/main/java`; podría existir una copia en otro paquete no buscada explícitamente → NO VERIFICADO al 100 %.
- Sin PASS global, ni físico, ni visual.
