# F6b Satélites Android — DISEÑO

Estado: **DISEÑO** (sin código). Worktree:
`C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`
(rama `feat/parity-desktop`). Sin commits, sin push, sin emulador.

Referencias leídas (solo lectura): `data/source/ionosondes/IonosondeAdapter.kt`,
`data/source/TleAdapter.kt`, `data/net/HttpClient.kt`, `data/net/NetCache.kt`,
`gl/GlobeRenderer.kt`, `gl/HfTraceRenderer.kt`, `gl/SatellitesRenderer.kt`,
`core/SatelliteGeometry.kt`; desktop `src/Data/TleAdapter.{h,cpp}`,
`src/Data/OrbitProp.{h,cpp}`, `src/Ionosphere/SatellitesLayer.{h,cpp}`.

Honestidad: F6b dibuja un **enjambre de satélites a partir de elementos TLE
medios**, con propagación aproximada. **No** es tracking, no es una efeméride
operativa, no hay SGP4/SDP4 en el modelo declarado, no se inventan satélites
ni posiciones. **No PASS físico/visual/global.**

Estado leído del worktree: **ya existen** `TleAdapter`, `SatelliteGeometry`,
`SatellitesRenderer`, wiring en `GlobeRenderer` (capa OFF por defecto). Puntos
de diseño que este documento corrige/fija: el adaptador actual pide
`GROUP=visual` con `FORMAT=tle` (formato TLE clásico en desuso y sin NORAD de
6 dígitos), no aplica el techo de 72 h a la caché stale, no tiene puerta de
red/backoff, y `SatelliteGeometry` propaga **Kepler de 2 cuerpos sin J2**
(el desktop sí aplica deriva secular J2). No hay anillos orbitales en Android.

---

## 1) Fuente TLE en Android, TTL/cache y sin red

### Fuente declarada

- **CelesTrak, un único grupo declarado** `GROUP=visual` por defecto en F6b
  (catálogo pequeño de satélites brillantes, apto para móvil), configurable
  solo por constante declarada a `stations`/`active`; **nunca** se cambia en
  silencio. El grupo se muestra en el HUD junto a la fuente.
- **Pedir GP CSV/OMM explícito**, no TLE clásico:
  `https://celestrak.org/NORAD/elements/gp.php?GROUP=visual&FORMAT=csv`
  El TLE de 5 dígitos se agotó (2026-07-11) y ya no admite NORAD de 6
  dígitos; el CSV trae EPOCH ISO-8601 y campos por cabecera
  (`TleAdapter.h` desktop documenta la misma decisión). Parsear por nombre de
  columna (RFC 4180: comillas, comas y `""`), no por posición.
- Alternativa de reserva declarada: SatNOGS JSON (`tle0/tle1/tle2`) como
  último recurso; es un subconjunto, no el catálogo activo, y tiene su propia
  caché. Si no se implementa en F6b, se declara ausente.
- `User-Agent` propio; una sola petición en vuelo.

### TTL y caché

- **TTL vivo 6 h**: caché fresca => `Outcome.Cached(stale=false)` **sin tocar
  red** (patrón `HudStore.Slot`/`DataTtl`).
- **Techo de degradación 72 h**: si la red falla, se sirve caché hasta 72 h
  etiquetada `stale=true` con edad; más allá, `Failed` y **no se dibuja nada**.
- Cachear el **cuerpo crudo CSV** (o el JSON de filas ya validadas) con
  `fetchedAtMs` y `source`; `NetCache`/`FileNetCache` con sobre
  `{fetchedAt, source, payload}`. No cachear una respuesta parcial ni
  envenenar la caché con un body vacío.
- Sin red y sin caché: `Outcome.Failed`; el renderer limpia el buffer y no
  dibuja (ni puntos viejos ni inventados).
- Puerta/backoff declarada (paridad `FetchGate`): 429 respeta `Retry-After`;
  non-200 bloquea 2 h; errores de transporte 5 -> 60 min; reloj y estado
  persistidos en sidecar. Sin esto, un 403 repetido martillea CelesTrak.
- Solo foreground (ciclo `start()/stop()` como `HudStore`), hilo de red en
  coroutine, snapshot inmutable publicado con `@Volatile`/`AtomicReference`.

---

## 2) Propagación: SGP4 vs Kepler 2-cuerpos declarado

**Decisión: Kepler de 2 cuerpos + deriva secular J2 (modelo declarado), NO
SGP4/SDP4 en F6b.**

Justificación:

- F6b es `visual-grade` para dibujar el enjambre, no tracking ni apuntado.
  El TLE son **elementos medios**; el error esperado crece con la edad y domina
  cualquier refinamiento: decenas de km en LEO joven, cientos con TLE viejo
  (`OrbitProp.h` desktop). SGP4 no convierte un TLE viejo en verdad.
- Es paridad con el desktop, que ya declara el mismo modelo y límites.
- SGP4/SDP4 es un port grande (árbol SDP4, resonancias, términos periódicos)
  que exigiría su propia validación contra una referencia; no cabe en F6b ni
  se puede declarar verificado sin oro independiente.
- Kepler+J2 es determinista, puro, testeable en JVM y suficiente para color por
  régimen y posición visual.

Cadena por satélite:

1. Parsear elementos (TLE u OMM): época, inclinación, RAAN, excentricidad,
   argp, anomalía media, movimiento medio.
2. Época `YYDDD.DDDDDDDD` con pivote estándar (`57-99 -> 19YY`, `00-56 ->
   20YY`) a segundos UTC Unix; en CSV, ISO-8601 UTC.
3. `n = mm·2π/86400` rad/s; `a = cbrt(mu/n²)` (`mu = 398600.4418 km³/s²`).
4. Deriva secular J2 (`RAANdot`, `argpdot`, `Mdot`) al `dt = utc − epoch`
   (constantes `J2 = 1.08262668e-3`, `Re = 6378.137 km`).
5. Kepler por Newton para `E`; posición perifocal; rotación por
   `(RAAN, argp, i)` a TEME.
6. `TEME -> ECEF` por `GMST` (Vallado 3-45; UT1≈UTC, sin nutación ni
   movimiento polar: precisión declarada de arco-segundo para dibujar).
7. `ECEF -> geodética WGS84` (Hirvonen iterativo, 5 iteraciones; polo
   `p=0` guardado: `lat = ±90`, `lon = 0` declarada).
8. Convención del motor `1 unidad = 1 R_E = 6371 km`:
   `phi = π/2 − lat`, `theta = π − lon`,
   `x = r·sinφ·cosθ`, `y = r·cosφ`, `z = r·sinφ·sinθ`.

Clamps/guards: `e in [0, 0.99]`, `i in [0, 180]`, `mm in (0, 20]`, `n>0`,
`a>0`, todo finito; si Kepler no converge o algo no es finito => estado
`valid=false` (no `NaN`). Un TLE con checksum roto o campo ilegible se
**descarta y se cuenta**, nunca se autocorrige.

Se declara: **posición visual, no para tracking**. La edad del TLE se muestra
en el HUD; opcionalmente se descarta por edad (`> 30 d`) con constante
declarada, sin presentar el resto como exacto.

---

## 3) Render: puntos, tamaño/color por régimen, ECEF y rotación con el globo

- **Puntos** (F6b mínimo): un vértice por satélite válido,
  `GL_POINTS` `pos(3)+color(3)`, `gl_PointSize` fijado en el vertex shader (no
  `GL_PROGRAM_POINT_SIZE`); o billboard de 6 vértices estilo desktop si se
  quiere tamaño independiente del driver. Tamaño en px acotado
  (`~2 px` de radio, `4 px` de diámetro) y `alpha = 0.45` declarado.
- **Color por régimen** usando altitud media (`a − Re`, estable, no la
  instantánea):
  - LEO `< 2000 km`: cian `(0.35, 0.85, 1.00)`.
  - GEO `|alt − 35786| <= 2000 km` y `e < 0.05`: magenta `(1.00, 0.35, 0.95)`.
  - MEO `< 30000 km`: amarillo `(1.00, 0.88, 0.30)`.
  - resto (HEO): naranja `(1.00, 0.55, 0.15)`.
  - Orden GEO antes que MEO (35786 no cae en MEO).
- **Marco ECEF/Tierra y rotación con el globo**: las posiciones ya están en la
  convención del motor (Tierra fija). Se pasa `mvp = projection·view·model`
  (el mismo `model` del globo) y **no** `u_rot` solar. La ruta no gira con el
  Sol: gira con la Tierra/globo. `Sun` no la orienta.
- **Anillos orbitales (opcional F6b2, no mínimo)**: subconjunto determinista
  del catálogo (stride fijo, máx 150), 64 segmentos, muestreados en marco
  inercial y rotados por GMST del frame en el shader; son un instante de la
  órbita, no una traza histórica.
- Rebuild de posiciones como mucho a 20 Hz; copia del catálogo solo al cambiar
  de generación; techo declarado 20 000 satélites (o menor en móvil).
- Snapshot inválido o vacío: `0` draws y buffer limpiado; nunca se dibuja el
  último catálogo como si fuera fresco sin etiqueta.

---

## 4) Blending / depth / orden

- Aditivo: `GL_BLEND` ON, `glBlendFunc(GL_ONE, GL_ONE)` con color ya
  premultiplicado por `uOpacity` (o `SRC_ALPHA, ONE` si se usa alpha por
  vértice; elegir UNA y documentarla). `GL_FUNC_ADD`.
- `GL_DEPTH_TEST` ON, `glDepthMask(false)`; la Tierra oculta los satélites de la
  cara oculta. Sin depth write (transparente).
- Sin culling para puntos/líneas; restaurar cull si se toca.
- **Restaurar estado**: blend on/off, `blendFuncSeparate`, `blendEquation`,
  depth test/mask, programa, VAO y `GL_ARRAY_BUFFER` (patrón correcto ya
  implementado en `SatellitesRenderer.captureState/restoreState`).
- Orden en `GlobeRenderer.onDrawFrame`: Tierra -> Luna -> estaciones ->
  slice -> volume -> aurora -> magnetosfera -> viento solar -> HF trace ->
  **satélites** -> atmósfera -> post. Los satélites son aditivos y depth-tested;
  el orden no altera la suma, pero fija el estado y el determinismo.
- Un solo draw de puntos (o un draw de anillos + uno de puntos). Sin FBOs.

---

## 5) Riesgos

### Red / datos
- **ALTA**: TLE clásico en desuso y sin NORAD de 6 dígitos; usar GP CSV/OMM explícito.
- **ALTA**: martillear CelesTrak sin puerta/backoff (403/429); aplicar `FetchGate` y TTL.
- **MEDIA**: cache stale sin techo de 72 h presentada como fresca; edad visible y límite.
- **MEDIA**: guardar snapshot parcial o body vacío en caché (envenenamiento); solo store tras parseo válido.
- **MEDIA**: época del TLE vieja; error crece; HUD con edad, no afirmar precisión.
- **MEDIA**: CSV con comillas/comas, NORAD 6 dígitos, campos ausentes; parsear por cabecera y descartar filas.
- **MEDIA**: checksum TLE roto; descartar y contar, no corregir.

### Propagación / física
- **MEDIA**: sin J2 (Android actual) vs con J2 (desktop); declararlo y no comparar posiciones como iguales.
- **MEDIA**: polos: `ecefToGeodetic` con `p=0`; longitud indefinida -> 0 declarada.
- **MEDIA**: `e -> 1`, `mm` fuera de rango, `n=0`, `a` no finito; guards y `valid=false`.
- **MEDIA**: `GMST` con UT1≈UTC, sin nutación/polar motion; declarado.
- **MEDIA**: WGS84 (6378.137) para geodética vs 6371 para escena; no mezclar radios.
- **BAJA**: Float en la capa GL pierde precisión a GEO; la posición se calcula en Double.

### Render / GL
- **MEDIA**: `gl_PointSize` requiere escribirlo en el vertex shader; sin `GL_PROGRAM_POINT_SIZE`.
- **MEDIA**: no restaurar estado GL (blend/depth/programa/VAO/buffer) y contaminar atmósfera/post.
- **MEDIA**: atributos/uniformes `-1`; nombres `aPosition`, `aColor`, `uMvp`, `uPointSize`, `uOpacity`; ES 300 `in/out/fragColor`.
- **BAJA**: puntos detrás de la Tierra si depth test se apaga; mantener ON.

### Hilos / UI
- **MEDIA**: GL desde el hilo de red; `queueEvent` y snapshot inmutable.
- **MEDIA**: catálogo de ~16k filas reconstruido cada frame; clave de generación + throttle.
- **BAJA**: HUD sin fuente/edad; mostrar `CelesTrak`, `stale`, edad.

---

## 6) Criterios falsables

1. `TleAdapter.fetch(group)` declara `GROUP` en el HUD y pide **CSV/OMM explícito**; el parser mapea por cabecera (renombrar una columna no rompe), soporta comillas/comas y NORAD de 6 dígitos.
2. Fila con checksum/campo/epoch inválido se descarta y se cuenta; nunca se autocorrige ni se inventa satélite.
3. Época `YYDDD` con pivote: `99 -> 1999`, `00 -> 2000`, `57 -> 1957`, `56 -> 2056`; UTC en segundos.
4. Caché fresca (`< 6 h`): `fetch` devuelve `Cached(stale=false)` y **0 llamadas HTTP** (fake contador).
5. Fallo de red con caché de `6-72 h`: `Cached(stale=true)` con edad honesta; `> 72 h` o sin caché: `Failed` y el renderer no dibuja.
6. Body no-200 o vacío no escribe caché; una caché previa válida no se borra.
7. 429 con `Retry-After` no reintenta antes; non-200 bloquea; transporte aplica backoff (reloj inyectado).
8. Propagación de un TLE sintético conocido: semi-eje `a = cbrt(mu/n²)` dentro de tolerancia; periodo `1440/mm` min; `e=0` circular; `i=0/90/180` finitos; `e=0.99` sin `NaN`.
9. `e`, `i`, `mm` fuera de rango -> `valid=false` con ceros declarados, nunca `NaN/Inf`.
10. `GMST` conocido (epoch J2000 y fecha actual) dentro de tolerancia declarada (arco-segundo); `utc` no finito -> 0.
11. `ECEF -> geodética -> ECEF` round-trip dentro de tolerancia; polo exacto (`x=y=0`) da `lat=±90`, `lon=0`, alt finita.
12. Convención del motor coincide con `densityDir`/`RefShells`: para lat/lon conocidas, `x,y,z` esperados dentro de tolerancia.
13. `buildPoints`: 1 vértice por satélite válido; `maxCount` respetado; estados inválidos omitidos; salida finita; lista vacía -> `FloatArray(0)`.
14. Colores por régimen en fronteras: `1999/2000` LEO vs MEO; `29999/30000` MEO vs HEO; `35786±2000` y `e<0.05` GEO; `e>=0.05` no GEO.
15. Renderer sin estados válidos: 0 draws, buffer limpio; no reutiliza posiciones viejas como frescas.
16. Rebuild de puntos ≤ 20 Hz; misma lista de estados no re-sube el buffer (contador de uploads).
17. Estado GL restaurado tras el draw (blend, ecuación, depth mask/test, programa, VAO, buffer) incluso con excepción.
18. Hilos: ninguna llamada GL fuera del hilo GL; `fetch` en coroutine; snapshot inmutable (`@Volatile`).
19. Unit tests JVM puros verdes (`testDebugUnitTest`), incluidos parseo, época, guards, GMST, geodética y colores.
20. GL test opcional: `SKIP` declarado sin emulador; **nunca PASS**.
21. Honestidad: HUD muestra fuente, grupo, edad/stale y `modelo visual, no tracking`; no `PASS físico/visual/global`; no se afirma SGP4, precisión de apuntado ni satélite medido.
22. Anillos (si F6b2): subconjunto determinista, máx 150, rotados por GMST; su ausencia en F6b mínimo no es fallo.
