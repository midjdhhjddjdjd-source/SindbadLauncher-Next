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
