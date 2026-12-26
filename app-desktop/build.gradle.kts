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

compose.desktop {
    application {
        mainClass = "jav.javy.desktop.MainKt"
        jvmArgs += listOf("-Djava.library.path=${nativeDirs.joinToString(File.pathSeparator)}", "-Xmx3g")
        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.Msi)
            packageName = "javy"
            packageVersion = "0.1.0"
            modules("java.management", "jdk.management", "java.desktop")
        }
    }
}

tasks.register<JavaExec>("runJavy") {
    group = "application"
    description = "Run Javy (all modules in one process)"
    dependsOn("jar", buildNative)
    mainClass.set("jav.javy.desktop.MainKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    jvmArgs("-Djava.library.path=${nativeDirs.joinToString(File.pathSeparator)}", "-Xmx3g")
    workingDir = rootProject.projectDir
}

tasks.register("printClasspath") {
    val cp = sourceSets["main"].runtimeClasspath
    val jar = tasks.named<Jar>("jar").flatMap { it.archiveFile }
    dependsOn("jar")
    doLast { println((listOf(jar.get().asFile) + cp.files).joinToString(File.pathSeparator)) }
}
