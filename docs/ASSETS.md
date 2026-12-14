# Licencia assets R3.2a
Source: NASA SVS 30003 dmsp_4096.png
Licence: NASA / NASA GSFC public domain (texture maps, NASA policy)
Credit: Image courtesy NASA GSFC Visualization Studio / NASA SVS 30003
Source SHA256: BFC05C5DE429E52DE8F6AB92FE0022DF2041F648A6983CB4FEDE68CCF05CE795
Target: app/src/main/res/drawable-nodpi/earth_night.png
Target SHA256: 8B29D841B4875CECF49402991A8D9E2A4C0DE80B26E70B9331894C0D9523A8B4
Dims source/target: 4096 x 2048 -> 2048 x 1024
Transform: downscale 4096x2048 to 2048x1024, one pass
Web parity: LICENSE-TEXTURES.md @ commit 8cdc334

---
Nota F11-2: la copia reducida `res/drawable-nodpi/earth_night.png` se ha
ELIMINADO. El asset principal `app/src/main/assets/earth-night.png` se empaqueta
ahora saneado (la tarea Gradle `stripAssetTextChunks` descarta el chunk `zTXt`
de ~23 MB) y es la unica fuente de la textura nocturna. Este registro queda como
historial de procedencia (SVS 30003).
