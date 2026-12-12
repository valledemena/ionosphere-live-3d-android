# F7 Post-proceso Android — verificación previa (2026-12-12)

**Cadena de post-proceso existente (bloom→ACES→god-rays) verificada por lectura; pase grade F7 concurrente sin compilar; `assembleDebug BUILD FAILED` en este snapshot; sin `PASS`.** Verificación de solo lectura; no código; no emulador; no commits/pushes/merges.

Categorías exclusivas: `CONFIRMADO`, `HIPOTESIS`, `NO VERIFICADO`, `NO MEDIBLE`. Ninguna equivale a `PASS`.

## Alcance y snapshot

- Worktree `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`; rama `feat/parity-desktop`; `HEAD 12b6ea2` (F6c WSPR), sobre F6b `540da01`, endurecimiento GL `435a22c`, F6a/F5/F4/F3.
- Único output de esta verificación: `whiteboard/postfx_verify_20261212.md`, UTF-8 sin BOM. No PowerShell para reescribir ficheros completos. No tocar código ni outputs concurrentes.
- **Concurrente en curso (no de esta verificación):** aterrizando F7 sin commitear — `gl/GradePass.kt` (nuevo), `core/PostGrade.kt` (nuevo, espejo CPU puro) y `gl/PostProcessChain.kt` modificado (+72 líneas: pase grade tras tone-map, `gradeEnabled=false` por defecto, FBO/textura propios, `ready` exige también `gradeFbo`). El build falla en ese corte (§Build). Repetir en snapshot estable.
- Android leído: `gl/PostProcessChain.kt`, `gl/OffscreenSurface.kt`, `render/{BloomPass,ToneMapPass,GodRaysPass}.kt`, `gl/GradePass.kt` y `core/PostGrade.kt` concurrentes (lectura), cableado en `gl/GlobeRenderer.kt` (`onSurfaceChanged`, `onDrawFrame`, `updateSunGate`, `uploadBitmap`) y `gl/GlobeSurfaceView.kt` (config EGL).
- Desktop en `C:\Users\unknown\Desktop\ionosphere-live-3d`: `shaders/composite.frag`, `src/AppRender.cpp` (pases 1–3: escena→resolve→bloom→overlays→re-resolve→composite→god-rays).

## CONFIRMADO

### Cadena actual Android (pre-F7 y F7 concurrente)

- **Entrada HDR:** `OffscreenSurface` crea FBO MSAA (color `RGBA16F` si hay extensión `EXT_color_buffer_float|half_float`, si no `RGBA8`; depth `DEPTH24_STENCIL8`, muestras = `targetSamples(max,4)` con clamp puro testeable) y resuelve por blit lineal al single-sample `resolveColor`. `glCheckFramebufferStatus` en ambos; incompleto → `ready/resolved=false` y el host dibuja directo al framebuffer por defecto.
- **Cadena `PostProcessChain.render`:** (1) umbral bloom sobre la escena resuelta → `bloomFboA` a mitad de resolución (`width/2` entero, mín. 1); (2) blur horizontal A→B; (3) blur vertical B→A; (4) tone: `(scene + bloom·bloomStrength)·exposure(1,12)` → ACES fitted → sRGB exacto → `ldrFbo` a resolución completa; (5) concurrente F7: grade opcional (vigneta/grano/CA) sobre ese LDR → `gradeFbo`; (6) god-rays post-ACES a pantalla leyendo grade/LDR, o blit NEAREST del LDR/grade si no hay god-rays. El host restaura viewport tras la cadena y re-habilita depth test al salir del frame.
- **Bloom:** umbral con soft-knee cuadrática (`THRESHOLD=0,72`, `KNEE=0,5`), gaussiana separable 9 taps (pesos `0,227027/0,316216/0,070270`, offsets `1,3846/3,2308 × RADIUS(0,5) × texel`), `STRENGTH=0,55`. Si `bloomEnabled=false`, el host pone `bloomStrength=0` pero las pases de umbral/H/V **siguen ejecutándose** cada frame (trabajo inútil, salida inocua).
- **Tone:** ACES fitted (matrices `m1/m2`, `x·=1/0,6` interno) evaluado **dos veces**: shader `highp` y espejo Kotlin puro `ToneMapPass.toneCurve` con los mismos literales (incluida exposición 1,12). Codificación sRGB exacta por tramos (`≤0,0031308 → ·12,92`; si no `pow(c,0,41666)·1,055-0,055`). Alfa de salida forzado a 1.
- **God-rays:** 12 taps radiales desde `uSunScreen`, `DECAY=0,9`, `MAX_RADIUS=0,45`, `GAIN=0,12`, luminosidad Rec.709 sobre la imagen **ya tone-mapped**; gate CPU `sunContributes(w>0, NDC∈[-1,15,1,15]²)` más `facingCamera` en el host. Sin test de oclusión Tierra↔Sol (el desktop sí tiene `rayHitsEarth`/`gateSkip`).
- **Grade concurrente (F7):** shader `highp` con vigneta radial `smoothstep(0,4,0,9)` sin corrección de aspecto, grano hash por UV+tiempo (`×0,12·amount`) y CA radial normalizada (`±0,004·amount`); espejo CPU en el mismo fichero que **no** reproduce el muestreo vecino de la CA (aproxima con el valor local). En paralelo, `core/PostGrade.kt` porta las fórmulas del `composite.frag` desktop (vigneta con aspecto declarado 1, grano con resolución 1, CA `(uv-0,5)·amount`): **los dos espejos no coinciden entre sí** en bordes de vignette, hash de grano ni magnitud de CA. Hay que elegir una fuente única canonizada y testearla contra el shader elegido.

### Desktop de referencia

- `composite.frag`: suma `scene + bloom·strength` en lineal, **después** ACES Narkowicz (`a=2,51…`) con exposición, y gamma `pow(col,1/2,2)` **local** solo si `u_toneMap`. Comentario M1 explícito: nada de `GL_FRAMEBUFFER_SRGB` global, porque pases posteriores e ImGui asumen sRGB y se romperían. Sin tonemap, el bypass escribe lineal exacto.
- Grade desktop (DW.25/DW.27/DW.43 en el mismo shader): va **tras** el pow sRGB, en LDR, con vignette de aspecto corregido (`smoothstep(0,35,0,85)`), grano por `uv*resolution+time`, CA radial sin normalizar, LUT 3D identidad-exacta `c→(c·31+0,5)/32` y DOF radial aproximado (todos OFF por defecto).
- Orden `AppRender.cpp`: escena→resolve→bloom (H umbraliza, V passthrough, cadena mip opcional)→overlays en `sceneFBO` post-bloom→re-resolve→composite→god-rays post-ACES a pantalla (con `projectSun` + `rayHitsEarth`)→temporal opcional.

## (1) Trampas

### Doble gamma y espacios de color

1. **Un solo encode sRGB, y debe seguir siéndolo.** Android actual: texturas día/noche/Luna suben como `GL_SRGB8_ALPHA8` (decodifica el hardware al muestrear) y el único encode es el `pow` por tramos del pase tone. El framebuffer por defecto se pide como RGBA8 llano (`setEGLConfigChooser(8,8,8,0,16,0)`, sin flag sRGB), así que hoy no hay doble conversión. Riesgos si se toca: pedir config sRGB/EC/EXT_sRGB, marcar la textura LDR como `SRGB8_ALPHA8`, o dejar que el blit final valide como sRGB → doble gamma (lavado). Tampoco al revés: si alguna textura de escena volviera a `GL_RGBA` a secas, su contenido sRGB se trataría como lineal (oscuro/incorrecto) sin crash.
2. **La textura placeholder generada** (`uploadTexture`, `GL_RGBA` llano) no sigue la vía sRGB de los assets: si algún día sustituye a la Tierra en mediciones, su codificación debe declararse o las capturas no serán comparables.
3. **Curvas distintas desktop↔Android:** desktop usa Narkowicz + `pow(1/2,2)`; Android usa ACES fitted + sRGB exacto (pin web). A igual exposición no dan el mismo píxel (p.ej. lineal 0,5: exacto sRGB 0,7354 frente a pow-2,2 0,7297 solo en el encode; con ACES la divergencia es mayor, §2). «Paridad con desktop» en color final es falsa por construcción: la referencia numérica Android es su espejo `toneCurve`, no el composite desktop.
4. **Exposición doble aparente:** el shader multiplica `uExposure=1,12` y dentro de `acesFilmic` vuelve a escalar `x·=1/0,6` (escala de entrada propia del ajuste ACES, no otra exposición). Quien «corrija» una de las dos romperá el espejo Kotlin. El literal `ACES_OUTPUT_EXPOSURE` del shader está muerto (no se usa); no fiarse de él.
5. **Grade/god-rays en LDR:** suman luz en espacio ya codificado (correcto por paridad con desktop, que también trabaja post-pow), pero el resultado puede exceder 1: en el FBO LDR half-float se guarda >1 y el blit al RGBA8 por defecto lo recorta; en RGBA8 se recorta antes. Y el `clamp(0,1)` final del grade concurrente recorta cualquier exceso **antes** de god-rays si el orden es tone→grade→god-rays: el orden relativo grade/god-rays cambia el brillo del halo y debe declararse (desktop: grade dentro del composite, god-rays después; el corte concurrente hace lo mismo).

### Orden bloom→ACES

6. El umbral (`0,72`) debe extraerse de la escena **lineal HDR previa a ACES** (Android correcto). Si la escena de entrada es RGBA8 (sin half-float), el umbral actúa sobre valores ya recortados a 1 y cuantizados a 8 bits: el bloom pierde los >1 reales y aparecen bandas. Es el modo degradado, no paridad (§precision).
7. La suma bloom va **antes** de la curva ACES (`(scene+bloom·k)·exposure`); sumar bloom tras ACES quemaría a blanco sin comprimir. Mantener ese orden si se toca la cadena.
8. Con `bloomEnabled=false` se sigue pagando umbral+H+V a mitad de resolución cada frame para multiplicar por 0: coste puro. Si se optimiza a skip, el resultado debe seguir siendo idéntico con `bloomStrength=0`.
9. Desktop aplica la intensity en la pasada V y umbraliza solo en H; Android umbraliza en su pase propio y la intensidad en tone. Equivalente en concepto, no en números (soft-knee cuadrática vs smoothstep desktop): no comparar píxel a píxel entre plataformas.

### Resize de FBOs

10. **No hay `resize()`**: el mecanismo es recrear en `onSurfaceChanged` (`release()` + `init()` de `OffscreenSurface` y `PostProcessChain` con el nuevo tamaño). Correcto pero caro: recompila 5–6 programas y reasigna todos los targets en cada rotación/cambio de tamaño (jank en el hilo GL). Cualquier F7 que añada el grade FBO debe incluírlo en ese ciclo de vida (`ready` ya lo exige en el corte).
11. Tamaños borde: `width/2` entero con mínimo 1 (impares: el bloom queda 1 px más estrecho que la mitad exacta; muestreo por UV, inocuo). `width|height=0` en la primera llamada: el host protege el aspecto (`height==0→1`), los FBOs salen incompletos y se cae al camino directo sin post (degradado silencioso salvo log).
12. Fugas si un `init()` falla a medias: `makeTarget` borra textura+FBO y devuelve `(0,0)`; `release()` del `OffscreenSurface` borra todo lo creado. Verificar que ningún camino de error deja `ready=true` con un target a cero (el corte F7 encadena `ready = … && gradeFbo != 0`, bien).
13. El viewport de cada pase se fija a mano (bloom a mitad, tone/grade/god-rays a completa) y el host lo restaura al terminar (`glViewport(0,0,surfaceWidth,surfaceHeight)`). Si la cadena se reutiliza sin ese host, el viewport queda donde lo dejó el último pase.

### Precisión half-float y fallbacks

14. **Half-float es opcional y se decide por string de extensiones** en dos sitios (`OffscreenSurface` y el `halfFloat` que recibe `PostProcessChain`): deben coincidir siempre; si discrepan, la escena resuelta y los targets bloom/LDR tienen formatos distintos y el blit entre ellos convierte (con recorte) sin avisar. Hoy ambos consultan el mismo predicado, pero es un invariante a testear, no a asumir.
15. Extensión presente ≠ formato renderable en todos los drivers: `glCheckFramebufferStatus` es la red de seguridad y existe en ambos; si falla, el host cae a blit directo **sin tone-map ni encode sRGB** (la escena va lineal tal cual al RGBA8 por defecto): cambio de look drástico y solo visible en logs. Debe ser detectable en QC (log/flag), no silencioso.
16. `RGBA16F` tiene 10 bits de mantisa: suficiente para HDR, pero el grade/god-rays sobre LDR guardado en half-float (cuando `halfFloat=true`, el target LDR también es `RGBA16F`) desperdicia precisión justo donde el grano de F7 necesita LSB finos (grano ±0,06 sobre valores ~0,5: en half-float el paso a 0,5 es ~0,0005, aceptable; en RGBA8 es 1/255≈0,0039, el grano se cuantiza a peldaños). Declarar qué formato lleva cada target en cada modo.
17. `precision highp float` en todos los fragmentos de la cadena (bien); el clear quad de medición usa `mediump` (solo escribe negro, inocuo). En GPUs móviles sin highp rápido, el tone ACES fitted es el pase caro: sin medición en esta tarea (NO MEDIBLE).
18. `resolveColor` usa blit `GL_LINEAR` entre MSAA y resolve del mismo tamaño (debería ser inocuo), pero el comentario del host documenta un bug real ya visto: `glClear` sobre MSAA RGBA16F en SwiftShader solo limpia 1 de 4 muestras; por eso existe `clearColorByQuad`. Cualquier F7 que toque el clear debe mantener esa defensa o verificar el driver.

### Estado GL residual de la cadena

19. `PostProcessChain.render` **no** captura/restaura estado al estilo `435a22c`: deshabilita depth test y blend al entrar, deja `PROGRAM=0`, VAO desbindado, FBO por defecto y la textura activa en la unidad que toque; delega en el host (`GlobeRenderer` repone depth test/mask/blend y viewport). Reutilizar la cadena fuera de ese host sin adaptar deja el GL en estado distinto. Además pide `glGetUniformLocation(uScene/uDirection)` en cada pase y frame habiendo locations cacheadas parciales: no es corrección, es coste y riesgo de typos silenciosos (`-1` no se chequea en ningún pase).
20. Ping-pong correcto y sin feedback loops en la lectura: umbral lee la resuelta y escribe A; H lee A→B; V lee B→A; tone lee resuelta (u0) + A (u1) → LDR; grade lee LDR → gradeFBO; god-rays lee grade/LDR → pantalla. Cualquier reordenación F7 debe mantener targets distintos de fuentes en cada pase.

## (2) Invariantes sin GPU (calculados replicando `ToneMapPass.toneCurve`)

Valores grises `toneCurve(v,v,v)` con exposición 1,12 (salida ya sRGB):

| entrada lineal | salida |
|---:|---:|
| 0 | 0 |
| 0,001 | 0 (aplastado a negro) |
| 0,0031308 | 0,004685 |
| 0,01 | 0,037565 |
| 0,18 | 0,531907 |
| 0,5 | 0,795563 |
| 1,0 | 0,900831 |
| 4,0 | 0,981845 |
| 18 y 100 | 1,0 (saturado por clamp) |

1. **Identidad con parámetros neutros — no existe en tone:** no hay exposición que haga ACES fitted identidad para todo `v` (pendiente en 0 distinta de 1). Lo más cercano y exigible: (a) `bloomStrength=0` ⇒ la salida del tone depende solo de la escena; (b) `tone(0)=0`; (c) el **bypass real** de la cadena es `chain==null` (blit sin tone-map), que tampoco codifica sRGB: son dos caminos de referencia distintos, no intercambiables en QC. En desktop sí hay bypass exacto con `u_toneMap=false` (escribe lineal): Android no tiene equivalente dentro de la cadena.
2. **Identidad del grade F7 (concurrente):** con `vignette=grain=ca=0`, `PostGrade.vignetteFactor=1`, `grainOffset·0=0`, `caOffset=0` y el shader muestrea `uv` tal cual: salida = entrada **recortada a [0,1]** por el `clamp` final. Identidad exacta solo si la entrada LDR ya está en [0,1] (tras tone lo está, salvo el exceso que god-rays añade después; si el grade va antes de god-rays, inocuo).
3. **Monotonía y saturación del tone:** barrido gris `v∈[0,20]` monótono no decreciente; asíntota ≤1 por clamp tras ACES; finitud en todo el barrido no negativo.
4. **Negativos: fallo confirmado por replicación.** `tone(-0,5)` devuelve **1,0 (blanco)** en el espejo: la racional de ACES con `v` negativo da `f` positivo grande y el clamp manda a 1. Hoy la escena (sumas aditivas ≥0) no debería inyectar negativos al tone, pero el contrato puro debe clamp-ear la entrada a ≥0 antes de la curva o testear el rechazo; tal cual, un futuro pase con valores negativos blanquearía en vez de oscurecer.
5. **Aplastado de negros:** `tone(v)≈0` para `v≲0,001` (el término `-0,000090537` de la racional deja `f<0` cerca de 0 y el clamp lo anula). Es comportamiento de la curva fitted, no un bug de puerto; debe constar en cualquier comparación visual nocturna.
6. **God-rays neutro:** `GAIN=0` ⇒ `fragColor=base` exacto (los taps se suman multiplicados por 0); gate cerrado (`w≤0` o NDC fuera de ±1,15) ⇒ pase omitido en CPU y blit del LDR.
7. **Bloom neutro:** `bloomStrength=0` ⇒ tone sobre escena pura (invariante 1a); umbral: luminancia `≤0,72-knee` ⇒ contribución 0 (soft-knee), por encima crece suave. Pesos de blur suman `0,227027+2·0,316216+2·0,070270=1,000001` (≈1, identidad energética salvo el ε de transcripción: declarar tolerancia 1e-6 al testear el espejo).

## (3) Checklist exacto de aceptación F7

### Pure (JVM, sin GPU)

1. [ ] `toneCurve` contra la tabla §2 (0, 0,001, 0,0031308, 0,01, 0,18, 0,5, 1, 4, 18) con tolerancia declarada; monotonía gris en `[0,20]`; salida en `[0,1]` y finita.
2. [ ] Negativos: entrada `<0` clampa a negro o se rechaza por contrato (nunca blanco como hoy).
3. [ ] Una sola fuente de verdad para el grade: elegir `GradePass` shader o `PostGrade` core y alinear el otro con tests de equivalencia (vignette con/sin aspecto, hash de grano y peso de grano, magnitud de CA, `clamp` final).
4. [ ] Identidad grade: parámetros 0 ⇒ salida = entrada en `[0,1]`; `vignetteFactor(centro)=1`; `grainOffset∈[-0,5,0,5)`; parámetros no finitos ⇒ neutros (0), nunca NaN.
5. [ ] `sunContributes`: `w≤0` falso; bordes ±1,15 exactos; NaN en `ndc` ⇒ falso (hoy `w>0` con NaN da false por comparación, verificar).

### Cadena / GL reproducible

6. [ ] Un único encode sRGB en todo el frame: texturas de escena `SRGB8_ALPHA8`, FBO por defecto no-sRGB (config 8,8,8,0,16,0), ningún target intermedio `SRGB*`. Captura de píxel constante (p.ej. gris lineal 0,18) = valor §2.
7. [ ] Orden bloom→ACES→(grade)→god-rays con targets sin feedback; `bloomStrength=0` bit-exacto salvo el pase inútil, y si se salta el bloom, mismo resultado.
8. [ ] Formatos coherentes: `halfFloat` de escena == targets de la cadena en ambos modos; sin extensión, degradado etiquetado (log/flag) en vez de cambio silencioso de look; `ready` falso ⇒ host blita y se nota en QC.
9. [ ] Resize: rotación y cambio de tamaño recrean sin fugas (conteo de FBOs/texturas estable tras varios ciclos), `width|height=0` degrada sin crash, viewport/depth/blend del host intactos tras la cadena.
10. [ ] Estado: la cadena deja el GL como lo encontró o el contrato host-restaura está escrito y testeado; locations `-1` chequeadas o documentadas; sin `glGetUniformLocation` por frame en el camino caliente si se toca rendimiento.
11. [ ] Clear MSAA por quad mantenido (bug SwiftShader) o verificado por driver.

### Build y evidencia

12. [ ] `.\gradlew.bat assembleDebug` con `JAVA_HOME`/`ANDROID_HOME` en snapshot estable (hoy falla en el corte concurrente, §Build), `BUILD SUCCESSFUL`, y tests JVM F7 citados con conteos.
13. [ ] Capturas comparativas antes/después del grade con parámetros neutros (deben ser idénticas) y con grade activo (diferencia acotada a bordes/grano), en mismo dispositivo y tamaño. Sin `PASS` sin esa evidencia.

## HIPOTESIS

- El corte concurrente F7 (grade tras tone, antes de god-rays) reproduce el orden desktop; no verificado en píxeles porque no compila.
- En dispositivos sin extensión half-float el degradado RGBA8 será visible (bandas + bloom recortado); magnitud no medida.
- El coste de recompilar programas en resize será perceptible en rotación; no medido.

## NO VERIFICADO

- Cualquier píxel real: no hay captura GPU, `glGetError` ni screenshots en esta verificación; la cadena F7 concurrente ni compila.
- Equivalencia shader↔espejos Kotlin (`toneCurve`, `grade`, `PostGrade`) ejecutando el GLSL en un driver real.
- Paridad visual con desktop/web más allá de la matemática replicada en §2 (curvas distintas por diseño).

## NO MEDIBLE

- Frame-time de cada pase y consumo total en GPU móvil real (sin dispositivo); coste de recreación en resize.
- Diferencia perceptual del fallback sin half-float frente a HDR.

## Build evidence

Comando (worktree, `JAVA_HOME` + `ANDROID_HOME`):

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'; $env:ANDROID_HOME='C:\Users\unknown\AppData\Local\Android\Sdk'; .\gradlew.bat assembleDebug --console=plain
```

- Resultado observado: **`BUILD FAILED in 1m 16s`** en `:app:compileDebugKotlin`, por el corte concurrente F7: `gl/GradePass.kt:18 Const 'val' initializer must be a constant value` (`val` const con `.trimIndent()`) y `GradePass.kt:72 Unresolved reference 'fract'` en el espejo Kotlin. Hasta ese corte, el árbol en `12b6ea2` compilaba (verificado en la tarea F6c). Re-ejecutar cuando aterrice limpio.
- Invariantes de §2 calculadas con Python real replicando `ToneMapPass.toneCurve` y la curva desktop Narkowicz a efectos de comparación; no se ejecutó código Android F7 (no compila).

**Recomendación:** no dar F7 por verificado. Primero que el corte compile con una sola fuente de verdad para el grade (shader vs `PostGrade`) testeada contra §2, y corregir el contrato de negativos del tone; después build + capturas de identidad neutra.
