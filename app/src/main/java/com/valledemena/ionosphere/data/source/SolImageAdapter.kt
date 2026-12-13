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

/**
 * Productos de imagen solar adicionales (F10-r2H): LASCO C2 (SOHO) y D-RAP
 * (NOAA), siguiendo el patron de [SdoImageAdapter].
 *
 * - HTTPS + JPEG/PNG via OkHttp (el [com.valledemena.ionosphere.data.net.HttpClient]
 *   es text-only y no transporta binario), decode en [Dispatchers.IO].
 * - Cache en disco por producto (`<cacheDir>/<producto>.{jpg,png}` + sidecar
 *   `.utc`), TTL 15 min declarado. Sin red -> cache stale o [Outcome.Failed];
 *   nunca se inventa una imagen.
 */
class SolImageAdapter(
    private val cacheDir: File,
    private val ttlMs: Long = SOL_TTL_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    enum class Product(val id: String, val url: String, val source: String) {
        LASCO_C2(
            "lasco_c2",
            "https://soho.nascom.nasa.gov/data/realtime/c2/1024/latest.jpg",
            "SOHO LASCO C2",
        ),
        DRAP(
            "drap",
            "https://services.swpc.noaa.gov/images/d-rap-map-textOnly.png",
            "NOAA D-RAP",
        ),
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Carga [Outcome] con el Bitmap del [product] (o null si no se obtiene). */
    suspend fun fetch(product: Product): Outcome<Bitmap> = withContext(Dispatchers.IO) {
        val now = clock()
        val cached = loadDisk(product, now)
        cached?.let { if (!it.stale) return@withContext Outcome.Cached(it.bitmap, it.source, it.fetchedAtMs, false) }

        val bytes = try {
            download(product)
        } catch (t: Throwable) {
            null
        }
        if (bytes != null) {
            val bmp = decode(bytes)
            if (bmp != null) {
                saveDisk(product, bytes, now)
                return@withContext Outcome.Live(bmp, product.source, now)
            }
        }
        if (cached != null) return@withContext Outcome.Cached(cached.bitmap, cached.source, cached.fetchedAtMs, true)
        return@withContext Outcome.Failed(
            if (bytes == null) java.io.IOException("${product.source}: unreachable o HTTP != 200")
            else IllegalArgumentException("${product.source}: imagen no decodificable"),
        )
    }

    private data class DiskImage(val bitmap: Bitmap, val source: String, val fetchedAtMs: Long, val stale: Boolean)

    private fun fileFor(p: Product, ext: String): File = File(cacheDir, "${p.id}.$ext")
    private fun utcFor(p: Product): File = File(cacheDir, "${p.id}.utc")

    private fun loadDisk(p: Product, now: Long): DiskImage? {
        val jpgFile = fileFor(p, "jpg")
        val pngFile = fileFor(p, "png")
        val utc = utcFor(p)
        if (!utc.exists() || (!jpgFile.exists() && !pngFile.exists())) return null
        val ts = utc.readText().trim().toLongOrNull() ?: return null
        if (!(ts > 0L)) return null
        val bytes = runCatching {
            (if (jpgFile.exists()) jpgFile else pngFile).readBytes()
        }.getOrNull() ?: return null
        if (bytes.size < 4) return null
        // magic JPEG (0xFFD8) o PNG (0x89504E47)
        val isJpeg = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
        val isPng = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        if (!isJpeg && !isPng) return null
        val bmp = decode(bytes) ?: return null
        return DiskImage(bmp, p.source, ts, (now - ts) >= ttlMs)
    }

    private fun download(p: Product): ByteArray? {
        val req = Request.Builder().url(p.url)
            .header("User-Agent", "IonosphereLive3D-Android/0.x")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val bytes = resp.body?.bytes() ?: return null
            if (bytes.size < 4) return null
            return bytes
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? = runCatching {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()?.takeIf { it.width in 1..4096 && it.height in 1..4096 }

    private fun saveDisk(p: Product, bytes: ByteArray, now: Long) {
        runCatching {
            cacheDir.mkdirs()
            // mantiene su extension por el tipo real (PNG para D-RAP, JPEG para LASCO).
            val ext = if (bytes[0] == 0x89.toByte()) "png" else "jpg"
            fileFor(p, ext).writeBytes(bytes)
            utcFor(p).writeText("$now\n")
        }
    }

    companion object {
        const val SOL_TTL_MS = 15L * 60 * 1000L
    }
}