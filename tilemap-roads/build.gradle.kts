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
        namespace = "dev.tilemap.roads"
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
            implementation(libs.coroutines.core)
        }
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
