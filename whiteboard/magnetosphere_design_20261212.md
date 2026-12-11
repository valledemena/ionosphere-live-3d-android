# F4 Magnetosfera Android — DISEÑO

Estado: **DISEÑO** (sin código). Slice: paridad con `MagnetosphereLayer` de desktop.
Worktree: `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`
(rama `feat/parity-desktop`). Sin commits, sin push, sin emulador.

Referencias leídas (solo lectura):
`gl/GlobeRenderer.kt`, `gl/AuroraRenderer.kt`, `gl/MoonRenderer.kt`, `gl/ShaderProgram.kt`,
`gl/GlobeSurfaceView.kt`; desktop `src/Data/ShueMath.h`,
`src/Ionosphere/MagnetosphereLayer.{h,cpp}`, `src/Ionosphere/AuroraCurtains.cpp`.

Honestidad: es una **parametrización visual declarada** de la magnetopausa Shue-1998 +
líneas de campo dipolares IGRF-14 grado 1. **No** es MHD, **no** es Tsyganenko,
**no** hay corriente de cola ni campo B(r) real, **no** es una medición nueva.
**No PASS físico/visual/global.**

---

## 1) Geometría

### Unidades y marco

- **1 unidad = 1 R_E = 6371 km** (`kEarthRadiusUnits = 1.0f`), sin compresión radial.
- Origen en el centro de la Tierra. Todos los vértices en `R_E`.
- **Geometría generada en marco SOLAR**: `+x` hacia el Sol, `y`/`z` completan la
  terna. `theta` = ángulo cenital solar (rad) desde `+x`; `phi` = ángulo alrededor
  de `+x`.
- Punto de la magnetopausa en solar (misma convención que
  `MagnetosphereLayer::solarPoint`):
  `x = r·cos(theta)`, `rho = sqrt(max(r² − x², 0))`,
  `y = rho·cos(phi)`, `z = rho·sin(phi)`.
- `MagnetosphereLayer` construye `ex/ey/ez` desde `sun_`; en Android el
  renderer recibe `u_rot` y no necesita reconstruir esa terna: genera en solar
  canónico y rota en el shader (§2).

### Shue-1998 compartida (`src/Data/ShueMath.h`)

Coeficientes idénticos a desktop:

```
kR0C0 = 10.22      kR0C1 = 1.29      kR0K = 0.184
kR0Offset = 8.14   kR0ExpInv = 6.6
kAlpha0 = 0.58     kAlpha1 = -0.007  kAlpha2 = 0.024
kDpMin = 0.05      kDpCoef = 1.6726e-6

Dp[nPa] = 1.6726e-6 · n[cm^-3] · v[km/s]²     (n negativo -> 0)
r0    = (10.22 + 1.29·tanh(0.184·(Bz + 8.14))) / max(Dp, kDpMin)^(1/6.6)
alpha = (0.58 − 0.007·Bz) · (1 + 0.024·ln(max(Dp, kDpMin)))
r(theta) = r0 · [2 / (1 + cos(theta))]^alpha
```

- `Bz` en nT, `Dp` en nPa, `r` en `R_E`, `theta` en rad.
- Rango de validez Shue declarado: `Bz −18..15 nT`, `Dp 0.5..8.5 nPa`.
  Fuera de rango es **extrapolación no validada**; no se presenta como física.
- `theta -> pi` diverge (`1 + cos(theta) -> 0`). **No** se genera cola en
  `theta = pi`; los anillos se cortan en 105°.

### A. Anillos (magnetopausa, `theta` constante) — `GL_LINES`

```
kRingThetaMinDeg = 15      kRingThetaMaxDeg = 105   kRingThetaStepDeg = 15
kRingSegments = 48        => 7 anillos (t = 0..6)
```

- Por anillo: `phi_i = i·(360/48)`, `i = 1..48`, desde el punto `phi = 0`
  (cierre poligonal). `r = r(theta)`.
- `x = r·cos(theta)`, `rho = sqrt(max(r² − x², 0))`, `y = rho·cos(phi)`,
  `z = rho·sin(phi)`.
- Estiramiento de cola declarado de desktop:
  `tail = 1 + (0.15·max(0, −Bz))/5`, aplicado `if (x < 0) x *= tail`.
  Con `theta <= 105°`, `x = r·cos(theta) > 0`, así que no actúa en este recorte;
  se documenta para no confundirlo con modelo real de cola.
- Color `RING = (0.55, 0.45, 1.00, 0.58)`.
- Vértices: `7 anillos · 48 segmentos · 2 = 672`.
- Recorte declarado: la web llega a `theta = 135°`; aquí 105° porque a más
  ángulo la malla supera ~25 `R_E` y solo se ven arcos sueltos.

### B. Meridianos (`phi` constante) — `GL_LINES`

```
kMeridianCount = 8       kMeridianPhiStepDeg = 45
kMeridianThetaMinDeg = 5 kMeridianThetaMaxDeg = 120  kMeridianSteps = 30
```

- `phi = m·45°`, `m = 0..7`.
- `theta_i = 5 + 115·i/30`, `i = 1..30`, desde `theta = 5` (cierre).
- Mismo `solarPoint(theta, phi)`.
- Color `MERIDIAN = (0.45, 0.38, 0.85, 0.38)`.
- Vértices: `8 · 30 · 2 = 480`.

### C. Líneas dipolares (IGRF-14 grado 1, 2025.0) — `GL_LINES`

```
shells L = {1.5, 2.5, 4.0, 6.0}     NSAMP = 64    8 meridianos magnéticos
lambdaMax = acos(sqrt(1/L))          (L >= 1)
r(lambda) = L·cos²(lambda)           lambda en [-lambdaMax, +lambdaMax]
phi_m = mi·45°                      mi = 0..7
q = (r·cos(lambda)·cos(phi_m), r·cos(lambda)·sin(phi_m), r·sin(lambda))
geo = q.x·u + q.y·v + q.z·m          (marco magnético -> solar en F4)
```

- `m` = eje dipolar. **Ojo de marco**: `igrfdip::dipoleAxisEngine2025()` está
  expresado en **TIERRA** (ECEF). Para generar en SOLAR hay que transformarlo
  (`mSolar = R_tierra->solar · mTierra`) y construir `u/v` en solar; **no**
  meter `mTierra` tal cual en una geometría solar.
- `MagnetosphereLayer` aplica después la convención de motor
  `p = (-geo.x, geo.y, -geo.z)`. En F4, si la geometría ya sale en SOLAR y
  `u_rot` la lleva a WORLD, **no** se aplica ese espejo extra salvo que el
  contrato de `u_rot` lo exija explícitamente; decidirlo en implementación y
  documentarlo con un test de orientación.
- Color `DIPOLE = (0.35, 0.80, 0.95, 0.45)`.
- Vértices: `4 shells · 8 meridianos · 64 segmentos · 2 = 4096`.

### Totales base

`672 + 480 + 4096 = 5248` vértices, un solo VBO intercalado
`pos(3) + rgba(4) = 7 floats/vértice`. Los rangos (`ringFirst/Count`,
`merFirst/Count`, `dipFirst/Count`) permiten draws separados o uno solo.

---

## 2) Orientación

Contrato de marcos:

```
SOLAR  : +x hacia el Sol; origen = Tierra; R_E
WORLD  : marco de escena que consume view/projection
u_rot  : mat3 SOLAR -> WORLD (ortonormal, det = +1, column-major)
pWorld = u_rot · pSolar
u_mvp  : projection · view        (WORLD -> clip); NO incluye u_rot
```

Shader (ES 300; `in/out`, nunca `attribute/varying`):

```glsl
uniform mat4 u_mvp;
uniform mat3 u_rot;
in vec3 aPos;
in vec4 aColor;
out vec4 vColor;
void main() {
    gl_Position = u_mvp * vec4(u_rot * aPos, 1.0);
    vColor = aColor;
}
```

- `u_rot` se pasa con `glUniformMatrix3fv(loc, 1, false, rot, 0)` (column-major,
  sin transponer). `Matrix.multiplyMM` de Android también es column-major.
- Dirección solar viva en world: `sunWorld = u_rot · (1,0,0)`; el renderer puede
  recibir `sunWorld` y derivar `u_rot`, o al revés. Una sola fuente, sin dos relojes.
- Con `u_rot = I` el resultado coincide con la geometría solar canónica.
- La rotación es de **render** (uniform), no se re-genera la geometría al cambiar
  el Sol; solo `Bz/Dp` cambian `r0/alpha` y marcan rebuild.
- `GlobeRenderer` ya rota el modelo terrestre (`-23.4°` declarado). La magnetosfera
  va en WORLD con `u_rot`; no se le añade otro `model` para no mezclar.
- `mvp` = `viewProjection` (como `MoonRenderer`/`AuroraRenderer`).

---

## 3) API propuesta

```kotlin
internal class MagnetosphereRenderer {

    /** Hilo GL. Compila shader, crea VAO/VBO, resuelve uniforms/atributos. Idempotente. */
    fun init()

    /** Hilo GL o snapshot inmutable. Actualiza viento y geometría si cambia la clave. */
    fun setSolarWind(speedKms: Float, densityCm3: Float, bzNT: Float)

    /** Hilo GL o snapshot. Dirección solar en WORLD (normalizada). */
    fun setSunDirection(sunWorld: FloatArray)

    /** Hilo GL. Rebuild si dirty: r0/alpha/tail cambiaron. No rebuild por u_rot. */
    fun update()

    /** Hilo GL. Dibuja la malla vigente. */
    fun draw(
        viewProjection: FloatArray,   // mat4 column-major
        rotSolarToWorld: FloatArray,  // mat3 column-major (9 floats), default I
    )

    /** Hilo GL. Libera VBO/VAO/programa. Idempotente. */
    fun release()
}
```

Uniformes:

| Uniform | Tipo | Contenido |
|---|---|---|
| `u_mvp` | `mat4` | `projection · view` |
| `u_rot` | `mat3` | SOLAR -> WORLD, column-major |

Atributos:

| Atributo | Location | Tipo | Stride/offset |
|---|---|---|---|
| `aPos` | 0 | `vec3` (`R_E`) | `7*4`, offset 0 |
| `aColor` | 1 | `vec4` | `7*4`, offset `3*4` |

Reglas de la capa:

- `init`/`draw`/`release` solo en el hilo GL (`GlobeSurfaceView.queueEvent`).
- `draw` no hace nada si `program == 0 || vao == 0 || vbo == 0 || count == 0`.
- `release` pone handles a 0; nunca `glDelete*` desde el hilo de datos.
- Estado de datos (`Bz/Dp/sun`) por `@Volatile`/`AtomicReference`; la geometría
  se sube con `glBufferData` en `update`.
- `settings`/HUD: flag OFF por defecto; el HUD puede mostrar conteo y fuente
  (`Shue-1998 + dipolo IGRF-14 g1, modelo`), nunca "medido".

---

## 4) Blending / depth / orden

Al dibujar:

```kotlin
GLES20.glEnable(GLES20.GL_BLEND)
GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
GLES20.glBlendEquation(GLES20.GL_FUNC_ADD)
GLES20.glEnable(GLES20.GL_DEPTH_TEST)
GLES20.glDepthMask(false)
GLES20.glDisable(GLES20.GL_CULL_FACE)
```

- Aditivo con `RGBA` por vértice: `SRC_ALPHA, ONE` (el alpha modula el brillo),
  igual que el material transparente declarado de desktop. **No** `ONE, ONE`
  salvo que se premultiplicara el color, cosa que no se hace.
- Depth test ON contra Tierra/Luna/estaciones; depth write OFF (transparente).
- Restaurar al salir: blend on/off, blend func, depth mask, depth test, cull,
  programa, VAO, buffer. `glBindVertexArray(0)` y
  `glBindBuffer(GL_ARRAY_BUFFER, 0)`.
- Orden de dibujo en `GlobeRenderer.onDrawFrame`:
  `limpieza -> estrellas -> Tierra -> Luna -> staciones -> MAGNETOSFERA -> aurora -> slice -> volume -> atmósfera -> post`.
  Antes de `drawSlice`/`drawVolume`/atmósfera, después de la Tierra.
- Un solo `glDrawArrays(GL_LINES, 0, count)` (o tres rangos declarados).

---

## 5) Riesgos

### Marcos / física
- **ALTA**: mezclar `mTierra` (ECEF) con geometría SOLAR; mezclar `GSM` de Shue con SM/Tierra del dipolo; aplicar `u_rot` dos veces (`model` + `u_rot`) o transponer.
- **ALTA**: presentar Shue + dipolo como campo real: no hay `B(r)`, MHD, reconexión, corriente de anillo, cola real ni cúspide física. Etiqueta de modelo obligatoria.
- **MEDIA**: `theta -> pi`/denominador 0 -> `inf/NaN`; `Dp`/`Bz` no finitos; `L < 1` en `lambdaMax`. Guardas numéricas y `NO MEDIBLE` (sin dibujar) en vez de fabricar.
- **MEDIA**: fuera de rango Shue (Bz/Dp) es extrapolación; no afirmar validez.
- **MEDIA**: `Dp` desde `n`/`v` no finitos o negativos; reutilizar `max(n,0)` y `kDpMin` solo en evaluación.

### Estado GL
- **MEDIA**: VAO/VBO/programa filtrados entre contextos (surface recreate, `onPause`); `release` en hilo correcto y handles a 0.
- **MEDIA**: atributos/uniformes `-1` si el nombre no coincide (`aPos`, `aColor`, `u_mvp`, `u_rot`); shader ES 300 con `in/out/fragColor`.
- **MEDIA**: no restaurar estado (blend, depth, cull, programa, VAO, buffer) y contaminar pases posteriores.
- **BAJA**: `FloatBuffer` nativo mal posicionado; `glBufferData` con tamaño 0 en vacío.

### Hilos
- **MEDIA**: llamar GL desde el hilo de datos; `AuroraAdapter`-style fetch en `suspend` + `queueEvent` para subir geometría.
- **MEDIA**: `@Volatile`/inmutabilidad del snapshot; no mutar arrays compartidos durante `draw`.
- **BAJA**: rebuild por frame si la clave de redondeo no evita ruido numérico (usar clave `r0 2dp/alpha 3dp/tail 3dp` como desktop).

### UI
- Flag OFF por defecto; HUD honesto (`modelo`, `no medido`); no icono de "PASS".

---

## 6) Criterios de aceptación falsables

1. **API**: `MagnetosphereRenderer` expone `init/update/draw/release`; `release` idempotente; `draw` antes de `init` o sin datos es no-op.
2. **Shader ES 300**: `#version 300 es` (o 310 con fallback), `in/out/fragColor`, sin `attribute/varying/gl_FragColor/texture2D`; `aPos`, `aColor`, `u_mvp`, `u_rot` resueltos (`!= -1`).
3. **Unidades**: todos los vértices en `R_E` (radio del anillo subsolar `~r0` en `R_E`, no km).
4. **Orientación**: con `u_rot = I` la salida es la geometría solar canónica; con `u_rot = R_y(90°)` cada vértice cumple `out == u_mvp·(u_rot·pSolar)` (tolerancia `1e-5`). Sin doble rotación ni transpose.
5. **Rings**: exactamente 7 anillos `theta = 15,30,...,105`; 48 segmentos cerrados; 672 vértices; `theta` fuera de ese conjunto no aparece; `x = r·cos(theta)`, `rho² = r² − x²`.
6. **Meridianos**: 8 a `phi = 0..315` paso 45; 30 segmentos; 480 vértices; `theta` en `5..120`.
7. **Dipolo**: 4 shells `{1.5,2.5,4,6}`; 8 meridianos; 64 segmentos; 4096 vértices; cada punto cumple `|r − L·cos²(lambda)| <= 1e-5` y `phi` magnético constante.
8. **Total**: `672 + 480 + 4096 = 5248` vértices base (sin flags de v2/funnel).
9. **Shue**: valores pinneados de `r0`, `alpha`, `r(theta)` reproducen los de `tests/test_solar_wind_river.cpp` dentro de tolerancia; `Dp = 0` cae a `kDpMin` sin `NaN`.
10. **Robustez**: `Bz/Dp/velocidad/densidad = NaN/±Inf`, `theta = pi`, `L < 1`, `Dp < 0` no producen `NaN/Inf` dibujables; se devuelve vacío/`NO MEDIBLE` y 0 draws.
11. **Sin datos**: sin viento válido no se inventa magnetopausa; se conserva default declarado o no se dibuja (decisión explícita en acta).
12. **Blending**: `GL_BLEND` ON, `SRC_ALPHA, ONE`, `FUNC_ADD` en el draw; al salir se restaura el estado previo.
13. **Depth**: `GL_DEPTH_TEST` ON, `depthMask = false`; la Tierra oculta la magnetosfera trasera (test visual condicional, no CI).
14. **Orden**: el draw ocurre después de Tierra/Luna/estaciones y antes de slice/volume/atmósfera en `onDrawFrame` (inspección de llamadas).
15. **Hilos**: ninguna llamada `GLES*` fuera del hilo GL; `release`/`init`/`update GL` por `queueEvent`; snapshot inmutable consumido por `draw`.
16. **Unit tests puros**: geometría, conteos, contrato de rotación y robustez en JVM (`testDebugUnitTest`), sin GL.
17. **GL test opcional**: no bloquea CI; sin emulador, `SKIP` declarado, nunca `PASS`.
18. **Honestidad**: HUD/doc con `modelo paramétrico, no dato medido`; no `PASS físico/visual/global`; no se afirma cúspide real, reconexión, MHD ni cola real.
19. **Sin regresión**: `assembleDebug` y suite Android existente verdes si se ejecuta el build autorizado en este worktree.
