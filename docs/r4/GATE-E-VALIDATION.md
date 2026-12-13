# R4 Slice E — Gate de validación (FPS + halo)

**Estado:** medido el 2026-11-11. Commit candidato local `eec186a`; E0/E1/E3 PASS
y E2 **FAIL** en el Mi 10 Lite. Sin push hasta la decisión del responsable del proyecto/GLM.

**Base:** `main @ bfea5d8` · rama de trabajo `feat/r4-e-gates`
**Instrumento:** `R4_DISPLAY_CHECK_v3.py` v3 congelada, sha256
`b56ee573f13c83b1645d3c6df59a217e63eac23aa56275d16bccdcfe9e7ddb7b`
**Ancla:** `ANCLA-E-R4-SLICE-GATES-GLM-20261111.md`, sha256
`84626ab488a72c92a42579e90f6691118b5b136723379102f02da2f38ccbb879`
**Plan:** `docs/r4/PLAN-R4-DISPLAY-PARITY.md` (PR #30, `4c7bb4f`)

## 1. Estado de los checks E

| Check | Estado actual | Evidencia / criterio |
|---|---|---|
| **E0** sin código de producción | **PASS (checker, commit candidato)** | El diff contra `bfea5d8` solo contiene `docs/r4/`; `app/src/main/` = 0 rutas. |
| **E1** gate FPS | **PASS** | 6/6 ventanas >= 29: 29.55, 29.85, 29.90, 29.88, 29.93, 29.91; preset 16/6, BLAST `--latency`; `work/fps-eec186a.json`. |
| **E2** gate halo | **FAIL** | 610×620, THIN mínimo **1.74** < 3 (12/4); 1.79 con 16/6. `work/halo-eec186a.json`; no se fuerza el umbral. |
| **E3** informe `docs/r4/` | **PASS (checker, commit candidato)** | Este informe, `R4_RISK_AND_DECISIONS.md` y `tools/w11-metric.py` (3 ficheros). |

Checker v3 selector E sobre el commit candidato: **47/50 PASS**, `NO FIRME`.
E0/E1/E3 PASS; E2 FAIL (1.74); S10 (CI del SHA exacto) y W11 (comparativa)
siguen pendientes de la evidencia de push. No se declara E FIRME ni se fuerza
el umbral. El Slice E no toca `app/src/main`: es medición, evidencia y
documentación.

## 2. E0 — frontera de producción

- Rama cortada desde `bfea5d8` (merge de D).
- Ficheros añadidos: únicamente `docs/r4/`.
- Sin cambios en `app/src/main`, `app/build.gradle.kts`, workflows, manifest,
  golden 4, `FramePacer.kt`, `MeasureConfig.kt` ni `data/`.
- La cámara de producción y la instrumentación de medición quedan intactas.
- O1 (dos literales `42f` en `GlobeRenderer`) **no** es trabajo de E; sigue
  registrado como backlog de un slice futuro con enmienda.

Comprobación local:

```bash
git diff --name-only bfea5d8 -- app/src/main
# salida esperada: vacía
```

## 3. E1 — gate FPS

**Criterio mecánico:** 6 ventanas de `avg_fps >= 29` con `TARGET_FPS=30`
(`FramePacer`) como techo; preset `16/6`; método `--latency`; APK debug del SHA
exacto; dispositivo Mi 10 Lite.

**Evidencia obligatoria:** `work/fps-<head7>.json`, con al menos:

```json
{
  "head_sha": "<sha completo del head de E>",
  "preset": "16/6",
  "method": "dumpsys SurfaceFlinger --latency <capa>",
  "windows": [
    {"avg_fps": 0.0}
  ]
}
```

Debe haber exactamente **6** ventanas y todas >= 29. La capa BLAST y el Runbook
son los del expediente R2/R3.2b-iii; no se cambia el método ni el preset.

## 4. E2 — gate halo

**Criterio mecánico:** captura **610×620, DPR 1**, 720 ángulos (sectores de
15°), bandas **THIN 258–278** (gateada) y **DEEP 262–287** (reporte, sin gate),
limbo iluminado **[75,225)**, `delta_B >= 3` en unidades lineales 8-bit.

**Evidencia obligatoria:** `work/halo-<head7>.json`, con:

```json
{
  "head_sha": "<sha completo del head de E>",
  "capture": {"w": 610, "h": 620, "dpr": 1},
  "n_angles": 720,
  "sector_deg": 15,
  "bands": {"THIN": [258, 278], "DEEP": [262, 287]},
  "illuminated_limb": [75, 225],
  "delta_B_min_illuminated": 0.0,
  "sectors": [
    {"deg": 0, "deg_end": 15, "delta_B": 0.0}
  ]
}
```

El medidor es el auditado `w11-metric.py`, sha256
`b3794c490231e0e6ee5f2ce74292586a93aeb10d9f4456210c258e31db169747`.
Definición operativa (dictamen R5 §4): `delta_B` = diferencia media del canal
azul ON−OFF por sector, **lineal 8-bit**, no dB. Se ignora `passes_deep` del
medidor: el gate autoritativo es THIN en el instrumento. Cualquier byte distinto
del medidor exige nueva auditoría R5.

## 5. E3 — informe de gate

Ficheros de este slice:

1. `docs/r4/GATE-E-VALIDATION.md` — este informe.
2. `docs/r4/R4_RISK_AND_DECISIONS.md` — decisiones y riesgos del programa.
3. `docs/r4/tools/w11-metric.py` — medidor R5 byte-exacto, sha256
   `b3794c49…169747` (blob `b417a16b…`), copiado de `docs/r5-metric`.

El check E3 exige **≥2 ficheros** bajo `docs/r4/` en el árbol del head. El
commit candidato incluye los tres; el PASS formal se confirma al ejecutar el
instrumento sobre el SHA final.

## 6. Secuencia de cierre

1. Commit candidato: docs, tooling y medidor byte-exacto sobre `bfea5d8`
   (fórmula III). Tablas con estructura y criterios, valores sin llenar.
2. Medir E1/E2 en el Mi 10 Lite sobre el APK del candidato: FPS 6 ventanas
   preset 16/6 vía `--latency`; halo ON/OFF 610×620 DPR1 con el medidor
   auditado. Llenar las tablas del informe.
3. `git commit --amend` manteniendo un solo commit; re-medir el SHA final y
   guardar `work/fps-<head7>.json` y `work/halo-<head7>.json` con el
   `head_sha` final.
4. Push + PR del SHA final; CI 3/3 del SHA exacto.
5. GLM ejecuta el instrumento v3 selector E; después, device gate humano de
   el responsable del proyecto y cierre global R4. Si un gate falla, se reporta: no se fuerza el
   umbral.

## 7. Limitaciones actuales

- E1 medido y PASS en el Mi 10 Lite; E2 medido y **FAIL** (1.74; 1.79 con 16/6).
- Commit candidato local; checker **47/50**, sin push hasta la decisión sobre E2.
- E0/E1/E3 PASS; E2 es un fallo de medición, no de código; S10/W11 pendientes.
- El SHA cambiará si se enmienda el informe; las evidencias deberán re-medirse
  con el SHA final.

## 8. Resultado de la medición E2 (2026-11-11)

- **Entorno:** Mi 10 Lite (M2002J9G, Android 12), tarea freeform de 610×766 px
  exteriores; el framebuffer capturado por `glReadPixels` es **610×620**.
  `wm size`/`wm density` siguen bloqueados por MIUI, así que la densidad no se
  pudo fijar a 160; la captura es 610×620 sin reescalado y el centro/limbo
  coinciden con W11D (centroide ~305, 309.4; limbo ~257 px).
- **ON/OFF:** `measure.json` de W11 (misma cámara, sol, fov 42, modelo identity,
  bloom false). Por defecto el renderer queda en `atmo 12/4`; también se midió
  el preset `16/6` como diagnóstico.
- **THIN 12/4:** `[32.98, 43.37, 53.79, 53.51, 50.11, 42.25, 29.83, 17.22,
  8.31, 1.74]` -> mínimo **1.74** (<3).
- **THIN 16/6:** mínimo **1.79** (<3).
- **DEEP 12/4:** `[14.65, 19.32, 22.35, 23.57, 22.72, 20.07, 14.06, 7.64,
  2.87, 0.20]` (reporte, sin gate).
- **Referencia W11D:** las capturas del emulador a 610×620 dieron THIN mínimo
  5.17; el Mi 10 Lite queda por debajo del umbral en el sector 210–225.
- **Conclusión:** E2 **NO CUMPLE**. No se ajusta el umbral ni se sustituye la
  captura. Evidencias: `work/e2-eec186a-on.png`,
  `work/e2-eec186a-off.png`, `work/metric-e2-eec186a.json` y
  `work/halo-eec186a.json`.
