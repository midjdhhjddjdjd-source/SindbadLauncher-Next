// The launch engine as a plain JVM module: no Android plugin, no Compose, no
// resources. That is deliberate, and it is what lets the contract checks run on a
// plain JVM in CI instead of needing an emulator.
//
// The Kotlin version here must track `kotlin` in gradle/libs.versions.toml. It is
// written out rather than taken from the catalog because this module is not applied
// through the root build file.
plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    // Sources live under src/*/java, the same layout as the rest of the project.
    sourceSets["main"].kotlin.srcDir("src/main/java")
    sourceSets["test"].kotlin.srcDir("src/test/java")
}

val contractCheck by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Runs the launch engine's contract checks on a plain JVM."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.sindbad.engine.EngineContractCheckKt")
}

tasks.named("check") {
    dependsOn(contractCheck)
}
