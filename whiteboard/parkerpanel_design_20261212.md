# F7b Panel Parker Android — DISEÑO

Estado: **DISEÑO** (sin código). Worktree:
`C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`
(rama `feat/parity-desktop`). Sin commits, sin push, sin emulador.

Referencias leídas (solo lectura): `ui/hud/HudPanel.kt`, `ui/hud/HudStore.kt`,
`ui/GlobeScreen.kt`, `data/model/SpaceWeatherData.kt`; desktop
`src/UI/ParkerPanel.cpp`, `src/Data/ParkerMath.h`, `src/Data/ParkerMath.cpp`.

Honestidad: el panel es un **esquema 2D declarado** de la espiral de Parker con
la velocidad de viento viva. No es un pronóstico, no es una medición del
sector, no es una trayectoria 3D. **No PASS físico/visual/global.**

Estado leído del worktree: **no existe panel Parker 2D en Android**. Hay una
espiral de Parker **3D** en `core/SolarWindGeometry.kt` (12 brazos, compresión
visual, otra fórmula/encuadre) que no sustituye a este panel. `ParkerMath` no
está portado. `SpaceWeatherData.wind` (con `speed`, `bx`, `bz`, `density`) ya
llega por `HudStore.kp()`; `HudStore` ya tiene flags F3-F7 como patrón;
`GlobeScreen` ya consume `hudStore.kp()` para F4/F5.

---

## 1) Qué dibuja el panel Parker 2D del desktop y cómo adaptarlo a Compose

### Desktop (`ParkerPanel::draw`)

Ventana ImGui `"Parker spiral"` dibujada con `ImGui::GetWindowDrawList()`
(sin texturas, sin GL, sin red):

- **Si no hay viento válido** (`hasWind=false`, `speed<=0` o no finito):
  solo `Waiting for live solar wind...` + pie. **No se dibuja espiral.**
- **Plot**: fondo `#0A0E16` (alpha 235), borde blanco tenue, región
  rectangular con clip.
- **Espiral**: `parker::spiralPoints(v, 64)` = 65 puntos en AU, `r` de
  `0.05` a `1.5 AU`, `phi(r) = lag(1 AU) − lag(r)`,
  `lag(r) = [ (r·AU_KM / v / 86400) / 25.38 ] · 360°`; polilínea.
- **Encuadre automático**: bounding box de la espiral + Sol `(0,0)` + Tierra
  `(1,0)`, margen `0.14 AU`, span mínimo `1.4 x 0.9`, escala 1:1 en x/y,
  `px/AU` acotado a `[6, 140]`. Sol centrado según el bbox.
- **Rejilla**: anillos `0.5/1.0/1.5 AU`; etiqueta solo si cae dentro del plot.
- **Sol**: punto amarillo `#FBBF24` + anillo + texto `Sun`.
- **Tierra**: SIEMPRE fija en `(1,0) AU`, punto celeste `#38BDF8` + anillo +
  texto `Earth`.
- **Color del brazo**: polaridad de `Bx` declarada: `toward` rojo
  `#F87171`, `away` azul `#60A5FA`, **sin Bx** gris `#64748B`.
- **Texto**: `v_sw %.0f km/s | lag at 1 AU %.1f deg`;
  `Polarity: toward/away` o `Polarity: no Bx data`;
  `Sector crossing HH:MM UTC (last 6 h)` o `no recent sector crossing`
  (cruce real de `Bx` en las últimas 6 h, huecos > 2 h ignorados);
  pie `2D schematic, Earth fixed at (1,0). v_sw live; Bx polarity declared
  (+X GSE = toward). No wind, no spiral.`

### Adaptación a Compose

- **Sin ventana flotante arrastrable en móvil**: usar una tarjeta/sección
  colapsable dentro del HUD o un overlay inferior, con botón de cierre.
  Evitar tapar el globo por defecto.
- **`Canvas` de Compose** para el plot (anillos, espiral, Sol, Tierra) con
  `Modifier.fillMaxWidth().heightIn(min=180.dp, max=280.dp)` y
  `aspectRatio` declarado; el panel completo en `Column` con scroll.
- **Texto**: `Text` de Compose (no dibujar texto a mano en Canvas) para
  velocidad, lag, polaridad, cruce y pie; las etiquetas `Sun/Earth/0.5 AU`
  pueden ir aparte o con `TextMeasurer` de Compose. No usar `ImGui`.
- Colores: mapear los `ImU32` del desktop a `Color` equivalentes; fondo del
  plot oscuro, texto `#8296B4`, rejilla `#607694` con alpha.
- Escala: trabajar en px del Canvas, derivando `px/AU` del tamaño real; mismo
  clamp y relación 1:1. En pantallas pequeñas reducir márgenes y tipografía,
  no deformar la espiral.
- Estados: `wind=null/ inválido` => placeholder declarado
  `Sin viento solar en vivo` y **no** espiral; `bx=null` => brazo gris y
  `Polarity: no Bx data`; `bxHistory` vacío => `no recent sector crossing`.
- Sin hover en móvil: tooltips opcionales por tap largo o notas cortas en el
  pie; no imprescindibles.

---

## 2) De dónde sale la velocidad

- **`SpaceWeatherData.wind.speed`** (`SpaceWeatherWind.speed`, km/s) desde
  `HudStore.kp()` (sección KP ya existente). El `HudEntry` trae además
  `ageLabel` y el `Outcome` (`Live`/`Cached`/`Failed`).
- **Sin dato** (`wind == null`, `speed` no finito o `<= 0`): **no se dibuja la
  espiral**; solo el placeholder declarado. Nunca se sintetiza velocidad.
- `Cached`/`stale`: se puede dibujar con la etiqueta de edad visible y
  `stale`, sin llamarlo “live”. `Failed`: placeholder.
- Para la polaridad: `wind.bx` (nT) si está finito; si no, gris.
- Para cruces de sector: `SpaceWeatherData.mag.series` (`BxSeriesPoint.t`,
  `bx`) convertida a muestras UTC. **Verificar en implementación la unidad de
  `t` (segundos vs ms) en `SpaceWeatherAdapter`**; no asumirla. Si no hay
  serie válida, no hay cruce.
- Tiempo “ahora”: reloj del HUD/`GlobeScreen` (mismo que TimeBar, con replay);
  no un reloj propio. La edad se calcula contra ese epoch.

---

## 3) API propuesta

```kotlin
// Puro, sin Android/Compose/GL (port de ParkerMath).
object ParkerMath {
    const val SIDEREAL_ROTATION_DAYS = 25.38
    const val AU_KM = 1.496e8
    const val INNER_AU = 0.05
    const val OUTER_AU = 1.5

    data class Pt(val r: Double, val phiDeg: Double, val x: Double, val y: Double)

    /** lag(r) = ((r*AU_KM/v/86400)/25.38)*360; v<=0 o no finito => 0. */
    fun spiralLagDeg(vKms: Double, rAu: Double = 1.0): Double

    /** n+1 puntos, r en [0.05,1.5] AU, phi = lag(1)-lag(r), x=r*cos(phi), y=r*sin(phi). */
    fun spiralPoints(vKms: Double, n: Int = 64): List<Pt>

    /** "toward" (bx>=0) | "away" (bx<0); no finito => null (sin polaridad). */
    fun sectorPolarity(bxNt: Float): String?

    /** Cambios de signo con 0=toward, huecos >2 h y series no ascendentes ignoradas. */
    fun findCrossings(timesUtcSec: List<Double>, bx: List<Float>): List<Double>
}

// Estado de UI: flag OFF por defecto, patrón de HudStore (F3-F7).
class HudStore(...) {
    @Volatile private var parkerPanelEnabled = false
    fun setParkerPanelEnabled(show: Boolean)
    fun isParkerPanelEnabled(): Boolean
}

// Composable del panel, sin estado de negocio propio.
@Composable
fun ParkerPanel(
    wind: SpaceWeatherWind?,
    magSeries: List<BxSeriesPoint>,
    nowUtcSec: Double,
    enabled: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
)
```

- `ParkerPanel` se pinta en `GlobeScreen`/`HudPanel` solo si
  `hudStore.isParkerPanelEnabled()`; el flag OFF por defecto.
- `ParkerMath` testeable en JVM; `ParkerPanel` no toca GL.
- `ParkerPanel` no descarga: consume el `HudStore` ya existente.

---

## 4) Riesgos

- **Tamaño de ventana móvil (ALTA)**: el panel puede tapar el globo o no caber
  con el HUD; tarjeta colapsable, altura acotada, scroll y cierre explícito.
- **Legibilidad (ALTA)**: texto pequeño, densidad de anillos/etiquetas, alto
  contraste y escalado de fuente del sistema; usar `sp/dp`, no px fijos, y
  probar con fuente grande.
- **Hilos (MEDIA)**: `HudStore` actualiza en coroutine; el `Canvas` dibuja en
  el hilo principal de UI. Pasar solo snapshots inmutables (`List<Pt>`),
  nunca mutar listas compartidas; no bloquear en `draw`.
- **Recálculo por frame (MEDIA)**: `spiralPoints` en cada recomposición es
  barato (65 puntos) pero debe memoizarse por `(v redondeada, tamaño)`.
- **Datos stale (MEDIA)**: `Cached`/edad mostrada; no rotular “live” si está
  stale. `Failed` => placeholder.
- **Bx (MEDIA)**: sin Bx el brazo es gris; no inventar polaridad. El desktop
  comenta “0 exacto y NaN caen en toward”, pero su código `(bxNt >= 0)` da
  `away` para `NaN`; en Android, **no finito => sin polaridad** (más honesto
  y coherente con el gris).
- **Unidad de tiempos (MEDIA)**: `BxSeriesPoint.t` en s vs ms; verificar
  contra el adapter antes de comparar con `nowUtcSec`.
- **Espiral 3D existente (MEDIA)**: no confundir `SolarWindGeometry` (3D,
  compresión visual, 12 brazos) con este panel 2D (1 brazo, escala AU real
  del esquema); nombres y tooltips distintos.
- **Polaridad/cruce (BAJA)**: no es una medición del sector; +X GSE = toward
  es convención declarada.
- **Escala 1:1 (BAJA)**: el clamp `px/AU` y el aspect ratio pueden deformar si
  se usan width/height independientes; mantener escala única.
- **Rendimiento (BAJA)**: Canvas simple; evitar allocations por frame.

---

## 5) Criterios falsables

1. `ParkerMath` es puro (sin imports Android/Compose/GL) y tiene tests JVM.
2. `spiralLagDeg(400, 1.0)` ≈ `61.4°` (tol `0.1°`): `transitDays =
   1.496e8/400/86400 = 4.3287 d`, `4.3287/25.38·360`.
3. `spiralLagDeg(v<=0)` = `0`; `spiralLagDeg(NaN/inf)` = `0`; nunca `NaN`.
4. `spiralPoints(400,64)` devuelve 65 puntos; `r` monótono `0.05..1.5`;
   `phi(r=1)=0`; `x/y` finitos; `x=r·cos(phi)`, `y=r·sin(phi)`.
5. `sectorPolarity(bx)`: `bx>0` => toward; `bx<0` => away; `bx=0` => toward;
   `bx=NaN/Inf` => `null` (sin polaridad).
6. `findCrossings`: cambio de signo detectado; 0 cuenta como toward; hueco
   `>7200 s` ignorado; tiempos no ascendentes ignorados; salida ascendente;
   sin cruce => lista vacía (no se sintetiza).
7. Panel con `wind=null`, `speed<=0` o no finito: solo placeholder, **0 polilíneas
   de espiral**.
8. Panel con `wind.speed=400`: dibuja espiral y el texto
   `v_sw 400 km/s | lag 61.4 deg`; brazo coloreado por Bx o gris si falta.
9. Tierra siempre en `(1,0)` del esquema (independiente de `v`); Sol en el
   origen.
10. Encuadre: para varios tamaños de Canvas, todos los puntos y Sol/Tierra
    caen dentro del plot con margen; `px/AU` en `[6,140]`; escala x==y.
11. Anillos `0.5/1.0/1.5 AU` dibujados; etiqueta solo si cae dentro.
12. Flag OFF por defecto: no se compone el panel; ON: se compone y no toca GL.
13. `Cached`/stale: se muestra la edad y `stale`; no se rotula `live`.
14. Recomposición: cambiar solo `nowUtcSec` no recalcula `spiralPoints`; cambiar
    `v` redondeada sí.
15. Sin excepciones con listas vacías, `mag.series` vacía, `wind.bx` nulo,
    `v` gigante/pequeño; todos los valores finitos o placeholder.
16. Test de UI Compose (si existe infraestructura) o snapshot declarado:
    `SKIP` sin emulador; **nunca PASS**.
17. Honestidad: pie con `esquema 2D`, `Tierra fija en (1,0)`, `Bx convención
    declarada`, `no pronóstico`, `no PASS físico/visual/global`; tooltips no
    sobre-claim.
