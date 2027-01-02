plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The LWJGL AAR ships its natives as assets (assets/app_runtime/lwjgl/3.4.3/natives/<abi>/),
// where neither System.loadLibrary nor an absolute path can reach them: assets are not files.
// Copy the per-ABI set into a generated jniLibs directory so they land in the APK's
// lib/<abi>/, which is the directory every -Dorg.lwjgl.*.libname in the launch plan points at.
val unpackLwjglNatives = tasks.register<Copy>("unpackLwjglNatives") {
    from(zipTree(layout.projectDirectory.file("libs/lwjgl-3.4.3-natives-release.aar"))) {
        include("assets/app_runtime/lwjgl/3.4.3/natives/*/*.so")
        // libSDL3.so comes from the SDL AAR's jni/ and is already a jniLib. A second copy
        // under the same name fails the merge, and it is the same 3.4.3 build either way.
        exclude("**/libSDL3.so")
        eachFile {
            // <abi>/<file> at the root of the jniLibs directory, which is the only
            // layout the native-lib merge understands.
            path = "${file.parentFile.name}/${file.name}"
        }
    }
    into(layout.buildDirectory.dir("generated/lwjglNatives"))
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
        }
    }

    // The Rust core is built by scripts/build-rust.sh and lands here as
    // libsindbad_core.so per ABI. Keeping the Gradle build free of cargo means a
    // Kotlin-only change never needs the NDK.
    sourceSets["main"].jniLibs.srcDir(layout.projectDirectory.dir("src/main/jniLibs"))
    // Same directory, filled from the vendored AAR rather than by hand. A plain path, not a
    // Provider: the Android SourceSet API refuses Providers, and the task above fills it
    // before preBuild, which is before anything reads it.
    sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("generated/lwjglNatives").get().asFile.path)
}

tasks.named("preBuild") {
    dependsOn(unpackLwjglNatives)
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
    // The engine's own native libraries, vendored as AARs exactly as the 10.x line
    // vendored them: the same file, the same sha256 in binaries.sha256, unpacked by
    // Gradle into jni/<abi> so `libopenal.so` lands in the APK's native library dir.
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar"))))

    // Host tests for the pure logic: redaction, and whatever else can be proven
    // without a device. A gate that is only written down is a gate nobody has
    // tried to walk through.
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
