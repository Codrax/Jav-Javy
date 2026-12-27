import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":ui"))
    // The modules' PC hosts as libraries: the mic (voice activation), what Jav may do on a PC (device control).
    implementation("jav.va:app-desktop")
    implementation("jav.dcm:app-desktop")
    implementation(compose.desktop.currentOs)
    implementation(libs.coroutines.swing)
    // The KDE / freedesktop tray (StatusNotifierItem + dbusmenu): AWT's XEmbed tray has no working menu there.
    implementation(libs.dbus.java.core)
    implementation(libs.dbus.java.unixsocket)
    runtimeOnly("org.slf4j:slf4j-nop:2.0.17")
}

// The native halves (Whisper, llama.cpp) are built by their own repos; Javy loads them from there.
val nativeDirs = listOf("../Jav-VPU/app-desktop/build/native", "../Jav-Brain/app-desktop/build/native")
    .map { rootProject.file(it).absolutePath }
val buildNative by tasks.registering {
    group = "native"
    dependsOn(gradle.includedBuild("Jav-VPU").task(":app-desktop:buildNative"))
    dependsOn(gradle.includedBuild("Jav-Brain").task(":app-desktop:buildNative"))
}

// The installed app (createDistributable) carries the two native libraries in its resources folder ($APPDIR/resources);
// the models are put next to them at install time (scripts/install-linux.sh), not built in.
val nativeResources = layout.buildDirectory.dir("app-resources")
val copyNativeResources by tasks.registering(Copy::class) {
    dependsOn(buildNative)
    from(nativeDirs.map { File(it) }) { include("libjavwhisper.so", "libjavllama.so") }
    into(nativeResources.map { it.dir("linux-x64") })
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(copyNativeResources) }

compose.desktop {
    application {
        mainClass = "jav.javy.desktop.MainKt"
        jvmArgs += listOf("-Djava.library.path=${(nativeDirs + "\$APPDIR/resources").joinToString(File.pathSeparator)}", "-Xmx3g")
        nativeDistributions {
            appResourcesRootDir.set(nativeResources)
            targetFormats(TargetFormat.Deb)   // Windows skipped for now (owner)
            packageName = "javy"
            packageVersion = "0.2.5"
            // suggestRuntimeModules + what jdeps misses (TLS curves, reflection, the HTTP client).
            modules("java.management", "jdk.management", "java.desktop", "java.instrument", "java.sql", "jdk.security.auth",
                "jdk.unsupported", "jdk.crypto.ec", "java.net.http", "java.naming", "jdk.zipfs")
        }
    }
}

// ./gradlew :app-desktop:run: Compose's run task (the application block above), with the native halves built first,
// run from the repo root (models and the modules are found relative to it).
tasks.matching { it.name == "run" }.configureEach {
    dependsOn(buildNative)
    (this as JavaExec).workingDir = rootProject.projectDir
}

tasks.register("printClasspath") {
    val cp = sourceSets["main"].runtimeClasspath
    val jar = tasks.named<Jar>("jar").flatMap { it.archiveFile }
    dependsOn("jar")
    doLast { println((listOf(jar.get().asFile) + cp.files).joinToString(File.pathSeparator)) }
}
