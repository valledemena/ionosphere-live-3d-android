# Revisión GL de las capas de la paridad Android (2026-12-12)

Revisor: OpenCode (GLM 5.3 FLASH) · Read-only (sin cambios). Worktree `android-parity-wt`,
rama `feat/parity-desktop`. Commit revisado: `e17bb93` (+ `0d387c3` F7c-1/F7c-2).
Severidad: P0 = crash/datos corruptos, P1 = bug visual real, P2 = contaminación de estado / robustez,
P3 = mejora/limpieza.

Resumen: P0=0 · P1=2 · P2=4 · P3=4. Build `assembleDebug` OK; los hallazgos son de lectura.

---

## P1 — Bugs visuales reales

### P1-1. La Luna transforma por el modelo DOS VECES (doble `model`)
- Fichero: `gl/MoonRenderer.kt`
- Líneas: `75` (mvp = viewProjection*model), `78` (uMvp = mvp), `79` (uModel = model), `170` (`gl_Position = uMvp * uModel * aPos`).
- Evidencia: `draw(viewProjection,...)` calcula `mvp = viewProjection * model`, lo pasa a `uMvp` Y además pasa `uModel = model`; el vertex shader hace `uMvp * uModel * aPos = (viewProjection*model) * model * aPos = viewProjection * model² * aPos`. El `model` incluye `translate(ORBIT=60) * scale(RADIUS)`, así que la Luna orbita a ~2× (120 R_E) y su superficie queda al cuadrado del radio declarado.
- Fix: o bien `uMvp` debe ser `viewProjection` (sin el `model`), o quitar `uModel` del shader y pasar `uMvp = mvp`. (Mismo patrón que las otras capas que reciben el mvp ya fusionado.)

### P1-2. Fuga de recursos GL al desmontar la superficie (layers F3-F6c sin release)
- Fichero: `gl/GlobeSurfaceView.kt`
- Líneas: `331-342` (`onDetachedFromWindow` solo llama `disposeSliceLayer()` y `disposeVolumeLayer()`).
- Evidencia: los métodos `disposeAuroraLayer/disposeMagnetosphereLayer/disposeSolarWindLayer/disposeHfTraceLayer/disposeSatellitesLayer/disposeWsprArcsLayer` existen en `GlobeRenderer.kt` (l. 1157/1187/1217/1266/1296/1326) pero NUNCA se llaman desde el detach; tampoco `StarfieldRenderer/MoonRenderer/StationPointsRenderer` tienen release en el ciclo de vida real. Si el contexto EGL se recrea, `onSurfaceCreated` hace `release()` previo y está bien; pero en un `onDetachedFromWindow` real esos programas/VBO/VAO quedan sin liberar (depende del GC del contexto para liberarlos).
- Fix: llamar a los 6 `disposeXLayer()` (+ release de starfield/moon/stationPoints) dentro del `queueEvent` de `onDetachedFromWindow` (guardando con `?.` e idempotencia).

---

## P2 — Contaminación de estado GL / robustez

### P2-1. Starfield no restaura el estado que toca
- Fichero: `gl/StarfieldRenderer.kt`
- Líneas: `91-100`.
- Evidencia: en `draw` hace `glUseProgram(program)`, `glBlendFunc(SRC_ALPHA, ONE)`, `glDepthMask(false)`, `glDisable(DEPTH_TEST)` y al final `glEnable(DEPTH_TEST)` + `glDepthMask(true)` + `glDisable(BLEND)`. NO guarda ni restaura el `glBlendFunc` previo (deja SRC_ALPHA/ONE), NO restaura el `CURRENT_PROGRAM` (no hace `glUseProgram(0)` ni el previo), y **re-habilita `DEPTH_TEST` incondicionalmente** aunque el estado previo lo tuviera deshabilitado (el host lo compensa porque el globo después lo habilita, pero es contaminación). Se dibuja antes del globo.
- Fix: adoptar el patrón `captureState/restoreState` de las capas F3-F6c (guardar DEPTH_TEST, BLEND, blend func, depth mask, CURRENT_PROGRAM, VAO, ARRAY_BUFFER).

### P2-2. PostProcessChain.render no restaura el estado que documenta
- Fichero: `gl/PostProcessChain.kt`
- Líneas: `214-215` (`glDisable(DEPTH_TEST)` / `glDisable(BLEND)`), doc l. 21-22 dice "se restaura en [render]".
- Evidencia: `render` desactiva `DEPTH_TEST` y `BLEND` al inicio y no los restaura (depende de que el host `GlobeRenderer.onDrawFrame` los re-habilite después en l. 593-595). También deja el quad VAO y la textura/unit activos hasta que el host los sobreescribe; el doc del método es incorrecto.
- Fix: guardar DEPTH_TEST/BLEND/CURRENT_PROGRAM/VAO/VIEWPORT al entrar y restaurarlos en el `finally` de `render`, igual que el patrón de las capas.

### P2-3. Grade: fuerza de CA y grano excesiva / no normalizada
- Fichero: `gl/GradePass.kt`
- Líneas: `54` (`vec2 off = d * uCa;` con `d = uv-0.5`, hasta ~0.7 uv en esquinas), `51` (`grain = grainOffset*uGrain` con grainOffset ∈ [-0.5,0.5]).
- Evidencia: con `ca=1.0` el offset cromático llega a ~0.7 de la mitad del ancho (R y B separados de forma descomunal en las esquinas); con `grain=1.0` el grano es ±50 % de brillo. Equivale a `PostGrade.caOffset/grainOffset` crudos, pero los rangos de los sliders 0..1 hacen el efecto extremo; el usuario no puede usar un valor razonable sin una magnitud muy pequeña.
- Fix: normalizar las magnitudes (p.ej. CA ×0.004 como rango útil, grano ×0.1) o documentar que los sliders deben ir a ~0.01-0.05; mantener la neutralidad en 0.

### P2-4. ShaderProgram.create lanza y los renderers no lo protegen
- Fichero: `gl/ShaderProgram.kt:50` y renderers (`AuroraRenderer.kt:51`, `MagnetosphereRenderer.kt:51`, `SolarWindRenderer.kt:51`, `HfTraceRenderer.kt`, `SatellitesRenderer.kt:46`, `StarfieldRenderer.kt:41`, `MoonRenderer.kt:46`).
- Evidencia: si ningún header compila/enlaza, `ShaderProgram.create` hace `throw IllegalStateException`. En los renderers la llamada está en `init()` sin `try/catch` (solo `PostProcessChain.init` lo envuelve). Un fallo de compilación en un driver rompe `onSurfaceCreated` completo.
- Fix: capturar el fallo por capa (degradar a "no dibuja" con `Log.e`) o devolver 0 en vez de lanzar y que cada renderer lo trate como capa no disponible.

---

## P3 — Mejoras / limpieza

### P3-1. Grade siempre reserva el FBO/textura de resolución completa
- Fichero: `gl/PostProcessChain.kt:163-165,167`.
- Evidencia: `gradeFbo/gradeTex` se asignan a resolución completa siempre, aunque `gradeEnabled=false` (el pase no se usa → desperdicio de memoria, ~4-8 bytes×W×H). 
- Fix: crear el target de grade solo cuando se activa (`setGradeEnabled`) o usar un target compartido.

### P3-2. `glGetUniformLocation` por frame en los pases de bloom
- Fichero: `gl/PostProcessChain.kt:223,232,242`.
- Evidencia: se resuelve `uScene`/`uDirection` por frame vía `glGetUniformLocation` en threshold/horizontal/vertical; el resto usa uniforms cacheados. Micro-ineficiencia, no bug.
- Fix: cachear esos locations en `init()`.

### P3-3. `glEnableVertexAttribArray(location)` sin guardar el `-1`
- Fichero: `AuroraRenderer.kt:212`, `MagnetosphereRenderer.kt:220`, `SolarWindRenderer.kt`, `SatellitesRenderer.kt:149`, etc.
- Evidencia: si un atributo se considera no usado (optimización del driver) el location puede ser -1 y `glEnableVertexAttribArray(-1)` es un no-op; hoy los atributos sí se usan, así que no rompe, pero es frágil.
- Fix: guardar `if (loc >= 0)` antes de `glEnableVertexAttribArray`/`glVertexAttribPointer`.

### P3-4. Consistencia de marco solar vs modelo de la Tierra (observación de paridad)
- Fichero: `gl/GlobeRenderer.kt:447-465, 489, 683-717` (magnetosfera/solarWind dibujan con `viewProjection`, y su `u_rot` se construye desde `sunDir` que ya incluye el `model` -23.4°). 
- Evidencia: es autoconsistente (ambos al mismo marco), pero es una decisión declarada que conviene verificar visualmente en el emulador; no es un bug confirmado.

---

## Notas / no-hallazgo

- Aurora/Magnetosphere/SolarWind/HfTrace/WsprArcs/Satellites siguen correctamente el patrón endurecido `captureState/restoreState` (DEPTH_TEST, BLEND, blend func RGB+alpha, blend eq RGB+alpha, depth mask, CURRENT_PROGRAM, VAO, ARRAY_BUFFER, con `GL_FUNC_ADD` explícito y validación `count` par/≥2 para `GL_LINES`).
- `GL_LINES` par y `GL_POINTS` ≥1: validación correcta en todos los layers.
- `glBufferData`/mejor: `GL_DYNAMIC_DRAW` correcto para los VBO rellenos por frame.
- No se detectaron `glDelete` dobles en `release()` de ninguna capa (todos guardan `!= 0` antes de borrar y resetean a 0).