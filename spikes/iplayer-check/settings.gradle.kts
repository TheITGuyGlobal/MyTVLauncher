// A spike: what BBC iPlayer lets another app see and open. Not part of the app, its build or CI.
pluginManagement {
    repositories {
        google()
        // Google's mirror of Maven Central: avoids Central's rate limiting on busy CI/cloud IPs.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Google's mirror of Maven Central: avoids Central's rate limiting on busy CI/cloud IPs.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
    versionCatalogs { create("libs") { from(files("../../gradle/libs.versions.toml")) } }
}

rootProject.name = "IPlayerCheck"

include(":lab")
