rootProject.name = "Lensenai"

include(":androidApp")
include(":shared")
include(":desktopApp")

// Local Maven repo with pre-downloaded dependencies. This VM's sandbox
// blocks Java networking, so dependencies were fetched with curl into a
// local repo (see ../toolchain/maven-fetch.py). It is used only when the
// LOCAL_MAVEN_REPO env var points at it; on a normal machine it is ignored
// and the remote repositories below are used.
pluginManagement {
    repositories {
        val localRepo = System.getenv("LOCAL_MAVEN_REPO")
        if (localRepo != null) {
            maven { url = uri(localRepo) }
        }
        gradlePluginPortal()
        mavenCentral()
        google()
        maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    }

    plugins {
        val kotlinVersion = extra["kotlin.version"] as String
        val agpVersion = extra["agp.version"] as String
        val composeVersion = extra["compose.version"] as String

        kotlin("jvm").version(kotlinVersion)
        kotlin("multiplatform").version(kotlinVersion)
        kotlin("android").version(kotlinVersion)
        kotlin("plugin.serialization").version(kotlinVersion)

        id("com.android.application").version(agpVersion)
        id("com.android.library").version(agpVersion)

        id("org.jetbrains.compose").version(composeVersion)
    }
}

dependencyResolutionManagement {
    repositories {
        val localRepo = System.getenv("LOCAL_MAVEN_REPO")
        if (localRepo != null) {
            maven { url = uri(localRepo) }
        }
        mavenCentral()
        google()
        maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    }
}
