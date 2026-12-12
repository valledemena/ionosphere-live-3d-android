package com.valledemena.ionosphere.data.source

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.valledemena.ionosphere.data.net.Outcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** Imagen SDO de disco completo AIA-304 (small 512), paridad desktop M11. */
private const val URL_A304 = "https://sdo.gsfc.nasa.gov/assets/img/latest/latest_512_0304.jpg"

/** TTL declarado del cache de disco (paridad desktop kCacheMaxAgeS = 15 min). */
const val SDO_TTL_MS = 15L * 60 * 1000L

private const val SOURCE = "SDO AIA-304 (latest_512)"

/**
 * Adaptador de imagen SDO (F7c-3): descarga UNA imagen (JPEG, HTTPS) y la
 * cachea en disco con TTL declarado. El problema: [com.valledemena.ionosphere.data.net.HttpClient]
 * devuelve `body: String?` (texto), que NO puede transportar bytes JPEG sin
 * corromperlos; por eso el fetch binario usa OkHttp directamente (OK, ya es
 * dependencia) y el decode (`BitmapFactory`) corre en `Dispatchers.IO` (fuera
 * del hilo principal).
 *
 * - Se valida el magic JPEG (`0xFF 0xD8` SOI) antes de decodificar.
 * - Cache en disco: `<cacheDir>/sdo_a304.jpg` + sidecar `.utc` con el instante
 *   de captura. Cache fresco -> [Outcome.Cached] (edad honesta); sin red ->
 *   cache stale o [Outcome.Failed]. NUNCA se inventa una imagen.
 */
class SdoImageAdapter(
    private val cacheDir: File,
    private val ttlMs: Long = SDO_TTL_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    private val jpgFile = File(cacheDir, "sdo_a304.jpg")
    private val utcFile = File(cacheDir, "sdo_a304.utc")

    /** Carga [Outcome] con el Bitmap (null si no se puede obtener). */
    suspend fun fetch(): Outcome<Bitmap> = withContext(Dispatchers.IO) {
        val now = clock()
        val cached = loadDisk(now)
        cached?.let { if (!it.stale) return@withContext Outcome.Cached(it.bitmap, it.source, it.fetchedAtMs, false) }

        val bytes = try {
            download()
        } catch (t: Throwable) {
            null
        }
        if (bytes != null) {
            val bmp = decode(bytes)
            if (bmp != null) {
                saveDisk(bytes, now)
                return@withContext Outcome.Live(bmp, SOURCE, now)
            }
        }
        if (cached != null) return@withContext Outcome.Cached(cached.bitmap, cached.source, cached.fetchedAtMs, true)
        return@withContext Outcome.Failed(
            if (bytes == null) java.io.IOException("SDO unreachable o HTTP != 200")
            else IllegalArgumentException("SDO imagen no decodificable"),
        )
    }

    private data class DiskImage(val bitmap: Bitmap, val source: String, val fetchedAtMs: Long, val stale: Boolean)

    private fun loadDisk(now: Long): DiskImage? {
        if (!jpgFile.exists()) return null
        val ts = utcFile.readText().trim().toLongOrNull() ?: return null
        if (!(ts > 0L)) return null
        val bytes = runCatching { jpgFile.readBytes() }.getOrNull() ?: return null
        if (bytes.size < 4 || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) return null
        val bmp = decode(bytes) ?: return null
        return DiskImage(bmp, SOURCE, ts, (now - ts) >= ttlMs)
    }

    private fun download(): ByteArray? {
        val req = Request.Builder().url(URL_A304)
            .header("User-Agent", "IonosphereLive3D-Android/0.x")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val bytes = resp.body?.bytes() ?: return null
            // Magic JPEG SOI antes de devolver bytes.
            if (bytes.size < 4 || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) return null
            return bytes
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()?.takeIf { it.width in 1..4096 && it.height in 1..4096 }

    private fun saveDisk(bytes: ByteArray, now: Long) {
        runCatching {
            cacheDir.mkdirs()
            jpgFile.writeBytes(bytes)
            utcFile.writeText("$now\n")
        }
    }
}