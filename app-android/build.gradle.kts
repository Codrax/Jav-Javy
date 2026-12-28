import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "jav.javy.android"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "com.codrutsoft.jav.javy"
        minSdk = 29
        targetSdk = 37
        versionCode = 10
        versionName = "0.2.8"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    // Release signing: local.properties `javy.signing=/path/to/keystore.properties` (storeFile, storePassword, keyAlias,
    // keyPassword), kept outside the repo. Without it the release APK is signed with the debug key.
    val signingProps = Properties().also { p ->
        val local = rootProject.file("local.properties")
        if (local.isFile) local.inputStream().use { p.load(it) }
    }.getProperty("javy.signing")?.let { File(it) }?.takeIf { it.isFile }?.let { f ->
        Properties().also { p -> f.inputStream().use { p.load(it) } }
    }
    signingConfigs {
        if (signingProps != null) create("release") {
            storeFile = file(signingProps.getProperty("storeFile"))
            storePassword = signingProps.getProperty("storePassword")
            keyAlias = signingProps.getProperty("keyAlias")
            keyPassword = signingProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        // Owner: the debug build is its own app (com.codrutsoft.jav.javy.debug, "Javy (debug)"), installable beside the release.
        debug {
            applicationIdSuffix = ".debug"
            manifestPlaceholders["appLabel"] = "Javy (debug)"
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            manifestPlaceholders["appLabel"] = "Javy"
        }
    }

    // The Whisper model (from the VPU's host library) stays uncompressed; it is copied to app storage on first start.
    androidResources { noCompress += "bin" }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    packaging {
        resources.excludes += listOf("META-INF/INDEX.LIST", "META-INF/io.netty.versions.properties", "META-INF/*.kotlin_module",
            "META-INF/LICENSE.md", "META-INF/LICENSE-notice.md", "META-INF/NOTICE.md", "META-INF/versions/9/OSGI-INF/MANIFEST.MF")
        // The NPU loader (FastRPC) opens libggml-htp-v73.so by path: native libraries must be extracted on install.
        jniLibs.useLegacyPackaging = true
        // The brain and the VPU both build the NPU library from the same ggml (the brain's llama.cpp): ship one.
        jniLibs.pickFirsts += "**/libggml-htp-v73.so"
    }
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":ui"))
    // The modules' Android hosts (engines, native libraries, models, capabilities), from their own repos.
    implementation("jav.va:android-host")
    implementation("jav.vpu:android-host")
    implementation("jav.brain:android-host")
    implementation("jav.output:android-host")
    implementation("jav.dcm:android-host")
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.coroutines.android)
}

/** adb push of the phone's LLM into Javy's model folder (the brain's own pushModel targets the standalone app). */
val pushModel by tasks.registering(Exec::class) {
    group = "install"
    val model = "llm/Qwen3.5-2B-Q4_0.gguf"
    // The debug app's folder; -Prelease for the release app's.
    val pkg = "com.codrutsoft.jav.javy" + if (project.hasProperty("release")) "" else ".debug"
    val dest = "/sdcard/Android/data/$pkg/files/models/$model"
    commandLine("sh", "-c", "adb shell mkdir -p ${dest.substringBeforeLast('/')} && adb push ${rootProject.file("../Jav-Brain/models/$model").absolutePath} $dest")
}
