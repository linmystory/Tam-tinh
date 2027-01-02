plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.docdoc.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.docdoc.app"
        minSdk = 35
        targetSdk = 37
        versionCode = 193
        versionName = "5.6.26"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation("androidx.core:core:1.20.0")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime:2.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")

    // Lõi mạng Cronet (đổi sang org.chromium.net:cronet thay cronet-api deprecated và vá CVE-2024-7254)
    implementation("com.google.android.gms:play-services-cronet:18.1.1")
    implementation("org.chromium.net:cronet:500.1.0")

    // ML Kit OCR cho PdfOcr.kt
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.2")

    // Nhận diện bảng mã ngoại ngữ cho tệp .txt (nhẹ, không đụng tới VNI/TCVN3/VISCII)
    implementation("com.github.albfernandez:juniversalchardet:2.5.2")

    // Jsoup HTML5 DOM parser for Readability-grade news/web extraction
    implementation("org.jsoup:jsoup:1.24.1")

    // Kiểm thử tự động (chạy trên GitHub Actions)
    testImplementation("junit:junit:4.13.2")
}
