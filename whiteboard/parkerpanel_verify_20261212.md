# F7b Panel Parker Android — verificación previa (2026-12-12)

**F7b NO implementado en Android (sin panel Parker ni módulo puro); `assembleDebug BUILD SUCCESSFUL` sobre F7a commiteado; sin `PASS`.** Verificación de solo lectura; no código; no emulador; no commits/pushes/merges.

Categorías exclusivas: `CONFIRMADO`, `HIPOTESIS`, `NO VERIFICADO`, `NO MEDIBLE`. Ninguna equivale a `PASS`.

## Alcance y snapshot

- Worktree `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`; rama `feat/parity-desktop`; `HEAD 648fd87` (`feat(parity): F7a output grade pass`), sobre F6c `12b6ea2`, F6b `540da01`, endurecimiento GL `435a22c`, F6a/F5/F4/F3. Árbol limpio al empezar.
- Único output de esta verificación: `whiteboard/parkerpanel_verify_20261212.md`, UTF-8 sin BOM. No PowerShell para reescribir ficheros completos. No tocar código ni outputs concurrentes.
- Android leído: `ui/hud/HudPanel.kt`, `ui/hud/HudStore.kt`, `data/model/SpaceWeatherData.kt`, defaults de viento en `data/source/SpaceWeatherAdapter.kt` (grep), y como contexto el espiral 3D ya existente en `core/SolarWindGeometry.kt` (F5, leído en su tarea).
- Desktop en `C:\Users\unknown\Desktop\ionosphere-live-3d`: `src/UI/ParkerPanel.cpp`, `src/Data/ParkerMath.h`, `src/Data/ParkerMath.cpp`, `tests/test_parker.cpp` (completo).

## CONFIRMADO

### Estado actual Android: no hay panel Parker

- `HudPanel` tiene secciones KP/Dst/foF2/punto/cortina/volumen y toggles 3D aurora/magnetosfera/viento/HF/sats/WSPR más grade. **Sin sección Parker**, sin Canvas de espiral y sin módulo puro `ParkerMath` en `core/`.
- Lo único «Parker» en Android es la espiral **3D** F5 (`SolarWindGeometry.buildParkerSpiral`): 12 brazos × 64 segmentos en el plano XZ, `r0=8 R_E`, velocidad **fija interna 400 km/s** (no usa `speed` vivo), paso `k` calculado de esa constante con fallback declarado. Es otra cosa: visual en `R_E`, no el esquema 2D en AU del panel desktop. No reutilizarla como dato del panel sin declarar el cambio de semántica.
- El panel actual se refresca por polling de presentación: `HudPanel` guarda `kpEntry/dstEntry/fof2Entry` en `remember` y un `LaunchedEffect(store)` los relee cada 1 s (la red la throttlea el `HudStore` por TTL). Todo lo que cuelgue del mismo estado se recompone a ese ritmo; lo que lea el store fuera de ese tick no se refrescará solo.
- El panel es una `Column` con `verticalScroll` y `heightIn(max = 84 %)` sobre `BoxWithConstraints` (dejando libres los 132 dp de la TimeBar inferior). Una sección nueva compite por ese alto: el plot desktop (110–260 px con mínimos) debe adaptarse o quedará cortado en pantallas pequeñas.

### Datos disponibles en Android para el panel

- `SpaceWeatherData.wind: SpaceWeatherWind(speed: Double, bt, bz, bx, density, t: String?, source)` — **no nulables** salvo `t`. El adapter rellena ausencias con `0.0` (`speed = speedRow?.dbl("proton_speed") ?: 0.0`, `bx = n2.bx ?: 0.0`, ídem densidad): un `0,0` de `speed` significa, salvo prueba contraria, «sin fila», no «viento parado medido».
- `SpaceWeatherData.mag.series: List<BxSeriesPoint(t: Long, bx: Double)>` — la serie Bx para cruces de sector existe en el modelo, con `t` en **milisegundos** (ojo al port: desktop usa segundos).
- `HudStore.kp()` devuelve `HudEntry<SpaceWeatherData>?` con `outcome` (`Live/Cached/Failed`), `source` dentro del payload y `fetchedAtMs` en el outcome; la etiqueta de edad (`ageLabel`) ya la presenta `SectionHeader`. El panel Parker debe consumir ese mismo entry: nada de fetch propio (patrón del resto de secciones).

### Modelo desktop de referencia (`ParkerMath` + `ParkerPanel` + test)

- **Esquema declarado 2D** (panel cenital, plano eclíptico): Sol en origen, Tierra **fija** en `(1,0) AU`, espiral como foto instantánea con la `v_sw` viva. 1 AU no cabe en la vista 3D en `R_E`: por eso desktop no tiene capa 3D Parker, solo panel. En Android igual: si F7b dibuja algo en el globo, debe declararse como otro esquema (el F5 ya existe con otra semántica).
- Fórmula pineada Parker 1958: `lag(r) = (r·AU_KM/v/86400)/25,38·360` grados, `AU_KM=1,496e8`, rotación sideral `25,38 d`. Brazo: `r∈[0,05,1,5] AU` en `n+1` puntos (panel usa `n=64` → 65 puntos), `phi(r)=lag(1)-lag(r)` (en Tierra `phi=0`), `x=r·cos(phi)`, `y=r·sin(phi)`. `v<=0` o no finita → `lag=0` y brazo degenerado sobre `+X` sin NaN (geometría pura), pero el **panel no lo dibuja**: sin viento válido muestra «Waiting for live solar wind…» y nada más.
- Polaridad declarada por signo de Bx: `bx>=0 → "toward"`, `bx<0 → "away"` (convención, no medición de sector). Brazo gris y texto «Polarity: no Bx data» si no hay Bx.
- Cruces de sector: cambio de signo entre muestras adyacentes con `0=toward`; huecos `>2 h` ignorados (sin cruce afirmado); muestras no finitas o tiempos no ascendentes ignorados; salida ascendente con el epoch de la muestra **nueva**. El panel solo anuncia el último cruce real dentro de **6 h**, con hora UTC `HH:MM` (`--:--` si no hay fecha utilizable).
- Encuadre del panel: bbox real de los puntos (Sol/Tierra/brazo) + `pad 0,14 AU`, escala 1:1 x/y limitada (`pxAu∈[6,140]`), anillos `0,5/1,0/1,5 AU` con etiqueta solo si cabe, clip al rect del plot. Textos: `v_sw`, `lag at 1 AU`, polaridad, cruce reciente, pie con el esquema declarado y el aviso «sin viento no hay espiral».
- Test desktop `test_parker.cpp` (puro, sin GL/red): lag exacto a `v=400` y rango `61,0–61,8°`, escalado lineal con `r`, 65 puntos con `phi≈0` en `r=1`, signos de `phi` interior/exterior, `v=0/-400/NaN` degenerado finito, polaridad con `0=toward`, cruces con hueco `>2 h` ignorado y borde `=2 h` válido, y finitud para `v=300..800`.

## (1) Trampas

### Datos stale y viento ausente

1. **Stale honesto o nada:** consumir `kp()` tal cual: `Failed`/sin entry/agente en `Cached(stale=true)` debe mostrar edad y degradar el panel (aviso), no dibujar la espiral como si fuera viva sin más. La espiral usa la velocidad **del payload**, no la del instante de composición: si el payload tiene minutos y la velocidad cambió, el brazo es una foto de ese dato; la UI debe enseñar `source`/edad como el resto de secciones (`SectionHeader` ya lo hace en KP).
2. **Velocidad 0/negativa = sin viento, no espiral recta:** el adapter rellena ausencias con `0,0`. Gate obligatorio antes de dibujar: `speed.isFinite() && speed>0` (como el `hasWind` desktop). Dibujar el brazo degenerado `phi=0` de la geometría pura sería inventar una espiral radial. Tampoco «sanea» la velocidad a 400 (eso hace el espiral 3D F5 para su visual; en el panel sería dato inventado).
3. **Replay vs vivo:** el panel Android recibe `epochMs` de escena (replay). El viento del payload es el vivo descargado; mezclarlo con la época replay sin declarar produce un esquema incoherente (Sol/Tierra de replay con viento de ahora). Declarar: panel solo-vivo, o muestrear la serie a la época si el dato lo permite. El desktop no tiene replay en este panel.
4. **Bx stale o ausente:** sin Bx válido → brazo gris y «no Bx data» (desktop). Con Bx presente pero serie vacía/irregular, polaridad presente y cruces «ninguno»: distinguir los tres estados. Cruce anunciado solo si es real y ≤6 h; nunca sintetizar frontera por cambio de polaridad actual.

### Velocidad 0/negativa y overflow de phi

5. **Overflow de `phi` con v pequeña positiva:** `lag(1)` escala como `1/v`: `v=1 km/s → 24 560°`, `v=0,01 → 2 456 002°`. En `Double` (desktop) `cos/sin` siguen siendo finitos, pero en Android el dibujo va en `Float`: a `2,4e6` grados el paso de un `Float` ya es ~0,25° y al convertir a radianes el error angular destruye la forma (y el bbox se calcula sobre puntos ya degradados). Mitigación obligatoria en el puerto: reducir `phi` módulo 360° **antes** de `cos/sin` (en `Double`) o acotar `v` a un rango físico declarado (p.ej. el ya usado en F5, `[50,2000] km/s` daría `lag∈[12,3°, 491°]`, todavía >360 en el extremo bajo: reducir módulo igualmente).
6. **`v` diminuta pero positiva pasa el gate desktop** (`>0` finito): el panel desktop dibujaría una espiral hiper-enrollada. En Android decidir: o se replica (con reducción modular) o se declara un mínimo físico y se trata `v` bajo mínimo como «sin viento utilizable». No dejarlo al azar del `Float`.
7. `phi` crece lineal con `r`: `phi(r)=lag1·(1-r)`. Para `v=400`, `phi(0,05)=+58,33°`, `phi(1,5)=-30,70°`. Signo: positivo hacia dentro (pie del brazo), negativo fuera. Invertir el signo espeja la espiral (el brazo partiría del lado equivocado de la Tierra).
8. `espiralPoints` con `n<1` produce 2 puntos (degenerado): el panel usa `n=64` fijo; en Android, `n` debe ser constante declarada y testeada (panel: 65 puntos), no dependiente del tamaño en px sin acotar (densidad de espiral: ver siguiente).

### Densidad de la espiral y encuadre

9. Muestreo **uniforme en `r`**, no en ángulo ni en longitud de arco: la separación angular entre puntos crece con `r` (Δphi constante por paso en `r`, pero el arco euclídeo por segmento crece fuera). Con 64 tramos el error de cuerda es sub-pixel en el panel desktop; si Android reduce `n` por pantallas pequeñas, el exterior se angulariza antes. Declarar `n` y no bajarlo sin test visual.
10. Encuadre: bbox + pad con escala 1:1 y clamps (`pxAu∈[6,140]`, `spanX≥1,4 AU`, `spanY≥0,9 AU`, plot 120×90 mínimo). Sin esos clamps, un `v` extremo (brazo muy enrollado) colapsa la escala o saca Sol/Tierra del plot. La Tierra va **siempre** en `(1,0)`: si el bbox la deja fuera por un bug de encuadre, el esquema miente.
11. No confundir con la espiral 3D F5 (brazos en `R_E`, `r0=8`, `v=400` fija): mezclar constantes entre ambas (radio en AU vs `R_E`, `k` de paso vs `lag`) produce un panel con aspecto correcto y números falsos.

### Polaridad y cruces (incluido un bug documentado en desktop)

12. **Comment-vs-code en `sectorPolarity(NaN)`:** la cabecera dice «0 exacto y NaN caen en toward», pero el código es `(bx>=0)?toward:away` y en C++ `NaN>=0` es **falso** → devuelve `"away"`. El test no cubre NaN. En el puerto Kotlin hay que decidir y testear explícitamente: NaN debe tratarse como **sin dato** (no como toward ni away), porque además `findCrossings` sí ignora muestras NaN. No portar el comentario; portar una regla corregida y declarada.
13. `0,0` exacto cuenta como `toward` y no rompe la serie (regla pineada, testeada: `+,0,-` cruza solo en el primer negativo). Huella importante: un Bx en cero sostenido no es cruce.
14. Huecos `>2 h`: sin cruce afirmado aunque haya cambio de signo entre extremos. Borde `=2 h` sí cruza (test). En Android, `mag.series` en **ms**: convertir a segundos una sola vez al borde (división por 1000 en el adapter/modelo), no mezclar unidades en `findCrossings`.
15. Muestras no ascendentes en tiempo se ignoran por parejas (desktop `dt>0` exigido); una serie desordenada produce cero cruces, no cruces falsos. El panel solo anuncia el último dentro de 6 h **respecto al `now` de presentación**, con `age ∈ [0,6h]`; cruces futuros (reloj) fuera.

### Estado Compose

16. **Reloj y recomposición:** la sección debe leer el mismo `kpEntry` con tick de 1 s del panel (o su propio `LaunchedEffect` con `delay`, patrón existente). Leer `HudStore` directamente en el cuerpo sin estado no recompone al llegar datos nuevos: el panel quedaría congelado en el primer frame. Nada de `System.currentTimeMillis()` durante la composición sin tick que lo invalide (además rompe previews/tests).
17. **Cómputo en composición:** `spiralPoints` (65 puntos) y `findCrossings` (sobre la serie completa) son baratos pero deben memoizarse con `remember(speed, serie)` (o `derivedStateOf`): recalcularlos en cada recomposición de 1 s es tolerable hoy (65 trig. + serie corta), pero el `Canvas` no debe asignar listas nuevas por frame de animación. Dibujar con `Path` construido en `remember`, no en el bloque `draw`.
18. **Tamaño/disponibilidad:** usar `BoxWithConstraints`/tamaño disponible como el resto del panel; si el alto útil tras KP/DST/foF2 y toggles queda bajo el mínimo de plot (~90–110 dp), mostrar solo texto (v/lag/polaridad) sin plot, nunca un Canvas de tamaño 0 o negativo (el `pxAu` desktop asume plot positivo).
19. **Tema/accesibilidad:** colores por polaridad (rojo toward/azul away/gris sin Bx en desktop) no deben ser la única señal: el texto «Polarity: toward/away/no Bx data» ya viaja en texto; mantenerlo. El esquema debe llevar el pie declarado («2D schematic, Earth fixed at (1,0)…») visible, no solo en tooltip (en Android no hay hover: el tooltip desktop no existe en táctil).
20. **Estado al rotar/apagar:** visibilidad y scroll siguen el patrón actual (`remember` sin `rememberSaveable` en las secciones 3D): se acepta el reset existente, pero los datos deben rehidratarse desde el `HudStore` sin fetch nuevo al recomponer.

## (2) Invariantes sin UI (valores calculados de las fórmulas pineadas)

Con `AU_KM=1,496e8`, `ROT=25,38 d`, `lag(v,1AU)= (AU/v/86400)/25,38·360`:

1. **Radio crece con phi recorrido / puntos finitos:** `r_i = 0,05 + 1,45·i/n` monótono creciente; `phi(r)=lag1·(1-r)` lineal decreciente en `r`. Para `v=400`: `lag1=61,400°`; `phi(0,05)=+58,330° → (x,y)=(0,0263,0,0426)`; `phi(1)=0 → (1,0)`; `phi(1,5)=-30,700° → (1,2898,-0,7658)`. Todo punto finito y `|x|,|y|≤r` (con `x²+y²=r²`).
2. **Periodo/escala del lag:** `lag(300)=81,867° > lag(400)=61,400° > lag(800)=30,700°`; `lag(v,0,5)=lag(v,1)/2` exacto (lineal en `r`); `lag(2000)=12,280°`, `lag(50)=491,200°` (ya >360: `phi` debe reducirse módulo 360 antes de trigonometricar en `Float`).
3. **Simetría angular:** `phi(1+d) = -phi(1-d)` para todo `d` (verificado: suma ≈0 a 1e-13). La espiral es antisimétrica en ángulo respecto a `r=1`; un test debe comprobar `phi(1+d)+phi(1-d)=0` y `x(1)=1,y(1)=0` con tolerancia de muestreo (`<0,5°`, `<0,02 AU` con `n=64`, como el test desktop).
4. **Degenerados sin NaN:** `v=0/-400/NaN/+Inf` → `lag=0`, brazo sobre `+X` (`phi=0,y=0,x=r`), todo finito; el **panel** no lo dibuja (gate separado, invariante de UI, no de geometría).
5. **Polaridad y cruces:** `polarity(0)=toward`, `(+)=toward`, `(-)=away`, `NaN=sin dato` (corrección declarada vs desktop); serie `+,-,+,-` → 3 cruces en los epochs nuevos; hueco `>2h` → 0; `=2h` → 1; `+,0,-` → 1 en el negativo; vacía/una muestra/no ascendente → 0.
6. **Determinismo:** mismos `(v,n)` → mismos puntos; `n<1` se acota a 1 (2 puntos) sin excepción.

## (3) Checklist exacto de aceptación F7b

### Pure (JVM, sin UI)

1. [ ] `spiralLagDeg`: `v=400→61,400°±0,5` y en `(61,0,61,8)`; monotonía `300>400>800`; lineal en `r` (`r=0,5` mitad); `v≤0/NaN/Inf→0`.
2. [ ] `spiralPoints(v=400,n=64)`: 65 puntos, `r0=0,05`, `r64=1,5`, punto `r≈1` con `|phi|<0,5°`, `x≈1±0,02`, `y≈0±0,02`; signos de `phi` interior/exterior; `|x|,|y|≤r`.
3. [ ] `v∈{0,-400,NaN,±Inf}`: geometría finita y degenerada; `n<1→1` sin crash; `v` diminuto positivo (0,01–1) finito tras reducción modular de `phi`.
4. [ ] Polaridad: `0→toward`, `NaN→sin dato` (regla corregida y testeada, distinta del comentario desktop).
5. [ ] `findCrossings`: casos §2.5 completos, con tiempos en **segundos** ya convertidos en el borde (test con `t` en ms de entrada si la conversión vive en el modelo).

### Panel Compose

6. [ ] Gate de viento: `speed` no finito/`<=0`/ausente ⇒ «sin viento» sin espiral y sin `400` inventado; `Cached(stale)` muestra edad y degrada; `Failed` muestra unavailable.
7. [ ] Sin Bx válido ⇒ brazo gris + «no Bx data»; polaridad solo con Bx finito; cruce anunciado solo si real y ≤6 h, con hora UTC o `--:--`.
8. [ ] Refresco: datos nuevos del `HudStore` aparecen sin relanzar la pantalla (tick de 1 s existente), sin fetch propio; replay declarado (solo vivo o muestreo explícito).
9. [ ] Layout: plot adaptive con mínimos (sin Canvas ≤0), escala 1:1 con clamps de encuadre, Tierra siempre en `(1,0)` dentro del borde, pie del esquema visible sin hover.
10. [ ] Cómputo memoizado por `(speed, serie)`; ningún `System.currentTimeMillis()` suelto en composición; rotación no pierde el panel (rehidrata del store).

### Build y evidencia

11. [ ] `.\gradlew.bat assembleDebug` con `JAVA_HOME`/`ANDROID_HOME` en snapshot estable, `BUILD SUCCESSFUL`, tests JVM F7b citados con conteos.
12. [ ] Captura del panel con viento válido, sin viento y sin Bx anexada o descrita; sin `PASS` sin esa evidencia.

## HIPOTESIS

- El puerto Kotlin de `ParkerMath` con `Double` interno y reducción de `phi` antes de `Float` reproducirá los invariantes desktop; no verificado porque el módulo no existe aún en Android.
- La serie `mag.series` tendrá densidad y huecos compatibles con la regla de 2 h; no inspeccionada contra datos reales en esta tarea.
- El tick de 1 s existente basta para el panel sin recomposiciones extra; no medido en dispositivo.

## NO VERIFICADO

- Todo runtime F7b: no hay módulo puro, sección ni Canvas en este snapshot; el espiral 3D F5 no es el panel.
- Dibujo real (escala, recortes, legibilidad) y comportamiento con viento extremo o serie Bx larga.
- Paridad visual con el panel ImGui desktop (fuentes, densidades y encuadre difieren por plataforma).

## NO MEDIBLE

- Precisión física del esquema frente al viento real (es un modelo pineado con `v` instantánea, sin aceleración ni desviación: el propio desktop lo declara esquema).
- Coste de recomposición a 1 Hz con la serie Bx completa en dispositivo real.

## Build evidence

Comando (worktree, `JAVA_HOME` + `ANDROID_HOME`):

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'; $env:ANDROID_HOME='C:\Users\unknown\AppData\Local\Android\Sdk'; .\gradlew.bat assembleDebug --console=plain
```

- Resultado observado: **`BUILD SUCCESSFUL in 6s`** (37 tareas, todo `UP-TO-DATE` sobre F7a `648fd87`). Evidencia solo de que el árbol parte compila; F7b no existe aún en código.
- Invariantes de §2 calculadas con Python real replicando `ParkerMath` (lag, phi, puntos, overflow en `v` diminuta), incluido el contraste comentario/código de `sectorPolarity(NaN)` leído en la fuente.

**Recomendación:** no dar F7b por verificado. Primero módulo puro con tests §3.1–5 (incluida la corrección NaN), gate de viento sin sanitizar a 400, y panel Compose con el tick existente reutilizado.
