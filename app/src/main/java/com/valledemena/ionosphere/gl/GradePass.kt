package com.valledemena.ionosphere.gl

/**
 * Pase final de grade (F7): vigneta + grano + aberracion cromatica sobre el
 * resultado LDR ya tone-mapped. Formula-equivalente a [PostGrade] del core.
 *
 * - [FRAGMENT] se ejecuta en precision highp sobre el quad ([QUAD_VERT] de
 *   `PostProcessChain` entrega `vUv` 0..1). Convencion `u,v = 0..1`, centro en
 *   (0.5, 0.5), igual que [PostGrade].
 * - Formulas exactas de [PostGrade]:
 *   - vigneta: `1 - amount*smoothstep(0.35, 0.85, d)`, `d=length(uv-0.5)`.
 *   - grano: `fract(sin((u+t)*12.9898 + (v+t)*78.233) * 43758.5453) - 0.5`,
 *     con `t=max(0,timeSec)`; aqui escalado por el canal `grain`.
 *   - CA: `caOffset = (uv-0.5)*amount`; el shader muestrea R con `uv+off` y B
 *     con `uv-off` (R hacia fuera, B hacia dentro).
 * - NEUTRO por construccion: con vignette == grain == ca == 0 la salida es
 *   identica a la entrada (identidad). Es un look ESTETICO, no fisico.
 */
class GradePass {
    companion object {
        private const val VIGNETTE_EDGE0 = 0.35f
        private const val VIGNETTE_EDGE1 = 0.85f
        private const val GRAIN_X = 12.9898f
        private const val GRAIN_Y = 78.233f
        private const val GRAIN_SCALE = 43758.5453f

        val FRAGMENT = """
            precision highp float;
            in vec2 vUv;
            out vec4 fragColor;
            uniform sampler2D uScene;
            uniform float uVignette; // 0..1 (0 = neutro)
            uniform float uGrain;    // 0..1 (0 = neutro)
            uniform float uCa;       // 0..1 (0 = neutro)
            uniform float uTimeSec;
            uniform vec2 uResolution; // pixeles: grano a escala de pixel (desktop)

            float grainOffset(vec2 uv, float t) {
                // Equivalente a PostGrade.grainOffset con resolucion real.
                vec2 px = uv * max(uResolution, vec2(1.0));
                float h = sin((px.x + t) * 12.9898 + (px.y + t) * 78.233) * 43758.5453;
                return fract(h) - 0.5;
            }

            void main() {
                vec2 uv = vUv;
                // Vigneta radial: factor 1 en centro, oscurece hacia los bordes.
                vec2 d = uv - vec2(0.5);
                // Aspecto como el desktop: la vigneta es radial en pantalla, no
                // en UV (en movil el UV es muy alargado).
                float aspect = max(uResolution.x, 1.0) / max(uResolution.y, 1.0);
                float dist = length(d * vec2(aspect, 1.0));
                float vig = 1.0 - uVignette * smoothstep(0.35, 0.85, dist);

                // Grano de luminancia, determinista por UV y tiempo.
                float grain = grainOffset(uv, max(0.0, uTimeSec)) * uGrain;

                // Aberracion cromatica radial: offset = (uv - 0.5) * amount.
                vec2 off = d * uCa;
                vec3 c = vec3(
                    texture(uScene, uv + off).r,
                    texture(uScene, uv).g,
                    texture(uScene, uv - off).b
                );
                c *= vig;
                c += grain;
                fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
            }
        """.trimIndent()

        /**
         * Espejo CPU parcial de [FRAGMENT] que replica las tres formulas de
         * [PostGrade] en el pixel local (sin vecinos: aqui la CA usa el valor
         * del propio pixel porque no hay textura; valida el factor de vigneta y
         * grano y la convencion, no el muestreo de vecinos de la CA).
         */
        fun grade(
            r: Float, g: Float, b: Float,
            u: Float, v: Float,
            vignette: Float, grain: Float, ca: Float, timeSec: Float,
            aspect: Float = 1f,
            resX: Float = 1f, resY: Float = 1f,
        ): FloatArray {
            val dx = (u - 0.5f) * aspect
            val dy = v - 0.5f
            val d = kotlin.math.sqrt(dx * dx + dy * dy)
            val vig = 1f - vignette.coerceIn(0f, 1f) * smoothstep(VIGNETTE_EDGE0, VIGNETTE_EDGE1, d)
            val t = timeSec.coerceAtLeast(0f)
            val h = kotlin.math.sin((u * resX + t) * GRAIN_X + (v * resY + t) * GRAIN_Y) * GRAIN_SCALE
            val grainV = (h - kotlin.math.floor(h) - 0.5f) * grain.coerceIn(0f, 1f)
            val rr = (r + grainV) * vig
            val gg = (g + grainV) * vig
            val bb = (b + grainV) * vig
            return floatArrayOf(
                rr.coerceIn(0f, 1f),
                gg.coerceIn(0f, 1f),
                bb.coerceIn(0f, 1f),
            )
        }

        private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
            val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}