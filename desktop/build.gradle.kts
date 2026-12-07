import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(app.plugins.kotlin.jvm)
    alias(app.plugins.compose.compiler)
    alias(app.plugins.ksp)
    alias(libs.plugins.compose.multiplatform)
}

/**
 * Sources of the phone app compiled here exactly as they are, read only: the files with no
 * Android dependency. The phone app never changes for the desktop; when one of these files
 * changes there, the desktop picks the change up at its next build. Android-only parts (opening
 * the database, files picked through URIs...) have desktop versions in com.project.paperclip.desktop.
 */
val phoneSources = listOf(
    "com/project/paperclip/backup/BackupCrypto.kt",
    "com/project/paperclip/data/local/ArchiveDao.kt",
    "com/project/paperclip/data/local/Converters.kt",
    "com/project/paperclip/data/local/FolderDao.kt",
    "com/project/paperclip/data/local/ItemContentDao.kt",
    "com/project/paperclip/data/local/TagDao.kt",
    "com/project/paperclip/data/model/ArchiveItem.kt",
    "com/project/paperclip/data/model/ArchiveItemWithDetails.kt",
    "com/project/paperclip/data/model/ArticleHighlight.kt",
    "com/project/paperclip/data/model/ChecklistItem.kt",
    "com/project/paperclip/data/model/Folder.kt",
    "com/project/paperclip/data/model/FolderTree.kt",
    "com/project/paperclip/data/model/ItemContent.kt",
    "com/project/paperclip/data/model/ItemTagCrossRef.kt",
    "com/project/paperclip/data/model/ItemType.kt",
    "com/project/paperclip/data/model/PdfHighlight.kt",
    "com/project/paperclip/data/model/Tag.kt",
    "com/project/paperclip/util/LinkPreviewFetcher.kt",
    "com/project/paperclip/util/LinkUrls.kt",
    "com/project/paperclip/util/RichText.kt",
    "com/project/paperclip/util/SocialEmbed.kt",
)

/**
 * The files above, copied fresh from the phone app at every build into build/phoneSources and
 * compiled from there (Room's code generator would see every file of a filtered source folder).
 * Edit them in app/, never in the copy.
 */
val syncPhoneSources = tasks.register<Sync>("syncPhoneSources") {
    from("../app/src/main/java") { include(phoneSources) }
    into(layout.buildDirectory.dir("phoneSources"))
}

/**
 * The project's CHANGELOG.md (shared with the phone; take it from main), as a classpath resource
 * for Settings → "Novità" (`ui/ChangelogUi`).
 */
val changelogResource = tasks.register<Sync>("changelogResource") {
    from("../CHANGELOG.md")
    into(layout.buildDirectory.dir("changelogResource"))
}

kotlin {
    jvmToolchain(17)
    sourceSets.main {
        kotlin.srcDir(syncPhoneSources)
        resources.srcDir(changelogResource)
    }
}

dependencies {
    // Needed by the phone sources, same versions as the phone app
    implementation(app.androidx.room.runtime)
    ksp(app.androidx.room.compiler)
    implementation(app.gson)
    implementation(app.jsoup)
    // Google Keep notes are read with org.json, as on the phone (ExternalImporter)
    implementation(app.org.json)

    implementation(libs.kotlinx.coroutines.core)
    // Coroutines on the Swing event thread, where Compose for desktop runs
    implementation(libs.kotlinx.coroutines.swing)
    // SQLite for Room, through JdbcSQLiteDriver: sqlite-jdbc ships Windows x64 and ARM64
    // libraries, androidx's bundled driver only x64
    implementation(libs.androidx.sqlite)
    implementation(libs.sqlite.jdbc)
    // Sync with the phone: mDNS like its NSD, and Windows DPAPI for the pairing secrets
    implementation(libs.jmdns)
    implementation(libs.jna.platform)
    // PDF reader: renders pages, finds their text for highlights
    implementation(libs.pdfbox)
    // Offline copies of links (the phone runs Readability.js in a WebView). Its Jackson, old and
    // only for metadata the app doesn't use, is left out; jsoup comes from the phone's version
    implementation(libs.readability4j) {
        exclude(group = "com.fasterxml.jackson.module")
        exclude(group = "com.fasterxml.jackson.core")
        exclude(group = "org.jsoup")
    }
    // Skia runtime for the OS and architecture of the machine running the build (x64 or ARM64)
    implementation(compose.desktop.currentOs)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)

    testImplementation(app.junit)
    // Renders the window offscreen for ScreenshotTest
    testImplementation(libs.compose.ui.test.junit4)
}

ksp {
    arg("room.generateKotlin", "true")
}

/** Test classes, also run by [testPackagedRuntime]. */
val testClassNames = listOf(
    "com.project.paperclip.desktop.BackupArchiveTest",
    "com.project.paperclip.desktop.DesktopImportTest",
    "com.project.paperclip.desktop.PhoneSchemaTest",
    "com.project.paperclip.desktop.data.JdbcSQLiteDriverTest",
    "com.project.paperclip.desktop.sync.DesktopSyncTest",
    "com.project.paperclip.desktop.reader.ArticleLayoutTest",
    "com.project.paperclip.desktop.reader.PdfFileTest",
    "com.project.paperclip.desktop.FileFormatsTest",
    "com.project.paperclip.desktop.reminder.DesktopRemindersTest",
    "com.project.paperclip.desktop.resurface.ResurfaceTest",
    "com.project.paperclip.desktop.content.DesktopIndexerTest",
    "com.project.paperclip.desktop.organize.OrganizeTest",
    "com.project.paperclip.desktop.CreateTypesTest",
)

/**
 * The JDK that runs the app (`run`) and that the installer bundles: a full JDK 21+ with jpackage.
 * It decides the CPU the app runs on, because jpackage only builds for its own architecture:
 * Gradle's own JDK when it qualifies (start Gradle with JAVA_HOME on an ARM64 JDK for a native
 * ARM64 app), else a JDK 21 toolchain. Toolchains can't be told an architecture, so on an ARM64
 * PC they may pick an x64 JDK, which runs emulated. Android Studio's own JDK has no jpackage.
 */
val packagingJdk: File = File(System.getProperty("java.home"))
    .takeIf { Runtime.version().feature() >= 21 && File(it, "bin/jpackage.exe").isFile }
    ?: javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(21) }
        .get().metadata.installationPath.asFile

/** The app's version: the installer's, and the one "Verifica aggiornamenti" compares with GitHub's latest release (tag v<version>). */
val appVersion = "1.4.0"

compose.desktop {
    application {
        mainClass = "com.project.paperclip.desktop.MainKt"
        // Runs the app and builds its bundled runtime and installer (see packagingJdk)
        javaHome = packagingJdk.absolutePath
        // Read by update/Updates, in `run` and in the installed app
        jvmArgs += "-Dpaperclip.version=$appVersion"
        nativeDistributions {
            // The Java runtime bundled with the app holds only these modules. jdk.unsupported:
            // Gson creates Kotlin data classes (backup rows) through sun.misc.Unsafe; without it
            // every backup import fails. jdk.crypto.ec: pairing with the phone (ECDH P-256).
            // java.logging: jmDNS. testPackagedRuntime runs the tests on this runtime.
            modules("java.sql", "jdk.unsupported", "java.naming", "jdk.crypto.ec", "java.logging")
            // jpackage builds for the host only: the ARM64 package is made on an ARM64 machine.
            // MSI only: fixMsiUpgrade corrects it after jpackage, an .exe would wrap it uncorrected
            targetFormats(TargetFormat.Msi)
            packageName = "Paperclip"
            // Raise it for every installer given out: a new MSI replaces an older installed version
            packageVersion = appVersion
            description = "Archivio personale di link, note, foto e documenti"
            // Packages and backups open in Paperclip from Explorer (the phone's MIME type)
            fileAssociation(
                mimeType = "application/vnd.paperclip",
                extension = "paperclip",
                description = "File di Paperclip",
            )
            vendor = "Paperclip"
            windows {
                // The phone's launcher icon (ui/AppIcon), written by IconExportTest
                iconFile.set(project.file("packaging/paperclip.ico"))
                menuGroup = "Paperclip"
                menu = true
                shortcut = true
                // Stable id, so a new version replaces the installed one (with fixMsiUpgrade)
                upgradeUuid = "6f3c2b8e-4f4d-4a0e-9a63-2d5c4f1b7e21"
            }
        }
    }
}

/**
 * jpackage's MSI installs every version next to the previous ones instead of replacing them
 * (its custom action clears the versions Windows Installer found): packaging/fix-msi-upgrade.ps1
 * corrects each MSI right after it is built, so there is one Paperclip, updated by each new MSI.
 */
val fixMsiUpgrade = tasks.register<Exec>("fixMsiUpgrade") {
    val msiDir = layout.buildDirectory.dir("compose/binaries/main/msi")
    val script = file("packaging/fix-msi-upgrade.ps1")
    inputs.file(script)
    doFirst {
        val msi = msiDir.get().asFile.listFiles { f -> f.extension == "msi" }?.maxByOrNull { it.lastModified() }
            ?: error("No MSI in ${msiDir.get().asFile}")
        commandLine("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", script.absolutePath, "-Msi", msi.absolutePath)
    }
}

tasks.matching { it.name == "packageMsi" }.configureEach { finalizedBy(fixMsiUpgrade) }

/**
 * A twin of the Java runtime bundled with the app: same JDK, same modules (read from the
 * bundled one), but with java.exe, which the bundled one leaves out.
 */
val testRuntimeImage = tasks.register("testRuntimeImage") {
    dependsOn("createRuntimeImage")
    val release = layout.buildDirectory.file("compose/tmp/main/runtime/release")
    val output = layout.buildDirectory.dir("testRuntime")
    val jlink = File(packagingJdk, "bin/jlink.exe").absolutePath
    inputs.file(release)
    outputs.dir(output)
    doLast {
        val modules = release.get().asFile.readLines()
            .first { it.startsWith("MODULES=") }.substringAfter('=').trim('"').replace(' ', ',')
        val target = output.get().asFile.apply { deleteRecursively() }
        val process = ProcessBuilder(jlink, "--add-modules", modules, "--output", target.absolutePath)
            .inheritIO().start()
        check(process.waitFor() == 0) { "jlink failed" }
    }
}

/**
 * The tests again, on the twin of the runtime that ships with the app, so a module missing from
 * it fails here instead of in the installed app (as backup import once did). Part of `check`.
 */
val testPackagedRuntime = tasks.register<JavaExec>("testPackagedRuntime") {
    group = "verification"
    description = "Runs the tests on the Java runtime bundled with the packaged app."
    dependsOn(testRuntimeImage, tasks.testClasses)
    executable(layout.buildDirectory.file("testRuntime/bin/java.exe").get().asFile.absolutePath)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "org.junit.runner.JUnitCore"
    args(testClassNames)
    environment("PAPERCLIP_TEST_BACKUP", System.getenv("PAPERCLIP_TEST_BACKUP").orEmpty())
    environment("PAPERCLIP_TEST_BACKUP_PASSWORD", System.getenv("PAPERCLIP_TEST_BACKUP_PASSWORD").orEmpty())
}

tasks.test {
    // The app's JDK, not the compile toolchain: Compose's native library (Skiko) on the classpath
    // is the one for Gradle's own CPU, and an x64 toolchain can't load the ARM64 one
    executable = File(packagingJdk, "bin/java.exe").absolutePath
    // A real phone backup for the tests, kept outside the repo (those tests skip when not set)
    environment("PAPERCLIP_TEST_BACKUP", System.getenv("PAPERCLIP_TEST_BACKUP").orEmpty())
    environment("PAPERCLIP_TEST_BACKUP_PASSWORD", System.getenv("PAPERCLIP_TEST_BACKUP_PASSWORD").orEmpty())
    // Folder for the PNGs of ScreenshotTest (skipped when not set)
    environment("PAPERCLIP_SCREENSHOTS", System.getenv("PAPERCLIP_SCREENSHOTS").orEmpty())
    // Folder for ArticleLayoutTest's pages, compared with a headless Chromium (skipped when not set)
    environment("PAPERCLIP_READER_DUMP", System.getenv("PAPERCLIP_READER_DUMP").orEmpty())
}

tasks.check {
    dependsOn(testPackagedRuntime)
}
