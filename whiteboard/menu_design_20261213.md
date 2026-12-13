# F8 Menú lateral Android (drawer) + panel de debug colapsable — DISEÑO

Estado: **DISEÑO** (sin código). Worktree:
`C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`
(rama `feat/parity-desktop`). Sin commits, sin push, sin emulador.

Referencias leídas (solo lectura): `ui/hud/HudPanel.kt` (749 l, 41 parámetros),
`ui/hud/HudStore.kt` (313 l), `ui/GlobeScreen.kt` (730 l),
`ui/DataPanelHost.kt`, `src/debug/.../DebugDataPanel.kt`,
`src/debug/.../DebugApplication.kt`; desktop `src/UI/SidePanel.{h,cpp}` y la
barra de menús de `src/AppRender.cpp`.

Honestidad: F8 es **reorganización de UI**, no una capa de datos nueva. No
cambia la física ni el render; no añade red. **No PASS visual/global**: la
apariencia final en pantalla queda `NO VERIFICADA` sin captura.

---

## Estado leído

- `HudPanel.kt:56-97`: **41 parámetros** (toggles, sliders y callbacks) y
  `:130-185` **15 secciones**: `Kp`, `Dst`, `FoF2`, `PointSize`, `Slice` (+A/B),
  `Volume` + modo, `Aurora`, `Magnetosphere`, `SolarWind`, `HfTrace`,
  `Satellites`, `WsprArcs`, `Grade` (+3 sliders), `Parker`, `Voyager`,
  `Geospace`, `Solar img`. Todo en una `Column` con scroll.
- `HudStore.kt:25` `HudSection` (KP, DST, FOF2, AURORA, TLE, WSPR);
  `:111-233` flags de capa/paneles/grade en memoria.
- `GlobeScreen.kt:86-129` estado espejo por capa; `:526-620` llamada a
  `HudPanel` con 41 argumentos; `:652-682` paneles superpuestos;
  `:696` `DataPanelHost()`.
- `DataPanelHost.kt:14-18`: `dataPanelFactory` inyectado; en release es `null`.
- `DebugDataPanel.kt:41-91`: fila por adapter (`Aurora`, `Dst`, `Ionosonde`,
  `Space weather`) con `Outcome`, edad y fuente; sin chip/resumen.
- `DebugApplication.kt:19-40`: registra el panel solo en debug.
- Desktop `SidePanel.h:1-7` es un stub vacío (`init/render` no-op); la
  organización real vive en la barra de menús: `System` (`AppRender.cpp:531`),
  `Globe` (`:935`), `Ionosphere` (`:1005`), `Space Weather` (`:1362`),
  `Geospace` (`:1562`), `Radio Propagation` (`:1925`), `Windows` (`:2108`).

---

## 1) Estructura del drawer propuesta

`ModalNavigationDrawer` de Material 3 (modal en móvil), ancho
`min(360.dp, 88% del ancho)`, borde derecho redondeado, scrim. Contenido en
`Column` con scroll y secciones colapsables.

Orden y asignación **única** de cada item existente:

### 1. Globo
- `Tamaño de punto` (estaciones) — slider existente (`HudPanel.kt:59`).
- `Tiempo / Replay` — la `TimeBar` sigue abajo como barra persistente; se
  enlaza aquí como acceso/estado, **sin duplicar el control** (`GlobeScreen.kt`
  `TimeBar`).
- (No hay toggles de Tierra/atmósfera/estrellas en Android; no se inventan.)

### 2. Capas de datos
- `Cortina Ne(h)` + par `A`/`B` (`HudPanel.kt:60-70`).
- `Volumen Ne(h)` + modo `Density`/`Chapman` (`:71-77`).
- `Aurora 3D` (`:78-79`).
- `Magnetosfera 3D` (`:80-81`).
- `Viento solar 3D` (`:82-83`).
- `Satélites 3D` (`:88-89`).

### 3. Clima espacial
- Lecturas `Kp`, `Dst`, `foF2` (secciones de solo lectura,
  `HudPanel.kt:126-128`).
- `Geospace` resumen (`:96-97`) — solo lectura/resumen.
- `Solar imagery` (`:98-99`) — imagen SDO/LASCO/D-RAP.
- `Voyager` (`:94-95`) — distancias V1/V2.
- (Los paneles se abren desde aquí; su contenido es overlay, no otra entrada.)

### 4. Radio/HF
- `Ruta HF 3D` (`:84-85`).
- `Arcos WSPR 3D` (`:86-87`).
- (El par TX/RX y la frecuencia viven dentro de sus paneles, no se duplican.)

### 5. Paneles
- `Parker spiral` (`:92-93`) — panel 2D.
- `Voyager` (`:94-95`) — acceso al panel.
- `Geospace` (`:96-97`).
- `Solar imagery` (`:98-99`).
- Regla: un toggle de panel vive en **Paneles**; si además es un dato, en
  **Clima espacial** solo se muestra su readout, no otro interruptor.

### 6. Post-proceso
- `Cinematic grade` ON/OFF (`:90-91`).
- `Vignette`, `Grain`, `Chromatic aberration` (`:92-95` sliders, solo
  habilitados con grade ON).
- (Bloom/mips/DOF/LUT aún no existen en Android; cuando lleguen, aquí.)

### 7. Debug
- `DATA DIAGNOSTICS` (solo build debug; `DebugDataPanel`) colapsado a chip
  (§3). En release el grupo no se muestra.

Orden visual: **Globo → Capas de datos → Clima espacial → Radio/HF → Paneles
→ Post-proceso → Debug**. Cada sección con icono, título, contador de items
activos y flecha de colapso.

---

## 2) Mostrar/ocultar el drawer

- **Botón flotante (FAB)**: `FloatingActionButton` pequeño (56 dp, icono
  `Menu`) en la esquina superior izquierda, por encima del HUD compacto; no
  tapa la `TimeBar` inferior ni el popup de estación. `contentDescription =
  "Abrir menú"`.
- **Gesto**: `ModalNavigationDrawer(gesturesEnabled = true)` permite arrastrar
  desde el borde izquierdo; en modo abierto, arrastrar para cerrar.
- **Tecla Back**: `BackHandler(enabled = drawerState.isOpen) { close() }`
  con prioridad sobre el cierre de paneles/popup; si el drawer está cerrado,
  Back cierra primero el panel/popup abierto y luego sale.
- **Cierre**: scrim, gesto, Back o botón `Cerrar` (48 dp).
- Estado `rememberDrawerState(DrawerValue.Closed)`; no se persiste entre
  procesos (se abre cerrado al arrancar).
- El FAB se oculta cuando hay un panel modal a pantalla completa o el drawer
  está abierto; no se apilan scrims.

---

## 3) Colapsar el panel de debug a un chip

Situación actual: `DebugDataPanel.kt:73-91` pinta una `Column` completa con
una fila por adapter. Propuesta:

- **Chip compacto** (siempre visible en debug, bajo el HUD o junto al FAB):
  `DATA 4 src` o estado peor: `DATA: 1 stale`, `DATA: 1 down`, con color
  verde/ámbar/rojo y edad de la fila más vieja. Altura 32-36 dp, ancho
  wrap-content, toque mínimo 48 dp por padding.
- Al tocar el chip: se expande el panel completo (mismas filas y fuentes que
  hoy), con botón `Contraer` / flecha. `rememberSaveable` conserva el estado.
- Resumen derivado de los `Outcome` reales: `Live/Cached(fresh)` = OK,
  `Cached(stale)` = STALE, `Failed/null` = NO DATA. **Nunca** muestra 0 por
  ausencia; una fila sin intento es `...`.
- En release `dataPanelFactory == null` (`DataPanelHost.kt:14-18`): no hay
  chip ni panel.
- No se añaden fetches: el chip resume lo que el panel ya consulta.

---

## 4) Modelo de datos y estado puro

```kotlin
enum class MenuGroup { GLOBE, DATA_LAYERS, SPACE_WEATHER, RADIO_HF, PANELS, POST_FX, DEBUG }

/** Estado presentable de una capa/sección. */
enum class LayerState { OFF, NO_DATA, STALE, OK }

data class LayerStatus(
    val state: LayerState,
    val label: String? = null,   // p.ej. "stale", "live", "sin dato"
    val ageSec: Long? = null,    // edad del dato si aplica
)

data class MenuItem(
    val id: String,              // "slice", "volume", "aurora3d", ...
    val group: MenuGroup,
    val title: String,
    val subtitle: String? = null,
    val status: LayerStatus? = null,
    val enabled: Boolean = true,
)

data class DebugSummary(
    val total: Int,
    val ok: Int,
    val stale: Int,
    val noData: Int,
    val worst: LayerState,
    val oldestAgeSec: Long?,
)

data class MenuModel(
    val groups: List<MenuGroup>,
    val items: List<MenuItem>,
    val debugSummary: DebugSummary?,
)

object MenuModelMath {
    /** OFF si el flag está apagado; si no, deriva de Outcome/edad/TTL. */
    fun layerStatus(
        enabled: Boolean,
        outcome: Outcome<*>?,
        nowMs: Long,
        ttlMs: Long,
    ): LayerStatus
    fun debugSummary(rows: List<Outcome<*>?>, nowMs: Long, ttls: List<Long>): DebugSummary
    /** Todos los items existentes, exactamente una vez, en el orden de grupos. */
    fun build(state: UiSnapshot): MenuModel
}
```

Reglas de `layerStatus` (falsables):

- `enabled == false` => `OFF`.
- `outcome == null` o `Failed` => `NO_DATA`.
- `Cached(stale=true)` o `now - fetchedAtMs >= ttlMs` => `STALE` (con edad).
- `Live` o `Cached(stale=false)` dentro de TTL => `OK`.
- Valores no finitos => `NO_DATA`, nunca `OK`.

`UiSnapshot` puede ser el conjunto actual de flags de `HudStore` + entradas
`HudEntry`; el modelo es una **vista pura**, no una segunda fuente de verdad.
No se duplica el estado: el drawer lee y emite callbacks.

---

## 5) Accesibilidad en móvil

- **Toque**: mínimo 48×48 dp en switches, sliders, filas y botones; separación
  ≥8 dp; el chip de debug con padding para llegar a 48 dp.
- **Texto**: `14 sp` mínimo en items, `12 sp` en subtítulos; soportar
  `fontScale` del sistema sin alturas fijas (`heightIn`, no `height`).
- **Scroll**: el drawer entero desplazable; `TimeBar` y FAB fuera del scroll.
- **Secciones colapsables**: `rememberSaveable` por sección; estado
  `expanded/collapsed` en semántica (`stateDescription = "expandido"`).
- **TalkBack**: `contentDescription` en iconos; switches con rol `Switch`
  (`Modifier.toggleable(role = Role.Switch)`); sliders con `stateDescription`
  del valor; el chip anuncia `Resumen de datos: N fuentes, peor estado X`.
- **Contraste**: colores del HUD actual sobre fondo oscuro; no usar solo color
  para el estado (texto `OFF/sin dato/stale/OK` además del color).
- **Un solo scrim**: drawer y paneles no se apilan; Back cierra el superior.
- **Orientación**: en landscape el drawer puede ser `DismissibleNavigationDrawer`
  permanente si hay ancho; en portrait modal.
- **Zona de alcance**: FAB arriba a la izquierda junto al borde del drawer.

---

## 6) Riesgos

- **ALTA**: duplicar estado (drawer + `GlobeScreen` + `HudStore`) y desincronizar toggle/renderer; hoy ya hay `remember` espejo (`GlobeScreen.kt:86-129`).
- **ALTA**: el drawer tapa el globo y los paneles; con scrim apilado la app queda inoperable.
- **MEDIA**: `HudPanel` de 41 parámetros y 15 secciones migrado a medias (dos UIs); migrar por secciones con el modelo único.
- **MEDIA**: Back con varias capas (drawer, panel, popup, estación) sin orden declarado.
- **MEDIA**: el chip de debug dispara/oculta errores reales; debe resumir sin ocultar y sin fetches nuevos.
- **MEDIA**: secciones colapsables que pierden estado al recomponer (`rememberSaveable`).
- **MEDIA**: accesibilidad: filas pequeñas, solo color, sin `contentDescription`.
- **BAJA**: rendimiento de recomposición con muchas secciones; usar claves estables.
- **BAJA**: en release el grupo Debug no debe existir (flujo de flavors/source sets).

---

## 7) Criterios falsables

1. `MenuModelMath.build` devuelve **exactamente una vez** cada item existente (`pointSize`, `slice`, `sliceA`, `sliceB`, `volume`, `volumeMode`, `aurora3d`, `magnetosphere3d`, `solarWind3d`, `hfTrace3d`, `satellites3d`, `wsprArcs3d`, `grade`, `gradeVignette`, `gradeGrain`, `gradeCa`, `parkerPanel`, `voyagerPanel`, `geoPanel`, `solarImagePanel`): sin duplicados ni ausencias.
2. Cada item cae en su grupo esperado y los grupos aparecen en el orden declarado.
3. `layerStatus`: OFF con flag false; NO_DATA con `null`/`Failed`; STALE con `Cached(stale)` o edad ≥ TTL; OK con `Live`/`Cached` fresco; nunca OK con valores no finitos.
4. `debugSummary`: con 4 filas OK -> `worst=OK`; con una stale -> `worst=STALE`; con una `Failed` -> `worst=NO_DATA`; `oldestAgeSec` = máximo real; sin filas -> resumen nulo (no `0`).
5. El chip muestra el peor estado y el número de fuentes; tocarlo expande/contrae y conserva el estado tras recomposición.
6. En release (`dataPanelFactory == null`) no se compone chip ni panel.
7. Drawer cerrado por defecto; abre con FAB, gesto y cierra con Back/scrim; Back con drawer abierto no sale de la app.
8. Al abrir un panel, el drawer se cierra; no hay dos scrims simultáneos.
9. Todos los controles miden ≥48×48 dp y funcionan con `fontScale` 1.0 y 2.0 sin recortes.
10. Los switches exponen rol/estado a TalkBack; los iconos tienen descripción.
11. No se añaden llamadas de red: el drawer y el chip solo leen estado existente (contador de fetch = 0).
12. Ningún item cambia el comportamiento de render por sí mismo: los callbacks equivalen a los de `HudPanel` actual.
13. `assembleDebug` y `testDebugUnitTest` verdes si se ejecutan; sin emulador.
14. GL/render visual: `SKIP` declarado sin dispositivo; **nunca PASS**. No se afirma paridad visual sin captura.
15. Honestidad: el menú no afirma PASS físico/visual/global; el debug no oculta un `Failed` como OK.
