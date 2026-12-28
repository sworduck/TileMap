plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp)
    alias(libs.plugins.compose.compiler)
    `maven-publish`
}

kotlin {
    jvmToolchain(21)
    // Keep published Kotlin metadata readable by Kotlin 2.3 consumers.
    compilerOptions.languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation {}
    android {
        namespace = "dev.tilemap.editor"
        compileSdk = 36
        minSdk = 24
        withHostTest {}
        compilerOptions.moduleName.set(project.name)
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    jvm("desktop") {
        compilerOptions.moduleName.set(project.name)
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    sourceSets {
        commonMain.dependencies {
            api(libs.kotlin.stdlib)
            api(project(":tilemap"))
            api(libs.coroutines.core)
            implementation(libs.ui)
            implementation(libs.foundation)
        }
        androidMain.dependencies {
            implementation("androidx.compose.ui:ui:${libs.versions.jetpackCompose.get()}")
            implementation("androidx.compose.foundation:foundation:${libs.versions.jetpackCompose.get()}")
        }
        getByName("desktopMain").dependencies {
            implementation("org.jetbrains.compose.ui:ui:${libs.versions.composeDesktop.get()}")
            implementation("org.jetbrains.compose.foundation:foundation:${libs.versions.composeDesktop.get()}")
        }
        getByName("desktopTest").kotlin.srcDir("../test-support/desktop")
        getByName("desktopTest").dependencies {
            implementation(libs.coroutines.swing)
            runtimeOnly("org.jetbrains.skiko:skiko-awt-runtime-windows-x64:${libs.versions.skiko.get()}")
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

tasks.withType<Test>().configureEach {
    systemProperty("java.awt.headless", "true")
}
