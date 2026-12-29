plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    // R8 8.13.19 reads Kotlin metadata through 2.3.
    compilerOptions.languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

android {
    namespace = "dev.tilemap.showcase"
    compileSdk = 36
    sourceSets["main"].assets.srcDir(rootProject.file("maps"))
    sourceSets["main"].assets.srcDir(rootProject.file("archive"))
    defaultConfig {
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

dependencies {
    implementation("io.github.sworduck:tilemap-location:0.1.0")
    implementation("io.github.sworduck:tilemap-mbtiles:0.1.0")
    implementation("io.github.sworduck:tilemap-editor:0.1.0")
    implementation("io.github.sworduck:tilemap-ktor:0.1.0")
    implementation("io.github.sworduck:tilemap-roads:0.1.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.foundation:foundation:1.11.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
}

tasks.register("checkShowcase") {
    doLast {
        check(!plugins.hasPlugin("org.jetbrains.kotlin.multiplatform"))
        for (name in listOf("debugRuntimeClasspath", "releaseRuntimeClasspath")) {
            val modules = configurations.getByName(name).incoming.resolutionResult.allComponents
                .mapNotNull { it.moduleVersion }.filter { it.group == "io.github.sworduck" }
            val expected = setOf("tilemap-android", "tilemap-ktor-android", "tilemap-roads-android",
                "tilemap-editor-android", "tilemap-mbtiles", "tilemap-location")
            check(modules.map { it.name }.containsAll(expected)) { "$name resolved $modules" }
        }
    }
}
