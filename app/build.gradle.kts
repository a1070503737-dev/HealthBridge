plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.parcelize")
}
android {
    namespace = "local.jax.samsunghealthbridge"
    compileSdk = 35
    defaultConfig {
        applicationId = "local.jax.samsunghealthbridge"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1-read-test"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    // User-supplied official Samsung Health Data SDK AAR only; never commit it.
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar"))))
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
