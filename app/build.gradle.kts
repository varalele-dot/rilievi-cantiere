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
        versionCode = 5
        versionName = "1.3"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") + (if (project.hasProperty("simulatore")) listOf("x86_64") else emptyList()) }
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
        val base = assetModello.get().asFile
        base.deleteRecursively()
        // Il secondo modello riconosce il timbro della voce.
        for ((nome, cartella) in listOf(modello to "model-it", "vosk-model-spk-0.4" to "model-spk")) {
            val zip = File(temporaryDir, "$nome.zip")
            URI("https://alphacephei.com/vosk/models/$nome.zip").toURL().openStream().use { i -> zip.outputStream().use { i.copyTo(it) } }
            copy { from(zipTree(zip)); into(base) }
            check(File(base, nome).renameTo(File(base, cartella))) { "modello $nome non trovato" }
        }
        File(base, "model-it/uuid").writeText(modello)
    }
}
tasks.named("preBuild") { dependsOn(scaricaModello) }
