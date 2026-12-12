# F7 Post-proceso Android — DISEÑO

Estado: **DISEÑO** (sin código). Worktree:
`C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`
(rama `feat/parity-desktop`). Sin commits, sin push, sin emulador.

Referencias leídas (solo lectura): `gl/PostProcessChain.kt`,
`render/GodRaysPass.kt`, `render/ToneMapPass.kt`, `render/BloomPass.kt`,
`gl/GlobeRenderer.kt`, `ui/hud/HudStore.kt`; desktop `src/AppRender.cpp`
(cadena composite/grade/DOF/LUT y bloom mips), `shaders/composite.frag`.

Honestidad: el post-proceso es **presentación**. Grade, DOF y LUT son efectos
visuales declarados; bloom es una aproximación del pin web. **No PASS
visual/global**: sin captura reproducible no se afirma que se vea igual.

---

## Estado actual y paridad real (leído)

Android hoy (`PostProcessChain.render`):

```
scene HDR -> bloom umbral+H+V (1 nivel, 1/2 res) -> ACES + sRGB (ToneMapPass)
          -> god rays post-ACES -> default framebuffer
```

Desktop (`AppRender.cpp:340-419`, `shaders/composite.frag`):

```
scene HDR -> bloom H+V (+ cascada mip opcional aditiva) -> composite
  (bloom aditivo -> ACES -> sRGB -> grade CA/vignette/grain
   -> DOF radial -> LUT3D) -> god rays post-composite
```

Discrepancias confirmadas que F7 debe resolver antes de reclamar paridad:

1. **Curva tonal distinta**: desktop usa la aproximación Narkowicz
   (`acesFilm`, `composite.frag:21-25`); Android usa el ajuste ACES por
   matrices RRT/ODT (`ToneMapPass.FRAGMENT:31-44`). Ambas se llaman ACES pero
   no dan el mismo número. Elegir UNA: portar Narkowicz exacto a Android, o
   declarar divergencia y no afirmar paridad. Recomendado: **Narkowicz** para
   paridad con desktop.
2. **God rays antes/después de grade**: desktop los aplica al final (tras
   composite/LUT); Android justo tras tone map. Reordenar si se busca paridad.
3. **DOF del desktop** muestrea `u_scene` (HDR crudo, sin bloom/tone) y lo mezcla
   sobre `col` (LDR); es un 4-tap radial declarado, no depth-of-field. Si se
   porta, hacerlo sobre LDR es más coherente, pero se declara la diferencia.
4. **LUT del desktop** es 32³ RGBA16F **procedural** (identidad con
   contraste 1, saturación 1, lift 0), no un asset externo.
5. **Bloom mips** es una cascada **aditiva** sobre el resultado V existente
   (`glBlendFunc(GL_ONE,GL_ONE)`), 3 niveles, upsample encadenado.
6. `PostProcessChain` desactiva depth/blend y no restaura al salir; el host
   repara el estado después (`GlobeRenderer.onDrawFrame`). F7 debe restaurar
   explícitamente.
7. `HudStore` no tiene flags de post-proceso (solo capas F3/F4/F5/HF). F7
   necesita su propio estado `PostFxState` (o sección nueva en HudStore),
   con flags OFF por defecto salvo bloom/toneMap que ya están ON.
8. Hay `ToneMapPass.toneCurve()` en Kotlin puro como precedente de test
   conductual; `PostFxMath` sigue ese patrón.

---

## Qué portar por prioridad

### P1 — Grade: vignette + grain + CA (primero)

- **Máxima relación valor/coste**: 0 FBOs nuevos si se integra en el pase de
  tone map; pura matemática testeable en JVM; flag OFF por defecto.
- Port de `composite.frag:29-79`:
  - **CA**: `off = (uv - 0.5) * u_ca`; `R = gradeAt(uv + off).r`,
    `B = gradeAt(uv - off).b`, `G` central. `gradeAt` re-evalúa
    escena+bloom+ACES+sRGB (como desktop) o, versión declarada más barata,
    aplica CA sobre la imagen LDR ya tone-mapped. Elegir y documentar; la
    versión barata no es byte-paridad.
  - **Vignette**: `aspect = w/h`;
    `d = length((uv-0.5)*vec2(aspect,1))`;
    `col *= clamp(1 - u_vignette*smoothstep(0.35,0.85,d), 0, 1)`.
  - **Grain**: `n = fract(sin(dot(uv*resolution + time, vec2(12.9898,78.233)))*43758.5453)`;
    `col += (n-0.5)*u_grain`; clamp final.
  - Todo **en LDR, tras el pow sRGB local**, nunca antes del tone map.
- Defaults OFF; `u_grade=false` => sin cambio funcional.

### P2 — Bloom por mips (cascada)

- Valor visual alto (glow suave multi-escala), coste GPU medio.
- 3 FBOs mip a 1/2, 1/4, 1/8 (mitad del bloom base), down + up aditivo
  encadenado como desktop (`AppRender.cpp:129-176`).
- Flag OFF por defecto; OFF no toca el bloom gold H+V.
- Requiere `halfFloat` para HDR; sin él, declarar RGBA8 y clamp.

### P3 — DOF aproximado (radial, tour/cine)

- Barato (4 taps), pero solo tiene sentido en tour/cine y no es depth-of-field
  real (no hay textura de profundidad ni historia de cámara).
- Port de `composite.frag:81-96`: `dir = normalize(uv-0.5)`,
  `off = dir*strength*texel`, 4 taps en cruz, `w = smoothstep(0.2,0.8,
  length(uv-0.5)*2)`, `col = mix(col, blur, w)`.
- Gate `cineMode/tour`, flag OFF por defecto; centro nítido.

### P4 — LUT 3D

- Último: es una herramienta de color, no imprescindible para paridad, y
  exige `sampler3D` (ES 3.0), textura 3D, 32³·4·2 B ≈ 256 KB half float, y
  asset/procedural.
- Port: LUT **procedural identidad** 32³ (contraste/saturación/lift), mapeo a
  centro de texel `c -> (c*31+0.5)/32` para que la identidad sea exacta.
- Flag OFF por defecto; si el driver no soporta `TEXTURE_3D`, no se activa
  (no fallback inventado).

---

## Qué se puede verificar sin GPU

Todo lo que sea matemática pura en `PostFxMath`/plan (patrón
`SliceLayerPlan`/`VolumeLayerPlan`/`ToneMapPass.toneCurve`):

- Curva ACES (Narkowicz y/o matrices) contra valores pinneados y monotonía
  `0->0`, `1->~1`, sin `NaN`.
- `sRGB encode` continuo en `0.0031308`.
- `vignetteFactor`: centro `=1`; borde `<1`; monótona con `d`; `strength=0`
  => `1`; `aspect` correcto.
- `caOffset`: `uv=0.5` => `0`; crece lineal con `ca`; signo R/B opuesto.
- `grain`: determinista para `(uv, res, time)` fijo; rango `[-0.5,0.5)*grain`;
  `grain=0` => `0`.
- `dofWeight`: centro `0`, borde `1`, `smoothstep(0.2,0.8)` exacto.
- `lutTexel(c)`: `0->0.5/32`, `1->31.5/32`; LUT identidad devuelve `c` exacto
  (dentro de precisión) para una rejilla de colores.
- `thresholdContribution`: `l<=threshold` => 0; `l` alto => ~`l-threshold`;
  soft-knee continuo.
- `bloomMipSizes(w,h,levels)`: cada nivel `max(1, w/2^i)`, sin 0.
- `plan` de pases: con todos los flags OFF, lista de pases = cadena actual
  (bloom H+V, tone, god rays); con flags ON, orden y FBOs esperados.

**No verificable sin GPU/dispositivo**: el resultado visual real, la
composición del bloom mip, el LUT 3D en driver, MSAA/resolve, y el color
final. Se marca `NO VERIFICADO` y `SKIP=NO MEDIBLE`, nunca PASS.

---

## Orden de pases propuesto

Para paridad con desktop y un solo camino declarado:

```
1. scene HDR (FBO)
2. bloom: umbral -> H -> V -> [cascada mip down/up aditiva]   (si flag)
3. tone map: ACES -> sRGB
4. grade: CA -> vignette -> grain          (si flag; en LDR)
5. DOF radial                              (si flag y tour/cine)
6. LUT 3D                                  (si flag)
7. god rays (aditivo, último)               (si gate)
8. present (default framebuffer)
```

- Si grade/DOF/LUT se integran en el mismo fragment del tone map (como
  desktop), el orden interno es el de arriba; si van como pases separados,
  cada uno lee el FBO anterior y escribe el siguiente (ping-pong).
- Decidir UNA implementación y documentarla; no mezclar “grade en tone
  shader” con “god rays antes de grade”.
- Medición/captura: post flags OFF o tiempo congelado para determinismo;
  `capture` no debe depender de `u_time`.

---

## Blending

- Pases de post: **blend OFF**, depth OFF, un quad fullscreen, escritura
  opaca al FBO/destino. No hay mezcla aditiva entre pases (cada uno
  reemplaza), salvo:
  - **cascada mip**: `GL_BLEND` ON, `glBlendFunc(GL_ONE, GL_ONE)` en el
    upsample aditivo, y se restaura a OFF/`SRC_ALPHA, ONE_MINUS_SRC_ALPHA`
    al terminar;
  - **god rays**: la suma la hace el shader sobre la base; no requiere blend.
- Restaurar al final: blend on/off, `blendFuncSeparate`, `blendEquation`,
  depth test/mask, viewport, programa, VAO, textura activa y binding.
- El color de salida ya va en sRGB display-referred; no usar
  `GL_FRAMEBUFFER_SRGB` global (rompería ImGui y el pase categórico).

---

## API propuesta

```kotlin
data class GradeParams(
    val enabled: Boolean = false,
    val grain: Float = 0.02f,
    val vignette: Float = 0.35f,
    val ca: Float = 0.002f,
)
data class DofParams(val enabled: Boolean = false, val strength: Float = 1.5f)
data class LutParams(val enabled: Boolean = false, val size: Int = 32)
data class BloomMipParams(val enabled: Boolean = false, val levels: Int = 3)

// Estado de UI (defaults OFF salvo bloom/toneMap existentes).
class PostFxState {
    @Volatile var grade = GradeParams()
    @Volatile var dof = DofParams()
    @Volatile var lut = LutParams()
    @Volatile var bloomMips = BloomMipParams()
}

// Extensión de la cadena existente:
class PostProcessChain(...) {
    fun setGrade(p: GradeParams)
    fun setDof(p: DofParams)
    fun setLut(p: LutParams)
    fun setBloomMips(p: BloomMipParams)
    // render(...) mantiene su firma; lee el estado fijado.
}

// Matemática pura, testeable en JVM:
object PostFxMath {
    fun acesNarkowicz(r: Float, g: Float, b: Float): FloatArray
    fun srgbEncode(c: Float): Float
    fun vignetteFactor(u: Float, v: Float, aspect: Float, strength: Float): Float
    fun caOffset(u: Float, v: Float, amount: Float): FloatArray
    fun grain(u: Float, v: Float, resW: Float, resH: Float, time: Float): Float
    fun dofWeight(u: Float, v: Float): Float
    fun lutTexel(c: Float): Float
    fun identityLut(size: Int = 32): FloatArray
    fun thresholdContribution(r: Float, g: Float, b: Float, threshold: Float): FloatArray
    fun bloomMipSizes(w: Int, h: Int, levels: Int): List<IntArray>
}

internal class PostFxRenderer {   // si grade/DOF/LUT van en pases propios
    fun init()
    fun apply(srcTex: Int, dstFbo: Int, w: Int, h: Int, state: PostFxState, timeSec: Float)
    fun release()
}
```

Shaders ES 300: `in/out`, `fragColor`, `precision highp float` en fragment;
sin `attribute/varying/gl_FragColor/texture2D`; `sampler3D` solo para LUT.

---

## Riesgos

- **ALTA**: afirmar paridad visual con curvas ACES distintas (Narkowicz vs
  matrices) o con god rays en otro punto de la cadena.
- **ALTA**: color space incorrecto (grade antes de sRGB, LUT en HDR, doble
  encode) => colores falsos.
- **MEDIA**: `halfFloat` no soportado; FBOs mip incompletos; fuga de memoria
  al recrear en resize (liberar antes de init).
- **MEDIA**: `sampler3D`/`TEXTURE_3D` no disponible en el driver => flag LUT
  no se activa, sin crash.
- **MEDIA**: coste/batería en móvil (3 mips + CA con 3 muestras + DOF 4 taps);
  flags OFF por defecto y medir con GPU.
- **MEDIA**: grain con `u_time` no determinista en captura; congelar tiempo.
- **MEDIA**: no restaurar estado GL al salir; contaminar ImGui/atmósfera.
- **MEDIA**: `PostProcessChain` creado antes de `onSurfaceChanged` o liberado
  tarde; ciclo de vida por `GlobeRenderer` (release en resize/pause).
- **BAJA**: aspect ratio de vignette; `uv` clamp de CA; `half` precision.
- **BAJA**: HUD sin flags de post; crear `PostFxState` único y no duplicar en HudStore.

---

## Criterios falsables

1. `PostFxMath` existe y es puro (sin GL/Android), con tests JVM verdes.
2. ACES elegida (Narkowicz para paridad) reproduce valores pinneados con tol
   `1e-5`; `0->0`; monótona; sin `NaN` para `0..10`.
3. `sRGB encode` continuo en `0.0031308` (tol `1e-6`).
4. `vignetteFactor(0.5,0.5,aspect,s) == 1`; `strength=0 => 1`; borde `<1`;
   monótona en distancia; independiente del signo del offset.
5. `caOffset(0.5,0.5,ca) == (0,0)`; `off.r == -off.b`; lineal en `ca`.
6. `grain` determinista para `(uv,res,time)` fijos; rango `±0.5·grain`;
   `grain=0 => 0`; distinto para `time` distinto.
7. `dofWeight` centro `0`, borde `1`, `smoothstep(0.2,0.8)` exacto.
8. `lutTexel(0)=0.5/32`, `lutTexel(1)=31.5/32`; LUT identidad devuelve el
   color de entrada dentro de tolerancia en una rejilla de 5³ colores.
9. `thresholdContribution` es 0 bajo umbral, continuo en el knee y ~lineal
   por encima.
10. `bloomMipSizes(1280,720,3) = [(640,360),(320,180),(160,90)]`; nunca 0.
11. Con todos los flags OFF, la lista de pases y de FBOs coincide con la
    cadena actual (sin binds/draws extra); salida funcionalmente igual.
12. `grade.enabled=false` => el shader no ejecuta ninguna rama de grade
    (uniform false) y no cambia la imagen.
13. `ca=0` no cambia; `vignette=0` no cambia; `grain=0` no cambia.
14. Cascada mip: 3 niveles con blend `ONE/ONE` solo en upsample; estado
    restaurado a OFF/`SRC_ALPHA, ONE_MINUS_SRC_ALPHA`.
15. DOF solo con `tour/cine`; en vista interactiva el flag no se aplica.
16. LUT solo si `TEXTURE_3D` disponible; si no, `enabled` efectivo false y
    sin crash.
17. Estado GL restaurado tras la cadena (blend, ecuación, depth, viewport,
    programa, VAO, textura activa) incluso con excepción.
18. Resize: FBOs viejos liberados antes de crear los nuevos; sin fugas de
    texturas/FBOs (contadores de ids).
19. Hilos: la cadena corre en el hilo GL; el estado de flags se lee por
    `@Volatile`/snapshot inmutable.
20. GL visual: `SKIP` sin emulador; **nunca PASS**. No se afirma `PASS`
    visual/global; el resultado en pantalla queda `NO VERIFICADO`.
21. Honestidad: tooltips/flags indican `modelo visual`, `aprox`, `OFF por
    defecto`, `no dato medido`; el DOF se rotula `radial, no depth-of-field`.
