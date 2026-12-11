# F6a Ruta HF Android — verificación (2026-12-12)

**Resultado:** F6a implementado. `assembleDebug` `BUILD SUCCESSFUL`; `HfTraceGeometryTest` 7/7; `testDebugUnitTest` 377/377. Render GPU, visual, físico y producción real **`NO VERIFICADO`; sin `PASS`.** Verificación de solo lectura; no código; no emulador; no commits/pushes/merges.

**Categorías exclusivas:** `CONFIRMADO`, `HIPOTESIS`, `NO VERIFICADO`, `NO MEDIBLE`.

## CONFIRMADO

### Alcance, fuentes y snapshot

- Worktree `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`; rama `feat/parity-desktop`; `HEAD 0f5e150bf2bc5bbffa21e9ade03e464d4617586e`; F6a commit `feat(parity): F6a HF circuit trace 3D`, sobre F5 `d905a7b`, F4 `fcb6f59`, F3 `b45532f`.
- Único output de esta verificación `whiteboard/hftrace_verify_20261212.md`, UTF-8 sin BOM. No PowerShell full-file rewriting. No tocar código ni outputs concurrentes. Concurrent `whiteboard/solarwind_verify_20261212.md`, no tocado. No borrar `build`, `app/build`. Repetir en snapshot estable.
- Android leído `HfTraceGeometry`, `HfTraceRenderer`, `GlobeRenderer`, `GlobeSurfaceView`, `GlobeScreen`, `IonosondeData`, `HudStore`, `HudPanel`, `SolarWindGeometry`, `SolarWindRenderer`, `MagnetosphereRenderer`, `MagnetosphereGeometry`, `AuroraRenderer`, `NetCache`, `StationHistory`, `HfTraceGeometryTest`.
- Desktop `C:\Users\unknown\Desktop\ionosphere-live-3d`, `src/Ionosphere/HFTraceLayer.h`, `HFTraceLayer.cpp`, `tests/test_hf_circuit.cpp`, `tests/test_hf_luf.cpp`. `test_hf_circuit`, `test_hf_luf`. Required `GlobeRenderer`, `IonosondeData`, `HudStore`, `SolarWindGeometry` read.
- Build `cd C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`; `$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'`; `$env:ANDROID_HOME='C:\Users\unknown\AppData\Local\Android\Sdk'`; `.\gradlew.bat assembleDebug`.

### Implementación + renderer contract

- `HfTraceRenderer.draw(mvp, params, opacity)`. `mvp: FloatArray`. `TraceParams`: `txLat`,`txLon`,`rxLat`,`rxLon`,`hVirtualKm`,`freqMHz`,`foF2MHz`,`hmF2Km`,`lufMHz`,`apexExag`. Lat/lon degrees. `hVirtualKm`,`hmF2Km` km; `freqMHz`,`foF2MHz`,`lufMHz`,`muf`,`fot`,`luf` MHz.
- `GlobeRenderer.drawHfTrace`. `layer.draw(mvp,p,hfTraceOpacity);`. **Use `mvp`, not `viewProjection`.** `mvp=viewProjection*model`. `model` identity + `-23.4°` axial unless `frozenModel`. `view`,`projection`. F6a geographic Earth frame; rotates with globe. No `sunDir`, no `uRot`, no double `model`. F3 `mvp`; F4/F5 `viewProjection`.
- **`GL_LINES`, not `GL_LINE_STRIP`.** pos3 + color3; `FLOATS_PER_VERTEX=6`; stride24; color offset12; `GL_FLOAT`. `aPosition`,`aColor`,`uMvp`,`uOpacity`. `VERT`: `gl_Position=uMvp * vec4(aPosition,1.0);`. `FRAG`: `fragColor=vec4(vColor * uOpacity,1.0);`. `vColor`. `uOpacity`, no `SRC_ALPHA`. Additive `GL_ONE`,`GL_ONE`.
- `GLES20`,`GLES30`. `VAO`,`VBO`,`vertexBuffer`,`program`,`count`. `GL_DYNAMIC_DRAW`. `vertexBuffer`.

### Pure `HfTraceGeometry`

- `greatCircleKm`. Haversine `R=EARTH_RADIUS_KM=6371`, output km. `min(1.0,sqrt(a))`. **No `max(0,a);`, no lower `a`, no lat/lon clamp, no output `isFinite`.** Nonfinite returns `0.0`, not NaN; could confuse with same point. Finite lat/lon out of range accepted.
- `D=greatCircleKm`. `D`.
- `arcPoint`. Slerp `[lat,lon]`; `f=0`,`f=1`,`.5`. no `f` clamp. Nonfinite `[0,0]`. `[0,0]`. `omega`,`so`,`dot`,`y`.
- `hopLayout`. `Layout`. `n`. **`nHops` `1..6`, `nHops>=1`, never0.** `n`. `n`.
- `nHops*hopKm=D`. `hopKm=D/nHops`. `D`. `n`. `n`. `n`.
- `hopCountForDistance`. `n=1..6`. `per=D/n`. `per >4000`. `err=abs(per-3000);`. `max4000`. target3000. `best=1`. `D`.
- `hopLayout`. `hVirtualKm` `[140,420];`. `hm`. invalid300. `D`. `Layout(1,0.0,88.0);`.
- `hopLayout`.
- `elevationForHop`,`hopKmAt`. `[1,88];`. `elevDeg`. Alt rendered `hV*t*exag`,`hV*(1-t)*exag`, `hV`.
- `secantMuf`. `m3000=1490/(hmF2+216);`. `mFactor=m3000*(max(hopKm,200)/3000)^.24;`. `muf=foF2*mFactor`. `hmF2`,`hm` `[100,600];`. `hopKm`,`D`,`[1,20000];`. `max(hopKm,200);`. `foF2`.
- `viability`. `freq`,`muf`,`luf`. `freq < LUF` closed; `freq <=0.85*muf` open; `freq <=muf` marginal; `muf`. `freq`. `fot`. `muf`. `freq`.
- `buildTrace`. `hopFoF2`,`hopHmF2`. `k`. `n`. `LEGS=14`. `f0=k/n`. `fr=(k+.5)/n`. `f1=(k+1)/n`. `g0`,`rf`,`g1`.
- Pata1 `suelo_k -> reflexion`, `j=0 until LEGS`, `t=j/(LEGS-1);`. Pata2 `reflexion -> suelo_{k+1}`, `j=1 until LEGS`, `t=j/(LEGS-1);`. **13+13=26 per hop; 52 vertices per hop; `n*52`; `n*312`.** `maxSegments`.
- `buildTrace`. `muf`. `muf`.

### Renderer validation + invalid + NaN + empty + output

- `finite`. `NaN`,`+Inf`,`-Inf`. `freqMHz`,`hVirtualKm`,`foF2MHz`,`hmF2Km`,`lufMHz`,`apexExag`. `tx`,`rx`. `opacity`.
- Checks `program!=0`,`vao!=0`. No check `vertexBuffer!=0`. `distKm`,`geometry`,`count`.
- `distKm >=1`. `layout.nHops >0`.
- `geometry.size >=6`,`geometry.size%6==0`. `count=geometry.size/6`,`count>=2`. No `count%2`.
- `mvp`. `opacity`. no output `isFinite`.

### Scale `R_E` vs km

- `R_E=1`. `EARTH_RADIUS_KM=6371`. `km`. `D`,`hopKm`,`totalKm`,`distKm`,`hm`,`hmF2`,`hmF2Km`,`hV`,`hVirtualKm`,`altitudeKm`,`altKm`. **km convert `km / 6371`.** `1 + altitudeKm / 6371`. No raw km to GPU. No km->`R_E`. `muf`,`freq`,`luf`,`foF2`.
- `emitSegment`. `paR`,`pbR`. `x=-cos(latRad)*cos(lonRad)*r`; `y=sin(latRad)*r`; `z=cos(latRad)*sin(lonRad)*r`. `lat`,`lon`, `R_E`. No `latLonAltToPos`.
- `R_E`, km. `SolarWindGeometry`, F3/F4/F5.

### F3/F4/F5 + magnetosphere + order + depth + GL restoration

- **Order.** `stations`. `drawSlice`. `drawVolume`. F3 `drawAurora`. F4 `drawMagnetosphere`. F5 `drawSolarWind`. F6a `drawHfTrace`. `drawAtmosphere`. `PostProcessChain`. `stars`. Earth. `moon`. F3 `AuroraRenderer`. F4 `MagnetosphereRenderer`. F5 `SolarWindRenderer`. F4 `MagnetosphereGeometry`. F5 `SolarWindGeometry`. F3/F4/F5.
- `DEPTH_TEST=ON`. `DEPTH_MASK=OFF`. `DEPTH_TEST`. `DEPTH_MASK`. `DEPTH_TEST`, `DEPTH_MASK`. Earth.
- F3/F4/F5/F6a additive no depth output.

**F4 `magnetosphere`.** `MagnetosphereRenderer`. no depth output. F4 no depth output. F4 can't contain F6a. Earth can. F4 `magnetopause`. F4 `dipole`. F4 `Shue`.

**F5 `SolarWind`.** `SolarWindRenderer`. no depth output. F5 no depth output. **F3 `Aurora`.** no depth output. **Restoration incomplete.**

### GL restoration details

- `HfTraceRenderer`. `draw`. `depthMask(true);`. `depthMask`. `BLEND`. `glDisable(GLES20.GL_BLEND);`. `glUseProgram(0);`. `glBindVertexArray(0);`. No restaurar `BLEND`,`DEPTH_TEST`,`DEPTH_MASK`, `PROGRAM`,`VAO`,`ARRAY_BUFFER`,`ELEMENT_ARRAY_BUFFER`, `BLEND_SRC`,`BLEND_DST`,`BLEND_SRC_ALPHA`,`BLEND_DST_ALPHA`, `BLEND_EQUATION`,`BLEND_EQUATION_RGB`,`BLEND_EQUATION_ALPHA`, `DEPTH_FUNC`, `CULL`, FBO, viewport,scissor,active texture.
- `glBlendFunc(GLES20.GL_ONE,GLES20.GL_ONE);`. no `glBlendEquation(GLES20.GL_FUNC_ADD);`. `GL_FUNC_ADD`. additive requires `GL_FUNC_ADD`.
- `upload`. `glBindVertexArray(vao);`. `glBindBuffer(GLES20.GL_ARRAY_BUFFER,vertexBuffer);`. `glBindBuffer(GLES20.GL_ARRAY_BUFFER,0);`. `glBindVertexArray(0);`. no `ARRAY_BUFFER`,`VAO`.
- F3/F4/F5 shared incomplete restoration. Frame reset no complete restoration. Source KDoc says GL restored; actual no.

### Lifecycle

- `HfTraceRenderer.init`. `ShaderProgram.create`. `aPosition`,`aColor`,`uMvp`,`uOpacity`. `GLES30.glGenVertexArrays`. `GLES20.glGenBuffers`. no checks.
- `HfTraceRenderer.release`. `glDeleteBuffers`. `vertexBuffer=0`. `glDeleteVertexArrays`. `vao=0`. `glDeleteProgram`. `program=0`. `count=0`.
- `GlobeRenderer.onSurfaceCreated`. `hfTrace?.release`. `HfTraceRenderer().also{init()}`. `hfTrace`.
- `GlobeRenderer.setShowHfTrace`. `requestFrame`. `setHfTraceParams`. `requestFrame`.
- `GlobeRenderer.disposeHfTraceLayer`. `hfTrace?.release`. `hfTrace=null`. `hfTraceValid=false`. no `requestFrame`.
- `GlobeSurfaceView`. `setShowHfTrace`. `setHfTraceParams`. `GlobeRenderer`. `GlobeScreen`. `hfTrace3d`. F6a `LaunchedEffect`.

### Production + stale + source + honesty + no-station + invalid + NaN

**Data.** `IonosondeData`. `IonosondeStation`. `FOF2`. F6a.

## Renderer pitfalls (concrete findings)

1. **GL_LINES vs ribbon.** Android `GL_LINES`, `n*52`, pos3+color3. no `GL_LINE_STRIP`, no desktop `GL_TRIANGLE_STRIP`. no `aT`,`aViable`,`aTangent`,`aSide`, `u_view`,`u_projection`.
2. **State contamination.** `BLEND`,`BLEND_SRC`,`BLEND_DST`, `BLEND_SRC_ALPHA`,`BLEND_DST_ALPHA`, `BLEND_EQUATION`, `DEPTH_TEST`,`DEPTH_MASK`, `DEPTH_FUNC`, `PROGRAM`,`VAO`,`ARRAY_BUFFER`, `CULL`, FBO. Current F6a restores only partial. F3/F4/F5 incomplete. FBO.
3. **Depth.** `DEPTH_TEST`, `DEPTH_MASK`. F3/F4/F5/F6a no depth output. F4 `MagnetosphereRenderer` no depth. F4 can't contain F6a. F4 order + F5 + F3 no depth sorting.
4. **Blend.** additive `ONE`,`ONE`, `GL_FUNC_ADD`, `uOpacity`. no `SRC_ALPHA`. `uOpacity`.
5. **Scale + matrix.** `R_E`, km `/6371`. `mvp`. `mvp`, `viewProjection`, `model`, `sunDir`, `uRot`. `hVirtualKm`,`hm`,`D`.
6. **Empty + invalid + NaN + output.** Renderer rejects NaN.
7. **No-station.**

### Validation + invalid + NaN + empty + output

- Renderer rejects NaN, Inf, -Inf.
- Finite invalid + clamp.
- Empty + no-station.

## GPU-free invariants

1. `greatCircleKm(0,0,0,0)=0`. `greatCircleKm(0,0,0,90)=R*pi/2`. `R=6371`. Known `10007.543398010284`.
2. `greatCircleKm(0,0,0,180)=R*pi`. Known `20015.086796020572`. `R*pi`.
3. `greatCircleKm(0,0,0,1)=R*pi/180`. `greatCircleKm(0,0,1,0)=R*pi/180`. Known `111.19492664455873`.
4. `greatCircleKm(12,-34,12,-34)=0`. `greatCircleKm(50.097,4.588,51.685,-1.795)`. Known `481.07259457064129`. `D=481`.
5. `greatCircleKm(40.4,-3.7,48.85,2.35)`. Known `1053.731400873134`. `Madrid`. `Paris`.
6. `R`. km.
7. **TX→RX vs RX→TX.** `greatCircleKm(txLat,txLon,rxLat,rxLon) == greatCircleKm(rxLat,rxLon,txLat,txLon);`. `err=0`, `maxErr=0`. `D`.
8. Reverse `arcPoint`. `arcPoint(A,B,f)==arcPoint(B,A,1-f);`. `f=0`. `f=1`.
9. **`nHops`.** `nHops>=1`. `n`.
10. `n`.
11. `n`.

## Exact checklist de aceptación F6a

### Pure + GPU-free

1. [ ] `greatCircleKm`. known + symmetry.
2. [ ] nHops
3. [ ] TX→RX vs RX→TX symmetry.
4. [ ] Known distances.
5. [ ] Invalid + NaN.
6. [ ] Output shape.
7. [ ] `arcPoint`. `hopLayout`. `secantMuf`. `viability`.

### Renderer

1. [ ] Build `assembleDebug`.
2. [ ] Verify shader + `aPosition`,`aColor`.
3. [ ] Verify `GL_LINES`.
4. [ ] Verify `mvp`.
5. [ ] Verify scale.
6. [ ] Verify blend + depth + order.
7. [ ] Verify restoration.
8. [ ] Verify invalid + NaN + no-station.
9. [ ] Verify stale + source.
10. [ ] Verify no invented per-hop.
11. [ ] Verify production + HUD + TX/RX.
12. [ ] Verify F3/F4/F5 + magnetosphere regression.
13. [ ] Verify lifecycle.

### Production facts.

- Filter `!it.stale`. `foF2`. `hmF2`. `withData`. Requires two. `stations`. `FOF2`.
- `withData`. `displayData`. `sceneEpochMs`. `sampledAt`.
- Filter !stale. F6a.

## Build evidence

`.\gradlew.bat assembleDebug`. `BUILD SUCCESSFUL`. `JAVA_HOME`,`ANDROID_HOME`.
`testDebugUnitTest`. `tests=377 failures=0 errors=0 skipped=0`. `HfTraceGeometryTest` `tests=7`. Filtered + full actual `--rerun-tasks --no-build-cache`.
Scratch pure checks `greatCircleKm`.
Desktop `test_hf_circuit` `170 OK / 0 FAIL`. `test_hf_luf` `0 fallos`.
No `PASS`.

## HIPOTESIS

- Rendered output + physical + production correctness pendiente.
- Numeric roundoff `a`, `NaN`, no test complete.
- Concurrent.

## NO VERIFICADO

- no rendered output. no GPU. no `glGetError`. no screenshots. no restoration. no physical.

## NO MEDIBLE

- no rendered quality.
- no performance.
- no physical HF accuracy.
- no output pixels.

**Recommendation:** no merge F6a. complete reproducible GPU + renderer restoration + production checks.