plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    jvmToolchain(21)
    android {
        namespace = "dev.tilemap.sample"
        compileSdk = 37
        minSdk = 24
        withHostTest {}
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    jvm("desktop") {
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    sourceSets {
        // Exercise the standalone Android example unchanged on both targets.
        getByName("commonMain").kotlin.srcDir("../android-only/app/src/main/kotlin/dev/tilemap/demo")
        getByName("commonMain").kotlin.srcDir("../examples/place-picker/common")
        commonMain.dependencies {
            implementation(project(":tilemap"))
            implementation("org.jetbrains.compose.foundation:foundation:${libs.versions.composeDesktop.get()}")
            // Only the baseline probes need the original MapUI.
            implementation(libs.mapcompose.get().toString()) {
                exclude(group = "org.jetbrains.compose.desktop", module = "desktop-jvm-macos-arm64")
                exclude(group = "androidx.compose.ui", module = "ui-tooling")
                exclude(group = "androidx.compose.ui", module = "ui-tooling-preview")
            }
            implementation(libs.coroutines.core)
            implementation(libs.io)
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        val desktopMain by getting {
            resources.srcDir("fixtures")
            dependencies {
                implementation(libs.coroutines.swing)
                runtimeOnly("org.jetbrains.skiko:skiko-awt-runtime-windows-x64:${libs.versions.skiko.get()}")
            }
        }
        val desktopTest by getting {
            kotlin.srcDir("spec")
            kotlin.srcDir("../test-support/desktop")
            kotlin.srcDir("../examples/geometry-editor/common")
            dependencies {
                implementation(project(":tilemap-ktor"))
                implementation(project(":tilemap-roads"))
                implementation(project(":tilemap-editor"))
            }
        }
    }
}

val desktop = kotlin.targets.getByName("desktop").compilations.getByName("main")
tasks.register<JavaExec>("runDesktop") {
    classpath(desktop.output.allOutputs, desktop.runtimeDependencyFiles)
    mainClass.set("dev.tilemap.sample.MainKt")
}

tasks.withType<Test>().configureEach {
    systemProperty("java.awt.headless", "true")
    testLogging { showStandardStreams = true }
    if (name == "desktopTest") outputs.dir(layout.buildDirectory.dir("frames"))
}
