# F7c Paneles restantes Android — verificación previa (2026-12-12)

**F7c NO implementado en Android (sin paneles Voyager/Geospace/SolarImages ni sus adapters); `assembleDebug BUILD SUCCESSFUL` sobre F7b commiteado; sin `PASS`.** Verificación de solo lectura; no código; no emulador; no commits/pushes/merges.

Categorías exclusivas: `CONFIRMADO`, `HIPOTESIS`, `NO VERIFICADO`, `NO MEDIBLE`. Ninguna equivale a `PASS`.

## Alcance y snapshot

- Worktree `C:\Users\unknown\AppData\Local\Temp\opencode\android-parity-wt`; rama `feat/parity-desktop`; `HEAD 60a9fe7` (`feat(parity): F7b Parker spiral panel`), sobre F7a `648fd87`, F6c `12b6ea2`, F6b `540da01`, endurecimiento GL `435a22c`, F6a/F5/F4/F3. Árbol limpio al empezar.
- Único output de esta verificación: `whiteboard/panels_verify_20261212.md`, UTF-8 sin BOM. No PowerShell para reescribir ficheros completos. No tocar código ni outputs concurrentes.
- Android leído: `ui/hud/HudPanel.kt`, `ui/hud/HudStore.kt`, `data/source/{TleAdapter,WsprAdapter,AuroraAdapter,DstAdapter,SpaceWeatherAdapter}.kt` (directorio completo), `data/net/{HttpClient,OkHttpHttpClient,NetCache}.kt`, modelos en `data/model/` (solo existen Aurora/Dst/Ionosonde/Kc2g/SpaceWeather; **sin** Voyager/CME/storm/flare/RBE/imagen).
- Desktop en `C:\Users\unknown\Desktop\ionosphere-live-3d`: `src/UI/{VoyagerPanel,GeospacePanel,SolarImagesPanel}.cpp`, `src/Data/{VoyagerAdapter,SdoImageAdapter,SolImageAdapter}.{h,cpp}` por lectura/grep dirigido; existen además `CmeAdapter`, `StormAdapter`, `FlareAdapter`, `RbeAdapter` (solo constatada su existencia y rol por el panel).

## CONFIRMADO

### Estado Android: ninguno de los tres paneles existe

- `HudPanel` actual: secciones KP/Dst/foF2/punto/cortina/volumen, toggles 3D (aurora, magnetosfera, viento, HF, sats, WSPR), grade F7 y —ya commiteado— el panel Parker F7b. **Sin** Voyager, Geospace (WSPR-tabla/CME/storm/flares/RBE) ni SolarImages al empezar esta verificación. Ni secciones, ni slots en `HudStore` (solo KP/DST/FOF2/AURORA), ni modelos, ni adapters, ni TTLs nuevos en `DataTtl`. Al cierre apareció el corte concurrente de Voyager (`core/HorizonsParse.kt`, `data/source/VoyagerAdapter.kt`, `ui/hud/VoyagerPanel.kt` sin trackear y `HudPanel/HudStore` modificados): no verificado aquí; re-escanear al aterrizar.
- Patrón a respetar si se añaden: estado canónico en `HudStore` + `Outcome` + `ageLabel`/`sourceOf` del `SectionHeader`; presentación por tick de 1 s del panel (sin fetch propio); cache solo con datos válidos; `Failed` honesto sin inventar.

### Panel Voyager (desktop)

- Fuente: **POST** `https://ssd.jpl.nasa.gov/api/horizons.api` (HTTPS, dos POST, uno por sonda `-31`/`-32`), ventana de 3 días, `QUANTITIES=20` (delta AU + deldot km/s), tabla entre `$$SOE`/`$$EOE`, filas `YYYY-Mon-DD HH:MM`. Elige la fila **pasada** más cercana al reloj real (nunca una futura; si todas son futuras, la primera).
- Parseo frágil por diseño acotado: fecha por posición fija + mes por nombre (`monthFromName`), rango AU con `strtod` hasta el espacio siguiente, banda dura `(100,200) AU` abierta. Sin fila en banda → sonda inválida sin inventar; snapshot conserva la sonda buena si solo falla una (stale-while-revalidate) y declara el motivo por sonda.
- Derivados puros declarados (no telemetría): `lightTimeSec = r_m/c`, Friis `Pr = Pt·Gt·Gr·(λ/(4πr))²` con Pt=23 W, 8,42 GHz, platos 3,7 m/70 m, η=0,55/0,65; barrido `pulseFactor=max(1,round(lt_ms/10000))` para comprimir el tránsito real en 10 s, mostrado como `xN`. Cache de texto propio `voyager.txt` máx. 6 h con cabecera `fetch=` validada y banda AU re-chequeada al cargar.
- Panel: cifras solo si `fix.valid` (AU con 3 decimales, fecha de fila, horas-luz y días-luz, W recibida en notación `%.2e`, factor de barrido), fuente/edad/`live|cached`, botón Refresh que despierta el worker. Sin dato: «No Voyager range available» + error, ninguna cifra.

### Panel Geospace (desktop): cuatro subfuentes en uno

- **WSPR (tabla):** reusa el snapshot F6c; agregado por banda en orden canónico (160m…2m, sin fila para banda desconocida), conteo y SNR media (`%+.1f dB`), color de banda **el mismo** que los arcos 3D (`WsprArcs::bandColor`). Sparkline de sesión: 1 punto/60 s máx., tope 120 puntos (~2 h), es historia **de sesión**, no de la fuente.
- **CME ENLIL:** evento vigente (cuenta atrás a llegada, progreso %, velocidad, semiángulo, Kp máx.) + histórico del boletín (máx. 10 filas visibles). El frente 3D usa compresión lineal declarada 1,8–19,5 `R_E` (1 AU ≈ 215 `R_E` no cabe); ETA/velocidad son del modelo, la posición radial comprimida no es física.
- **Storm NWS:** polígonos CONUS de aviso severo (máx. 8 listados en el panel), centroide + fin si existe; sprites/whistlers 3D asociados. Sin avisos → nada dibujado.
- **Flares DONKI (72 h)** y **RBE (58 d)**: catálogos, no medidas directas; color por clase de flare (C ámbar/M naranja/X rojo, código de clase, no flujo), `fromCache|live` declarado, topes de lista 6 y 5.

### Panel SolarImages (desktop)

- Dos productos SolImage (LASCO C2 1024px JPG desde `soho.nascom.nasa.gov`, D-RAP global PNG desde `services.swpc.noaa.gov`) **y**, en el adapter hermano SDO, HMIIF/AIA‑304 a 512 px (`sdo.gsfc.nasa.gov`): tres fuentes de imagen distintas que no deben fusionarse en un solo «panel solar» sin declarar.
- Decode **en el worker** (`stbi_load_from_memory` a RGB 3 canales), subida a textura solo al cambiar el stamp (`syncFromAdapter` compara `lastFetchTime`), `GL_UNPACK_ALIGNMENT=1` guardado/restaurado, validación `rgb.size()==w*h*3`, textura inválida ⇒ nada subido. Cache en disco con cabecera/epoch y cuerpo acotado; restore ignora cuerpos no decodificables.
- Gate de tráfico: solo con el panel visible (SDO) y cache 15 min por producto. Cada imagen declara hora de **descarga** (no de exposición), edad, `live|cached`, dimensiones y error por producto con la imagen anterior visible si el refresh falla.

## (1) Trampas por panel

### Comunes

1. **Red fuera de main/GL siempre:** los tres paneles nacen de adapters con worker propio en desktop (fetch+parseo+decode fuera). En Android, el HTTP ya va a `Dispatchers.IO` vía `OkHttpHttpClient`, pero **parseo, decode de imagen y `FileNetCache` síncrono no**: todo ello debe quedar bajo scope IO/Default (el del `HudStore`) y jamás en composición ni en `onDrawFrame`. Un decode JPG de 1024px en main congela la UI varios frames.
2. **HTTP vs HTTPS:** Horizons y SDO/Sol son HTTPS (sin problema de cleartext). El precedente peligroso es WSPRnet `http://` de F6c: si F7c hereda cualquier URL HTTP del desktop, Android la bloqueará (targetSdk≥28) salvo `networkSecurityConfig`. Inventariar cada URL antes de portar; no copiar esquemas a ciegas.
3. **TTL por fuente, no uno solo:** Horizons vive de cache 6 h con refresh manual (sin TTL vivo: el kick del panel refresca de verdad); SDO cachea 15 min/producto y solo con panel visible; SolImage restaura disco y refresca al ciclo del adapter; WSPR (F6c) TTL 10 min de spots. Reutilizar el TTL de KP (90 s) para imágenes/Horizons martillea NASA/NOAA; reutilizar 6 h para WSPR deja spots muertos. Cada adapter nuevo necesita su constante en `DataTtl` y su `Cached(stale)` acotado (sin techo = stale eterno, el defecto ya señalado en F6b).
4. **Compose:** los tres paneles desktop son ventanas con geometría persistente; en Android el `HudPanel` es una columna con scroll y alto ∞84 % compartido por ~15 secciones. Añadir tres paneles-developer más empuja todo fuera: prever colapso por defecto (secciones cerradas), no Canvas/imágenes de altura fija sin mínimo. El tick de presentación es 1 s: edades y cuentas atrás se actualizan a ese ritmo; el «fetching…» debe reflejar el estado del slot, no un booleano local.
5. **Imagen en Compose:** `Image(bitmap)`/`rememberAsyncImagePainter`-equivalentes con `Bitmap` de 1024px en memoria retenida por composición: al rotar/reciclar se duplica la memoria. Subir a GL (patrón desktop: textura solo al cambiar stamp) o decodificar a tamaño de display (`inSampleSize`) en IO y reciclar la fuente. Nunca guardar el JPG entero en el estado de UI.

### Voyager: parseo Horizons frágil

6. Horizons devuelve texto con cabeceras, `$$SOE/$$EOE` y cola documental: el parser debe anclarse a las marcadores y a la forma de fila `YYYY-Mon-DD HH:MM`, no a líneas posicionales del documento entero. Un cambio de formato (más columnas, filas de error `$$EOE` sin tabla, respuesta 200 con mensaje) debe dar «sin fila», nunca un AU de otra columna.
7. Columna 1 = delta por `strtod` hasta el espacio: si Horizons reordena cantidades o añade columnas antes, el AU leído sería otro número plausible (la banda 100–200 AU caza casi todo). Anclar el request (`QUANTITIES='20'`) es parte del contrato: test con fixture realista de respuesta completa, no solo de filas.
8. POST, no GET: `OkHttpHttpClient` solo expone `get`. F7c necesita extender la interfaz (POST form) o un cliente dedicado; no emular con GET+query sin verificar que Horizons acepta lo mismo (la cabecera desktop verifica POST 200 con ~5,3 KB).
9. Banda AUS abierta `(100,200)`: los bordes exactos 100,0/200,0 se rechazan. `deldot` se parsea pero no se usa para nada en el panel: no presentarlo como velocidad de la sonda sin declararlo (es rango-tasa tabular, de todos modos).
10. Cache propio en texto (`voyager.txt`, cabecera `fetch=`): en Android debe ir a `FileNetCache` como JSON serializado (patrón TleAdapter), revalidando banda y epoch al cargar; un fichero sin cabecera válida se ignora entero. La fecha mostrada es la de la **fila**; la edad mostrada es la del **fetch**: dos relojes distintos, no mezclarlos en un solo «actualizado».

### Geospace: cuatro fuentes, cuatro caducidades

11. WSPR del panel ≠ WSPR nuevo: reusa el snapshot F6c; la sparkline es historia de **sesión** muestreada en el panel (60 s, tope 120): en Compose debe vivir en estado del `HudStore`/slot con la misma regla, no en datos de la fuente. Si el panel se cierra/reabre, la historia desktop persiste en el objeto panel; en Android debe decidirse si persiste en sesión o se reinicia, y declararse.
12. CME: el histórico viene «más reciente primero» del adapter y el panel muestra máx. 10; la cuenta atrás y el % dependen de `utc` de presentación (replay en Android puede dar edades negativas: clamp a 0 y declarar). La compresión radial 1,8–19,5 `R_E` es del frente 3D, no del panel: no presentarla como posición física si F7c la dibuja.
13. Storm NWS: polígonos CONUS con fin opcional (`--:--`/`no end time`); Android no tiene modelo de storm (solo GST de Dst, que no es esto). Sin avisos vigentes → sección vacía honesta; no reutilizar `DstStormData` (GST geomagnético) como si fueran warnings NWS.
14. Flares/RBE: catálogos DONKI con ventanas 72 h/58 d y cachés propios (`fromCache`); en Android no existen adapters ni modelos. El color por clase es código, no flujo medido: mantener ese texto. Fechas `HH:MM` sin año en filas recientes: al portar, guardar epoch completo, no la cadena corta.

### SolarImages/SDO: imagen grande y decode

15. **Decode en main thread es la trampa principal:** LASCO 1024×1024 RGB = 3 145 728 bytes decodificado; SDO 512×512 = 786 432 bytes. `BitmapFactory.decodeByteArray` en composición/main congela; en IO es coste normal. Además el JPG/Enlace puede ser PNG (D-RAP): `BitmapFactory` cubre ambos, pero el límite de tamaño del cuerpo debe acotarse antes de decodificar (desktop SDO admite <4 MiB en restore).
16. Subida a textura solo al cambiar el producto/stamp (patrón desktop `syncFromAdapter` + `lastFetchTime`): re-subir cada recomposición (1 s) desperdicia PCIe/memoria. En Compose puro, `remember(bitmap)` + `Bitmap.asImageBitmap()` con la misma clave.
17. La hora mostrada es de **descarga**, no de exposición del instrumento: el tooltip desktop lo declara; en táctil no hay hover, así que el texto debe llevarlo visible («descargada …», no «capturada …»).
18. Dos adapters desktop distintos (SolImage LASCO/D-RAP y SdoImage HMIIF/A304) con cachés y gates distintos: unificarlos en un solo panel Android sin declarar la mezcla mezclaría edades y fuentes. Si se porta uno, se porta entero (fuente, TTL, honestidad).

## (2) Invariantes sin UI

1. **Voyager (calculado, `AU=1,496e8 km`, `c=299792458`):** a `172,75 AU` → tiempo-luz ida `23,946 h` (`=0,998 días-luz`), `Pr≈4,02e-19 W`, `pulseFactor=8620`; bordes de banda: `100,0/200,0 AU` rechazados, `100,001/199,999` aceptados; en `100 AU`: `13,861 h`, `x4990`; en `200 AU`: `27,723 h`, `x9980`. `pulseFactor≥1` siempre (`max`).
2. **Friis monótono:** `Pr ∝ 1/r²` — a doble distancia, cuarta parte de potencia; test con dos radios y razón exacta `0,25` (± tolerancia de redondeo de constantes declaradas).
3. **Parseo:** fixture con tabla realista (cabeceras + `$$SOE`/`$$EOE` + cola) → fila pasada más cercana elegida, nunca futura salvo todas futuras (primera); texto vacío/basura/sin filas en banda → inválido con motivo; AU no finito o fuera de `(100,200)` → fila fuera.
4. **Geospace agregado:** la suma de conteos por banda canónica = spots con banda conocida (desconocida no inventa fila pero sí debe contarse en «otros» si se muestra total: el desktop la silencia en la tabla y el total viene del snapshot, declarar cuál de las dos); SNR media = suma/cuenta finita o «—» sin bandas; sparkline: ≤120 puntos, paso ≥60 s, escala `max(1,maxCount)`.
5. **Imágenes:** `rgb.size == w·h·3` o inválida; `w,h>0`; cuerpo acotado (SDO restore `<4 MiB` como referencia); stamp sin cambio ⇒ sin re-decode/re-subida; edad = `max(0, now-fetch)` (nunca negativa en texto).
6. **Determinismo pure:** mismos fixtures → mismos snapshots (parseos de Horizons/WSPR-tabla/CME/filtros sin reloj oculto: el `now` entra como parámetro).

## (3) Checklist de aceptación por panel

### Voyager

1. [ ] POST Horizons con el contrato pineado (`QUANTITIES=20`, centro `500@399`, ventana 3 días) y fixture realista de respuesta completa parseada entre `$$SOE/$$EOE`.
2. [ ] Banda `(100,200)` AU exclusiva, fila pasada más cercana (nunca futura salvo todas futuras), `deldot` no presentado como dato sin declarar.
3. [ ] Friis/tiempo-luz/factor contra §2.1–2 (p.ej. 172,75 AU → 23,946 h, ~4,0e-19 W, ×8620) «orden de magnitud», con constantes declaradas en UI o KDoc.
4. [ ] Sin fila/sonda ⇒ «no range» + motivo por sonda, ninguna cifra; cache 6 h con revalidación y `fromCache` visible; Refresh despierta de verdad (sin TTL vivo que lo impida).

### Geospace

5. [ ] WSPR: reutiliza snapshot F6c, tabla por banda canónica con SNR media y color único compartido con los arcos; sparkline de sesión (60 s, tope 120) declarada como tal.
6. [ ] CME: cuenta atrás/progreso clamp ≥0 (también en replay), histórico máx. 10 newest-first, compresión radial declarada si se dibuja el frente.
7. [ ] Storm NWS: modelo propio (no GST), fin ausente explícito, sin avisos = vacío honesto; flares/RBE como catálogos con ventana y `fromCache` declarados.

### SolarImages / SDO

8. [ ] Decode en IO/Default con límite de cuerpo, PAGADO solo al cambiar stamp/producto; memoria acotada al tamaño de visualización (`inSampleSize`) o textura GL equivalente.
9. [ ] Cada producto con su fuente, TTL (15 min SDO) y gate de visibilidad declarados; hora de descarga (no exposición) y `live|cached` visibles sin hover.
10. [ ] Error de refresh con imagen previa ⇒ se conserva y se dice; sin imagen ⇒ «No image available yet», jamás imagen sintética/placeholder fotográfico.

### Común

11. [ ] URLs inventariadas: HTTPS en todo lo nuevo; ninguna `http://` heredada sin verificar TLS o excepción declarada.
12. [ ] Tres slots nuevos en `HudStore` con TTLs propios en `DataTtl`, `source`/`fetchedAtMs` hasta la UI, secciones colapsables por defecto si el alto del panel lo exige.
13. [ ] `assembleDebug` en snapshot estable + tests JVM puros §2 citados; sin `PASS` de paneles sin captura.

## HIPOTESIS

- Horizons seguirá aceptando el POST pineado con la misma tabla (verificado vivo en desktop el 2026-10-27 según cabecera; no re-verificado aquí sin red).
- `BitmapFactory` decodificará LASCO 1024 y SDO 512 sin problemas de memoria en gama media; no medido en dispositivo.
- weaponizar el tick de 1 s existente para edades/cuentas atrás basta; no verificado con los tres paneles montados a la vez (alto del panel).

## NO VERIFICADO

- Todo runtime F7c: no hay adapters, modelos, secciones ni imágenes en Android en este snapshot.
- Respuestas reales actuales de Horizons/NWS/DONKI/SDO (formatos vivos, tamaños, HTTPS de WSPRnet no comprobado en F6c y sigue sin comprobar).
- Render/composición en dispositivo: alturas, scroll, memoria de bitmaps y coste de decode.

## NO MEDIBLE

- Exactitud física de Friis/ENLIL frente a telemetría real (modelos declarados, no medidas).
- Peso en red/datos de los tres paneles juntos en uso continuado.

## Build evidence

Comando (worktree, `JAVA_HOME` + `ANDROID_HOME`):

```powershell
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'; $env:ANDROID_HOME='C:\Users\unknown\AppData\Local\Android\Sdk'; .\gradlew.bat assembleDebug --console=plain
```

- Resultado observado: **`BUILD SUCCESSFUL in 7s`** (37 tareas, todo `UP-TO-DATE` sobre F7b `60a9fe7`). Evidencia solo de que el árbol parte compila; F7c no existe aún en código.
- Invariantes de §2 calculadas con Python real replicando las constantes pineadas de `VoyagerAdapter.h` (Friis, tiempo-luz, banda), y lectura directa de los tres paneles y adapters citados.

**Recomendación:** no dar F7c por verificado; son tres paneles con tres contratos distintos (parseo frágil POST, catálogos agregados, imágenes con decode). Abordar por panel con su fixture y TTL propios, en ese orden de riesgo: Voyager (parseo) → Geospace (agregación) → SolarImages (decode/memoria).
