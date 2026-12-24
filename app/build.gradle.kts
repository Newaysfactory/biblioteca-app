plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val versione = providers.gradleProperty("versione").orElse("0.0.1").get()

android {
    namespace = "arca.app"
    compileSdk = 37
    defaultConfig {
        applicationId = "it.newaysfactory.biblioteca"
        minSdk = 28
        targetSdk = 36
        versionName = versione
        versionCode = versione.split(".").map(String::toInt).let { (a, b, c) -> a * 10_000 + b * 100 + c }
        // Solo i telefoni veri: dimezza l'APK.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    signingConfigs {
        create("rilascio") {
            System.getenv("FIRMA_FILE")?.let {
                storeFile = file(it)
                storePassword = System.getenv("FIRMA_PASSWORD")
                keyAlias = "biblioteca"
                keyPassword = System.getenv("FIRMA_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (System.getenv("FIRMA_FILE") != null) signingConfig = signingConfigs.getByName("rilascio")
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
}

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
}
