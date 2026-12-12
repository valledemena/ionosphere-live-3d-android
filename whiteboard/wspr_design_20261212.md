# F6c Arcos WSPR Android — DISEÑO

Estado: **DISEÑO** (sin código). Worktree:
`C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`
(rama `feat/parity-desktop`). Sin commits, sin push, sin emulador.

Referencias leídas (solo lectura): `data/source/ionosondes/IonosondeAdapter.kt`,
`data/source/TleAdapter.kt`, `data/net/HttpClient.kt`, `data/net/NetCache.kt`,
`gl/GlobeRenderer.kt`, `gl/HfTraceRenderer.kt`; desktop
`src/Data/WsprAdapter.{h,cpp}`, `src/Ionosphere/WsprArcs.{h,cpp}`.

Honestidad: F6c dibuja **spots reales de la red de voluntarios WSPRnet** como
arcos de gran círculo TX->RX a altura ionosférica ilustrativa. La geometría
(altura, abombamiento, color) es una **elección de pantalla declarada**, no una
medición de la ionosfera ni un trazado de propagación. No se corrigen ni se
inventan spots. **No PASS físico/visual/global.**

Estado leído del worktree: **no existe WSPR en Android todavía** (0 referencias
en `app/src/main` y `app/src/test`). Este documento es el diseño completo.

---

## 1) Fuente WSPR en Android

### Misma fuente que desktop

- **WSPRnet olddb**, tabla HTML pública:
  `http://wsprnet.org/olddb?mode=html&band=all`
  (desktop verificado: 302 -> `www.wsprnet.org`, mismo path, 200, ~35 KB,
  ~53 filas). Seguir el redirect.
- Es un catálogo de una red de voluntarios (balizas y receptores de
  radioaficionados). Atribución visible: `WSPRnet (datos de voluntarios)`.
  No son datos propios, no se corrigen.

### Nota Android específica (cleartext)

- La URL es **HTTP**. Desde Android 9 (targetSdk 28+) el cleartext HTTP queda
  bloqueado por defecto. F6c debe:
  - preferir `https://wsprnet.org/olddb?mode=html&band=all` si el servidor lo
    sirve sin romper el redirect; o
  - declarar un `network_security_config` con permiso cleartext **solo** para
    `wsprnet.org`/`www.wsprnet.org`, nunca `usesCleartextTraffic=true` global.
  - Si ninguna opción es aceptable, F6c no dibuja y se declara bloqueado por
    política de red; no se degrada a HTTP silencioso.

### TTL / caché

- **TTL 10 min** (los spots caducan por su propia marca de tiempo, no solo por
  el fetch): caché con edad `< 10 min` => `Outcome.Cached(stale=false)` **sin
  red**; patrón `HudStore.Slot`/`DataTtl` con `DataTtl.WSPR_MS = 10 min`.
- Cachear los **spots ya parseados** como JSON (`WsprSpot` serializable) con
  `fetchedAtMs` y `source` en el sobre de `NetCache`/`FileNetCache`.
- Al servir caché, **re-aplicar el TTL contra el reloj actual** usando
  `timeUtc` de cada spot: un caché de 10 min devuelve 0 spots, no spots
  viejos.
- **Sin red**:
  - con spots aún dentro de TTL: se sirven con edad honesta (`Cached(stale=…)`);
  - sin spots vigentes o sin caché: 0 spots, no se dibuja nada, y el motivo
    (`unavailable`/error) va al HUD. **Nunca spots sintéticos.**
- Non-200, body vacío o HTML sin spots: **no** se sobrescribe un caché válido;
  se informa `sin spots` honesto.
- Una sola petición en vuelo; timeout corto declarado (desktop 8 s; Android
  8-10 s, no los 25 s por defecto de `HttpClient` salvo justificación).
- Sin puerta/backoff complicada: TTL 10 min ya limita el ritmo; añadir no
  reintentar en el mismo TTL tras fallo (ventana down), como `HudStore`.

### Modelo de datos

```kotlin
@Serializable
data class WsprSpot(
    val tx: String, val rx: String, val band: String,
    val freqMHz: Float, val snrDb: Float, val timeUtc: Double,
    val txLat: Float, val txLon: Float, val rxLat: Float, val rxLon: Float,
    val km: Float,
)
data class WsprSnapshot(
    val spots: List<WsprSpot>,
    val timeUtc: Double,     // instante del fetch, para edad
    val valid: Boolean,     // true solo si >= 1 spot real
    val note: String,       // "N spots" / "sin spots"
)
```

---

## 2) Parseo declarado (HTML vs JSON; robustez)

**Decisión: HTML, igual que desktop.** No hay endpoint JSON verificado de
olddb; no se inventa uno. El parser es puro Kotlin (sin Android/GL) para
testearlo en JVM. Si en el futuro existiera JSON, se cambiaría solo el adapter
tras el mismo modelo, con pre-registro.

Algoritmo (port de `WsprAdapter::parseTable`):

1. Recorrer filas `<tr ...> ... </tr>` (case-insensitive, sin asumir cierre).
2. En cada fila, extraer hasta 14 celdas `<td>`/`<th>`: apertura, `>`, cierre
   `</t...>`; quitar tags, decodificar entidades (`&nbsp;`, `&amp;`, `&lt;`,
   `&gt;`, `&quot;`, `&apos;`, `&#39;`), colapsar espacios y recortar.
3. Si hay menos de 14 celdas (cabecera u otra tabla): descartar la fila.
4. Columnas: `0 Date | 1 Call TX | 2 Frequency(MHz) | 3 SNR | 4 Drift |
   5 Grid TX | 6 dBm | 7 W | 8 by RX | 9 loc RX | 10 km | 11 mi | 12 Mode |
   13 Version`.
5. Descartar fila si:
   - fecha ilegible (`YYYY-MM-DD HH:MM`, UTC sin segundos, tolerando `T`);
   - `now − t > 600 s` (caducado) o `t > now + 300 s` (futuro imposible);
   - frecuencia fuera de banda (tabla dial, tolerancia `0.15 MHz` si
     `< 30 MHz`, `1.0 MHz` si `>= 30 MHz`);
   - grid TX o RX no es Maidenhead 4/6 válido.
6. Tope **40 spots**, en el orden de la fuente (determinista; no aleatorio).
7. `valid = spots.isNotEmpty()`; `note`.

Robustez:
- Sin excepciones ante HTML basura/truncado: devolver lista vacía.
- Parseo numérico con `toFloatOrNull()` (locale-independiente) y fallback
  declarado (`SNR/dBm/km = 0`), nunca `NaN`.
- Entidades y espacios: `&nbsp;` es la única habitual.
- Charset: llamadas/grids son ASCII; si el cliente decodifica Latin-1, no
  afecta a los campos usados. Declarar UTF-8 esperado.
- Tamaño del body acotado (p. ej. 2 MB) antes de parsear.
- Fechas: `daysFromCivil` (Hinnant), UTC, sin zona local.

Maidenhead 4/6 -> **centro de celda**: 4 chars `lon = (A)*20-180 + digit*2 + 1`,
`lat = (A)*10-90 + digit*1 + 0.5`; 6 chars, subcelda 24x24 (`lon + (X+.5)/12`,
`lat + (Y+.5)/24`). Validar rangos `A-R`, `0-9`, `A-X`.

---

## 3) Geometría del arco

- **Gran círculo TX->RX** por slerp exacto, 32 segmentos (`kSegments=32`,
  2 vértices por segmento, `GL_LINES`).
- Posiciones en la convención del motor (esfera unidad `R_E`):
  `phi = π/2 − lat`, `theta = π − lon`,
  `x = r·sinφ·cosθ`, `y = r·cosφ`, `z = r·sinφ·sinθ`.
- **Altura base 1.03 R_E (~190 km) declarada**, no física.
- **Bulge visual** `0.06 R_E · sin(πt) · min(1, ang/2)`; `ang` = ángulo central
  entre TX y RX; los trayectos largos se ven más altos.
- `r(t) = 1.03 + bulge(t)`.
- **Color por banda** (mapa fijo, port de `wspr.ts`):
  - `160m (0.55,0.35,1.00)`, `80m (0.35,0.50,1.00)`,
    `60m (0.30,0.80,1.00)`, `40m (0.20,0.90,0.70)`,
    `30m (0.30,0.95,0.40)`, `20m (1.00,0.85,0.20)`,
    `17m (1.00,0.65,0.15)`, `15m (1.00,0.45,0.10)`,
    `12m (1.00,0.30,0.30)`, `10m (1.00,0.20,0.50)`,
    `6m (0.90,0.30,1.00)`, desconocida gris `(0.60,0.60,0.60)`.
- **Fade por TTL 10 min**: `alpha = 0.80 · clamp(1 − edad/600, 0, 1)`.
  Decisión de diseño honesta: **descartar el arco si edad > 600 s** en la
  geometría (el desktop conserva un suelo `0.12`, lo que deja arcos caducados
  visibles hasta el siguiente snapshot; F6c debe cumplir "caduca a los 10
  min" y no dibujar spots vencidos). Dentro del TTL, fade monótono.
- **Cap 40 arcos** (`40 · 32 · 2 = 2560` vértices máx; `7 floats/vértice` =
  17 920 floats).
- Arco antipodal/degenerado (`sinAng < 1e-5`): usar interpolación normalizada
  `mix(a,b,t)`; si `a≈-b` el gran círculo no está definido => **no dibujar**
  ese arco y declararlo (no inventar plano).
- Vértices no finitos: descartar ese arco, nunca subir `NaN` a GL.
- `r` siempre `>= 1`; sin atravesar la Tierra.

---

## 4) API propuesta

```kotlin
class WsprAdapter(
    private val http: HttpClient,
    private val cache: NetCache? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** HTML WSPRnet -> spots reales; TTL 10 min; sin fallback sintetico. */
    suspend fun fetch(): Outcome<WsprSnapshot>
}

object WsprGeometry {
    const val SEGMENTS = 32
    const val MAX_ARCS = 40
    const val TTL_SEC = 600.0
    /** Arcos GL_LINES pos(3)+rgba(4), convención del motor, R_E. */
    fun buildArcs(spots: List<WsprSpot>, nowUtc: Double): FloatArray
    fun bandColor(band: String): FloatArray   // rgb
    fun maidenheadToLatLon(grid: String): DoubleArray?   // [lat, lon] centro
    fun bandForFreq(mhz: Float): String
}

internal class WsprArcsRenderer {
    fun init()
    /** Snapshot inmutable; spots ya filtrados por TTL. */
    fun update(spots: List<WsprSpot>, nowUtc: Double)
    /** mvp = projection*view*model de la Tierra (marco geográfico). */
    fun draw(mvp: FloatArray, opacity: Float = 1f)
    fun release()
}
```

Shader ES 300:

```glsl
uniform mat4 uMvp;
in vec3 aPos;
in vec4 aColor;
out vec4 vColor;
void main() { gl_Position = uMvp * vec4(aPos, 1.0); vColor = aColor; }
```

```glsl
precision mediump float;
in vec4 vColor;
out vec4 fragColor;
void main() { fragColor = vColor; }
```

Atributos `aPos` (vec3), `aColor` (vec4), stride `7*4`, offsets `0` y `3*4`.
Uniformes `uMvp`, `uOpacity` (opcional si el alpha va por vértice).

Hilos: `fetch` en coroutine; `update`/`draw`/`release` en hilo GL vía
`queueEvent`; snapshot inmutable `@Volatile`.

---

## 5) Blending / depth / orden

- Aditivo: `GL_BLEND` ON,
  `glBlendFunc(GL_SRC_ALPHA, GL_ONE)` (alpha por vértice), `GL_FUNC_ADD`.
- `GL_DEPTH_TEST` ON, `glDepthMask(false)`; la Tierra oculta los arcos de la
  cara oculta. Sin depth write.
- `glDisable(GL_CULL_FACE)` para líneas; restaurar.
- Restaurar: blend on/off, `blendFuncSeparate`, `blendEquationSeparate`,
  depth test/mask, programa, VAO, `GL_ARRAY_BUFFER` (patrón
  `SatellitesRenderer.captureState/restoreState`).
- Orden en `GlobeRenderer.onDrawFrame`: Tierra -> Luna -> estaciones ->
  slice -> volume -> aurora -> magnetosfera -> viento solar -> HF trace ->
  satélites -> **arcos WSPR** -> atmósfera -> post.
- Un solo draw `GL_LINES` (máx 2560 vértices). Sin FBOs.

---

## 6) Riesgos

### Red / datos
- **ALTA**: cleartext HTTP bloqueado en Android 9+; usar HTTPS o config de red acotada.
- **ALTA**: HTML drift de WSPRnet; parser tolerante + test con fixture real guardado; sin excepciones.
- **MEDIA**: caché de spots viejos servida como fresca; re-aplicar TTL por `timeUtc`.
- **MEDIA**: sobrescribir caché válido con body vacío/no-200; no store salvo parseo válido.
- **MEDIA**: redirect 302 y posible cambio de host; el cliente debe seguirlo y el test declararlo.
- **MEDIA**: charset/entidades/columnas con `&nbsp;`; decodificar y colapsar.
- **MEDIA**: fecha sin segundos y zona UTC; no usar zona local.
- **MEDIA**: duplicados del mismo spot; cap determinista por orden de fuente.

### Geometría / física
- **MEDIA**: presentar altura/bulge como física; etiqueta `altura ilustrativa`.
- **MEDIA**: antipodal `a≈-b`; no dibujar o declarar plano.
- **MEDIA**: `sinAng≈0` y `mix` con vectores opuestos -> nulo; guardar.
- **MEDIA**: grid inválido/polo; Maidenhead no llega a ±90 exacto salvo celdas límite; `latLonToUnit` finito.
- **BAJA**: longitud fuera de rango; normalizar/wrap declarado.

### Render / GL
- **MEDIA**: no restaurar estado (blend/depth/programa/VAO/buffer) y contaminar atmósfera/post.
- **MEDIA**: atributos/uniformes `-1`; ES 300 `in/out/fragColor`.
- **MEDIA**: subir arcos caducados o `NaN`; filtro TTL + finitos antes del upload.
- **BAJA**: VBO grande (17 920 floats máx) reconstruido por paso de fade de 1 min; aceptable, throttle declarado.

### Hilos / UI
- **MEDIA**: GL desde el hilo de red; `queueEvent`.
- **MEDIA**: snapshot mutado durante draw; copia inmutable.
- **BAJA**: HUD sin fuente/edad; mostrar `WSPRnet`, edad, `stale`, nº spots.

---

## 7) Criterios falsables

1. `WsprAdapter.fetch()` usa la URL declarada de WSPRnet olddb, sigue redirect y aplica TTL 10 min; fuente en el HUD.
2. Caché con edad `< 10 min` y spots vigentes: devuelve `Cached(stale=false)` y **0 llamadas HTTP** (fake contador).
3. Caché de 10 min: 0 spots (TTL re-aplicado por `timeUtc`), no spots viejos.
4. Red fallida sin spots vigentes: 0 spots, `valid=false`, motivo visible; **no** spots sintéticos.
5. Non-200/body vacío/HTML sin spots no sobrescribe un caché válido.
6. Parser de fixture sintético con cabecera `<th>` + filas `<td>`: extrae 14 celdas, decodifica `&nbsp;`, ignora cabecera, no lanza con HTML truncado/basura y devuelve vacío.
7. Fecha `YYYY-MM-DD HH:MM` UTC: epoch esperado; fecha ilegible, caducada o futura (>5 min) se descarta.
8. Frecuencia fuera de la tabla dial se descarta; `14.0956 -> 20m`; tolerancias `0.15 MHz` (<30) y `1.0 MHz` (>=30) en fronteras.
9. Maidenhead `JO22 -> lat 52.5, lon 4.0` (4 chars) y 6 chars al centro de subcelda; grids inválidos (`ZZ99`, longitud 5) -> null.
10. Cap 40: con 41 filas válidas se conservan las 40 primeras en orden de fuente.
11. Geometría: `nº vértices = arcos · 32 · 2`; `r(t) = 1.03 + 0.06·sin(πt)·min(1,ang/2)` con tol `1e-6`; `r(t=0)=r(t=1)=1.03`; `t=0.5` máximo.
12. Extremos del arco coinciden con `latLonToUnit(TX/RX)` dentro de tolerancia; arco corto no degenera; antipodal no produce `NaN` (se omite o se declara).
13. Todos los vértices finitos; `r >= 1`; sin `NaN/Inf` con spots límite (polo, antipodal, mismo punto).
14. Color por banda exacto a la tabla; banda desconocida gris.
15. Fade: `edad=0 -> alpha=0.80`; `300 s -> 0.40`; `600 s -> 0` y el arco se descarta; monótono decreciente; nunca alpha negativo.
16. Renderer sin spots: 0 draws y VBO limpiado; no reutiliza arcos viejos.
17. Estado GL restaurado tras el draw (blend, ecuación, depth mask/test, programa, VAO, buffer) incluso con excepción.
18. Hilos: ninguna llamada GL fuera del hilo GL; fetch en coroutine; snapshot inmutable.
19. Unit tests JVM puros verdes (`testDebugUnitTest`): parser, Maidenhead, bandas, TTL, geometría, colores, fade.
20. GL test opcional: `SKIP` declarado sin emulador; **nunca PASS**.
21. Honestidad: HUD `WSPRnet`, edad/stale, nº spots, `altura ilustrativa`; no `PASS físico/visual/global`; no se afirma medición ionosférica ni propagación real.
