import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    // Required at runtime by samsung-health-data-api-1.1.0.aar (ReadDataRequest references kotlinx.parcelize.Parceler).
    id("kotlin-parcelize")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val samsungSdk = file("libs/samsung-health-data-api-1.1.0.aar")
require(samsungSdk.isFile) { "请将官方 samsung-health-data-api-1.1.0.aar 放入 app/libs/" }

val signingProps = Properties().apply {
    val file = rootProject.file("signing.properties")
    if (file.isFile) {
        file.inputStream().use { load(it) }
    }
}

fun signingOption(envKey: String, propKey: String): String? =
    System.getenv(envKey)?.trim()?.takeIf { it.isNotEmpty() }
        ?: signingProps.getProperty(propKey)?.trim()?.takeIf { it.isNotEmpty() }

val externalDebugStorePath = signingOption("HB_STORE_FILE", "storeFile")

android {
    namespace = "com.personal.healthbridge"
    sourceSets["main"].java.srcDir("../link/src/main/java")
    compileSdk = 36
    defaultConfig {
        applicationId = "com.personal.healthbridge"
        minSdk = 29
        targetSdk = 36
        versionCode = 15
        versionName = "0.8.0"
    }
    signingConfigs {
        if (externalDebugStorePath != null) {
            val resolvedStore = rootProject.file(externalDebugStorePath)
            require(resolvedStore.isFile) { "未找到签名密钥库文件: ${resolvedStore.path}" }
            val resolvedPassword = signingOption("HB_STORE_PASSWORD", "storePassword")
                ?: signingOption("HB_PASSWORD_FILE", "passwordFile")?.let { path ->
                    val pwFile = rootProject.file(path)
                    require(pwFile.isFile) { "未找到签名密码文件: ${pwFile.path}" }
                    pwFile.readText().trim()
                }
            require(!resolvedPassword.isNullOrEmpty()) {
                "已指定签名密钥库 ${resolvedStore.path}，但未提供 storePassword / passwordFile（或对应环境变量）"
            }
            val resolvedAlias = signingOption("HB_KEY_ALIAS", "keyAlias") ?: "androiddebugkey"
            val resolvedKeyPassword = signingOption("HB_KEY_PASSWORD", "keyPassword") ?: resolvedPassword
            getByName("debug") {
                storeFile = resolvedStore
                storePassword = resolvedPassword
                keyAlias = resolvedAlias
                keyPassword = resolvedKeyPassword
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
dependencies {
    implementation(files(samsungSdk))
    implementation("com.google.code.gson:gson:2.13.2")
    implementation(platform("androidx.compose:compose-bom:2026.03.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    implementation("com.google.guava:guava:31.1-android")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
}
