package com.valledemena.ionosphere.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Logica pura de satelites (paridad F6b con el desktop).
 *
 * Sin imports de Android ni de OpenGL: solo [kotlin.math]. Porta lo declarado de
 * `src/Data/TleAdapter.cpp`, `src/Data/OrbitProp.cpp/.h` y
 * `src/Ionosphere/SatellitesLayer.cpp` del desktop.
 *
 * MODELO DECLARADO: elementos MEDIOS del TLE + **Kepler de 2 cuerpos** con
 * **deriva secular J2** de RAAN y argumento del perigeo (la anomalia media
 * sigue siendo 2 cuerpos: sin arrastre, sin terminos periodicos cortos, sin
 * resonancia, sin SGP4/SDP4). Es "visual-grade": sirve para dibujar el
 * enjambre, no para tracking. El error crece con la edad del TLE.
 *
 * EPOCA: YYDDD.DDDDDDDD con el pivote estandar (YY 57-99 -> 19YY, 00-56 ->
 * 20YY), convertida a segundos UTC Unix.
 *
 * ECEF: el marco inercial se rota por GMST (Vallado 3-45, port literal del
 * desktop). PRECISION DECLARADA: GMST a nivel de arco-segundo para fechas
 * modernas asumiendo UT1 ~ UTC, sin nutacion ni movimiento polar; suficiente
 * para dibujar, no para tracking.
 *
 * Garantias: ninguna salida contiene NaN/Infinito. Se acota la excentricidad a
 * [0, 0.99], la inclinacion a [0, 180] grados y el movimiento medio a
 * (0, 20] rev/dia; las divisiones por cero (polo, n = 0) se guardan.
 */
object SatelliteGeometry {

    /** TLE crudo ya validado (lineas recortadas a 69 columnas). */
    data class Tle(val name: String, val line1: String, val line2: String)

    /** Estado instantaneo de un satelite. [valid] false = sin posicion. */
    data class SatState(
        val name: String,
        val latDeg: Double,
        val lonDeg: Double,
        val altKm: Double,
        val valid: Boolean,
    )

    // ---- Constantes declaradas (OrbitProp.h) ----
    private const val PI_D = PI
    private const val DEG = PI / 180.0
    private const val RAD = 180.0 / PI
    private const val MU = 398600.4418          // km3/s2
    private const val EARTH_RADIUS_KM = 6378.137 // WGS84 (TLE/geodetica)
    private const val ENGINE_RADIUS_KM = 6371.0  // 1 unidad = 1 R_E
    private const val J2 = 1.08262668e-3         // aplanamiento terrestre (J2)
    private const val TLE_LINE_LEN = 69
    private const val SECONDS_PER_DAY = 86400.0

    private const val ECC_MAX = 0.99
    private const val MM_MIN = 0.01
    private const val MM_MAX = 20.0
    private const val FLOATS_PER_VERTEX = 6

    // Regimenes de color del desktop (km sobre el elipsoide WGS84).
    private const val LEO_MAX_KM = 2000.0
    private const val MEO_MAX_KM = 30000.0
    private const val GEO_ALT_KM = 35786.0
    private const val GEO_BAND_KM = 2000.0
    private const val GEO_MAX_ECC = 0.05

    /**
     * Checksum clasico del TLE: suma de digitos (columnas 1-68) + 1 por '-',
     * modulo 10 == columna 69. La linea se recorta de CR/LF/espacios finales;
     * si mide menos de 69 columnas o la columna 69 no es digito -> false.
     */
    fun checksumOk(line: String): Boolean {
        val s = line.trimEnd()
        if (s.length < TLE_LINE_LEN) return false
        var sum = 0
        for (k in 0 until TLE_LINE_LEN - 1) {
            val c = s[k]
            if (c in '0'..'9') sum += c - '0'
            else if (c == '-') sum += 1
        }
        val check = s[TLE_LINE_LEN - 1]
        if (check !in '0'..'9') return false
        return sum % 10 == check - '0'
    }

    /**
     * Parsea las lineas 1 y 2 de un TLE. Devuelve null (sin objeto a medias) si
     * algo no encaja: longitud exacta de 69, prefijos "1 "/"2 ", numero de
     * catalogo coincidente, checksums, campos numericos o rangos imposibles.
     *
     * [name] nulo o vacio -> "UNKNOWN" declarado. Se validan: epoca
     * (YY + DDD.DDDDDDDD), inclinacion, RAAN, excentricidad implicita (x1e-7),
     * argumento del perigeo, anomalia media y movimiento medio.
     */
    fun parseTle(name: String?, line1: String, line2: String): Tle? {
        val l1 = line1.trimEnd()
        val l2 = line2.trimEnd()
        if (l1.length != TLE_LINE_LEN || l2.length != TLE_LINE_LEN) return null
        if (!l1.startsWith("1 ") || !l2.startsWith("2 ")) return null
        if (l1.substring(2, 7) != l2.substring(2, 7)) return null
        if (!checksumOk(l1) || !checksumOk(l2)) return null

        val epochField = l1.substring(18, 32)
        for (i in epochField.indices) {
            val c = epochField[i]
            val dot = i == 5 && c == '.'
            val digit = c in '0'..'9'
            if (!dot && !digit) return null
        }
        val yy = epochField.substring(0, 2).toIntOrNull() ?: return null
        val doy = epochField.substring(2).toDoubleOrNull() ?: return null

        val inc = readField(l2, 8, 8) ?: return null
        val raan = readField(l2, 17, 8) ?: return null
        val eccRaw = readField(l2, 26, 7) ?: return null
        val argp = readField(l2, 34, 8) ?: return null
        val ma = readField(l2, 43, 8) ?: return null
        val mm = readField(l2, 52, 11) ?: return null
        val ecc = eccRaw * 1.0e-7

        if (yy !in 0..99) return null
        if (!(doy > 0.0 && doy < 367.0)) return null
        if (!(inc in 0.0..180.0)) return null
        if (!(ecc >= 0.0 && ecc < 1.0)) return null
        if (!(mm > 0.0 && mm <= MM_MAX)) return null
        // Campos leidos y validados: la propagacion re-parsea de las lineas.
        if (!normDeg(raan).isFinite() || !normDeg(argp).isFinite() || !normDeg(ma).isFinite()) return null

        val cleanName = name?.trim()?.takeIf { it.isNotEmpty() } ?: "UNKNOWN"
        return Tle(cleanName, l1, l2)
    }

    /**
     * Propaga un TLE al instante [utcMs] (ms UTC Unix) con Kepler de 2 cuerpos
     * en la anomalia media y deriva secular J2 de RAAN y argumento del perigeo
     * DECLARADAS: `n = mm*2pi/86400`, `a = cbrt(mu/n^2)`, `M = M0 + n*dt`,
     * Newton acotado para E, posicion perifocal rotada por (RAAN, argp, i),
     * TEME -> ECEF por GMST y ECEF -> geodetica WGS84.
     *
     * Si el TLE no parsea o algo no es finito -> `SatState(..., valid=false)`
     * con ceros declarados (nunca NaN).
     */
    fun propagate(tle: Tle, utcMs: Long): SatState {
        val el = parseElements(tle.line1, tle.line2)
            ?: return SatState(tle.name, 0.0, 0.0, 0.0, false)
        val utc = utcMs / 1000.0
        if (!utc.isFinite()) return SatState(tle.name, 0.0, 0.0, 0.0, false)

        val e = el.ecc.coerceIn(0.0, ECC_MAX)
        val incDeg = el.incDeg.coerceIn(0.0, 180.0)
        val mm = el.meanMotionRevDay.coerceIn(MM_MIN, MM_MAX)
        val inc = incDeg * DEG
        val sini = sin(inc)
        val cosi = cos(inc)

        val n = mm * 2.0 * PI_D / SECONDS_PER_DAY
        if (!(n > 0.0) || !n.isFinite()) return SatState(tle.name, 0.0, 0.0, 0.0, false)
        val a = cbrt(MU / (n * n))
        if (!(a > 0.0) || !a.isFinite()) return SatState(tle.name, 0.0, 0.0, 0.0, false)

        // Deriva secular J2 (formulas clasicas, mimo el modelo 2 cuerpos de M):
        //   p = a(1-e^2);  k = 1.5*J2*(Re/p)^2*n
        //   dRAAN/dt = -k*cos(i);  dargp/dt = k*(2 - 2.5*sin^2 i)
        val p = a * (1.0 - e * e)
        val k2 = if (p > 0.0) {
            1.5 * J2 * (EARTH_RADIUS_KM / p) * (EARTH_RADIUS_KM / p) * n
        } else {
            0.0
        }
        val raanDot = -k2 * cosi
        val argpDot = k2 * (2.0 - 2.5 * sini * sini)

        val dt = utc - el.epochUtc
        val ma = el.meanAnomDeg * DEG + n * dt
        val eccAnom = solveKepler(ma, e) ?: return SatState(tle.name, 0.0, 0.0, 0.0, false)

        val cosE = cos(eccAnom)
        val sinE = sin(eccAnom)
        val r = a * (1.0 - e * cosE)
        val nu = atan2(sqrt(max(1.0 - e * e, 0.0)) * sinE, cosE - e)
        val xp = r * cos(nu)
        val yp = r * sin(nu)

        val raan = el.raanDeg * DEG + raanDot * dt
        val argp = el.argpDeg * DEG + argpDot * dt
        val cr = cos(raan)
        val sr = sin(raan)
        val ca = cos(argp)
        val sa = sin(argp)

        val xTeme = (cr * ca - sr * sa * cosi) * xp + (-cr * sa - sr * ca * cosi) * yp
        val yTeme = (sr * ca + cr * sa * cosi) * xp + (-sr * sa + cr * ca * cosi) * yp
        val zTeme = (sa * sini) * xp + (ca * sini) * yp
        if (!xTeme.isFinite() || !yTeme.isFinite() || !zTeme.isFinite()) {
            return SatState(tle.name, 0.0, 0.0, 0.0, false)
        }

        val gmst = gmstRad(utc)
        val c = cos(gmst)
        val s = sin(gmst)
        val xEcef = c * xTeme + s * yTeme
        val yEcef = -s * xTeme + c * yTeme
        val zEcef = zTeme

        val geo = ecefToGeodetic(xEcef, yEcef, zEcef)
        val valid = geo[0].isFinite() && geo[1].isFinite() && geo[2].isFinite()
        return if (valid) SatState(tle.name, geo[0], geo[1], geo[2], true)
        else SatState(tle.name, 0.0, 0.0, 0.0, false)
    }

    /**
     * Puntos de satelite como GL_POINTS pos(3)+col(3), esfera unidad R_E.
     *
     * - Solo estados `valid` con lat/lon/alt finitas; se toman los primeros
     *   [maxCount] (acotado a 0..4096). Sin estados -> FloatArray(0).
     * - Posicion en el marco del motor derivada de ECEF (misma convencion que
     *   el desktop `latLonAltToScene`): `phi = pi/2 - lat`, `theta = pi - lon`,
     *   `r = max(1, 1 + alt/6371)`, `x = r*sin(phi)*cos(theta)`,
     *   `y = r*cos(phi)`, `z = r*sin(phi)*sin(theta)`.
     * - Color por altitud (regimenes del desktop, declarados): LEO cian
     *   (< 2000 km), GEO magenta (banda +-2000 km de 35786), MEO amarillo
     *   (< 30000 km), HEO naranja.
     */
    fun buildPoints(states: List<SatState>, maxCount: Int = 512): FloatArray {
        val cap = maxCount.coerceIn(0, 4096)
        if (cap == 0 || states.isEmpty()) return FloatArray(0)
        val out = FloatArray(cap * FLOATS_PER_VERTEX)
        var o = 0
        var used = 0
        for (st in states) {
            if (used >= cap) break
            if (!st.valid) continue
            if (!st.latDeg.isFinite() || !st.lonDeg.isFinite() || !st.altKm.isFinite()) continue
            val lat = st.latDeg.coerceIn(-90.0, 90.0) * DEG
            val lon = st.lonDeg * DEG
            val phi = PI_D / 2.0 - lat
            val theta = PI_D - lon
            val r = max(1.0, 1.0 + st.altKm / ENGINE_RADIUS_KM)
            val sp = sin(phi)
            val x = r * sp * cos(theta)
            val y = r * cos(phi)
            val z = r * sp * sin(theta)
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) continue
            val col = regimeColor(st.altKm)
            out[o] = x.toFloat(); out[o + 1] = y.toFloat(); out[o + 2] = z.toFloat()
            out[o + 3] = col[0]; out[o + 4] = col[1]; out[o + 5] = col[2]
            o += FLOATS_PER_VERTEX
            ++used
        }
        return if (o == out.size) out else out.copyOf(o)
    }

    // ---- Helpers privados ----

    /** Elementos medios parseados de las lineas (epoca en segundos UTC). */
    private class Elements(
        val epochUtc: Double,
        val incDeg: Double,
        val raanDeg: Double,
        val ecc: Double,
        val argpDeg: Double,
        val meanAnomDeg: Double,
        val meanMotionRevDay: Double,
    )

    private fun parseElements(line1: String, line2: String): Elements? {
        val l1 = line1.trimEnd()
        val l2 = line2.trimEnd()
        if (l1.length != TLE_LINE_LEN || l2.length != TLE_LINE_LEN) return null
        if (!l1.startsWith("1 ") || !l2.startsWith("2 ")) return null
        if (l1.substring(2, 7) != l2.substring(2, 7)) return null
        if (!checksumOk(l1) || !checksumOk(l2)) return null
        val epochField = l1.substring(18, 32)
        val yy = epochField.substring(0, 2).toIntOrNull() ?: return null
        val doy = epochField.substring(2).toDoubleOrNull() ?: return null
        val inc = readField(l2, 8, 8) ?: return null
        val raan = readField(l2, 17, 8) ?: return null
        val eccRaw = readField(l2, 26, 7) ?: return null
        val argp = readField(l2, 34, 8) ?: return null
        val ma = readField(l2, 43, 8) ?: return null
        val mm = readField(l2, 52, 11) ?: return null
        val ecc = eccRaw * 1.0e-7
        if (!(doy > 0.0 && doy < 367.0)) return null
        if (!(inc in 0.0..180.0)) return null
        if (!(ecc >= 0.0 && ecc < 1.0)) return null
        if (!(mm > 0.0 && mm <= MM_MAX)) return null
        return Elements(
            epochUtc = tleEpochToUtc(yy, doy),
            incDeg = inc,
            raanDeg = normDeg(raan),
            ecc = ecc,
            argpDeg = normDeg(argp),
            meanAnomDeg = normDeg(ma),
            meanMotionRevDay = mm,
        )
    }

    /** Lee un campo numerico de ancho fijo; null si esta vacio o hay basura. */
    private fun readField(s: String, start: Int, len: Int): Double? {
        if (start < 0 || start + len > s.length) return null
        val tok = s.substring(start, start + len).trim()
        if (tok.isEmpty()) return null
        val v = tok.toDoubleOrNull() ?: return null
        return if (v.isFinite()) v else null
    }

    private fun normDeg(d: Double): Double {
        if (!d.isFinite()) return 0.0
        var r = d % 360.0
        if (r < 0.0) r += 360.0
        return r
    }

    /** Dias desde 1970-01-01 (Howard Hinnant), valido para fechas modernas. */
    private fun daysFromCivil(yIn: Int, m: Int, d: Int): Long {
        var y = yIn
        y -= if (m <= 2) 1 else 0
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era.toLong() * 146097L + doe.toLong() - 719468L
    }

    private fun tleEpochToUtc(yy: Int, dayOfYear: Double): Double {
        val year = if (yy >= 57) 1900 + yy else 2000 + yy
        val days = daysFromCivil(year, 1, 1)
        return days.toDouble() * SECONDS_PER_DAY + (dayOfYear - 1.0) * SECONDS_PER_DAY
    }

    /**
     * GMST (rad) de un instante UTC en segundos Unix (Vallado 3-45).
     * Precision declarada: arco-segundo para fechas modernas, UT1 ~ UTC,
     * sin nutacion ni movimiento polar. No finito -> 0.0.
     */
    private fun gmstRad(utc: Double): Double {
        if (!utc.isFinite()) return 0.0
        val jd = utc / SECONDS_PER_DAY + 2440587.5
        val t = (jd - 2451545.0) / 36525.0
        var temp = -6.2e-6 * t * t * t + 0.093104 * t * t +
            (876600.0 * 3600.0 + 8640184.812866) * t + 67310.54841
        temp = (temp * DEG / 240.0) % (2.0 * PI_D)
        if (temp < 0.0) temp += 2.0 * PI_D
        return if (temp.isFinite()) temp else 0.0
    }

    /**
     * Kepler por Newton acotado (40 iteraciones, M normalizada a [-pi, pi]).
     * Guardas: e fuera de [0, 1), derivada ~ 0 o residuo final > 1e-9 -> null.
     */
    private fun solveKepler(meanAnomRad: Double, ecc: Double): Double? {
        if (!meanAnomRad.isFinite()) return null
        if (!(ecc >= 0.0 && ecc < 1.0)) return null
        var m = meanAnomRad % (2.0 * PI_D)
        if (m > PI_D) m -= 2.0 * PI_D
        if (m < -PI_D) m += 2.0 * PI_D
        var e = m + ecc * sin(m)
        for (it in 0 until 40) {
            val f = e - ecc * sin(e) - m
            val fp = 1.0 - ecc * cos(e)
            if (!(abs(fp) > 1e-12)) return null
            val step = f / fp
            e -= step
            if (abs(step) < 1e-13) break
        }
        if (!e.isFinite()) return null
        return if (abs(e - ecc * sin(e) - m) > 1e-9) null else e
    }

    /**
     * ECEF (km) -> lat/lon geodeticas WGS84 y altitud (Hirvonen iterativo, 5
     * iteraciones, como el desktop). Polo exacto guardado (p = 0).
     */
    private fun ecefToGeodetic(x: Double, y: Double, z: Double): DoubleArray {
        val a = EARTH_RADIUS_KM
        val f = 1.0 / 298.257223563
        val e2 = 2.0 * f - f * f
        val p = sqrt(x * x + y * y)
        val lon = atan2(y, x)
        if (p == 0.0) {
            val lat = if (z >= 0.0) 90.0 else -90.0
            val alt = abs(z) - a * (1.0 - f)
            return doubleArrayOf(lat, 0.0, alt)
        }
        var lat = atan2(z, p * (1.0 - e2))
        var alt = 0.0
        for (i in 0 until 5) {
            val sinLat = sin(lat)
            val nn = a / sqrt(1.0 - e2 * sinLat * sinLat)
            alt = p / cos(lat) - nn
            lat = atan2(z, p * (1.0 - (e2 * nn) / (nn + alt)))
        }
        return doubleArrayOf(lat * RAD, lon * RAD, alt)
    }

    /** Colores por regimen del desktop (declarados, altitud media). */
    private fun regimeColor(altKm: Double): FloatArray {
        val alt = if (altKm.isFinite()) altKm else 0.0
        return when {
            alt < LEO_MAX_KM -> floatArrayOf(0.35f, 0.85f, 1.00f)          // LEO cian
            abs(alt - GEO_ALT_KM) <= GEO_BAND_KM -> floatArrayOf(1.00f, 0.35f, 0.95f) // GEO magenta
            alt < MEO_MAX_KM -> floatArrayOf(1.00f, 0.88f, 0.30f)          // MEO amarillo
            else -> floatArrayOf(1.00f, 0.55f, 0.15f)                       // HEO naranja
        }
    }
}
