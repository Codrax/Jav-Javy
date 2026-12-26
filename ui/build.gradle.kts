// Javy's UI and glue, shared by the phone and the PC: the blob, live text, answer card, Settings, Customize.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)

    jvm()

    android {
        namespace = "jav.javy.ui"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.compose.runtime)
            api(libs.compose.foundation)
            api(libs.compose.ui)
            api(libs.compose.material3)
            api(libs.compose.icons)
            api(libs.coroutines.core)
            api(libs.serialization.json)
            // The bundled modules (included builds).
            api("jav.va:core")
            api("jav.vpu:core")
            api("jav.brain:core")
            api("jav.output:core")
        }
        // The device module's engine (jav.dcm:core) is JVM/Android-only code, like the modules' native bindings:
        // one plain folder compiled into both targets (same trick as the modules' jvmShared folders).
        jvmMain { kotlin.srcDir("src/shared/kotlin") }
        getByName("androidMain") { kotlin.srcDir("src/shared/kotlin") }
    }
}
