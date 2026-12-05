plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.project.paperclip.wear"
    compileSdk = 37

    defaultConfig {
        // Must match the phone app: the Data Layer only connects apps with the same package
        // name and signing key
        applicationId = "com.project.paperclip"
        // Wear OS 3 and later; built and tested for Wear OS 6 (API 36)
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        // The phone app's optional shared debug key (see CLAUDE.md, "Signing")
        val sharedDebugKeystore = file("../app/debug.keystore")
        if (sharedDebugKeystore.exists()) {
            getByName("debug") {
                storeFile = sharedDebugKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        // As in :app: a debuggable build runs Compose without ART optimizations, which on a
        // watch's CPU means visible stutter (frames of 27 ms median, 150 ms at the 99th
        // percentile). Set back to true when the debugger or Layout Inspector are needed.
        debug {
            isDebuggable = false
            // R8 also on the build installed for testing: unoptimized Compose code is the other
            // big cost on a watch. The app has no reflection of its own, library rules suffice
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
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
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.navigation)
    implementation(libs.androidx.compose.material.icons.core)
    debugImplementation(libs.wear.compose.ui.tooling)

    // Text and voice input for new notes
    implementation(libs.wear.input)
    // Watch face complication that opens the app
    implementation(libs.wear.watchface.complications.data.source)
    // Tile with the quick add buttons
    implementation(libs.wear.tiles)
    implementation(libs.wear.protolayout)
    implementation(libs.wear.protolayout.material3)
    implementation(libs.androidx.concurrent.futures)
    // Full palettes from the chosen app color, as in :app
    implementation(libs.material.color.utilities)
    // Talks to the phone app, which owns the archive
    implementation(libs.play.services.wearable)
}
