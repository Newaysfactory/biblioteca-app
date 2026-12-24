plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val versione = providers.gradleProperty("versione").orElse("0.0.1").get()

android {
    namespace = "arca.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "it.newaysfactory.biblioteca"
        minSdk = 28
        targetSdk = 36
        versionName = versione
        versionCode = versione.split(".").map(String::toInt).let { (a, b, c) -> a * 10_000 + b * 100 + c }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
        debug { ndk { abiFilters += listOf("arm64-v8a", "x86_64") } } // x86_64: emulatore
        release {
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") } // solo i telefoni veri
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
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
