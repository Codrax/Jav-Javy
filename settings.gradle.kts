rootProject.name = "Jav-Javy"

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
    repositories {
        google()
        mavenCentral()
    }
}

// Javy bundles the client-side modules (owner's call: one app). Each stays its own repo next to this one;
// their code comes in as included builds (jav.va / jav.vpu / jav.brain / jav.dcm coordinates).
includeBuild("../Jav-VPU-VoiceActivation")
includeBuild("../Jav-VPU")
includeBuild("../Jav-Brain")
includeBuild("../Jav-DCM")
includeBuild("../Jav-Output")

include(":ui", ":app-desktop")
// Linux installer (Jav-Javy/installer): -Pjav.desktopOnly=true builds the PC app with no Android SDK / NDK.
if (providers.gradleProperty("jav.desktopOnly").orNull != "true") include(":app-android")
