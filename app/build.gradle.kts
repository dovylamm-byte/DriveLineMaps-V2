plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.dovy.carlauncher"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.rocklandautotek.drivelinemaps"
        minSdk = 26
        targetSdk = 34
        // every GitHub build gets a higher number, so a new APK always installs over the old one
        // (starts above the old CoMaps-based build, 26110701, so it installs straight over it)
        versionCode = 30_000_000 + (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0)
        versionName = "2." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        buildConfigField("boolean", "MAPS_APP", "true")
        buildConfigField("String", "COMPANY", "\"" + (System.getenv("DM_COMPANY") ?: "Rockland AutoTek") + "\"")
        buildConfigField("String", "PHONE", "\"" + (System.getenv("DM_PHONE") ?: "(845) 459-0931") + "\"")
        ndk {
            // Most aftermarket head units are 32-bit ARM even on Android 10; include both.
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    // Signed with the Driveline Maps key from the repo's GitHub secrets (never stored in the repo)
    signingConfigs {
        create("release") {
            val ks = System.getenv("DM_KEYSTORE")
            if (ks != null) {
                storeFile = file(ks)
                storePassword = System.getenv("DM_STORE_PASS")
                keyAlias = System.getenv("DM_KEY_ALIAS")
                keyPassword = System.getenv("DM_KEY_PASS")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }
    // the bundled maps are already compressed; storing them as-is lets the app stream them out quickly
    androidResources {
        noCompress += listOf("pmtiles", "sqlite", "bin", "pbf", "json")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true // Torque Pro plugin interface (code shared with the launcher)
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.documentfile:documentfile:1.0.1")
    // shuffle / repeat on players that use the AndroidX media session (Spotify, YouTube Music, …)
    implementation("androidx.media:media:1.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Serial driver for USB TPMS receivers (CH340 / CP210x / PL2303 / FTDI / CDC)
    implementation("com.github.mik3y:usb-serial-for-android:3.11.0")

    // Offline vector maps (PMTiles support needs 11.7.0+)
    implementation("org.maplibre.gl:android-sdk:11.8.0")
}
