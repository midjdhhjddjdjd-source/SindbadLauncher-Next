plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.sindbad.launcher.next"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.sindbad.launcher.next"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"

        // Where the runtime packs come from. `assets` bundles jre25 and jre21 in the
        // APK; `download` leaves them out and the same installer fetches them from the
        // pinned release, so both paths run the same code and CI builds both.
        val packMode = (project.findProperty("pack.mode") as String?) ?: "assets"
        buildConfigField("String", "PACK_MODE", "\"$packMode\"")
    }

    // One APK per ABI, the way the released launcher ships. CI builds a single
    // ABI per job with -Psindbad.abis=<abi> to keep each run short.
    val requestedAbis = (project.findProperty("sindbad.abis") as String?)
        ?.split(",")
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.toTypedArray()
        ?: arrayOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")

    splits {
        abi {
            isEnable = true
            reset()
            include(*requestedAbis)
            isUniversalApk = false
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        // The 10.x line packages its natives with useLegacyPackaging = true, which is what
        // makes android:extractNativeLibs true in the manifest: the loader then finds
        // lib/<abi>/*.so on disk under the install directory. Without it the libraries
        // stay inside base.apk and every absolute dlopen of one fails, which is not a
        // missing file and does not read like one.
        jniLibs {
            useLegacyPackaging = true
            // libshaderc.so is 9.5 MB per ABI and nothing on the launch path opens it: it
            // is there for a game that compiles GLSL to SPIR-V itself. 10.8.11 does not
            // carry it in lib/ either. The flag exists so a debug APK that has to travel
            // as a message attachment can drop it; a normal build keeps it.
            if (project.hasProperty("pack.trimShaderc")) {
                excludes += "**/libshaderc.so"
            }
        }
    }

    // The Rust core is built by scripts/build-rust.sh and lands here as
    // libsindbad_core.so per ABI. Keeping the Gradle build free of cargo means a
    // Kotlin-only change never needs the NDK.
    sourceSets["main"].jniLibs.srcDir(layout.projectDirectory.dir("src/main/jniLibs"))
}

// Every `System.loadLibrary("x")` in the app must have a libx.so to load, per ABI, in
// jniLibs or in a vendored AAR's jni/ set. This has reached a device four times as a name
// with no counterpart on the other side, so it runs as part of the build rather than as a
// script somebody remembers to invoke.
val checkLoadLibrary by tasks.registering(Exec::class) {
    group = "verification"
    description = "Fails when a System.loadLibrary name has no library to load."
    commandLine("bash", rootProject.file("scripts/check-load-library.sh").path)
    // The daemon's environment is not the shell's: `unzip` lives on a PATH Gradle may not
    // have inherited, and a missing tool reads exactly like a missing library.
    environment("PATH", System.getenv("PATH") ?: "/usr/local/bin:/usr/bin:/bin")
}

tasks.named("preBuild") {
    dependsOn(checkLoadLibrary)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // Their borrowed file-writing code calls org.apache.commons.io.FileUtils directly. It
    // is a name in their source, not a decision of ours; the library is 200 KB and used
    // only by the ported context helpers.
    implementation("commons-io:commons-io:2.16.1")
    // The engine module owns the runtime packs and the unpack; the app only
    // drives it. Rust still decides what counts as an installed runtime.
    // Their SDL glue (org/libsdl/app, copied unchanged) is an AppCompat activity and
    // shows its message box through MaterialAlertDialogBuilder. These are the two
    // libraries their own source names, nothing else.
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation(project(":engine"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.documentfile)
    // The engine's own native libraries, vendored as AARs exactly as the 10.x line
    // vendored them: the same file, the same sha256 in binaries.sha256, unpacked by
    // Gradle into jni/<abi> so `libopenal.so` lands in the APK's native library dir.
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar"))))
    // The control-layout engine, imported from 10.8.11. The overlay draws with it and the
    // launch target carries the path to the layout file it reads.
    implementation(project(":layercontroller"))

    // Host tests for the pure logic: redaction, and whatever else can be proven
    // without a device. A gate that is only written down is a gate nobody has
    // tried to walk through.
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
