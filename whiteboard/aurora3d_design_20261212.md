# F3 Aurora 3D - Diseno (ARQUITECTO)

<!-- Guardado por IMPLEMENTADOR desde la sesion de ARQUITECTO: estaba en Plan mode
y solo podia escribir bajo .opencode/plan. Contenido integro, sin editar. -->

# F3 Aurora 3D â€” DiseÃ±o

**Bloqueado para escribir:** estoy en Plan mode. El destino solicitado es `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt\whiteboard\aurora3d_design_20261212.md`, pero en este modo solo puedo crear/actualizar ficheros bajo `C:\Users\unknown\.opencode\plan`. No he tocado cÃ³digo, otros ficheros, emulador, commits ni push. No puedo afirmar `DONE`. La entrega lista es la siguiente.

## Referencia verificada en solo lectura

- Android `GlobeRenderer.kt`: `GLES20` + `GLES30`, `GLSurfaceView`, `ShaderProgram`, VAO/VBO, `model/view/viewProjection/mvp`, `render on demand`, `render thread`, `onSurfaceCreated`, `onDrawFrame`, `renderState`. Actualmente no hay `AuroraRenderer`. InserciÃ³n propuesta `AuroraRenderer` antes `drawSlice()` / `drawVolume()`, preferiblemente tras globo + `MoonRenderer` + `StationPointsRenderer`. 
- `MoonRenderer.kt`: `init`, `draw`, `release`, VAO + 3 atributos + elemento + VBO, `glDelete*`, `glBindVertexArray`, `glBindBuffer`, `GLES30`, `in`. `ShaderProgram.kt`: `#version 310 es` fallback `#version 300 es`, `in/out`, `fragColor`, compile+link, no `attribute/varying`. 
- `AuroraAdapter.kt`: NOAA `OVATION`, `MIN_P=8`, `AuroraCell(lat,lon,p)`, `p=0..100`, sparse grid, `2Â°`, `pAvg`, `MIN_P`, `cache`, `Outcome.Live/Cached/Failed`, `observationTime`, `forecastTime`, `fetchedAtMs`, `stale`. **No emite `72x72`.** 
- `AuroraData.kt`. `GlobeSurfaceView` `queueEvent`, `requestRender`, `renderMode=RENDERMODE_WHEN_DIRTY`, `GLES`. `MainActivity` `HudStore`, `HudPanel`; **HUD actual = KP/DST/FO_F2 + slice/volume**, no aurora. `HUD` no se usa para aurora; **`AuroraAdapter` no estÃ¡ wired**. 
- Desktop `AuroraCurtains.cpp`:
  - `kThreshold=8`, `kHalfWidthDeg=2`, `kAltBaseKm=100`, `kAltTopKm=250`, `kKmPerEarthRadius=6371`, `kNormMax=40`, `kIgrfEpoch`. 
  - `72` `grid.width`, `72` `grid.height`, `val`, `kThreshold`, `lat`, `lon`, `p0`, `p1`, `v=clamp(val/kNormMax,0,1)`, `aHeight`, `aVal`. 
  - 6 `GL_TRIANGLES` per active cell = 30 floats per cell. `lat=(lat+.5)*180/height-90`, `lon=(lon+.5)*360/width-180`. 
  - `aHeight=0â†’kAltBase`, `1â†’kAltTop`, `r=1`, `rr=1+hKm/6371`, `p=r*rr`, `p + normalize(b)*(aHeight*.012)`. 
  - `b=3*dot(r,u_fieldAxis)*r-u_fieldAxis`, `u_fieldAxis`. 
  - colors `green=(.10,1,.35)`, `red=(1,.12,.18)`, `n2=(.45,.25,1)`, `mix`, `fade`, `smoothstep`, `a=clamp(vVal*u_intensity*fade,0,1)`. 
  - `glBlend` `SRC_ALPHA,ONE`, `depthMask=false`, `GL_DEPTH_TEST`, `glDrawArrays(GL_TRIANGLES,0,N*6)`. 
  - `m=igrfdip::dipoleAxisEngine2025`. 
- Grid `GridData` oval aurora separado `auroraLayer`; `AuroraCurtains` curtains sobre oval. Android puede implementar `AuroraRenderer` curtains + optional `oval`, pero no inventar `auroraLayer`.

## 1) Mapeo datoâ†’geometrÃ­a

### Entrada requerida

```kotlin
data class AuroraGrid(
    val width: Int = 72,
    val height: Int = 72,
    val values: FloatArray,          // defensive copy; row-major
    val valid: Boolean,
    val timestampMs: Long,
    val source: String? = null,
    val stale: Boolean = false,
    val observationTime: String = "",
    val forecastTime: String = "",
)
```

- `values.size == width*height == 72*72 == 5184`. `values` `FloatArray`, `valid`, `stale`, `source`, `timestamp`. 
- `row-major`: `values[latIndex * width + lonIndex]`. 
- `lat = -90 + (latIndex + 0.5f) * (180f / height)`. 
- `lon = -180 + (lonIndex + 0.5f) * (360f / width)`. 
- `lonÂ±kHalfWidthDeg` `wrap`. `lat clamp`. `lon` `+360/-360`. 
- `latLonToVec(latDeg,lonDeg)`: `cl=cos(lat); x=cl*cos(lon); y=sin(lat); z=cl*sin(lon)`, `+Y` north. 
- `lat/lon` `OVATION`, `NOAA`, `AuroraAdapter`; **convertir `AuroraCell` sparseâ†’dense no estÃ¡ implementado**. `AuroraAdapter.parseLive` aÃ±adir output `AuroraGrid`, no cambiar `AuroraData` sin pre-reg. 
- **No inventar `p`.** no `AuroraData(cells=[])` `p=0`, `no valid`. no `stale curtain`; `clear`. 

### SelecciÃ³n `OVATION`

```kotlin
kThreshold = 8f
kNormMax = 40f
kHalfWidthDeg = 2f
kAltBaseKm = 100f
kAltTopKm = 250f
kKmPerEarthRadius = 6371f
kEarthRadius = 1f
```

- `value` `0f..100f`, `NaN/Infinity rejected`, `value > kThreshold`, no curtain `value <= kThreshold`. 
- `val` **no** `>=`. 
- `aVal = value.coerceIn(0f,kNormMax)/kNormMax` equivalente `clamp(value/kNormMax,0,1)`. 
- one curtain per cell above threshold. `nActive = count(values.filter { it > kThreshold })`. 
- `vertexCount=nActive*6`, `floatCount=nActive*30`. `GL_TRIANGLES`. `glDrawArrays`. 
- `ovalo` optional: base surface cells `value > kThreshold`, `a=aVal`, separate `GL_TRIANGLES`/`GL_TRIANGLE_STRIP`, but no `AuroraCurtains` matching. 
- `intensity` `uIntensity`, `0..3`, `no value*100`. `kNormMax`. 
- `stale`, `valid=false`, `grid` invalid, `NaN`, empty => `clear`, `glBufferData(0)`, `curtainCount=0`, `render no-op`. 
- `epoch`, `observation`, `forecast`, `source`, `stale`, `HUD`, `log`; no `PASS`. 

### GeometrÃ­a curtain

`r=latLonToVec(lat,lon)`. `p0=latLonToVec(lat,lon-kHalfWidth)`, `p1=latLonToVec(lat,lon+kHalfWidth)`. `p0h`, `p1h`. `m` normalized `uFieldAxis` fallback `(0,1,0)`. 

```text
b = 3 * dot(r,m) * r - m
extra = if(length(b)>eps) normalize(b) * (aHeight * .012f) else vec3(0)
rr = 1 + hKm / kKmPerEarthRadius
p(aHeight) = r * rr + extra
hKm = 100 + 150 * aHeight
```

Base `aHeight=0`, `hKm=100`, top `aHeight=1`, `hKm=250`. `p0`,`p1`. `vHeight`, `vVal`. 

Triangles `P4b`, matching desktop:

```text
p0(a=0), p1(a=0), p0(a=1)
p1(a=0), p1(a=1), p0(a=1)
```

### Colores por intensidad

- `vVal = aVal`, `vHeight`, `uIntensity`. `aVal`. 
- `green`, `red`, `n2`, `col = mix(green,red,smoothstep(.30,1,vHeight)) + n2*(1-smoothstep(0,.25,vHeight))*.6`. 
- `fade = smoothstep(0,.12,vHeight)*(1-smoothstep(.88,1,vHeight))`. 
- `alpha = clamp(vVal*uIntensity*fade,0,1)`. 
- `vHeight`, **not `p` `NaN`.** 
- Colors are additive, `SRC_ALPHA,ONE`. `GL_BLEND`. `no lighting`, no `OVATION modulation`. `model` not `measured`. 

### Blending aditivo y orden de dibujo

- `GL_BLEND`, `glBlendFunc(GL_SRC_ALPHA,GL_ONE)`, `glBlendEquation(GL_FUNC_ADD)`. 
- `glDepthMask(false)`, `GL_DEPTH_TEST`, `glDepthFunc(GL_LESS)`, Earth occlusion, no `glDisable(GL_DEPTH_TEST)`. 
- `glDisable(GL_CULL_FACE)`. 
- `order`: `clear` â†’ `stars` â†’ `Earth` + `model` â†’ `Moon` â†’ `stationPoints` â†’ **aurora oval/curtains `AuroraRenderer.draw`** â†’ `drawSlice()` â†’ `drawVolume()` â†’ `atmosphere` â†’ `post`. `aurora` `model`, `viewProjection`, `mvp`, `uMvp`. `model=identity` or `model` matching `m` frame. 
- **Match desktop `auroraLayer`â†’`auroraCurtains`.** 
- Save/restore `GL_BLEND`, `blendFuncSrc/Dst`, `blendEquation`, `depthMask`, `GL_DEPTH_TEST`, `GL_CULL_FACE`, `program`, `vao`, `GL_ARRAY_BUFFER`. `glBindVertexArray(0)`, `glBindBuffer(GL_ARRAY_BUFFER,0)`. 

## 2) API propuesta `AuroraRenderer`

```kotlin
class AuroraRenderer {
    /** GL thread. Create shader, VAO/VBO, uniforms/attribs. Idempotent. */
    fun init()

    /** GL thread. Build/upload curtains. clear if invalid/empty/stale/invalid. */
    fun updateGrid(grid: AuroraGrid)

    /** GL thread. Draw current geometry. viewProjection column-major. */
    fun draw(
        viewProjection: FloatArray,
        intensity: Float = 1f,
        fieldAxis: FloatArray = FLOAT_Y_AXIS,
    )

    /** GL thread. Delete VBO/VAO/program; reset handles/counts. Idempotent. */
    fun release()
}
```

Uniformes:

```glsl
uniform mat4 uMvp;
uniform vec3 uFieldAxis;   // normalized m dipolar, Earth/world; fallback vec3(0,1,0)
uniform float uIntensity;  // clamp 0..3
```

Alternativa equivalente `uView`, `uProjection` vs `uMvp`; no mezclar. 

Atributos (`ES 300`, **`in`, no `attribute`; `out`, no `varying`; `fragColor`, no `gl_FragColor`; `texture`, no `texture2D`**):

```glsl
in vec3 aPos;       // location 0; R_E
in float aHeight;   // location 1; 0 base /1 top
in float aVal;      // location 2; 0..1
out float vHeight;
out float vVal;

precision mediump float;
in float vHeight;
in float vVal;
uniform float uIntensity;
out vec4 fragColor;
```

```kotlin
attribPos = GLES20.glGetAttribLocation(program, "aPos")       // not aPosition
attribHeight = ...("aHeight")
attribVal = ...("aVal")
uMvp = ...("uMvp")
uFieldAxis = ...("uFieldAxis")
uIntensity = ...("uIntensity")
check(attrib* != -1); check(uniform != -1 if shader uses it)
```

- `ShaderProgram.create(vert,frag)`, `#version 300 es`, `GLES30.glGenVertexArrays`, `GLES20.glGenBuffers`, `glBindVertexArray`, `glBindBuffer`, `glBufferData`, `glVertexAttribPointer`, `glEnableVertexAttribArray`. 
- stride `5 * 4`, offsets `0`, `3*4`, `4*4`, `GL_FLOAT`, `GL_FALSE`. `aPos` `3`, `aHeight` `1`, `aVal` `1`. 
- `glBufferData` `FloatBuffer`, `nativeOrder`, `position(0)`, `GL_DYNAMIC_DRAW`. `verts`, `fill`, `flip`. 
- `glBindVertexArray(0)`, `glBindBuffer(GL_ARRAY_BUFFER,0)`. 
- `release` `GLES30.glDeleteVertexArrays`, `GLES20.glDeleteBuffers`, `GLES20.glDeleteProgram`. no `release` off GL. 
- `draw` no `render` if `program==0`, `vao==0`, `vbo==0`, `curtainCount==0`, invalid `viewProjection`, `viewProjection.size>=16`, `NaN`, `intensity`. `intensity=intensity.takeIf{isFinite}.or0.coerceIn(0,3)`. 
- `glUniformMatrix4fv(uMvp,1,false,viewProjection,0)`. `glUniform3f`. 
- `render` no `GL_ERROR` hidden; `glGetError`, `ShaderProgram`, `GLES`. `check`. 

## 3) Riesgos

### Estado GL

- `GLES`, `GLState`, `VAO`, `VBO`, `GL_ARRAY_BUFFER`, `GL_ELEMENT_ARRAY_BUFFER`, `program`, `blend`, `blendFunc`, `blendEquation`, `depthMask`, `GL_DEPTH_TEST`, `GL_BLEND`, `GL_CULL_FACE`, `glViewport`, `scissor`, `stencil`, `framebuffer`. 
- **In `ES 300`, attrib `in`, not `attribute`; `aPosition` bug in GlobeRenderer history; `aPos`, `aHeight`, `aVal`; shader locations per program, no reuse location `-1`;** `glVertexAttribPointer(-1,...)`. 
- `glBindVertexArray`, `glBindBuffer`, `glUseProgram`. **Unbind VAO then clear `GL_ARRAY_BUFFER`, not clear array inside VAO**; avoid clearing `GL_ELEMENT_ARRAY_BUFFER`. 
- `glBufferData`, `FloatBuffer`. 
- `ShaderProgram` fallback `#version`. 
- `GlobeRenderer` `onSurfaceCreated`, `onDrawFrame`, `GLES`. `MoonRenderer`. 
- `release`, `onPause`, `onSurfaceCreated`, `surface recreate`, `context lost`, `preserveEGLContextOnPause`. 
- `release` **GL thread**, `queueEvent`. 
- On surface recreate, old handles belong to old context; don't `glDelete` old ids on new context; reset. 
- `render` **post-process** `GlobeRenderer` `off`, `postChain`, `additive`, `depth`, `blend`. 
- no emulator. 

### Hilo de datos

- `GlobeRenderer` render thread; `AuroraAdapter` suspend, `fetch`, `cache`, `Outcome`, `MainActivity` lifecycle. 
- **`@Volatile`, `AtomicReference`, `AuroraData`**. `AuroraGrid`, `values`, `FloatArray`, defensive copy. 
- `renderer.updateGrid` + `renderer.draw`, no `GLES` calls from data. 
- `GlobeSurfaceView.queueEvent { updateGrid(...); requestRender() }`. 
- `fetch` `Coroutine`, `render` no block. 
- `stale`, `invalid`, `Failed`, `Cached`, `network`, `timestamp`. `source`, `fetchedAtMs`. 
- `stale` not `render last valid`; clear on `invalid`, `no OVATION`. 
- **Race:** `AuroraAdapter.fetch`, `cache`, `NetCache`, `cache?.store`, `cache?.load`, `clock`, stale response ordering; sequence `fetchedAtMs`, `updated`, `observation/forecast`, `requestRender`. 
- **Race:** repeated `updateGrid`, `render`, `release`, surface recreate; `generation`, `version`, no `release` concurrent. 
- **Race:** immutable `AuroraGrid`, `List`, `FloatArray`. 

### Datos / fÃ­sica honesta

- `AuroraAdapter.MIN_P=8`, `p`, `OVATION`, `kThreshold`, `kNormMax`, `kAlt`, `kFieldAxis`, `uFieldAxis`. 
- `model` no mediciÃ³n nueva, no `PASS`. 
- **No `kThreshold` change `MIN_P`.** no `p=0` fabrication, no `NaNâ†’0` `render`, no `staleâ†’render`, no `NaN`. 
- `OVATION` no `PASS`. 

### Rendimiento

- one VBO shared, no per-cell `glDraw`, no per-cell `VAO`, no per-frame `GPU`. `updateGrid` only on `OVATION`, no rebuild each `draw`. 
- `updateGrid` `verts`, `FloatArray`, `memory`, `threshold`, `nActive`, `GPU`. 
- no `render` allocate per frame; `render` reuses. 
- `render` `uIntensity`, `uFieldAxis`, `uMvp`. 

## 4) Criterios de aceptaciÃ³n falsables

1. **Build sin tocar code F3** `gradlew testDebugUnitTest`; **no `assembleDebug` requerido en design**. `DONE` no por `ctest`. 
2. `AuroraRenderer` API `init/draw/release`. 
3. `init` idempotent; `release` idempotent; `release` `glGetError`, no id reuse; `draw` before `init`, `draw` empty no-op. 
4. `Grid72x72` `values.size==5184`, `width=height=72`, `row-major`. 
5. `N=count(val > 8)`, `vertexCount=6N`, `floatCount=30N`, `GL_TRIANGLES`. 
6. `val=0`, `val=8`, `val=8.0001`, `val=40`, `val=100`, `val=-1`, `val=101`, `val=NaN`, `val=Infinity`. 
   - `0`,`8` no; `8.0001` one. 
   - `aVal(8.0001)â‰ˆ0`, `aVal(40)=1`, `aVal(100)=1`. 
7. `p` clamp `0..100`. 
8. `value=NaN/Infinity`, `invalid`, `empty`, `stale`, `size<5184`, `width!=72`, `height!=72`: `count=0`, GPU cleared, no render, no stale. **Transition validâ†’invalidâ†’valid.** 
9. `valid empty` `p=0`, `p=8`, `val <= kThreshold`: count0 + GPU `glBufferData(0)`. 
10. `lat/lon` for `latIndex/lonIndex` `p0`,`p1`, `latÂ±`, `lonÂ±`, `p0`,`p1`. `lat=(i+.5)*2-90`, `lon=(j+.5)*2-180`. 
11. `latLonToVec`, `x`, `y`, `z`, `north`. 
12. `alt100/250`: `aHeight=0`, `hKm=100`, `p=r*(1+100/6371)`, `aHeight=1`, `p=r*(1+250/6371)+...`, `rr`. 
13. `uFieldAxis`, `m`, `b`, `normalize`, `fallback`, no `NaN`. 
14. **Golden vertices** `tolerance`. `p0`,`p1`. 
15. `vHeight`, `vVal`, `uIntensity`, `a`. 
16. `green`, `red`, `n2`, `mix`, `fade`, `smoothstep`, `vHeight=0`,`.12`,`.3`,`.88`,`1`, `vVal`, `uIntensity`. 
17. `uIntensity=0`, `1`, `3`, `-1`, `4`, `NaN`, `uIntensity`. 
18. **Blending** `GL_BLEND`, `SRC_ALPHA`, `ONE`, `GL_FUNC_ADD`, output `fragColor`. 
19. **Depth** `GL_DEPTH_TEST`, `glDepthMask(false)`, Earth occlusion; no `glDisable(GL_DEPTH_TEST)`. 
20. **Order** `Earth`, `Aurora`, `Slice`, `Volume`, `atmosphere`. 
21. **State restore** `blend`, `depth`, `cull`, `program`, `vao`, `vbo`, `array`, `viewport`. 
22. `glGetError()==GL_NO_ERROR`. `GL_OUT_OF_MEMORY`, `GL_INVALID_OPERATION`, `GL_INVALID_VALUE`, `GL_INVALID_ENUM`. 
23. `glGetAttribLocation != -1`, `glGetUniformLocation != -1`, `GL_COMPILE_STATUS`, `GL_LINK_STATUS`. 
24. **ES300 shader test** `#version 300 es`, `in`, `out`, `fragColor`, `precision`, no `attribute`, `varying`, `gl_FragColor`, `texture2D`. 
25. **VAO attribs** `aPos`, `aHeight`, `aVal`, stride16, offsets0/12/16. 
26. `render` `mvp`, `uFieldAxis`, `uIntensity`. 
27. `updateGrid`, `render`, `release`, no `render` `glDelete`. 
28. **Surface recreate** `release`, `init`, `updateGrid`, `draw`. 
29. **Threading** update called on GL thread, no `GLES` off thread, `queueEvent`, `AtomicReference`, `render-on-demand`, `requestRender`. 
30. **Data** `AuroraAdapter` test sparseâ†’dense, `OVATION`, `pAvg`, `MIN_P`, `lon normalization`, `lat`, `NaN`, `Cached`, `stale`, `Failed`, `empty`. 
31. **Snapshot** `render` receives immutable grid, `render` no mutate `values`. 
32. **No `PASS`** no emulator, no screenshot, no `GL render` reproducible `DONE`. 

DONE ARQUITECTO cannot be claimed; output file not created.