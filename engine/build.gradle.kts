// The launch engine as a plain JVM module: no Android plugin, no Compose, no
// resources. That is deliberate, and it is what lets the contract checks run on a
// plain JVM in CI instead of needing an emulator.
//
// The Kotlin plugin comes from the build classpath, which the root project already
// puts there, so no version is declared here: declaring one is rejected as soon as
// the plugin is already on the classpath. The version in use is the one in
// gradle/libs.versions.toml, which the root build resolves.
plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    // The engine's Kotlin lives under kotlin/, beside native/ and libs/, so the
    // module reads as one thing rather than a conventional src tree.
    sourceSets["main"].kotlin.setSrcDirs(listOf("kotlin/src/main/java"))
    sourceSets["test"].kotlin.setSrcDirs(listOf("kotlin/src/test/java"))
}

dependencies {
    // The runtime packs are .tar.xz, and the JDK ships neither an xz decoder nor a
    // tar reader. The old launcher used the same two libraries for the same packs.
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
}

// Prints the pinned pack index for one ABI, so CI can fetch the .tar.xz files and
// check them against the digests in RuntimePacks.kt before the APK is assembled.
val packIndex by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Writes the pinned runtime pack index for one ABI."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.sindbad.engine.runtime.PackIndexKt")
    val abi = (project.findProperty("abi") as String?) ?: "arm64-v8a"
    val out = layout.buildDirectory.file("pack-index.txt").get().asFile
    args = listOf(abi, out.absolutePath)
}

val contractCheck by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Runs the launch engine's contract checks on a plain JVM."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.sindbad.engine.EngineContractCheckKt")
}

// The engine's checks are a plain main() run by contractCheck, not JUnit tests, so
// the standard test task has nothing to discover and is turned off rather than left
// to fail on an empty test source set.
tasks.named<Test>("test") {
    enabled = false
}

tasks.named("check") {
    dependsOn(contractCheck)
}

// The fixtures are resources of the test source set, beside the sources.
sourceSets["test"].resources.setSrcDirs(listOf("kotlin/src/test/resources"))
