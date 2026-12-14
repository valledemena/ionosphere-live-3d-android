# Backlog de portes matematicos puros: Desktop -> Android (F10) - 2026-12-14

Revisor: WORKER. Analisis SOLO LECTURA, sin cambios de codigo.

## Bases y metodo

- **Desktop (referencia)**: `origin/master` de `C:\Users\unknown\Desktop\ionosphere-live-3d` (`61ffacc`), leido con `git show origin/master:<ruta>`.
- **Android**: `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt` (rama `feat/parity-desktop`), `app/src/main/java/com/valledemena/ionosphere/core/**` y busquedas por simbolos en todo `app/src/main/java`.
- Categorias de evidencia: CONFIRMADO (lectura), HIPOTESIS, NO VERIFICADO. Sin PASS global.
- Estados: **YA PORTADO**, **PORTABLE**, **NO PORTABLE**, **NO APLICA**. Valor: alto/medio/bajo. Esfuerzo: S/M/L.

## Resumen

| # | Modulo desktop | Estado Android | Valor | Esfuerzo | Evidencia |
|---|---|---|---|---|---|
| 1 | `Utils/TopsideProfile.h` | PORTABLE (hueco total) | alto | S | Desktop `TopsideProfile.h:12-96`; Android sin equivalente (`rg topside|scaleHeight|nequick` en main = 0) |
| 2 | `Utils/FieldLineModel.h` | PORTABLE (hueco total) | alto | M | Desktop `FieldLineModel.h:42-165`; Android sin `bEff`/traza |
| 3 | `Utils/SolarWindTransport.h` | PORTABLE (hueco total) | alto | M | Desktop `SolarWindTransport.h`; Android sin `transportToFoot`/`smFrameTierra` |
| 4 | `Utils/Igrf.cpp` (grado 8) | PORTABLE (hueco total) | medio | M | Desktop `Igrf.cpp` (80 coefs, NMAX=8); Android solo dipolo g1 en `MagnetosphereGeometry.kt:62-65` |
| 5 | `Data/IrtamGridEval.cpp` | PORTABLE (hueco total) | medio-bajo | L | Desktop `IrtamGridEval.cpp/.h`; Android sin `irtam` en main |
| 6 | `Utils/IdwInterp.h` | YA PORTADO parcial (`ProfileGrid.kt`) | medio | S/M por pieza | Desktop `IdwInterp.h`; Android `core/iono/ProfileGrid.kt` |
| 7 | `Data/ParkerMath.h` | YA PORTADO parcial | bajo-medio | S | Desktop `ParkerMath.h/.cpp`; Android `ParkerGeometry.kt` (variante HeliosphereView) |
| 8 | `Data/ShueMath.h` | YA PORTADO (faltan `dynamicPressure`/`alpha` publicas) | medio | S | Desktop `ShueMath.h:26-63`; Android `MagnetosphereGeometry.kt:45-124` |
| 9 | `Data/RadioPropagationAdapter.cpp` derivaciones | PORTABLE (LUF solo aproximada) | alto | M | Desktop `RadioPropagationAdapter.cpp:73-146`; Android `HfCircuitMath.kt:184-198` (aproximacion declarada) |
| 10 | `Utils/GridDistance.h` | YA PORTADO (`ProfileGrid.havDeg`) | bajo | S | Desktop `GridDistance.h:10-21`; Android `ProfileGrid.kt:59-66` |

Portables pendientes: **9** (1-5, 6 parcial, 7 parcial, 8 parcial, 9).

## Detalle por modulo

### 1. TopsideProfile (NeQuick-2 parametrizado + TEC modelo)
- **Estado**: PORTABLE. **Valor**: alto (perfil topside y TEC del modelo). **Esfuerzo**: S.
- **Dependencias**: ninguna (solo `kotlin.math`).
- **Evidencia**: desktop `src/Utils/TopsideProfile.h` (`kG=0.125`, `kR=100`, `kH0=70`, `kNmCoef=1.24e10`, `kTecu=1e16`, `kTopKm=20000`, `H(z)=H0(1+kR kG z/(kR H0+kG z))`, `Ne=NmF2*4e/(1+e)^2`, TEC trapezoidal con resto parcial). Android: no existe.
- **Interfaz propuesta**:
```kotlin
object TopsideProfile {
    fun nmF2(foF2MHz: Double): Double
    fun scaleHeight(zKm: Double, h0Km: Double = 70.0): Double
    fun neFromNm(nmF2: Double, zKm: Double, h0Km: Double = 70.0): Double
    fun ne(hKm: Double, foF2MHz: Double, hmF2Km: Double, h0Km: Double = 70.0): Double
    fun tecSegment(nmF2: Double, hmF2Km: Double, hStartKm: Double, hTopKm: Double,
                   stepKm: Double = 20.0, h0Km: Double = 70.0): Double
    fun tec(foF2MHz: Double, hmF2Km: Double, hTopKm: Double = 20000.0,
            stepKm: Double = 20.0, h0Km: Double = 70.0): Double
}
```
- **Tests necesarios**: oro numerico del desktop (`tests/test_topside_nequick.cpp`), decaimiento monotono de Ne con z, resto parcial del TEC (P2-15), z<=0, NmF2<=0, hTop<=hStart, H0 no finito.

### 2. FieldLineModel (dipolo SM + B_eff uniforme, traza RK2)
- **Estado**: PORTABLE. **Valor**: alto (lineas de campo v2 de la magnetosfera Android; hoy solo hay dipolo estatico L=1.5..6). **Esfuerzo**: M.
- **Dependencias**: `MagnetosphereGeometry.r0` (ya existe) y el eje dipolar g1 (constantes ya presentes).
- **Evidencia**: desktop `src/Utils/FieldLineModel.h` (`kB0nT=-29350`, momento **-z**, `bEff_nT = C*|kB0nT|/r0^3`, `dipoleFieldSm = (B0/r^5)(3xz,3yz,2z^2-x^2-y^2)`, traza RK2 con parada rMin/rMax/xTail/neutro). Android: no existe.
- **Interfaz propuesta**:
```kotlin
object FieldLineModel {
    data class TraceOpts(val ds: Double = 0.05, val maxSteps: Int = 2000,
                         val rMin: Double = 1.02, val rMax: Double = 25.0, val xTail: Double = -40.0)
    data class TraceResult(val pointsSm: List<DoubleArray>, val closed: Boolean, val openTail: Boolean,
                           val hitInner: Boolean, val hitOuter: Boolean, val hitTail: Boolean,
                           val hitNeutral: Boolean, val ok: Boolean)
    fun bEffNT(bzNT: Float, dpNPa: Float, c: Double = 1.0): Double
    fun dipoleFieldSm(pSm: DoubleArray): DoubleArray
    fun totalFieldSm(pSm: DoubleArray, bEff: Double): DoubleArray
    fun fieldDir(pSm: DoubleArray, bEff: Double): DoubleArray
    fun traceFieldLine(seedSm: DoubleArray, bEff: Double,
                       opts: TraceOpts = TraceOpts()): TraceResult
}
```
- **Tests necesarios**: campo dipolar en ecuador/polo con signo (momento -z), `C=+1/-1` invierte B_eff, trazas cerradas/abiertas con semillas fijas (`tests/test_fieldline_model_df.cpp`, `test_dipole_fieldline.cpp`), guardas r2~0 y opciones invalidas, determinismo del paso RK2.

### 3. SolarWindTransport (conversion de marcos + pie de linea)
- **Estado**: PORTABLE. **Valor**: alto (cierra la cadena DW.74/DW.87; hemisferio y marcos GSE/GSM/SM). **Esfuerzo**: M.
- **Dependencias**: GMST (hoy privado en `SatelliteGeometry.gmstRad` -> habria que exponerlo o duplicarlo en un helper), y el eje dipolar g1.
- **Evidencia**: desktop `src/Utils/SolarWindTransport.h` (`rotX/rotY/rotZ`, `gsmAlphaX=atan2(y,z)`, `gsmToSmPsiY=atan2(-x,z)` signo corregido, `smFrameTierra` con candidatos, `transportToFoot` L=1/cos^2 lambda, pie 100-300 km, `copysign` de hemisferio, `sampleDipoleFieldLine`). Android: no existe.
- **Interfaz propuesta**:
```kotlin
object SolarWindTransport {
    data class Frame(val x: DoubleArray, val y: DoubleArray, val z: DoubleArray)
    data class FootResult(val measurable: Boolean, val footSm: DoubleArray,
                          val footTierra: DoubleArray, val hFootKm: Double,
                          val magneticLatDeg: Double, val l: Double, val rFootRE: Double,
                          val geoLatDeg: Double, val geoLonDeg: Double, val geoAltKm: Double,
                          val speedInKmS: Double, val speedOutKmS: Double)
    fun rotX(v: DoubleArray, a: Double): DoubleArray
    fun rotY(v: DoubleArray, a: Double): DoubleArray
    fun rotZ(v: DoubleArray, a: Double): DoubleArray
    fun gsmAlphaX(mGse: DoubleArray): Double
    fun gsmToSmPsiY(mGsm: DoubleArray): Double
    fun smFrameTierra(mTierra: DoubleArray, sunDirTierra: DoubleArray): Frame
    fun toFrame(f: Frame, p: DoubleArray): DoubleArray
    fun fromFrame(f: Frame, p: DoubleArray): DoubleArray
    fun transportToFoot(pEntrySm: DoubleArray, vEntryKmS: DoubleArray, hFootKm: Double,
                        smToTierra: Frame? = null, geoCenterTierra: DoubleArray? = null): FootResult
    fun sampleDipoleFieldLine(pEntrySm: DoubleArray, footSm: DoubleArray, l: Double,
                              segments: Int = 24, tol: Double = 1e-6): List<DoubleArray>?
}
```
- **Tests necesarios**: rotaciones e inversas (identidad), `gsmAlphaX` anula m_y GSM, `psi` anula m_x SM, conservacion de L y |v|, hemisferio preservado (sur -> sur), rechazo de h' fuera de [100,300], caso polo (cos^2 -> 0), `smFrameTierra` con eje paralelo a Z (candidatos). Port de `tests/test_solar_wind_transport.cpp`.

### 4. IGRF grado 8 (Igrf.cpp)
- **Estado**: PORTABLE. **Valor**: medio (rotacion de Faraday `stationOmegaRad`, eje de campo de cortinas de aurora, boca del cusp). **Esfuerzo**: M (transcribir 80 coeficientes).
- **Dependencias**: ninguna de codigo; tabla de coeficientes IGRF-14 2025.0 (grado 1..8).
- **Evidencia**: desktop `src/Utils/Igrf.cpp` (Schmidt, 80 coefs, NED), `Igrf.h`. Android: no existe; solo `MagnetosphereGeometry.kt:62-65` con el triplete grado 1.
- **Interfaz propuesta**:
```kotlin
object Igrf8 {
    data class Ned(val n: Float, val e: Float, val d: Float)
    fun fieldNed(latDeg: Double, lonDeg: Double, altKm: Double): Ned
    fun schmidtS(n: Int, m: Int, thetaRad: Double): Double
}
```
- **Tests necesarios**: port de `tests/test_igrf.cpp` (valores NED pineados), guarda de entrada no finita (Ned cero, P2-19), coherencia con el dipolo g1 en el ecuador (orden de magnitud), receta Schmidt verificable a mano.
- **Nota de aproximacion**: Android usa **dipolo grado 1** donde el desktop usa **grado 8** (y el closure IRTAM, grado 13). El eje dipolar coincide por construccion; el campo completo no.

### 5. IrtamGridEval (Jones-Gallet 46x45 + igrf_dip)
- **Estado**: PORTABLE. **Valor**: medio-bajo (no hay datos IRTAM en Android todavia). **Esfuerzo**: L.
- **Dependencias**: `IrtamCoeffParse` (no existe en Android), coeficientes IGRF 2015+SV (NMAX=13 embebidos), tipos de grid (`core/iono` tiene `LayerProfile`/`DensityVolume` pero no `GridData` del desktop; habria que adaptar).
- **Evidencia**: desktop `src/Data/IrtamGridEval.cpp/.h` (port auditado Fortran REAL*4, EXTRASHC year>=2015, malla 45x46, `igrfDip` via closure). Android: `rg irtam` en main = 0.
- **Interfaz propuesta**:
```kotlin
object IrtamGridEval {
    fun latForRow(i: Int): Double
    fun lonForCol(j: Int): Double
    fun decimalYearForTov(tovEpochSec: Double): Double
    fun igrfDip(latDeg: Double, lonDeg: Double, decimalYear: Double, heightKm: Double): Double?
    fun evalJonesGallet(/* coeficientes + rejilla + tiempo */): Float
}
```
- **Tests necesarios**: port de `tests/test_irtam_grid_eval.cpp`, truncacion float32 por campo (GLM #2), fall-through del K-loop (GLM #3), scope year>=2015 y fuera de scope, determinismo del hoisting anual.
- **Nota**: solo tiene sentido si se porta antes el lector/cache IRTAM; hoy es el mayor esfuerzo (L) con el menor valor inmediato.

### 6. IdwInterp (IDW compartido)
- **Estado**: YA PORTADO parcial. `interpProfiles` y la distancia estan en `core/iono/ProfileGrid.kt`.
- **Piezas que faltan**: `radioInterpGrid` (LUF/FOT/Spread-F/MUF con `kpProxy` y `xrayFlux`) y `giroInterpGrid` (var 0..3). **Valor**: medio. **Esfuerzo**: S sobre ProfileGrid (M si incluye derivaciones de radio).
- **Dependencias**: #9 (derivaciones de radio) para `radioInterpGrid`.
- **Interfaz propuesta**:
```kotlin
fun radioInterpGrid(samples: List<ProfileSample>, variable: Int, w: Int, h: Int,
                    utcSec: Double, kpProxy: Float, xrayFlux: Float): List<LayerProfile>
fun giroInterpGrid(samples: List<ProfileSample>, variable: Int, w: Int, h: Int): List<LayerProfile>
```
- **Tests necesarios**: oro del desktop `test_hdr_idwinterp`, `test_radio_grid_distance`; estacion en su vertical; stale fuera; var fuera de rango.
- **Divergencia ya reportada (P2)**: Android usa **esquinas** (`-90 + cellLat*i`) y el desktop **centros** (`GridCoords.h:10-16`, `+0.5`): desfase de media celda 1.25 lat / 2.5 lon. `origin/master` corrigio ese desfase en DW.57-S5; Android lo conserva respecto al pin web.

### 7. ParkerMath
- **Estado**: YA PORTADO parcial. `ParkerGeometry.kt` porta la variante visual de `HeliosphereView` (`r(phi)=r0+k*phi`, k con omega sideral y compresion 0.129), no `ParkerMath`.
- **Piezas que faltan**: `spiralLagDeg`, `spiralPoints` (AU), `sectorPolarity`, `findCrossings`. **Valor**: bajo-medio. **Esfuerzo**: S.
- **Dependencias**: ninguna.
- **Interfaz propuesta**:
```kotlin
object ParkerMath {
    data class Pt(val r: Double, val phiDeg: Double, val x: Double, val y: Double)
    data class BxSample(val timeUtc: Double, val bx: Float)
    fun spiralLagDeg(vKms: Double, rAu: Double = 1.0): Double
    fun spiralPoints(vKms: Double, n: Int = 64): List<Pt>
    fun sectorPolarity(bxNt: Float): String
    fun findCrossings(series: List<BxSample>): List<Double>
}
```
- **Tests necesarios**: port de `tests/test_parker.cpp`: lag a 1 AU, phi=0 en la Tierra, 0 exacto = "toward", huecos >2 h ignorados, tiempos no ascendentes, salida ascendente.

### 8. ShueMath
- **Estado**: YA PORTADO en `MagnetosphereGeometry` (`r0`, `radius`; `alpha` privada). Coeficientes, floor Dp 0.05 y epsilon de cola 1e-6: **IDENTICOS** (`ShueMath.h:26-33,51,60,73` vs `MagnetosphereGeometry.kt:45-52,102,118`).
- **Piezas que faltan**: `dynamicPressure(densityCm3, speedKms)` en core (hoy en UI `GlobeScreen.kt:395`, sin el `max(n,0)` del desktop) y `alpha` publica si se quiere testear.
- **Interfaz propuesta**:
```kotlin
fun dynamicPressure(densityCm3: Float, speedKms: Float): Float
```
- **Tests necesarios**: Dp pineada (n=5, v=400 -> 1.33808 nPa), densidad negativa -> 0, suelo 0.05 aplicado solo en r0/alpha.

### 9. RadioPropagationAdapter: derivaciones
- **Estado**: PORTABLE. Existe una **LUF aproximada** Android: `HfCircuitMath.lufMHz(cosChi, kp)` (`HfCircuitMath.kt:184-198`): `2 + 8*day^1.5*(1+0.08*kp)`, clamp [2,20].
- **Formula del desktop** (`deriveLUF`, `RadioPropagationAdapter.cpp:96-136`): hora local solar desde lon+UTC, `dayF=max(0,cos((lst-12)*pi/12))`, `absorb=1.2+2.8*dayF*0.7`, `flareAbsorption=2.5*(F/1e-6)^0.75*(0.3+0.7*dayF)` si F>1e-7, `luf=0.35*MUF+0.5*(absorb+flare)`, clamp [1.5,20], `min(luf,max(2,0.9*foF2))` solo en calma, suelo 2.
- **Clasificacion de la LUF Android**: DIVERGENCIA DECLARADA en el codigo ("LUF APROXIMADA (declarada, no la de produccion del desktop)"), pero **no equivalente**: no usa MUF ni foF2, no tiene termino SID por flare, y usa Kp donde el desktop lo ignora en LUF. CONFIRMADO por lectura.
- **Dependencias**: #4 (IGRF) solo para `stationOmegaRad`.
- **Interfaz propuesta**:
```kotlin
object RadioDerivations {
    fun deriveFot(muf: Float): Float
    fun flareAbsorption(xrayFlux: Float, dayFactor: Float): Float
    fun dRegionAbsorptionDb(cosChi: Float, xrayFlux: Float, kp: Float): Float
    fun deriveLuf(muf: Float, foF2: Float, lonDeg: Float, utcSec: Double,
                  xrayFlux: Float, kp: Float): Float
    fun deriveSpreadF(latDeg: Float, lonDeg: Float, utcSec: Double, kpProxy: Float): Float
    fun deriveS4(latDeg: Float, lonDeg: Float, utcSec: Double): Float
    fun stationOmegaRad(latDeg: Double, lonDeg: Double, tecM2: Double, freqHz: Double): Double
    fun resolveTecSI(gridOk: Boolean, gridTecu: Float, hasNmF2: Boolean, nmF2: Float): Pair<Float, Int>
}
```
- **Tests necesarios**: port de `tests/test_d_region.cpp` (LUF con y sin flare, cap 0.9*foF2 en calma, suelo/techo), SID sube 4-5 MHz con F=1e-5, `stationOmegaRad` con IGRF grado 8, `resolveTecSI` por rungs.

### 10. GridDistance
- **Estado**: YA PORTADO (`ProfileGrid.havDeg`, formula identica `2*asin(min(1,sqrt(a)))/d2r`). **Tests**: desktop `test_radio_grid_distance`; Android `ProfileGridTest` (`havDeg mide en grados` 90/180). PARIDAD.

## Aproximaciones declaradas en Android (frente al desktop)

| Formula | Desktop | Android | Clasificacion | Sev. |
|---|---|---|---|---|
| Campo geomagnetico | IGRF-14 grado 8 (`Igrf.cpp`), grado 13 en IRTAM | Dipolo grado 1 (3 constantes) en `MagnetosphereGeometry` | DIVERGENCIA DECLARADA (doc) | P2 |
| LUF | `deriveLUF` (MUF, foF2, LST, SID) | `lufMHz(cosChi,kp)` aproximada | DIVERGENCIA DECLARADA, no equivalente | P2 |
| MUF/secante | `M3000 Dudeney * (D/3000)^0.24` (P.533 simplificada) | Igual, con clamps hmF2 [100,600] y hop [1,20000] | EQUIVALENTE CON MATIZ | P3 |
| Espiral de Parker | `ParkerMath` lag en AU | `ParkerGeometry` r0+k*phi normalizada a canvas | VARIANTE (HeliosphereView) | P3 |
| IDW de perfiles | Centros de celda | Esquinas de celda | DIVERGENCIA NO DECLARADA vs desktop | P2 |
| Propagacion TLE | Elementos medios + J2 secular | Kepler 2 cuerpos | DIVERGENCIA DECLARADA | P3 |
| Magnetopausa Shue | `ShueMath` | Mismo (coefs, Dp floor, epsilon 1e-6) | PARIDAD | - |

## Grafo de dependencias de portes

```
TopsideProfile        (independiente)
ParkerMath            (independiente)
Igrf8                 (independiente)
  -> RadioDerivations.stationOmegaRad
  -> IdwInterp.radioInterpGrid  <- RadioDerivations
FieldLineModel        <- ShueMath.r0 (ya), eje g1 (ya)
SolarWindTransport    <- GMST (SatelliteGeometry), eje g1 (ya)
IrtamGridEval         <- IrtamCoeffParse (hueco), IGRF13 embebido, GridData
```

## Orden de porte recomendado
1. **TopsideProfile** (S, alto valor, sin dependencias).
2. **ParkerMath** piezas restantes (S).
3. **ShueMath.dynamicPressure** + exponer `alpha` (S).
4. **Igrf8** (M) -> habilita 5 y 6.
5. **RadioDerivations** (M) -> habilita `radioInterpGrid`.
6. **FieldLineModel** y **SolarWindTransport** (M cada uno; cierran la cadena DW.74/DW.87).
7. **IrtamGridEval** (L; solo con datos IRTAM portados).

## No verificado / NO MEDIBLE
- No se ejecuto ningun test de ninguno de los dos lados: los estados de hueco se basan en busquedas de simbolos en `app/src/main/java`, no en un build (NO VERIFICADO que no exista una copia en otro paquete).
- Los esfuerzos S/M/L son estimaciones (HIPOTESIS), no medidas.
- Sin PASS global ni paridad fisica/visual afirmada.
