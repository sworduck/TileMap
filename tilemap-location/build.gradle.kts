plugins {
    id("com.android.library")
    alias(libs.plugins.compose.compiler)
    `maven-publish`
}

kotlin {
    compilerOptions.languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)
}

android {
    namespace = "dev.tilemap.location"
    compileSdk = 36
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    publishing { singleVariant("release") { withSourcesJar() } }
}

dependencies {
    api(libs.kotlin.stdlib)
    api(project(":tilemap"))
    implementation(libs.coroutines.core)
    implementation(libs.android.lifecycle.compose)
    testImplementation(libs.junit4)
}

publishing {
    publications {
        register<MavenPublication>("release") {
            afterEvaluate { from(components["release"]) }
        }
    }
}
