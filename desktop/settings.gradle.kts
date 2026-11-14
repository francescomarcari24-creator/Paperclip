// Paperclip for Windows: a Gradle build of its own, next to the phone app's and independent of it.
// It compiles some of the phone app's sources as they are (see build.gradle.kts) and never
// changes anything outside this folder.

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
    versionCatalogs {
        // The phone app's catalog, read only: the shared sources build with the same Kotlin,
        // Room, Gson and jsoup versions as on the phone. `libs` (gradle/libs.versions.toml in
        // this folder) holds what only the desktop uses.
        create("app") {
            from(files("../gradle/libs.versions.toml"))
            plugin("kotlin-jvm", "org.jetbrains.kotlin.jvm").versionRef("kotlin")
        }
    }
}

rootProject.name = "paperclip-desktop"
