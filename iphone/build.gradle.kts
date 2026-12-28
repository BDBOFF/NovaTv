import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget

plugins {
    kotlin("multiplatform") version "2.2.21"
    kotlin("plugin.compose") version "2.2.21"
    kotlin("plugin.serialization") version "2.2.21"
    id("org.jetbrains.compose") version "1.9.3"
}

// Secret fourni par GitHub Actions, comme pour l'APK (jamais écrit dans le dépôt)
val tmdbKey: String = (project.findProperty("TMDB_API_KEY") as String?) ?: System.getenv("TMDB_API_KEY") ?: ""

/**
 * Le code de l'appli iPhone EST le code de l'appli Android : on copie app/src/main/java au moment
 * de la fabrication, sans jamais l'écrire dans app/. Seuls les fichiers listés dans `exclude`
 * ont un équivalent iPhone dans src/iosMain.
 */
val androidSources = tasks.register<Sync>("androidSources") {
    from("../app/src/main/java")
    exclude("com/nova/tv/MainActivity.kt", "com/nova/tv/NovaApp.kt")
    exclude("com/nova/tv/data/PhoneForm.kt", "com/nova/tv/data/Updater.kt")
    into(layout.buildDirectory.dir("generated/android"))
    // Imports que la JVM fournit d'office et que Kotlin/Native demande explicitement
    val extra = "import compat.*; import kotlin.concurrent.Volatile; import kotlinx.coroutines.IO"
    inputs.property("extra", extra)
    filter { line: String -> if (line.startsWith("package ")) "$line; $extra" else line }
    // Gros catalogues : décodés film par film pour rester dans la mémoire permise par iOS
    filesMatching("**/data/XtreamClient.kt") {
        filter { line: String -> line.replace("json.parseToJsonElement(t)", "compat.parseLazy(json, t)") }
    }
}

val buildConfig = tasks.register("iosBuildConfig") {
    val out = layout.buildDirectory.dir("generated/config")
    val key = tmdbKey
    inputs.property("key", key)
    outputs.dir(out)
    doLast {
        val f = out.get().file("com/nova/tv/BuildConfig.kt").asFile
        f.parentFile.mkdirs()
        f.writeText(
            """
            package com.nova.tv

            object BuildConfig {
                const val TMDB_API_KEY = "$key"
                /** Numéro de fabrication, lu dans l'appli installée (Info.plist). */
                val VERSION_CODE: Int by lazy {
                    (platform.Foundation.NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleVersion") as? String)?.toIntOrNull() ?: 1
                }
                val VERSION_NAME: String get() = "1.${'$'}VERSION_CODE"
            }
            """.trimIndent()
        )
    }
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64(), iosX64()).forEach { t: KotlinNativeTarget ->
        t.binaries.framework {
            baseName = "Shared"
            isStatic = true
            binaryOption("bundleId", "com.samoth.tv.shared")
        }
    }

    compilerOptions {
        optIn.addAll(
            "kotlinx.cinterop.ExperimentalForeignApi",
            "kotlinx.cinterop.BetaInteropApi",
            "kotlin.experimental.ExperimentalNativeApi",
            "kotlin.io.encoding.ExperimentalEncodingApi",
            "androidx.compose.ui.ExperimentalComposeUiApi",
            "androidx.compose.foundation.ExperimentalFoundationApi",
        )
    }

    sourceSets {
        iosMain {
            kotlin.srcDir(androidSources)
            kotlin.srcDir(buildConfig)
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.animation)
                implementation(compose.material3)
                implementation(compose.ui)
                implementation("org.jetbrains.compose.ui:ui-backhandler:1.9.3")
                implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
                implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.9.6")
                implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.9.6")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
                implementation("io.coil-kt.coil3:coil-compose:3.3.0")
                implementation("io.coil-kt.coil3:coil-network-ktor3:3.3.0")
                implementation("io.ktor:ktor-client-darwin:3.3.3")
            }
        }
    }
}
