// Imported from Sindbad 10.8.11 (midjdhhjddjdjd-source/SindbadLauncher at 10.8.11),
// module InputMap. Unchanged apart from the version catalog: the keycode tables are the
// ones the control layouts name their keys with, and re-deriving them would be a second
// mapping that disagrees with every layout file people already have.
plugins {
    id("com.android.library")
}

android {
    namespace = "com.movtery.inputmap"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    testImplementation(libs.junit)
}
