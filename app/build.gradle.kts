import java.io.ByteArrayOutputStream
import java.io.IOException

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.valledemena.ionosphere"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.valledemena.ionosphere"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0-r1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
    }

    lint {
        warningsAsErrors = false
        abortOnError = true
    }
}

// R4.6.6: el CI corre `testDebugUnitTest` y su log no publica cuantos tests
// corrieron. Este script imprime una linea `RESUMEN-TESTS ...` por tarea de test
// y falla si no hay resultados que resumir (ver gradle/tests-summary.gradle.kts).
apply(from = rootProject.file("gradle/tests-summary.gradle.kts"))

// F11-2: `earth-night.png` de NASA (asset byte-exacto) trae un chunk `zTXt` de
// ~23 MB (85% del fichero) que el APK no necesita; el runtime lo descarta con
// PngAssetSanitizer, pero empaquetarlo es peso muerto. Esta tarea reescribe el
// asset ANTES de empaquetar (sin chunks secundarios de texto/metadatos; solo
// los criticos) para que el APK quede mas pequeno. Como solo hay una copia, no
// genera duplicados; es la politica de chunks del runtime PngAssetSanitizer.
val stripAssetTextChunks by tasks.registering {
    val dst = file("src/main/assets/earth-night.png")
    val kept = setOf("IHDR", "PLTE", "tRNS", "IDAT", "IEND")
    inputs.file(dst)
    outputs.file(dst)
    doLast {
        val raw = dst.readBytes()
        require(raw.size >= 8) { "earth-night.png demasiado pequeno" }
        // Misma politica de chunks que PngAssetSanitizer (solo critico, CRC intacto).
        val keptBytes = ByteArrayOutputStream(raw.size)
        keptBytes.write(raw, 0, 8) // firma PNG
        var off = 8
        while (off + 12 <= raw.size) {
            val len = ((raw[off].toInt() and 0xFF) shl 24) or
                ((raw[off + 1].toInt() and 0xFF) shl 16) or
                ((raw[off + 2].toInt() and 0xFF) shl 8) or
                (raw[off + 3].toInt() and 0xFF)
            if (len < 0 || off + 12 + len > raw.size) throw IOException("chunk PNG invalido")
            val type = String(raw, off + 4, 4, Charsets.US_ASCII)
            // zTXt (texto comprimido) y demas auxiliares se descartan.
            if (type in kept) keptBytes.write(raw, off, 12 + len)
            off += 12 + len
            if (type == "IEND") break
        }
        // Escritura atomica sobre el asset para que empaque la copia saneada.
        val tmp = File(dst.parentFile, dst.name + ".tmp")
        tmp.writeBytes(keptBytes.toByteArray())
        if (!tmp.renameTo(dst)) {
            tmp.copyTo(dst, overwrite = true)
            tmp.delete()
        }
        logger.lifecycle("earth-night.png saneado: ${raw.size} -> ${keptBytes.size()} bytes (chunk zTXt eliminado)")
    }
}

// La tarea de empaquetado depende de que el asset quede saneado primero.
tasks.named("preBuild").configure { dependsOn(stripAssetTextChunks) }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
}
