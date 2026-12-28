import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val modello = "vosk-model-small-it-0.22"
val assetModello = layout.buildDirectory.dir("modello-assets")

android {
    namespace = "it.rilievi.cantiere"
    compileSdk = 34
    defaultConfig {
        applicationId = "it.rilievi.cantiere"
        minSdk = 29
        targetSdk = 34
        versionCode = 4
        versionName = "1.2"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    // Firma fissa, così una versione nuova si installa sopra la vecchia senza perdere i dati.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore"); storePassword = "android"
            keyAlias = "androiddebugkey"; keyPassword = "android"
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    sourceSets["main"].assets.srcDir(assetModello)
}

dependencies {
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    implementation("com.alphacephei:vosk-android:0.3.47@aar")
}

/** Scarica il modello vocale italiano (circa 50 MB) e lo mette dentro l'app. */
val scaricaModello by tasks.registering {
    outputs.dir(assetModello)
    doLast {
        val zip = File(temporaryDir, "modello.zip")
        URI("https://alphacephei.com/vosk/models/$modello.zip").toURL().openStream().use { i -> zip.outputStream().use { i.copyTo(it) } }
        val base = assetModello.get().asFile
        base.deleteRecursively()
        copy { from(zipTree(zip)); into(base) }
        File(base, modello).renameTo(File(base, "model-it"))
        File(base, "model-it/uuid").writeText(modello)
    }
}
tasks.named("preBuild") { dependsOn(scaricaModello) }
