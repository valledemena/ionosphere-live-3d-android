# Plan de paridad visual Desktop -> Android (2026-12-11)

## Punto de partida (medido)

- El repo Android estaba 76 commits por detrás de `origin/main`; esta rama
  (`feat/parity-desktop`) parte de `origin/main = 59f539b`.
- Build local OK: `gradlew assembleDebug` (JAVA_HOME = Android Studio jbr,
  ANDROID_HOME = SDK local), APK debug generado.
- Renderer actual (`gl/GlobeRenderer.kt` + `gl/PostProcessChain.kt`): Tierra
  texturizada dia/noche con inclinacion axial y rotacion, atmosfera raymarch
  (paridad W11, shader sellado), offscreen MSAA + bloom + ACES + god rays,
  puntos de estaciones con pick, cortina TEC (slice), volumen e iso-bandas,
  camara orbital con inercia, paneles HUD con datos (space weather, Dst,
  aurora, kc2g, ionosondas).

## Huecos frente al desktop

1. **Fondo estelar** - el desktop lo tiene (proyeccion solo-rotacion al far
   plane); Android dibujaba negro. *En curso en esta rama.*
2. **Luna** - el desktop la dibuja texturizada (LRO, modelo orbital 60 R_E).
   Android no la tiene.
3. **Aurora 3D** - el desktop tiene ovalo y cortinas; Android solo tiene el
   dato en HUD (`AuroraAdapter`).
4. **Magnetosfera** - Shue, lineas de campo v2 y funnel. No existe en Android.
5. **Viento solar** - rio de particulas, flechas y espiral de Parker.
6. **Satelites** - catalogo TLE del desktop; Android no tiene capa.
7. **Circuito HF** - ruta y matriz de bandas.
8. **Extras** - arcos WSPR, CME, whistlers, West Ford, Van Allen.
9. **Post-proceso** - el desktop tiene LUT 3D, DOF y bloom por mips; Android
   tiene bloom + ACES + god rays.
10. **Paneles** - Parker, Voyager, Solar imagery, Geospace del desktop frente
    al HUD actual.

## Fases propuestas (cada una un slice con V/A propio)

- **F1. Estrellas** (esta rama): `StarfieldRenderer.kt`, proyeccion
  rotation-only al far plane, 4000 estrellas deterministas.
  V/A: build + captura en emulador/dispositivo (NO MEDIBLE sin GPU Android).
- **F2. Luna texturizada**: reusar `textures/moon-1k.jpg` del desktop como
  asset, esfera con UVs, luz solar y orbita modelo de 60 R_E.
- **F3. Aurora 3D**: ovalo/curtains a partir de `AuroraAdapter`.
- **F4. Magnetosfera**: Shue + lineas de campo + funnel.
- **F5. Viento solar**: flechas, rio y Parker.
- **F6. Satelites + HF trace + arcos WSPR**.
- **F7. Paneles y post-proceso** restantes.

## Reglas

- Un PR pequeno por fase, con build local y (cuando haya dispositivo)
  comprobacion visual. Sin PASS visual sin captura.
- Assets con procedencia en `docs/ASSETS.md` del Android.
- Flags OFF por defecto cuando la capa cambia el aspecto base.


## Estado 2026-12-12

- **F1 estrellas**: hecho (StarfieldRenderer + StarfieldTest JVM).
- **F2 Luna**: hecho (textura LRO, luz solar, 48x24, limbo).
- **F3 aurora 3D**: hecho. GLM (AuroraRenderer + flag HUD OFF), WORKER
  (AuroraGeometry puro), VERIFICADOR (doc F3), ARQUITECTO (diseno, guardado por
  IMPLEMENTADOR). Integracion IMPLEMENTADOR: unidades R_E->km, paquete core,
  passthrough GlobeSurfaceView, AuroraAdapter en HudStore/MainActivity, sync
  del flag. Verificado en emulador: 12.586 px verdes con dato Ovation real
  (72x72 -> 586 vertices). build + 359 tests JVM OK.
- Siguiente: F4 magnetosfera (Shue + lineas de campo), F5 viento solar, F6...
