# Ionosphere Live 3D — Android

Aplicación móvil autónoma del proyecto **Ionosphere Live 3D** (escritorio en
`ionosphere-live-3d`, web en `ionosphere-live-3d-web`). Se conecta **directamente
a las fuentes públicas**: no necesita ningún servidor desplegado.

Estado: **R2 - Núcleo de datos (contrato v1)**. Baseline acordada y
publicada, verificada por hash: `docs/r0/`. Capa de datos **completa** en
`main`: modelos+esquemas+infra y los 4 adaptadores (Aurora, Dst, Ionosonde,
SpaceWeather - decision H5-C de dos niveles, `docs/H5_SPACEWEATHER_SOURCE.md`).
Gate de dispositivo en curso. Ver `docs/DATA_LAYER.md`.

## Qué hay ahora

- Una actividad (`MainActivity`) con Compose Material 3 y **una única vista**:
  el globo. Sin pantallas inventadas (el HUD es R3).
- Renderer propio sobre **OpenGL ES 3.x** (`#version 310 es`, respaldo
  `300 es`): malla esférica UV generada en código, textura equirectangular de
  día/noche (assets NASA), mipmaps, iluminación difusa.
- **Render-on-demand**: `RENDERMODE_WHEN_DIRTY` + `Choreographer` con techo de
  30 fps, y parada en `ON_STOP`. Nada se dibuja en segundo plano.
- **Capa de datos (R2 completa)**: modelos espejo + schemas en
  `docs/contracts/` + `data/source` adaptadores directos (dst, aurora,
  ionosondes y space-weather) con TTLs de `DATA_CONTRACT` y
  degradación honesta. Ver `docs/DATA_LAYER.md`.
- **Con red**: permiso `INTERNET` declarado (adaptadores directos a fuentes públicas).

## Compilar

Requisitos: JDK 17+ y Android SDK con `compileSdk 36`.

```bash
./gradlew assembleDebug     # APK de depuración
./gradlew testDebugUnitTest # tests JVM
./gradlew lintDebug         # lint bloqueante en CI
```

Los tres comandos son los tres jobs de CI (`.github/workflows/ci.yml`), y los
tres son bloqueantes en cada PR.

## Estructura

```
app/src/main/java/com/valledemena/ionosphere/
├── MainActivity.kt          actividad única
├── ui/GlobeScreen.kt        AndroidView + ciclo de vida (ON_START / ON_STOP)
├── gl/GlobeSurfaceView.kt   EGL 3.1 con respaldo 3.0, render-on-demand
├── gl/GlobeRenderer.kt      pipeline GL: malla, textura, luz
├── gl/ShaderProgram.kt      compilación GLSL con cabecera adaptativa
└── core/                    lógica pura, testeada en JVM
    ├── Rotation.kt          reloj de rotación y techo de FPS
    ├── SphereMesh.kt        malla esférica UV
    └── PlaceholderGlobeTexture.kt  respaldo procedural (solo si falla la textura real)
└── data/                    capa de datos (R2 convenience)
    ├── DataTtl.kt           TTLs por fuente
    ├── model/*              espejo Kotlin de los payloads web
    └── source/*             adaptadores directos + net + cache
```

## Procedencia de assets

El globo usa tres texturas empaquetadas en `app/src/main/assets/`:

- `earth-day.jpg` — NASA Blue Marble (día), dominio público.
- `earth-night.png` — NASA SVS 30003 `dmsp_4096.png` (iluminación nocturna,
  credit "NASA GSFC Visualization Studio / NASA SVS 30003"), dominio público.
- `moon-1k.jpg` — textura lunar, dominio público.

En el APK, `earth-night.png` va **saneado** (sin el chunk `zTXt` de ~23 MB):
una tarea Gradle (`stripAssetTextChunks`) lo reescribe antes de empaquetar.

Procedencia y atribución completas en `docs/ASSETS.md` y
`app/src/main/assets/CREDITS.txt`. `PlaceholderGlobeTexture.kt` solo se usa como
respaldo si una textura real no decodifica. No son geografía sintética ni de
terceros sin licencia; se distribuyen con su atribución.

## Coordinación

- **GLM**: arquitectura, especificaciones, revisión hunk a hunk.
- **David**: validación en dispositivo, merges, publicación.
- **Beam**: construcción, tooling, CI.

Regla de la cadena: **nada se anuncia como verificado sin el artefacto**, y una
entrega no cuenta hasta que el receptor confirma los hashes.

Licencia: GPL-3.0 (`LICENSE`).
