plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.learnharness.android"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        // Placeholder package id for the spike (PRD Q3 decides final branding).
        applicationId = "app.learnharness.android"
        minSdk = 29
        targetSdk = 35
        versionCode = 12
        versionName = "0.9.3-android.12"
        ndk {
            // x86_64: emulator runtime (arm64 Bun SIGILLs under
            // ndk_translation); phones use arm64-v8a.
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
        debug {
            isMinifyEnabled = false
        }
    }

    packaging {
        jniLibs {
            // Bun binary ships as libbun.so in jniLibs; it must be extracted
            // to nativeLibraryDir (only exec-allowed location under W^X).
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
}
