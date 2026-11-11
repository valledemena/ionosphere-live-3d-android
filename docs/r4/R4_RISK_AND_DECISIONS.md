# R4 — Riesgos y decisiones

**Base del programa:** `00ec7cb` · **main de arranque E:** `bfea5d8`
**Pin web:** `8cdc334` · **Instrumento:** v3 `b56ee573…`

Este documento recoge las decisiones ratificadas D1–D6 y los guardarraíles del
Slice E. No sustituye al plan (`docs/r4/PLAN-R4-DISPLAY-PARITY.md`) ni al
dictamen del instrumento.

## 1. Decisiones ratificadas

| ID | Decisión | Estado / consecuencia |
|---|---|---|
| **D1** | Paridad visual (ii), no naive | Ratificada; el gate se mide con el instrumento, no por inspección subjetiva. |
| **D2** | `TARGET_FPS=30` (`FramePacer`) | Ratificada; E1 exige 6 ventanas >= 29 con preset 16/6, no 60 fps. |
| **D3** | Damping `0.06` exacto, pan deshabilitado | Ratificada; K1–K6 verdes en `main` tras D. |
| **D4** | Export de video diferido | R5 backlog; no entra en E. |
| **D5** | Textura NASA `2048×1024` (pin `8cdc334`) | Ratificada; el golden de assets queda intocable. |
| **D6** | Cámara display-matching: fov 42, 3.3 R_E, min 1.12, max 30 | Ratificada y fusionada en D; E no toca `app/src/main`. |

## 2. Decisiones de E

| ID | Decisión | Motivo |
|---|---|---|
| **E0** | Cero rutas `app/src/main` en el slice | E mide lo construido; cualquier cambio de producción invalida la comparación y exige otro slice. |
| **E1** | 6 ventanas `avg_fps >= 29`, preset 16/6, `--latency` | Criterio del plan y del expediente R2/R3; reproduce el caso pesimista. |
| **E2** | THIN 258–278 es la única serie gateada; DEEP es reporte | Definición pre-registrada; `passes_deep` del medidor no es el gate. |
| **E3** | ≥2 documentos en `docs/r4/`; este slice aporta tres | Informe, decisiones y medidor R5 byte-exacto en `docs/r4/tools/`. |
| **Medidor** | `w11-metric.py` auditado, sha256 `b3794c49…` | R5 CERRADO/CONFORME-APTO; cualquier byte distinto exige re-auditoría. |
| **O1** | Ignorar `passes_deep`; usar el gate del instrumento | Evita doble criterio y falsos verdes. |
| **O2** | La captura declara `{w:610,h:620,dpr:1}` | La envoltura la arma el ensamblador; el medidor no la inventa. |

## 3. Riesgos y guardarraíles

| Riesgo | Impacto | Mitigación |
|---|---|---|
| MIUI bloquea inyección de input | No se puede automatizar la interacción | Medición humana controlada; documentar condiciones. |
| Doze / pantalla apagada | FPS falsamente bajo o captura incompleta | Mantener activo, primer plano, sin interacción; repetir ventana si hay gap. |
| APK distinto al SHA | Evidencia no atribuible | `head_sha` exacto, APK debug del commit, `pm path` + hash si aplica. |
| Halo con encuadre distinto | `delta_B` no comparable | 610×620 DPR1, pin, 720/15°, limbo 75–225; declarar herramienta. |
| `comp-<head7>` ausente | W11 FAIL “sin evidencia” | Reconstruir con procedencia declarada si el árbol de producción es idéntico; no re-medir si E0 se cumple. |
| Movimiento de `main` antes de cortar E | S3/S4 y base cambian | Cortar sobre `bfea5d8`; si main se mueve, re-anclar y declarar. |
| Copiar el medidor con un byte distinto | Gate no auditado | Copia byte-idéntica y verificación sha256 `b3794c49…`. |
| O1 (`42f` duplicados) | Deuda de mantenimiento | No tocar en E; registrar para slice futuro con enmienda. |

## 4. Frontera de E

- **Permitido:** `docs/r4/`, `scripts/`, tests bajo `app/src/test/.../render/` y
  `app/src/test/.../gl/`.
- **Prohibido:** `app/src/main/`, `app/build.gradle.kts`, workflows, manifest,
  golden 4, `FramePacer.kt`, `MeasureConfig.kt` y `data/`.
- **Evidencia:** `work/fps-<head7>.json`, `work/halo-<head7>.json` y el zip del
  slice; el checker no acepta placeholders.

## 5. Estado

- E0: **PASS** en el checker sobre el commit candidato (solo `docs/r4/`).
- E1/E2: **PENDIENTES** de dispositivo; no se declaran verdes.
- E3: **PASS** con este documento, `GATE-E-VALIDATION.md` y
  `tools/w11-metric.py`.
- Checker v3 selector E: **46/50**, `NO FIRME`; S10/W11/E1/E2 pendientes de
  evidencia. Commit candidato local, sin push. El `--amend` con las tablas
  medidas cambiará el SHA y exigirá re-medir las evidencias.
