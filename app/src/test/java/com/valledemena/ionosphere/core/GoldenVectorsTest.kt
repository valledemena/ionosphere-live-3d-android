package com.valledemena.ionosphere.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Golden vectors cruzados F12 (paridad con el desktop C++).
 *
 * Lee `app/src/test/resources/golden/golden.json` (emitido por el harness
 * `golden_gen/gen.cpp` contra las cabeceras REALES del desktop) y compara cada
 * caso con la implementacion Android, con tolerancia DECLARADA por modulo.
 *
 * Divergencias documentadas:
 * - **igrf**: el desktop tiene IGRF-14 completo (grado 1..8) y `fieldNed`;
 *   Android solo porta el dipolo grado 1 (para el eje de la magnetopausa) y no
 *   tiene `fieldNed`. Los goldens de igrf se registran como referencia del
 *   desktop y NO se comparan (falta el modulo en Android); se espera que un
 *   port futuro del IGRF completo ajuste estas cifras.
 * - **parker.lag_deg**: `ParkerMath::spiralLagDeg` (angulo de atraso en grados)
 *   no tiene equivalencia en Android; Android porta `parkerPitchRe` (k en
 *   R_E/rad, [ParkerGeometry.kRadiusPerRad]). Solo se compara `k_radius_per_rad`.
 * - **solar**: la direccion del desktop `SolarPosition::getDirection` esta en el
 *   marco MECANICO `(-fx, z, fy)`; Android `SolarPosition.directionAt` devuelve
 *   el marco de ESCENA `(fx, z, -fy)`. Se convierte el resultado Android a marco
 *   mecanico `(-sx, sy, -sz)` antes de comparar.
 */
class GoldenVectorsTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val stream = javaClass.getResourceAsStream("/golden/golden.json")
        ?: error("no se encontro /golden/golden.json en el test classpath")
    private val root: JsonObject = json.parseToJsonElement(stream.readBytes().decodeToString()).jsonObject

    // Tolerancia DECLARADA por modulo: relativa, compat float (7 digitos).
    private inline fun assertRel(actual: Double, expected: Double, relTol: Double, label: String) {
        val denom = maxOf(abs(expected), 1e-12)
        val rel = abs(actual - expected) / denom
        assertTrue("$label: actual=$actual expected=$expected rel=$rel tol=$relTol", rel <= relTol)
    }

    private fun JsonObject.field(name: String): Double =
        this[name]?.jsonPrimitive?.content?.toDoubleOrNull()
            ?: error("campo $name esperado en $this")

    private fun casesFor(module: String): JsonObject =
        root[module]?.jsonObject?.get("cases")?.jsonObject ?: JsonObject(emptyMap())

    @Test
    fun `shue r0 alpha radius coinciden con el desktop`() {
        val cases = casesFor("shue")
        assertTrue("shue sin casos", cases.isNotEmpty())
        for ((name, ce) in cases) {
            val obj = ce.jsonObject
            val input = obj["input"]?.jsonObject ?: continue
            val expected = obj["expected"]?.jsonObject ?: continue
            val bz = input.field("bz").toFloat()
            val dp = input.field("dp").toFloat()
            val theta = input.field("theta").toFloat()

            val r0Act = MagnetosphereGeometry.r0(bz, dp).toDouble()
            val alphaAct = MagnetosphereGeometry.alpha(bz, dp).toDouble()
            val radiusAct = MagnetosphereGeometry.radius(theta, bz, dp).toDouble()

            assertRel(r0Act, expected.field("r0"), 1e-4, "$name r0")
            assertRel(alphaAct, expected.field("alpha"), 1e-4, "$name alpha")
            assertRel(radiusAct, expected.field("radius"), 1e-4, "$name radius")
        }
    }

    @Test
    fun `parker k radius per rad coincide con el desktop`() {
        val cases = casesFor("parker")
        val pitch = cases["pitch"] ?: error("parker.pitch esperado")
        val exp = pitch.jsonObject["expected"]?.jsonObject ?: error("parker pitch expected")
        val kDesk = exp.field("k_radius_per_rad")
        val kAndroid = ParkerGeometry.kRadiusPerRad(400.0)
        assertRel(kAndroid, kDesk, 1e-4, "parker k_radius_per_rad(v=400)")
    }

    @Test
    fun `solar direccion coincide con el desktop (marco mecanico)`() {
        val cases = casesFor("solar")
        assertTrue("solar sin casos", cases.isNotEmpty())
        val epochs = doubleArrayOf(0.0, 1790000000.0, 1796000000.0)
        for ((name, ce) in cases) {
            val obj = ce.jsonObject
            val expected = obj["expected"]?.jsonObject ?: continue
            // El golden usa utcSeconds; directionAt espera milisegundos.
            val utcSec = obj["input"]?.jsonObject?.field("utcSeconds") ?: 0.0
            val s = SolarPosition.directionAt((utcSec * 1000.0).toLong())
            // Android -> marco mecanico del desktop: motor = (-sx, sy, -sz).
            val mx = -s[0].toDouble()
            val my = s[1].toDouble()
            val mz = -s[2].toDouble()
            assertRel(mx, expected.field("x"), 1e-4, "$name motor.x")
            assertRel(my, expected.field("y"), 1e-4, "$name motor.y")
            assertRel(mz, expected.field("z"), 1e-4, "$name motor.z")
        }
    }

    @Test
    fun `igrf goldens quedan registrados como referencia del desktop (Android no porta fieldNed)`() {
        // Divergencia documentada: Android solo porta el dipolo grado 1 y no
        // tiene fieldNed; el IGRF completo (grado 1..8) no existe en Android.
        val cases = casesFor("igrf")
        assertTrue("igrf deberia tener 4 casos de referencia", cases.size == 4)
        // Sin llamadas de comparacion a proposito: solo registramos el archivo.
        // Un port futuro del IGRF completo debe hacer coincidir estas cifras.
    }

    @Test
    fun `hfsecant coincide con el desktop`() {
        val cases = casesFor("hfsecant")
        val s1 = cases["s1"] ?: error("hfsecant.s1 esperado")
        val expected = s1.jsonObject["expected"]?.jsonObject ?: error("hfsecant expected")
        val muf = HfTraceGeometry.secantMuf(7.0, 500.0, 300.0)
        assertRel(muf, expected.field("secantMuf"), 1e-4, "hfsecant secantMuf(foF2=7,hop=500,hmF2=300)")
    }
}