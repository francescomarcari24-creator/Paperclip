import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.project.paperclip"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.project.paperclip"
        minSdk = 26
        targetSdk = 37
        versionCode = 5
        versionName = "1.4.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // Optional shared debug key, kept out of git: when app/debug.keystore exists, every dev
        // machine that has it produces builds that install over each other without losing data.
        // Without it the standard per-machine ~/.android/debug.keystore is used.
        val sharedDebugKeystore = file("debug.keystore")
        if (sharedDebugKeystore.exists()) {
            getByName("debug") {
                storeFile = sharedDebugKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    // Release key of the versions published on GitHub, read from keystore.properties at the
    // project root (git-ignored, never committed: the repo is public). Without it the "publish"
    // variant can't be signed; everything else keeps the debug key.
    val keystoreProperties = rootProject.file("keystore.properties")
    val releaseKey = if (keystoreProperties.exists()) {
        val props = Properties()
        keystoreProperties.inputStream().use { props.load(it) }
        signingConfigs.create("releaseKey") {
            storeFile = file(props.getProperty("storeFile"))
            storePassword = props.getProperty("storePassword")
            keyAlias = props.getProperty("keyAlias")
            keyPassword = props.getProperty("keyPassword")
        }
    } else null

    buildTypes {
        // Debuggable apps run without ART optimizations, which makes Compose navigation
        // animations stutter (60-80 ms first frames vs 12-27 ms). Set back to true when the
        // debugger, Layout Inspector, Database Inspector or Live Edit are needed.
        debug {
            isDebuggable = false
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Signed with the debug key, for this PC's test devices: it installs over debug builds
            // without losing data. GitHub gets the "publish" variant below.
            signingConfig = signingConfigs.getByName("debug")
        }
        // The APK published on GitHub: the release build signed with the release key.
        // ./gradlew :app:assemblePublish → app/build/outputs/apk/publish/
        create("publish") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            signingConfig = releaseKey
        }
        // Release-like build signed with the debug key, for checking animation smoothness on a
        // device: debug builds run Compose without optimizations or baseline profiles
        create("perf") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isProfileable = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/DEPENDENCIES"
            excludes += "META-INF/LICENSE"
            excludes += "META-INF/LICENSE.txt"
            excludes += "META-INF/license.txt"
            excludes += "META-INF/NOTICE"
            excludes += "META-INF/NOTICE.txt"
            excludes += "META-INF/notice.txt"
            excludes += "META-INF/ASL2.0"
            excludes += "META-INF/INDEX.LIST"
        }
    }
}

ksp {
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.fragment.ktx)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)
    // Composable names in system traces, for profiling the perf build
    "perfImplementation"(libs.androidx.compose.runtime.tracing)
    "perfImplementation"(libs.androidx.tracing.perfetto.binary)

    // CameraX
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.video)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Coil
    implementation(libs.coil.compose)
    implementation(libs.androidx.exifinterface)
    implementation(libs.coil.video)
    // Home screen widgets (quick add, pinned items)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)

    // Security & DataStore
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.datastore.preferences)

    // Utilities
    implementation(libs.jsoup)
    implementation(libs.gson)
    implementation(libs.material.color.utilities)
    // Answers the Wear OS app (module :wear)
    implementation(libs.play.services.wearable)
    implementation(libs.play.services.nearby)
    // mDNS on this phone's own hotspot, which NSD leaves out (HotspotMdns)
    implementation(libs.jmdns)

    // Writes highlight annotations into exported PDFs
    implementation(libs.pdfbox.android)

    // OCR (on-device, bundled Latin model)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.mlkit.document.scanner)
    implementation(libs.androidx.work.runtime)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}

/** Copies the project's CHANGELOG.md into the app's assets, for Settings → "Novità". */
abstract class CopyChangelog : DefaultTask() {
    @get:InputFile
    abstract val changelog: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.mkdirs()
        changelog.get().asFile.copyTo(File(out, "CHANGELOG.md"), overwrite = true)
    }
}

val copyChangelog = tasks.register<CopyChangelog>("copyChangelog") {
    changelog.set(rootProject.layout.projectDirectory.file("CHANGELOG.md"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyChangelog, CopyChangelog::outputDir)
    }
}
