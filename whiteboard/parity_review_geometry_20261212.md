# Revisión de código puro — paridad Android (geometrías core) — 2026-12-12

Revisor: WORKER. Alcance: `app/src/main/java/com/valledemena/ionosphere/core/` — `AuroraGeometry.kt`, `MagnetosphereGeometry.kt`, `SolarWindGeometry.kt`, `HfTraceGeometry.kt`, `WsprArcGeometry.kt`, `PostGrade.kt`, `ParkerGeometry.kt`, `HorizonsParse.kt`, `SatelliteGeometry.kt`, y sus tests en `app/src/test/java/com/valledemena/ionosphere/core/`.

Método: SOLO LECTURA. Comparación línea a línea contra las fuentes del desktop (`src/Data/ShueMath.h`, `src/Ionosphere/MagnetosphereLayer.cpp`, `src/Ionosphere/SolarWindLayer.cpp`, `src/Data/SolarWindRamp.h`, `src/Ionosphere/HeliosphereView.cpp`, `src/Data/ParkerMath.*`, `src/Ionosphere/HFTraceLayer.h/.cpp`, `src/Utils/HfMath.h`, `src/Utils/HfP533.h`, `src/Ionosphere/WsprArcs.cpp/.h`, `shaders/composite.frag`, `src/Data/VoyagerAdapter.cpp/.h`, `src/Data/OrbitProp.cpp/.h`, `src/Ionosphere/SatellitesLayer.cpp`) y con las demás piezas Android. No se modificó nada, no se ejecutó la suite ni la app.

Categorías: CONFIRMADO (lectura/aritmética), HIPÓTESIS (razonamiento sin ejecución), NO VERIFICADO, NO MEDIBLE. **Sin PASS global.**

## Hallazgos

### P1 (ALTA) magnetopausa/r0 devuelve NaN ante entrada no finita
- `MagnetosphereGeometry.kt:100-124` (r0/radius) devuelven `Float.NaN` si Bz/Dp/theta no son finitos (paridad literal con `ShueMath.h:49-80`).
- Impacto: coherente con el desktop, pero incoherente con la garantía "sin NaN" del resto de piezas Android (`HorizonsParse`, `SatelliteGeometry`, `WsprArcGeometry`, `SolarWindGeometry`, `HfTraceGeometry`). Un consumidor que no filtre puede subir NaN a GPU.
- Repro sugerido: `MagnetosphereGeometry.radius(Float.NaN, 0f, 2f)` → NaN; los demás módulos devuelven neutro.
- Estado: CONFIRMADO (código). Severidad de impacto visual: media; la clasifico P1 solo por la inconsistencia de contrato entre piezas hermanas. Recomendación: documentar o sanear en la frontera del renderer.

### P2 (MEDIA)

1. **`AuroraGeometry.kt` sin ningún test** (`app/src/test/.../core/`: no existe `AuroraGeometryTest.kt`; `rg AuroraGeometry app/src` solo lo referencia en producción).
   - Impacto: la lógica más intrincada del lote (aristas este/sur, wrap antimeridiano, dedupe por clave, dos pasadas conteo/relleno) no tiene cobertura; un off-by-one en el conteo desalinearía el buffer y no lo detectaría ningún test.
   - Repro: `./gradlew testDebugUnitTest` no ejecuta nada de esta clase.
   - Estado: CONFIRMADO.

2. **`AuroraGeometry.cellsToGrid` ignora `w`/`h` para el espaciado** (`AuroraGeometry.kt:203-204`): usa `5.0` y `2.5` fijos aunque acepte `w`/`h`.
   - Impacto: los parámetros prometen flexibilidad y el mapeo solo es correcto con 72×72 (hoy el único llamante: `GlobeScreen.kt:387` con 72,72). Con la grilla 2° del adaptador (180×90) las celdas caerían mal.
   - Repro: `cellsToGrid(listOf(AuroraCell(0.0, 0.0, 50)), 180, 90)` → col 36/fila 36 en vez de 90/45.
   - Estado: CONFIRMADO.

3. **`SatelliteGeometry` no aplica el gate de excentricidad GEO**: `SatelliteGeometry.kt:73` (banda ±2000 km de 35786), `:71` `GEO_MAX_ECC = 0.05` declarado y **sin uso**, `:390-397` `regimeColor` no recibe `ecc`. El desktop (`SatellitesLayer.cpp:152-163`) exige `ecc < 0.05` para GEO.
   - Impacto: un HEO que cruce 33786-37786 km de altitud se pinta magenta (GEO) en vez de naranja (HEO). Solo visual.
   - Repro: `buildPoints(listOf(SatState("x", 0.0, 0.0, 35786.0, true)))` → magenta; con `ecc` alto el desktop daría naranja.
   - Estado: CONFIRMADO (código); impacto visual NO MEDIBLE.

4. **`HfTraceGeometryTest.buildTraceIsEmptyWithoutStations` no prueba "sin estaciones"** (`HfTraceGeometryTest.kt:57-64`): pasa `hopFoF2/hopHmF2` NO vacíos (ceros) y NaN en coordenadas; el caso real de arrays vacíos (`HfTraceGeometry.kt:195`) no se cubre.
   - Repro: borrar la guarda `hopFoF2.isEmpty()` y el test sigue pasando.
   - Estado: CONFIRMADO (test no discrimina).

5. **Test de caso "enorme" con asignación de ~50 MB** (`SolarWindGeometryTest.kt:69`): `buildParkerSpiral(10_000, 10_000)` se acota a 512×2048 → `512*2048*2*6` floats ≈ 50,3 MB en un test unitario.
   - Impacto: lentitud/presión de heap en CI; no es un bug del código de producción.
   - Estado: CONFIRMADO por aritmética; riesgo de OOM NO MEDIDO.

6. **Sin oros numéricos contra el desktop en varias suites**: los tests comprueban propiedades (finito, monótono, no vacío) pero no valores:
   - `MagnetosphereGeometryTest.kt` completa: no fija `r0(-5, 2) ≈ 9.849` ni `radius(π/2, ...)`; un error de coeficiente pasaría.
   - `ParkerGeometryTest.kt`: no fija `kRadiusPerRad(400) ≈ 0.120377` ni que el radio máximo normalice exactamente a `maxRadius` (`:45-49` solo exige ≤ 1.05).
   - `PostGradeTest.kt`: no compara `grainOffset` con la fórmula GLSL (un typo en 12.9898/78.233/43758.5453 pasaría); el resto de propiedades sí discrimina.
   - `WsprArcGeometryTest.kt:22-29`: solo compara 160m vs 6m, no la tabla completa ni el fade por edad (`alpha = 0.8*clamp(1-age/ttl, 0.12, 1)`).
   - Impacto: regresiones numéricas silenciosas.
   - Estado: CONFIRMADO.

### P3 (BAJA)

7. **`greatCircleKm` puede devolver NaN con |lat| > 90** (`HfTraceGeometry.kt:76-85`): no acota latitudes; `a = sin²(dp/2) + cos(p1)cos(p2)sin²(dl/2)` puede quedar ligeramente negativo (producto de cosenos negativo) y `sqrt(a)` → NaN, rompiendo la garantía de la cabecera.
   - Repro sugerido: `greatCircleKm(95.0, 0.0, 85.0, 180.0)` (aritméticamente `a ≈ 0 ± ε`).
   - Estado: HIPÓTESIS (no ejecutado; aritmética de punto flotante).
   - Recomendación: `a.coerceAtLeast(0.0)` o acotar lat.

8. **Divergencia sutil en la dirección de flechas** (`SolarWindGeometry.kt:115-132`): el desktop proyecta con `P` de radio `r = 1.015` (no unitario, `SolarWindLayer.cpp:90`); aquí se usa la proyección exacta sobre esfera unidad (`dot = -ux`). La dirección normalizada difiere en O((r²-1)·dot) cerca del subsolar.
   - Estado: HIPÓTESIS de impacto menor; no es un bug del modelo declarado.

9. **`cellsToGrid` rompe el aislamiento core→data** (`AuroraGeometry.kt:195` importa `data.model.AuroraCell`): la geometría "pura" pasa a depender del modelo de datos. No es Android/GL, pero sí acoplamiento de capas.
   - Estado: CONFIRMADO (arquitectura).

10. **Arista de wrap con w pequeño** (`AuroraGeometry.kt:119,125,140-144`): el segmento col w-1 → 0 asume paso angular pequeño; con w = 2 ó 3 la cuerda cruza el interior de la esfera (diámetro). Sin impacto con w = 72/180.
    - Estado: CONFIRMADO por lectura.

11. **`HfTraceGeometryTest.buildTraceHandlesHugeAndTinyDistances` es vacuo o inválido** (`HfTraceGeometryTest.kt:79-88`): simula 20000 km con lat 190.18° (> 90, inválido) y el caso 0.5 km produce buffer vacío; las aserciones del bucle no discriminan.
    - Estado: CONFIRMADO.

12. **`MagnetosphereGeometryTest.nonFiniteInputDoesNotProduceNaNGarbage` vacuo** (`:70-73`): `buildMagnetopause(NaN, NaN)` devuelve array vacío y el bucle no itera; no comprueba que sea vacío.
    - Estado: CONFIRMADO.

13. **`WsprArcGeometryTest.buildArcsCapsAndStaysFinite` no verifica el cap** (`:74-75`): `arcs.size <= one.size * 40` es trivial (no cuenta arcos). El test de basura (`:78-88`) es vacuo si la salida fuese vacía.
    - Estado: CONFIRMADO.

14. **`ParkerGeometryTest.pointsAreNormalisedAndComplete` fija `nSeg = (turns*segPerTurn).toInt()`** (`:42`) mientras la implementación usa `roundToInt` (`ParkerGeometry.kt:91`): con productos no enteros el test fallaría por una diferencia de redondeo declarada. Hoy 2.5×64 = 160 exacto.
    - Estado: CONFIRMADO (fragilidad).

15. **`SatelliteGeometryTest` sin cobertura de rechazos ni de `checksumOk` directo**: no prueba `mm > 20`, `ecc ≥ 1` imposible por columna, ni oro numérico de GMST/ECEF; `propagationCoversFullOrbitPeriodically` (`:64-75`) pasa con casi cualquier movimiento.
    - Estado: CONFIRMADO (test gap).

16. **`HorizonsParse` sin casos CRLF ni de marcadores con datos en la misma línea**; el redondeo de empates de `formatDistance` (p. ej. 0.25 AU) no está fijado por test.
    - Estado: NO VERIFICADO (comportamiento de `roundToLong` en empates).

17. **Asignaciones por punto en `SatelliteGeometry.buildPoints`**: `regimeColor` devuelve un `FloatArray` por satélite (hasta 512 por llamada) → presión de GC en frame. `ParkerGeometry.spiralRadius` recalcula `kRadiusPerRad` por punto (O(n) redundante). Sin impacto funcional.
    - Estado: CONFIRMADO por lectura; coste NO MEDIDO.

18. **`HorizonsParse` no aplica la banda Voyager (100, 200) AU** del desktop (`VoyagerAdapter.cpp:42-43,139`): declarado en el KDoc; `probe` es genérico. Confirmado como decisión, no bug.
    - Estado: CONFIRMADO (declarado).

## Cosas verificadas OK (confirmaciones)
- Shue: coeficientes `10.22/1.29/0.184/8.14/6.6`, `0.58/-0.007/0.024` y suelo Dp 0.05 idénticos a `ShueMath.h`.
- Magnetosfera: 7 anillos (15..105, 48 seg), 8 meridianos (5..120, 30 seg), L 1.5/2.5/4/6, NSAMP 64, 8 meridianos, eje `normalize(g11,-g10,-h11)`, `q` y flip `(-x,y,-z)` idénticos a `MagnetosphereLayer.cpp`.
- Viento: rampa de 5 stops, `t`, `bright` y `seed` idénticos a `SolarWindRamp.h`; espiral `r0=8`, `k=((v/omega)/AU_KM)*0.129`, plano XZ y normalización `r/(r0+k*2π)` idénticos a `HeliosphereView.cpp`.
- HF: haversine R=6371, `hopCountForDistance` (3000/4000/6), bisección [1,88] 60 iter, `M3000=1490/(hm+216)`, `M(D)=M3000*(max(D,200)/3000)^0.24` y slerp `atan2(-z,x)` idénticos a `HfMath.h`/`HFTraceLayer.h`.
- WSPR: tabla de 11 bandas y gris desconocida idénticas a `WsprArcs.cpp:75-89`; base 1.03 R_E ≈ 190 km y bulge 0.06 R_E coherentes; slerp con fallback sin NaN (el desktop puede dar NaN en antipodal, aquí no).
- Grade: `smoothstep(0.35,0.85,d)`, hash `sin(dot)*43758.5453`, CA `(uv-0.5)*amount` idénticos a `composite.frag:61-77` (resolución y aspecto declarados como responsabilidad del llamante).
- TLE: columnas 8/17/26/34/43/52, excentricidad ×1e-7, rangos y checksum clásico idénticos a `OrbitProp.cpp`/`TleAdapter`; J2 omitido a propósito (Kepler 2 cuerpos declarado en la tarea); GMST Vallado idéntico.
- Horizons: validación de fecha/hora/campos y "última fila válida" coherente con `parseRowLine` del desktop.

## No verificado / NO MEDIBLE
- No se ejecutó `gradlew test` ni la app (revisión de solo lectura): el impacto VISUAL de las divergencias (GEO magenta, tangente de flechas, grosor del óvalo) es **NO MEDIBLE** aquí.
- Las fuentes del desktop se leyeron del working tree local (HEAD `eb6a7d6`); no se releyeron todas contra `origin/master 61ffacc` → fórmulas del desktop **NO VERIFICADO** contra el master remoto salvo las ya citadas en esta sesión.
- No hay emulador ni captura: cualquier afirmación de aspecto en pantalla queda fuera.
