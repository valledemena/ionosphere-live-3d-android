# F6c Arcos WSPR Android — verificación previa (2026-12-12)

**F6c NO implementado en Android (sin capa WSPR); `assembleDebug BUILD SUCCESSFUL` sobre F6b commiteado; sin `PASS`.** Verificación de solo lectura; no código; no emulador; no commits/pushes/merges.

Categorías exclusivas: `CONFIRMADO`, `HIPOTESIS`, `NO VERIFICADO`, `NO MEDIBLE`. Ninguna equivale a `PASS`.

## Alcance y snapshot

- Worktree `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`; rama `feat/parity-desktop`; `HEAD 540da01` (`feat(parity): F6b satellites (TLE adapter + GL points)`), sobre `435a22c` (restauración GL), F6a `0f5e150`, F5 `d905a7b`, F4 `fcb6f59`, F3 `b45532f`. Árbol limpio al empezar.
- Único output de esta verificación: `whiteboard/wspr_verify_20261212.md`, UTF-8 sin BOM. No PowerShell para reescribir ficheros completos. No tocar código ni outputs concurrentes.
- Android leído: `data/source/TleAdapter.kt` (patrón proveedor F6b ya commiteado), `data/net/{HttpClient,OkHttpHttpClient,NetCache}.kt`, `data/DataTtl.kt` vía grep, `gl/GlobeRenderer.kt` (orden y capas F3–F6b), `core/HfTraceGeometry.kt` (arco/slerp y convención terrestre reutilizables), `ui/GlobeScreen.kt` (wiring F6b como patrón).
- Desktop en `C:\Users\unknown\Desktop\ionosphere-live-3d`: `src/Data/WsprAdapter.cpp` (+ `.h`), `src/Ionosphere/WsprArcs.cpp`. **No existen `tests/test_wspr_*.cpp`** (glob vacío); lo único WSPR en tests desktop son menciones en `test_hf_p533.cpp` (puntos de control/D-RAP) y `test_provider_status.cpp` (stale = 700 s > 600 s), verificadas por grep. El parseo y los arcos desktop **no tienen test puro dedicado**: hueco a cerrar en Android, no a heredar como probado.

## CONFIRMADO

### Estado actual Android: no hay capa WSPR

- Búsqueda `wspr|Wspr|WSPR` en `app/src`: **sin resultados**. No hay adapter, modelo de spot, geometría de arcos, renderer, sección HUD ni TTL WSPR. `DataTtl` no declara constante WSPR (las capas existentes son KP 90 s, aurora 5 min, DST 15 min, ionosondes 10 min/24 h/1 h/5 min).
- `GlobeRenderer` orden actual: stars, Earth, Moon, stations, slice, volume, F3 aurora, F4 magnetosphere, F5 solarWind, F6a HF, **F6b `drawSatellites()`**, atmósfera, PostProcessChain. F6c encajaría tras F6b y antes de atmósfera, apagado por defecto (patrón F3–F6b).
- F6b (referencia inmediata de cableado): `GlobeScreen` mantiene `satellites3d` con estado canónico en `HudStore`, `LaunchedEffect(view, satellites3d)` → `setShowSatellites`, y un segundo efecto que propaga con `nowMs` y publica `setSatelliteStates` filtrando `valid`. `GlobeRenderer.drawSatellites` pasa `mvp` (marco terrestre ya rotado en CPU por `SatelliteGeometry.propagate`) y limpia con lista vacía al apagar. F6c debe seguir el mismo patrón (estado en `HudStore`, invalidez al apagar, propagación fuera del hilo GL).

### Patrón de datos reutilizable (`data/net/*` + `TleAdapter` F6b)

- `HttpClient`: `suspend get(url, timeoutMs=25_000): HttpResult`, `ok = code in 200..299`, interfaz doblable en tests JVM. `OkHttpHttpClient`: `withContext(Dispatchers.IO)` + `execute()` bloqueante dentro de IO, timeouts 25 s, UA del proyecto, redirects seguidos por defecto.
- `NetCache`: `Outcome.Live/Cached(stale)/Failed`; `FileNetCache` hace E/S de fichero **síncrona sin cambio de dispatcher** en el hilo del llamante (riesgo si se llama desde main/GL; inocuo bajo el scope IO del `HudStore` en `MainActivity`).
- `TleAdapter.fetch()` commiteado: `suspend`, cache fresco responde sin red, solo guarda si `parsed.isNotEmpty()`, revalida al cargar, degrada a `Cached(stale=true)` sin techo o a `Failed`, `source` honesta. Advertencia heredada: su `parseTles` aún consume triples con `i+=2` + `i+=1` final (puede perder el nombre del siguiente satélite) — si F6c copia esa estructura de índices, copiará el bug.

### Modelo desktop de referencia

**Adapter (`WsprAdapter.cpp`):**

- Fuente única: `http://wsprnet.org/olddb?mode=html&band=all` (HTTP claro, 302→www, ~35 KB y ~53 filas verificados en vivo el 2026-10-26 según cabecera). Timeout curl 8 s, cancelación en vuelo al destruir, fetch en hilo worker con gate `fetching_` (un solo vuelo).
- Parseo HTML por máquina de estados mínima: filas `<tr…</tr>`, celdas `<td>/<th>` hasta cierre `</t`, `stripTags` + decodificación de entidades (`&nbsp;` etc.) + colapso de espacios. Solo filas con **14 celdas**; la cabecera `th` se descarta sola porque su celda 0 no es fecha.
- Columnas posicionales (14): `0 Date | 1 Call(TX) | 2 Frequency MHz | 3 SNR | 4 Drift | 5 Grid(TX) | 6 dBm | 7 W | 8 by(RX) | 9 loc(RX) | 10 km | 11 mi | 12 Mode | 13 Version`.
- Filtros por fila, en orden: fecha `YYYY-MM-DD HH:MM` legible (`parseDateUtc`, sin segundos, validación de rangos por campo); `now-t > 600 s` → caducado; `t > now+300 s` → futuro imposible; frecuencia → banda por tabla `WSPR_DIAL` (14 centros, tolerancia ±0,15 MHz si dial <30 MHz y ±1,0 MHz si ≥30 MHz; fuera → fila fuera); grids Maidenhead TX/RX válidos (4 u 6 caracteres) o fila fuera. `km` (celda 10) y SNR (celda 3) se parsean pero **el renderer no los usa** para dibujar.
- Maidenhead: centro de celda. 4 caracteres: `lon = (L1)*20-180 + d1*2 + 1`, `lat = (L2)*10-90 + d2 + 0,5`. 6 caracteres: subcelda 24×24, `+ (sub+0,5)/24` en lat y `/12` en lon. Rangos: letras campo `A–R`, dígitos `0–9`, subletra `A–X`.
- Tope: `kSpotCap=40` spots (los 40 primeros válidos en orden de página). `valid = spots.isNotEmpty()`; sin red el snapshot no se toca (nunca sintéticos); con respuesta sin spots queda `valid=false` con nota `sin spots`.

**Renderer (`WsprArcs.cpp`):**

- Una sola pasada `GL_LINES`, pos3+RGBA4 (7 floats/vértice, stride 28), shader `u_projection*u_view`. Capas de estado las fija el bloque de overlays de `App.cpp` en desktop (en Android debe fijarlas la propia capa, ver trampas).
- Por arco: `32` segmentos (64 vértices), máx. `40` arcos → tope `2560` vértices. Dirección slerp entre vectores unitarios TX/RX (`latLonToUnit`, convención del motor `phi=π/2-lat`, `theta=π-lon`). Radio dibujado `r(t)=1,03 + 0,06·sin(πt)·min(1,ang/2)` con `ang=acos(clamp(dot))`: extremos a `1,03 R_E`, abombamiento máximo `0,06` en trayectos largos. Es altura **ilustrativa**, no altura de capa F2 calculada.
- Color por banda fijo (mapa literal): 160m `(0.55,0.35,1.00)`, 80m `(0.35,0.50,1.00)`, 60m `(0.30,0.80,1.00)`, 40m `(0.20,0.90,0.70)`, 30m `(0.30,0.95,0.40)`, 20m `(1.00,0.85,0.20)`, 17m `(1.00,0.65,0.15)`, 15m `(1.00,0.45,0.10)`, 12m `(1.00,0.30,0.30)`, 10m `(1.00,0.20,0.50)`, 6m `(0.90,0.30,1.00)`, desconocida `(0.60,0.60,0.60)`. Nota: 2200m/4m/2m de la tabla dial caen en gris por defecto (sin entrada en el mapa).
- Alfa por edad: `alpha = 0,80 · clamp(1-age/600, 0,12, 1)` con `age=max(0, now-t)`. Rebuild solo si cambia conteo, `maxT` o el paso de fade por minuto; sin spots → `vertexCount=0` y no dibuja.

## (1) Trampas concretas

### Red en main thread / hilo GL

1. El HTML son ~35 KB y el parseo es O(filas×celdas) con construcción de strings: hacerlo en main o en `onDrawFrame` bloqueará frames. Igual que F6a/F6b: fetch+parseo en IO/Default (el `withContext(IO)` de `OkHttpHttpClient` solo cubre el HTTP; `FileNetCache` y el parseo necesitan el scope correcto), y publicar una lista inmutable al renderer. La geometría de arcos (≤40×64 vértices) es barata, pero su rebuild debe seguir siendo por cambio de firma, no por frame.
2. Sin gate de un solo vuelo ni cancelación: dos fetch solapados (p.ej. tick del `HudStore` + recomposición) duplican red y pueden publicar fuera de orden. Desktop usa `fetching_` atómico + cancelación al destruir; en Android, el TTL del `HudStore` más un guardia equivalente cubren el caso si el adapter cuelga de ahí.
3. **Cleartext:** la URL desktop es `http://`. En Android (targetSdk ≥28) el cleartext está bloqueado por defecto: hay que usar `https://www.wsprnet.org/...` (verificar que el host sirve el mismo `olddb` por TLS; **no verificado** en esta tarea) o declarar excepción en `networkSecurityConfig` (no recomendado). No copiar la URL HTTP tal cual.

### HTML frágil

4. Columnas **posicionales**: si WSPRnet reordena, añade o quita una columna, todo el parseo se desplaza en silencio y los grids se leen de la columna equivocada (fallo silencioso, no crash). Mitigación: validar la fila completa (fecha + banda + ambos grids) antes de aceptar — el desktop ya lo hace, y hay que mantenerlo — y contar descartes en la nota de estado.
5. La máquina de estados no cubre: tablas anidadas, `colspan`, `<td>` sin cierre, `</tr>` ausente (toma el resto del documento como una fila), entidades más largas de 7 caracteres (quedan literales), ni páginas de error/rate-limit con HTTP 200 (cero filas válidas → `sin spots`, honesto pero indistinguible de «sin spots reales» sin contar descartes).
6. La cabecera usa `<th>`: el parser cuenta `th` como celda y la descarta por fecha ilegible; si una futura cabecera trajera una fecha en la celda 0, entraría como spot. Mantener la exigencia de fecha+banda+grids como única puerta.
7. `parseFloatOr` devuelve fallback `0` ante basura: una frecuencia ilegible → `0` → `bandForFreq` vacío → fila fuera (seguro); un SNR ilegible → `0,0` silencioso (solo afecta a datos no dibujados). En Kotlin, `toFloatOrNull` + descarte explícito es más honesto que el fallback.

### Spot sin coords, edad negativa/futura

8. Sin grid válido (4/6 caracteres, rangos `A–R`/`0–9`/`A–X`) la fila se descarta entera: **nunca** sustituir por `(0,0)` (Golfo de Guinea) ni por el centroide del TX. El centro de celda Maidenhead es la única posición disponible: resolución 2°×1° (4 car.) o 5′×2,5′ (6 car.) — el arco nace/muere en el centro, no en la estación real; declararlo.
9. **Edad negativa:** un spot con `t>now` hasta +300 s se acepta (holgura de reloj); su alfa usa `age=max(0,…)` → alfa máximo. Más allá de +300 s se descarta. En Android: no propagar edades negativas a UI ni a ordenaciones; clamp a 0 solo para el fade, rechazo para la aceptación.
10. **Caducidad en dos capas:** el parser descarta `age>600 s` al descargar, pero el renderer desktop nunca apaga un arco por edad: el alfa cae a suelo `0,12·0,80=0,096` y se queda ahí hasta el siguiente fetch (verificado: `age=7200` → alfa `0,096`, igual que a `age=600`). Si el fetch en Android se pausa (capa apagada, TTL largo, sin red), quedan arcos zombis al 9,6 % para siempre. Decisión explícita: o se respeta el suelo desktop declarándolo, o se cortan a 0 al cumplir 600 s en el renderer. No dejarlo implícito.
11. Resolución de fecha de 1 minuto (sin segundos): la edad real tiene ±60 s de incertidumbre; el paso de fade por minuto del desktop ya lo asume. No ordenar spots por `t` esperando precisión de segundos.

### Arcos antipodales y degenerados

12. **Antípoda exacta:** `ang=π` ⇒ `sinAng≈0` ⇒ rama de fallback `normalize(mix(a,b,t))`; en el punto medio `mix=0` y normalizar el cero es indefinido (NaN en la práctica). El arco antipodal (p.ej. grids `AA00aa`↔`RR99xx`, centros casi antípodas) puede emitir NaN. En el puerto: decidir un eje perpendicular determinista cuando `|sinAng|<ε` **y** `dot<0`, o descartar el arco declarando el descarte; nunca `normalize(0)`.
13. **Mismo grid TX=RX** (`ang=0`): la misma rama de fallback dibuja un punto/segmento degenerado con `bulge=0`; debe filtrarse por distancia mínima (el `km` de la fila o `ang` mínimo) o se dibuja un garabato en un punto.
14. `acos(clamp(dot,-1,1))` es impreciso cerca de `ang≈0` y `ang≈π`; para distancias cortas/largas preferir `atan2(|a×b|, a·b)` (como ya hace `HfTraceGeometry` en su slerp). El `bulge=min(1,ang/2)` alcanza 1 desde `ang≥2 rad` (~12 742 km): más allá, trayectos más largos no abomban más (declarado, ok).
15. Extremos a `1,03 R_E`, no a superficie: el arco **no toca** TX/RX en el globo; visualmente flota ~190 km. Es la convención desktop; no «corregirla» a `1,0` sin declararlo, porque cambia la lectura de oclusión tras el globo.

### Estado GL

16. Desktop delega blend/depth a `App.cpp`; en Android la capa debe fijarlos ella misma con el patrón restaurado de `435a22c` (`captureState/restoreState` de `HfTraceRenderer`/`SatellitesRenderer`): capturar blend+factores+ecuación, depth test/mask/func, `PROGRAM`, `VAO`, `ARRAY_BUFFER`; nada de reseteos ciegos. Aditivo si se decide: `ONE,ONE` + `glBlendEquation(GL_FUNC_ADD)`.
17. `DEPTH_TEST=ON`, `DEPTH_MASK=OFF`: los arcos a `1,03–1,09 R_E` deben ocultarse tras el globo en la cara oculta. F3–F6b no escriben depth (salvo Earth), así que ningún arco F6c queda contenido por otra capa: el orden de dibujo (tras F6b, antes de atmósfera) manda.
18. Formato: desktop usa pos3+RGBA4 (7 floats, stride 28) con alfa por vértice; las capas Android F3–F6b usan pos3+color3 (6 floats, alfa vía `uOpacity` global). Si F6c necesita alfa **por arco**, o se adopta RGBA4 o se multiplica el color por el alfa en CPU (equivalente aditivo). No mezclar: declarar stride y offsets.
19. Checks que no deben repetirse de capas anteriores: `program/vao/vertexBuffer != 0`, locations de atributos/uniforms `≠ -1`, `count` par en `GL_LINES`, finitud de `mvp` y de todo vértice emitido. Sin spots: no tocar GL (igual que `vertexCount==0` desktop).
20. Lifecycle: release al recrear superficie y `dispose` al desmontar; snapshot inválido → cero vértices y nunca el buffer anterior. El rebuild debe ser por firma (conteo + `maxT` + paso de fade), como en desktop.

## (2) Invariantes sin GPU (calculados de las fórmulas desktop)

1. **Color por banda conocido (tabla §CONFIRMADO):** verificar los 11 colores declarados + gris por defecto en test JVM puro de la función de color. Casos: `14,0956 MHz→20m (1,00,0,85,0,20)`; `7,0386→40m`; `50,293→6m`; frecuencia a exactamente `dial+0,15` es **inestable en coma flotante** (en `float`, `14,2456` ya cae fuera: `|14,2456-14,0956|>0,15` por representación) — el borde inclusivo decimal no es reproducible tal cual; declarar tolerancia con epsilon o aceptar el descarte en el borde.
2. **Centros Maidenhead conocidos:** `AA00aa→(-89,97917,-179,95833)`, `JN58→(48,5,11,0)`, `JN58td→(48,14583,11,625)`, `IO91wm→(51,52083,-0,125)`, `RR99xx→(89,97917,179,95833)`. Rechazo: `SS99` (fuera de `A–R`), `JN58tz` (`z>X`), longitudes ≠4/6.
3. **El arco pasa por sus extremos:** `pointAt(0)=1,03·â` y `pointAt(1)=1,03·b̂` con `â,b̂` unitarios TX/RX; la dirección en `t=0,5` es la bisectriz slerp. Radio máximo: extremo `1,03`, centro `1,03+0,06·min(1,ang/2)` (cuarto de circunferencia: `1,0771`; antipoda: `1,09` si no se descarta).
4. **Simetría TX↔RX:** `ang(A,B)=ang(B,A)` y `pointAB(t)=pointBA(1-t)` en la rama slerp; el bulge `sin(πt)` es simétrico. La distancia `greatCircleKm` de `HfTraceGeometry` debe coincidir con `ang·6371` salvo tolerancia de redondeo (mismo `R`), y el campo `km` de la fila **no** entra en la geometría.
5. **Finitud y degenerados:** barrido de pares (mismo grid, 1000 km, cuarto, casi-antípoda, antípoda exacta, polos `AA00aa`/`RR99xx`) sin NaN/Inf en ningún vértice; el caso antípoda tiene comportamiento **declarado** (descartes o eje perpendicular), nunca `normalize(0)`.
6. **Cap y forma:** spots aceptados ≤40 (los primeros válidos en orden de página); vértices ≤ `40·32·2=2560`; en formato Android pos3+color3: `2560·6=15 360 floats` (61 440 bytes); `count` par siempre (pares de `GL_LINES`).
7. **Alfa por edad:** `a(0)=0,80`, `a(300 s)=0,40`, `a(≥600 s)=0,096` (suelo desktop) — o `0` si se declara el corte; spot futuro dentro de holgura (`t=now+120`) → `0,80`; spot a `now+301` → rechazado en parseo.
8. **Determinismo:** misma lista de spots + mismo `nowUtc` → mismo buffer, byte a byte (sin reloj interno en la geometría pura).

## (3) Checklist exacto de aceptación F6c

### Pure (JVM, sin GL, sin red)

1. [ ] `maidenheadToLatLon`: casos §2.2 exactos a 1e-6; rechazos `SS99`, `JN58tz`, longitudes 2/5/8, espacios internos tolerados como en desktop o declarados.
2. [ ] `bandForFreq`: centros de dial de las 14 bandas + fuera de banda; borde `dial±tol` con la regla de coma flotante declarada.
3. [ ] `parseTable` con HTML fixture: cabecera `th` descartada; fila corrupta no invalida el resto; caducado `>600 s` fuera; futuro `>+300 s` fuera; `now-t` negativo nunca propagado; tope 40 en orden de página.
4. [ ] Geometría de arco: extremos en `1,03·â/1,03·b̂`, centro slerp, radio según §2.3, simetría TX↔RX y formato/cap de §2.6.
5. [ ] Degenerados: mismo grid, antípoda exacta y casi-antípoda con comportamiento declarado y finitud total.

### Adapter / red / threading

6. [ ] Solo IO/Default: HTTP (con `withContext(IO)`), parseo y cache fuera de main y del hilo GL; un solo vuelo con guardia; cancelación al parar si aplica.
7. [ ] HTTPS verificado contra `www.wsprnet.org` (o excepción cleartext declarada y justificada); redirects seguidos; timeout acotado.
8. [ ] Degradación honesta: sin red → `Cached` acotada o `Failed`, `sin spots` visible, nunca spots sintéticos ni `(0,0)` por defecto; `source`/`fetchedAtMs` hasta la UI.
9. [ ] TTL de spots (600 s) y de snapshot declarados como constantes `DataTtl`-equivalentes, con el suelo/corte de alfa de §2.7 decidido y escrito.

### Renderer GLES reproducible

10. [ ] Marco único declarado: escena terrestre + `mvp` (CPU) — sin doble rotación ni `u_gmst` residual.
11. [ ] Formato declarado (RGBA4 o color3 pre-multiplicado), stride/offsets comprobados; `program/vao/vertexBuffer/locations` chequeados; sin spots no se toca GL.
12. [ ] Estado capturado y restaurado (patrón `435a22c`): blend+ecuación, depth test/mask/func, `PROGRAM`, `VAO`, `ARRAY_BUFFER` idénticos a la salida.
13. [ ] `DEPTH_TEST=ON`/`DEPTH_MASK=OFF`: cara oculta del globo oculta los arcos; orden tras F6b y antes de atmósfera.
14. [ ] Lifecycle: recreación de superficie y dispose liberan handles; snapshot inválido → cero vértices, nunca el buffer anterior.

### Build y evidencia

15. [ ] `.\gradlew.bat assembleDebug` con `JAVA_HOME`/`ANDROID_HOME` en snapshot estable, `BUILD SUCCESSFUL`, y tests JVM F6c citados con conteos.
16. [ ] Sin `PASS` de render/físico sin captura GPU reproducible.

## HIPOTESIS

- `HfTraceGeometry.arcPoint` (slerp doble probado en F6a) puede reutilizarse para los arcos cambiando el radio por el perfil `1,03+bulge`; no verificado contra el slerp float32 desktop, sobre todo cerca de la antípoda (la versión Android usa `atan2`, más estable).
- El endpoint `https://www.wsprnet.org/olddb?...` servirá la misma tabla que el HTTP desktop; **no verificado** (sin red en esta tarea).
- Colgar el adapter del `HudStore` (scope IO, TTL) encajará como F6b; la sección HUD nueva seguiría el patrón de toggles F3–F6b.

## NO VERIFICADO

- Todo runtime F6c en Android: no existe adapter, geometría, renderer ni wiring en este snapshot.
- Parseo contra HTML real actual de WSPRnet (la verificación en vivo citada en la cabecera desktop es de 2026-10-26 y el formato pudo cambiar; el `http` claro tampoco se ha probado en Android).
- Render, screenshots, `glGetError`, restauración runtime y regresión F1–F6b con la capa encendida.
- Cortesía/rate-limit del servicio: el desktop no declara backoff para WSPR; frecuencia de fetch segura no medida.

## NO MEDIBLE

- Cobertura/calidad real de spots disponibles en un instante dado: depende del servicio externo, no medible en esta verificación.
- Coste de parseo del HTML completo y tiempo de frame con 40 arcos: sin ejecutar.

## Build evidence

Comando (worktree, `JAVA_HOME` + `ANDROID_HOME`):

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'; $env:ANDROID_HOME='C:\Users\unknown\AppData\Local\Android\Sdk'; .\gradlew.bat assembleDebug --console=plain
```

- Resultado observado: **`BUILD SUCCESSFUL in 3s`** (37 tareas, todo `UP-TO-DATE` sobre el commit F6b `540da01`). Es evidencia solo de que el árbol parte compila; F6c no existe aún en código.
- Invariantes numéricas de §2 calculadas con Python real (`pythoncore-3.11-64`) replicando las fórmulas desktop (Maidenhead, banda, bulge, alfa, cap), no ejecutando código Android todavía inexistente.

**Recomendación:** no dar F6c por verificado. Primero adapter+geometría puros con tests de §3.1–5 (cerrando el hueco de tests desktop), renderer con el patrón GL de `435a22c`, y decisión escrita sobre HTTPS, suelo de alfa y antípodas.
