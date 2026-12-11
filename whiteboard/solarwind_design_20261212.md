# F5 Viento solar Android — DISEÑO

Estado: **DISEÑO** (sin código). Worktree:
`C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`
(rama `feat/parity-desktop`). Sin commits, sin push, sin emulador.

Referencias leídas (solo lectura): `gl/GlobeRenderer.kt`,
`gl/MagnetosphereRenderer.kt`, `gl/AuroraRenderer.kt`, `gl/MoonRenderer.kt`,
`gl/ShaderProgram.kt`; `data/model/SpaceWeatherData.kt`; desktop
`src/Ionosphere/SolarWindLayer.cpp`, `SolarWindRiver.cpp`,
`HeliosphereView.cpp`, `HeliosphereView.h`, `src/Data/ShueMath.h`,
`src/Data/SolarWindRamp.h`, `src/Data/ParkerMath.h`.

Honestidad: F5 es **representación visual declarada** de viento solar
(flechas) y de la espiral de Parker (modelo paramétrico, no MHD). No es una
medición nueva, no hay campo IMF vectorial 3D real, no hay reconexión ni
precipitación. **No PASS físico/visual/global.**

Datos Android disponibles (`SpaceWeatherWind`): `speed`, `bt`, `bz`, `bx`,
`density`, `t`, `source`. **No hay `Dp` ni vector de viento 3D**: solo
componentes del IMF y magnitudes. `bt/bx` no se usan para geometría en F5;
no presentarlos como dirección del IMF.

---

## 1) Qué representar en F5 Android

### 1A. Flechas de viento sobre el globo (SÍ, núcleo de F5)

Paridad con `SolarWindLayer`:

- Rejilla de anclaje **9 latitudes × 18 longitudes** = 162 flechas.
  `lat = -80 + 160·i/8` (`-80..80`), `lon = -180 + 360·j/18` (`-180..160`).
- Radio `r = 1 + heightOffset`, `heightOffset` declarado (desktop `0.015`
  ≈ 95 km; clamp `0..0.15`).
- Anclaje en la superficie terrestre (marco TIERRA/WORLD, misma `model` que
  el globo), no en el plano solar.
- Dirección de flujo: proyección tangencial de `antiSun = -sunWorld` en `P`:
  `t = antiSun - dot(antiSun,P)·P`, normalizada. En subsolar/antisol
  (`|t| < 1e-5`) usar `normalize(cross(sunWorld,P))` para evitar punta
  degenerada.
- `flowFactor = clamp(1 - dot(P,sunWorld), 0.15, 1)`.
- Longitud `len = (0.02 + 0.00006·speed) · arrowScale · (0.4 + 0.6·flowFactor)`.
- Segmento `tail = P`, `head = P + t·len` (`GL_LINES`, 2 vértices/flecha).
- `mode 0`: rampa web `windramp::webColor(speed,bz,density,seed)` con
  `seed = frac(i·0.6180340 + j·0.2718281)`.
- `mode 1`: Bz divergente; `s = clamp(bz/20,-1,1)`; `s>=0` rojo norte,
  `s<0` azul sur; `bright = 0.86 + 0.14·clamp(density/20,0,1)`.
- `speed/bz/density` no finitos: conservar último válido o no dibujar; nunca
  `NaN` a GL.
- Etiqueta: `viento solar modelo visual; flechas = flujo tangencial declarado`.
  La dirección tangente **no** es el vector viento medido 3D.

### 1B. Espiral de Parker (SÍ, segundo elemento)

Paridad con `HeliosphereView` + `ParkerMath`:

- **12 brazos × 64 segmentos** (`GL_LINES`, 2 vértices/segmento).
- Plano solar `y = 0`; `r(phi) = r0 + k·phi`; `theta = base + phi`;
  `base = 2π·arm/12`.
- `r0 = 8 R_E` (declarado, boca visible).
- `k` = paso en `R_E/rad`. Fuente física `k_phys = v_sw/ω` con
  `ω = 2π/(25.38 d)` (`SIDEREAL_ROTATION_DAYS`) y `v_sw` vivo o 400 km/s
  declarado.
- **Compresión visual declarada** para que quepa en R_E. **Ojo**: el desktop
  usa `kVisualCompression = 0.129` sobre `(v/ω)/AU_KM`, que da
  `k ≈ 0.120 AU/rad ≈ 2827 R_E/rad`, mientras su cabecera declara
  `~18 R_E/rad`. La unidad `AU/rad` se suma a `kR0` en `R_E` en
  `HeliosphereView.cpp:66-69` (mezcla de unidades) y la cifra 18 no sale de
  esos números. **No copiar 0.129 a ciegas**: F5 debe declarar `k` en
  `R_E/rad` y re-derivar la compresión con criterio de encuadre.
- Propuesta: `kRe = (v/ω) / 6371 · cRe`, con `cRe` declarado y `rMax` a
  `phi = 2π` acotado al rango visible (p. ej. `rMax ≤ 20 R_E` con
  `r0 = 8` exige `kRe ≤ ~1.9 R_E/rad`; con `v=400`, `cRe ≤ ~8.7e-5`).
  Elegir `cRe` y documentarlo; la compresión es **visual**, no física.
- Color por `r` normalizado: `mix((.20,.70,1.00),(.75,.35,1.00), clamp(rN,0,1))`.
- Alpha `0.22·(1 - 0.6·rN)·opacity`, aditivo.
- `speed` vivo opcional (rango clamp declarado); por defecto paridad 400
  km/s. `bx/bt` no cambian la espiral.
- Etiqueta: `espiral de Parker paramétrica (modelo), no MHD; compresión visual`.

### 1C. Río de partículas (NO en F5 mínimo; justificación)

**Recomendación: diferir a un slice F5b con pre-registro propio.**

- Es una **simulación con estado**, no dato→geometría pura: 400 partículas,
  `Mulberry32` semilla `0x5EED1963`, `respawn`, `obstaclePush` Shue,
  reciclado en `x < -28`, más captura/cusp/P1-P4 en desktop.
- Exige `step` por frame y contrato de marcos `sim solar → render world`
  (`rot_`), con determinismo y coste/batería propios; `render-on-demand`
  Android lo hace más sensible.
- La cadena cusp de desktop es paramétrica y `DW.74` sigue **NO CONFORME**
  (`realInWindow=0`). Portarla ahora insinuaría captura/precipitación no
  demostradas.
- Duplica la barrera Shue que F4 ya aporta.
- Si se quisiera versión mínima honesta: solo deriva + Shue + reciclado, flag
  OFF, `kExaggeration=60` declarado, semilla fija, **sin** cusp/captura/P2/
  P3/P4, etiqueta `modelo visual, no precipitación`; aun así requiere su
  pre-registro y gate.
- El río vive a 18-28 `R_E`, fuera del encuadre habitual; flechas y Parker ya
  cubren el objetivo visual de F5.

---

## 2) Geometría y marcos

Contrato declarado:

```
SOLAR : +x hacia el Sol, origen Tierra, R_E
WORLD : marco de escena que consume view/projection
u_rot : mat3 SOLAR -> WORLD, ortonormal, det=+1, column-major
pWorld = u_rot * pSolar
uMvp   : projection * view (WORLD -> clip)
```

### Regla por subcapa (importante)

| Subcapa | Anclaje | u_rot |
|---|---|---|
| Flechas (1A) | TIERRA/WORLD fijo (lat/lon del globo, misma `model`) | **NO** sobre anclajes |
| Parker (1B) | SOLAR, plano `y=0` | **SÍ** (`u_rot`) |
| Río (si F5b) | SIM SOLAR para `p`; render `rot_` | **SÍ** para render |

- Aplicar `u_rot` a las flechas rotaría los anclajes con el Sol (las flechas
  resbalarían sobre el globo). El desktop ancla en TIERRA y solo usa
  `sunWorld` para la dirección tangencial. F5 debe hacer lo mismo:
  `uMvp = viewProjection · modelTierra` para flechas; `sunDir` en WORLD.
- `GlobeRenderer.sunDir` ya está en WORLD tras aplicar `model`
  (`Matrix.multiplyMV(sunDir, model, sunObject)`); usar esa dirección para
  las flechas y para derivar `u_rot` de Parker (`u_rot·(1,0,0)=sunDirWorld`).
- Parker no lleva `model` terrestre: `uMvp = viewProjection`, `u_rot` en
  el shader.
- `u_rot` con `glUniformMatrix3fv(loc,1,false,rot,0)` (column-major).
  `rot` ortonormal; no transponer.
- `R_E` en todas las capas; no km.
- Flechas: `P = latLonToPos(lat,lon,r)` con la convención del motor
  (código autoritativo: `phi = π/2 - lat`, `theta = π - lon`,
  `x = r·sinφ·cosθ`, `y = r·cosφ`, `z = r·sinφ·sinθ`; el comentario del
  header dice `theta = lon`, el código usa `π - lon`).
- Parker: `(r cosθ, 0, r sinθ)` en SOLAR.

---

## 3) API propuesta

Dos capas pequeñas y una coordinación opcional, mismo patrón que
`AuroraRenderer`/`MagnetosphereRenderer`:

```kotlin
internal class SolarWindArrowsRenderer {
    fun init()                                   // GL thread; VAO/VBO/programa
    fun update(
        speedKms: Float,
        bzNT: Float,
        densityCm3: Float,
        sunWorld: FloatArray,                    // normalizada, WORLD
        mode: Int = 0,                           // 0 rampa, 1 Bz divergente
        arrowScale: Float = 1f,
        heightOffset: Float = 0.015f,
    )
    fun draw(viewProjection: FloatArray, model: FloatArray) // uMvp = vp*model
    fun release()
}

internal class ParkerSpiralRenderer {
    fun init()
    fun update(
        speedKms: Float = 400f,                  // clamp declarado
        opacity: Float = 1f,
        visualCompression: Float = DECLARED,
    )
    fun draw(viewProjection: FloatArray, rotSolarToWorld: FloatArray) // mat3
    fun release()
}
```

Uniformes/atributos:

| Capa | Uniformes | Atributos | VBO |
|---|---|---|---|
| Flechas | `uMvp` (`mat4`) | `aPos` `vec3`, `aColor` `vec3` | 162·2·6 = 1944 floats |
| Parker | `uMvp` (`mat4`), `uRot` (`mat3`), `uOpacity` (`float`) | `aPos` `vec3`, `aR` `float` | 12·64·2·4 = 6144 floats |

- ES 300: `in/out`, `fragColor`, `precision mediump float`; **nunca**
  `attribute/varying/gl_FragColor/texture2D`.
- Nombres exactos: flechas `aPos`, `aColor`, `uMvp`; Parker `aPos`, `aR`,
  `uMvp`, `uRot`, `uOpacity`. Verificar `glGetAttribLocation != -1` y
  `glGetUniformLocation != -1`.
- Sin datos válidos (`speed/density/sun` no finitos, array vacío): no dibujar,
  no inventar.
- API de datos Android: `SpaceWeatherWind` inmutable; `@Volatile` snapshot o
  `AtomicReference`; `GlobeSurfaceView.queueEvent` para `update GL` y
  `requestRender()`.
- `release` idempotente, hilo GL, handles a 0.

---

## 4) Blending / depth / orden

- Aditivo transparente: `GL_BLEND` ON,
  `glBlendFunc(GL_SRC_ALPHA, GL_ONE)`, `glBlendEquation(GL_FUNC_ADD)`.
  Con alpha 1 en flechas equivale al `ONE,ONE` del material opaco aditivo;
  Parker necesita alpha del fragment.
- `GL_DEPTH_TEST` ON, `glDepthMask(false)` (no escriben z). La Tierra
  escribe depth y las oculta por detrás.
- `glDisable(GL_CULL_FACE)` para líneas; restaurar.
- Orden propuesto en `GlobeRenderer.onDrawFrame`:
  `limpieza → estrellas → Tierra → Luna → estaciones → slice → volume →
  aurora (F3) → magnetosfera (F4) → flechas F5 → Parker F5 → atmósfera → post`.
  El orden entre capas aditivas sin depth write no cambia el resultado
  óptico (suma conmutativa), pero fija el estado y el determinismo.
- Restaurar al salir: blend enabled/src/dst/equation, depth test/mask,
  cull, programa, VAO, VBO. **Riesgo de integración**: `AuroraRenderer` y
  `MagnetosphereRenderer` hoy hacen `glBlendFunc(GL_ONE,GL_ONE)` y
  `glDepthMask(true)`/`glDisable(GL_BLEND)` sin restaurar el estado previo
  (`AuroraRenderer.kt:91-103`, `MagnetosphereRenderer.kt:106-117`). F5 debe
  guardar/restaurar de verdad y conviene un slice de higiene de estado GL.

---

## 5) Riesgos

### Marcos / física
- **ALTA**: aplicar `u_rot` a anclajes TIERRA de flechas (las hace girar con el Sol). Decidir por capa (tabla §2).
- **ALTA**: mezclar `GSM/IMF` con `SOLAR/ECEF`; `bx/bt` no dan vector viento 3D; no afirmar dirección IMF.
- **MEDIA**: `r0=8 R_E` y compresión de Parker son visuales; no es 1 UA real. No llamar "heliosfera física".
- **MEDIA**: `theta→π`/denominador en Shue (F4) o `r` no finito; guardas numéricas y no dibujar.
- **MEDIA**: `sun` nulo/non-finite, `speed<=0`, `density<0`, `bz` NaN: conservar último válido o no dibujar.
- **MEDIA**: velocidad viva cambia `k= v/ω`; clamp declarado o fijar 400 para paridad.

### Estado GL
- **MEDIA**: no restaurar estado (blend/depth/programa/VAO/VBO) y contaminar pases; los renderers actuales ya no restauran blend.
- **MEDIA**: atributos/uniformes `-1`; ES 300 mal (`attribute`, `varying`, `texture2D`).
- **BAJA**: `FloatBuffer` mal posicionado; `glBufferData` con 0.

### Hilos
- **MEDIA**: GL desde hilo de datos; usar `queueEvent`.
- **MEDIA**: mutar `FloatArray` compartido durante `draw`; snapshot inmutable.
- **BAJA**: rebuild por frame si no hay clave de viento.

### Datos / UI
- **MEDIA**: `stale`/`Cached` presentado como fresco; HUD debe mostrar edad/fuente y `modelo`.
- **BAJA**: flechas tapando el globo; alpha/offset declarados.

---

## 6) Criterios de aceptación falsables

1. `SolarWindArrowsRenderer` y `ParkerSpiralRenderer` exponen `init/update/draw/release`; `release` idempotente; `draw` sin datos es no-op.
2. Shader ES 300 válido: `in/out/fragColor`, sin `attribute/varying/gl_FragColor/texture2D`; atributos/uniformes resueltos.
3. Flechas: 162 flechas (9×18), 324 vértices, `GL_LINES`; `r = 1 + heightOffset`; anclajes en lat/lon esperadas.
4. Flechas: con `sunWorld` rotado 90° alrededor de Y, **los anclajes no cambian** y la dirección tangencial sí; `u_rot` no se aplica a `P`.
5. Flechas: `flowFactor` en `[0.15,1]`; `len` monótona en `speed`; `t` unitaria y perpendicular a `P`; degenerados subsolar/antisol cubiertos.
6. Flechas: colores `mode 0` y `mode 1` reproducen tablas desktop dentro de tolerancia; `seed` estable entre rebuilds.
7. Parker: 12 brazos × 64 segmentos = 1536 vértices; `r(phi)=r0+k·phi`; `theta=base+phi`; plano `y=0`; cierre por brazos correcto.
8. Parker: `k` en `R_E/rad` declarado; `rMax` a `2π` dentro del rango visible declarado; `cRe` documentado; **no** se copia `0.129` sin re-derivar.
9. Parker: `u_rot=I` => geometría canónica; `u_rot=R_y(90°)` => `out == uMvp·(u_rot·pSolar)` con tol `1e-5`; sin doble rotación ni transpose.
10. Parker: color `rN` y alpha `0.22·(1-0.6·rN)·opacity` reproducidos; `opacity=0` no aporta.
11. Robustez: `speed/density/bz/sun = NaN/±Inf`, arrays vacíos, `r` no finito => sin `NaN/Inf` dibujables y 0 draws.
12. Blending: `GL_BLEND` ON, `SRC_ALPHA, ONE`, `FUNC_ADD` durante el draw; estado previo restaurado al salir.
13. Depth: `GL_DEPTH_TEST` ON, `depthMask=false`; la Tierra oculta lo posterior.
14. Orden: flechas y Parker se dibujan después de F3/F4 y antes de atmósfera/post en `onDrawFrame`.
15. Hilos: ninguna llamada GL fuera del hilo GL; `update` por `queueEvent`; snapshot inmutable.
16. Unit tests JVM puros de geometría/colores/marcos y conteos; sin GL. `testDebugUnitTest` verde.
17. GL test opcional: `SKIP` declarado sin emulador; **nunca PASS**.
18. Honestidad: etiquetas `modelo`, `no medido`, `no precipitation`, `compresión visual`; no PASS físico/visual/global.
19. Sin regresión: `assembleDebug` y suite existente verdes si se ejecuta el build autorizado.
20. Río: **no** se incluye en F5; si se incluye, requiere pre-registro F5b con criterios propios y no se presenta como trayectoria/precipitación.
