# F6a Ruta HF Android — verificación previa (2026-12-12)

**Resultado: NO VERIFICADO render; F6a implementado; `assembleDebug BUILD SUCCESSFUL`; sin PASS.** Verificación de solo lectura; no código; no emulador; no commits/pushes/merges. Único output de esta verificación: `whiteboard/hftrace_verify_20261212.md`. Worktree `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`, `feat/parity-desktop`. F5 `HEAD d905a7...` + F6a concurrent uncommitted; no tocar `HfTrace*`, `GlobeRenderer`, `Hud*`, F3/F4/F5, `hftrace_design`, `build_hf`, concurrentes. 

## CONFIRMADO

### Android F6a actual
- `core/HfTraceGeometry.kt`, pure `object HfTraceGeometry`. `buildTrace`, `greatCircleKm`, `arcPoint`, `hopLayout`, `hopCountForDistance`, `elevationForHop`, `hopKmAt`, `secantMuf`, `viability`, `emitSegment`. `Layout`. 
- `gl/HfTraceRenderer.kt`, `HfTraceRenderer`, `ShaderProgram`, VAO+VBO, `aPosition`,`aColor`, `uMvp`,`uOpacity`. `draw`, `finite`, `upload`, `release`. 
- `TraceParams`: `txLat`,`txLon`,`rxLat`,`rxLon`, `hVirtualKm`, `freqMHz`, `foF2MHz`, `hmF2Km`, `lufMHz`, `apexExag`. `Double`,`Float`. 
- **`GL_LINES`; pos3+color3; `FLOATS_PER_VERTEX=6`; stride24; color offset12;** `uMvp`,`uOpacity`. 
- **Renderer input `mvp`, not `viewProjection`.** `GlobeRenderer.drawHfTrace` `layer.draw(mvp,p,hfTraceOpacity);`. `mvp=viewProjection*model`. F6a route geographic lat/lon, rotates with globe, output `R_E`. Not solar `uRot`. 
- **Additive `GL_ONE`,`GL_ONE`; `DEPTH_TEST=ON`; `DEPTH_MASK=OFF`.** Restores `BLEND`,`DEPTH_TEST`,`DEPTH_MASK`,`VAO`,`PROGRAM`, **not arbitrary prior `BLEND_SRC`,`BLEND_DST`, blend equation, `CULL`, `ARRAY_BUFFER`, `ELEMENT_ARRAY_BUFFER`, `ACTIVE_TEXTURE`, per-unit, `VIEWPORT`, `SCISSOR`,FBO, `DEPTH_FUNC`, `CULL_FACE_MODE`, `FRONT`.** 
- `GlobeRenderer` F6a `hfTrace`, `hfTrace3dEnabled=false`, `hfTraceValid=false`, `tx`,`rx`, `hVirtualKm`,`freq`,`foF2`,`hm`,`luf`,`apex`; `hfTraceFreqMHz`, `hfTraceFreqMHz`. `hfTraceApexExag=1`, `hfTraceOpacity=1`. 
- `GlobeRenderer.setShowHfTrace`, `setHfTraceParams`, `disposeHfTraceLayer`; `drawHfTrace`. `setHfTraceParams(txLat,txLon,rxLat,rxLon,hVirtualKm,freqMHz,foF2MHz,hmF2Km,lufMHz,apexExag);`. 
- `setShow`, `setParams`. `requestFrame`. `dispose` releases VAO/VBO/program, `hfTraceValid=false`, **no `requestFrame`.** 
- `GlobeRenderer.onSurfaceCreated` `hfTrace?.release(); hfTrace=HfTraceRenderer().also{init()};`. 
- **Render order:** stars Earth Moon stations slice volume **F3** **F4** **F5** **F6a** atmosphere PostProcessChain. F3/F4/F5 renderer checks 
- **HUD** `HudStore.hfTrace3dEnabled=false`, `setHfTrace3dEnabled`, `isHfTrace3dEnabled`. `HudPanel.hfTrace3dEnabled`, `onHfTrace3dToggle`, `HfTraceSection`, label `"ruta HF"`, `Switch`. Only toggle; no source/stale/valid/simulated. 
- **Production** `GlobeScreen`, `GlobeSurfaceView`, `MainActivity`, `SpaceWeatherAdapter`, `IonosondeAdapter` F6a data wiring **not in current scan**. `GlobeRenderer` + HUD + renderer; no `setShowHfTrace`, `setHfTraceParams`, `onHfTrace3dToggle` in `GlobeScreen`; no F6a test `app/src/test`. 

### `HfTraceGeometry`
- `greatCircleKm(lat1,lon1,lat2,lon2)`. Degrees; output km; `EARTH_RADIUS_KM=6371`. Haversine `a`; output `2R asin(min(1,sqrt(a)));`. **Nonfinite inputs -> `0.0`. No `max(0,a);`, no output `isFinite`, no `a` check, no clamping `a` lower bound.** 
- `arcPoint`. Slerp; output `[lat,lon]`; `f=0` TX `f=1` RX. Nonfinite->`[0,0]`. Degenerate `omega`,`so` returns TX. `f` not clamped `[0,1]`. `dot`,`y`. 
- `hopLayout(distKm,hVirtualKm);`. `hV` clamp `[140,420]`, invalid `300`. **`nHops` int `1..6`, `nHops>=1`.** `nHops=1`. `n`, `best`, `nHops`, `hopKm`, `elev`. Invalid/`<=0` distance returns `Layout(1,0,88);`. 
- `hopCountForDistance`. `n=1..6`; target ~3000 km per hop; max4000; `err=abs(per-3000);`. `per >4000` skip. No separate `per <=0`. `nHops`, `hopKm=D/n`, `hopKm`. 
- `secantMuf`. `foF2`, `hopKm`, `hmF2`, `muf`. `m3000=1490/(hmF2+216);`; `mFactor=(m3000*(max(hopKm,200)/3000)^.24);`. `hmF2` clamp `[100,600];`, `hopKm` `[1,20000];`. `foF2`,`hop`,`hm`, output `muf=0`, no invented. 
- `muf` min per hop in desktop; F6a actual per-hop arrays supplied by renderer. `muf`, `luf`, `fot`. `viability` `freq < LUF`, `freq <=.85muf`, `freq <=muf`; `freq` `[.5,60]`, `luf` `[0,100]`, invalid/nonpositive `luf=0`. `freq`. 
- `buildTrace`. `hopFoF2`, `hopHmF2`, `FloatArray`. hV `[140,420]`; `freq`; `luf`; `apexExag` `[.1,20];`. `freq`. `hopFoF2[k]`,`hopHmF2[k]`; invalid/short/NaN/non-positive/missing per-hop data -> `muf=0` red, no invention. 
- **Renderer does NOT supply per-hop grids.** `hopFoF2[k]=params.foF2MHz.toFloat`, `hopHmF2[k]=params.hmF2Km.toFloat`, uniform `foF2`, `hm`, `luf`; no `foF2Grid`,`hmF2Grid`,`lufGrid`, `hopFoF2` real per-hop, `hopHmF2`, `esPoints`, `fallback`, `hopMuf`, `hopEs`. 
- `LEGS=14`. Per hop two legs sharing reflexion; **26 segments per hop** `2*(LEGS-1)`, **52 vertices per hop** `GL_LINES`. `maxSegments=n*(2*LEGS-2);`. Output per hop52; total `n*52`; output floats `n*52*6`. `n`, `o`. 
- **Renderer checks** `program`,`vao`, `geometry.size <6`, `geometry.size%6`, `count`, `count<2`, `finite`, `opacity`, `distKm`, `nHops`. **No `vertexBuffer`, `program` link check, attr `aPosition`,`aColor>=0`, uniform `uMvp`,`uOpacity!=-1`, `mvp` size/finite check, `count%2`, output `NaN`, output `Inf`, independent `isFinite`, `glBufferData` success, `glGetError`.** `geometry` `empty`; no `glDrawArrays(0)`, no `glBufferData(0)`. Because `HfTraceGeometry` KDoc promises no NaN/Inf output, renderer checks shape not contents. 
- `emitSegment`. Checks `lat`,`lon`,`alt` finite; converts `paLat`,`paLon`,`paR`,`pb*`; `ax`,`ay`,`az`,`bx`,`by`,`bz`,`dx`,`dy`,`dz`. Checks `dx²+dy²+dz² > 1e-12`, which rejects NaN but can pass Inf, but `buildTrace` safe generated inputs. **No explicit output `isFinite`.** 

### Renderer pitfalls
1. **State.** `DEPTH_TEST`, `DEPTH_MASK`, `BLEND`, `BLEND_SRC`,`BLEND_DST`, blend equation, `CULL`, `VAO`, `ARRAY_BUFFER`,`ELEMENT_ARRAY_BUFFER`, `PROGRAM`, active texture, per-unit textures, viewport,scissor,FBO, `DEPTH_FUNC`. Current F6a + F3/F4/F5 restoration is not full; don't rely on atmosphere to reset `blendFunc`. 
2. **Depth + magnetosphere + layers.** `DEPTH_TEST`,`DEPTH_MASK`. F4 `magnetosphere`, **F4 doesn't write depth**; F3/F5 don't; F4 can't contain F6a by depth; Earth can occlude. F6a before atmosphere; F3/F4/F5 order. 
3. **Scale.** `R_E=1`, `EARTH_RADIUS_KM=6371`; `D`,`hopKm`,`totalKm`,`distKm`,`hm`,`hmF2`,`hV`,`hVirtualKm`,`altitudeKm`. Convert `km/6371`, not raw km. `hm`, `foF2`, `muf`, `luf`, `fot`. 
4. **Matrix + frame.** `mvp`, `viewProjection`, `model`, `view`,`projection`, axial `-23.4°`, `frozenModel`. F6a uses `mvp`, F4/F5 `viewProjection`, atmosphere `viewProjection`. 
5. **VAO/VBO + shader.** `VAO`,`VBO`, `program`, `aPosition`,`aColor`, `uMvp`,`uOpacity`, `GL_FLOAT`,`GL_LINES`, stride24,offset12, `size*4`, `size%6`, `size>=6`, `count`, `count%2`, no `glDrawArrays(0);`, no `glBufferData(0);`, no invalid attr. 
6. **Empty + invalid + no stations + NaN.** `renderer`. 
7. **Source + finiteness + output.** 

### NaN + no stations + invalid + stale + source
- **No-station:** `stationsData==null`, `stations.isEmpty`, `IonosondeData`, `IonosondeStation`, renderer checks 
- **renderer checks** 
- renderer checks 
- renderer checks 
- renderer checks 
- renderer checks 

**Replace.**